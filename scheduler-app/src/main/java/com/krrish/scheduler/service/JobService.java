package com.krrish.scheduler.service;

import com.krrish.scheduler.config.JobDefaultsProperties;
import com.krrish.scheduler.dto.CreateJobRequest;
import com.krrish.scheduler.dto.JobResponse;
import com.krrish.scheduler.dto.PageResponse;
import com.krrish.scheduler.dto.ScheduleRequest;
import com.krrish.scheduler.entity.Job;
import com.krrish.scheduler.entity.MisfirePolicy;
import com.krrish.scheduler.entity.Schedule;
import com.krrish.scheduler.exception.DuplicateJobNameException;
import com.krrish.scheduler.exception.InvalidScheduleException;
import com.krrish.scheduler.exception.JobNotFoundException;
import com.krrish.scheduler.repository.JobRepository;
import com.krrish.scheduler.repository.ScheduleRepository;
import com.krrish.scheduler.scheduling.ScheduleCalculator;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Business rules for creating and reading jobs. Controllers call this; they never touch a
 * repository.
 */
@Service
public class JobService {

  /** Largest page a client can ask for. Bigger requests are cut down to this. */
  public static final int MAX_PAGE_SIZE = 100;

  private static final String DEFAULT_ZONE = "UTC";
  private static final Sort NEWEST_FIRST =
      Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

  private final JobRepository jobs;
  private final ScheduleRepository schedules;
  private final ScheduleCalculator calculator;
  private final JobDefaultsProperties defaults;
  private final Clock clock;

  public JobService(
      JobRepository jobs,
      ScheduleRepository schedules,
      ScheduleCalculator calculator,
      JobDefaultsProperties defaults,
      Clock clock) {
    this.jobs = jobs;
    this.schedules = schedules;
    this.calculator = calculator;
    this.defaults = defaults;
    this.clock = clock;
  }

  /** Creates the job and its schedule in one transaction: both are saved or neither is. */
  @Transactional
  public JobResponse create(CreateJobRequest request) {
    String name = request.name().trim();
    if (jobs.existsByName(name)) {
      throw new DuplicateJobNameException(name);
    }
    Job job =
        new Job(
            name,
            request.handlerType(),
            request.payload(),
            valueOrDefault(request.maxAttempts(), defaults.maxAttempts()),
            valueOrDefault(request.timeoutSeconds(), defaults.timeoutSeconds()));
    Job saved = saveJob(job, name);
    Schedule schedule = schedules.save(buildSchedule(saved.getId(), request.schedule()));
    return JobMapper.toResponse(saved, schedule);
  }

  @Transactional(readOnly = true)
  public JobResponse get(UUID id) {
    Job job = jobs.findById(id).orElseThrow(() -> new JobNotFoundException(id));
    Schedule schedule = schedules.findByJobId(id).stream().findFirst().orElse(null);
    return JobMapper.toResponse(job, schedule);
  }

  /** Newest first. {@code enabled} is an optional filter; null means all jobs. */
  @Transactional(readOnly = true)
  public PageResponse<JobResponse> list(Boolean enabled, int page, int size) {
    Pageable pageable =
        PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), MAX_PAGE_SIZE), NEWEST_FIRST);
    Page<Job> found =
        enabled == null ? jobs.findAll(pageable) : jobs.findByEnabled(enabled, pageable);
    Map<UUID, Schedule> scheduleByJob = firstScheduleByJob(found.map(Job::getId).getContent());
    return PageResponse.from(
        found.map(job -> JobMapper.toResponse(job, scheduleByJob.get(job.getId()))));
  }

  private Job saveJob(Job job, String name) {
    try {
      return jobs.saveAndFlush(job);
    } catch (DataIntegrityViolationException e) {
      // Two requests with the same name at the same moment: the unique constraint decides.
      throw new DuplicateJobNameException(name);
    }
  }

  private Map<UUID, Schedule> firstScheduleByJob(Collection<UUID> jobIds) {
    if (jobIds.isEmpty()) {
      return Map.of();
    }
    return schedules.findByJobIdIn(jobIds).stream()
        .collect(
            Collectors.toMap(Schedule::getJobId, Function.identity(), (first, second) -> first));
  }

  private Schedule buildSchedule(UUID jobId, ScheduleRequest request) {
    ZoneId zone = parseZone(request.timezone());
    MisfirePolicy policy =
        request.misfirePolicy() == null ? MisfirePolicy.RUN_ONCE : request.misfirePolicy();
    return switch (request.type()) {
      case CRON -> cronSchedule(jobId, request, zone, policy);
      case ONE_TIME -> oneTimeSchedule(jobId, request, zone);
      case MANUAL -> Schedule.manual(jobId);
    };
  }

  private Schedule cronSchedule(
      UUID jobId, ScheduleRequest request, ZoneId zone, MisfirePolicy policy) {
    String expression = request.cronExpression();
    if (expression == null || expression.isBlank()) {
      throw new InvalidScheduleException("cronExpression is required for a CRON schedule");
    }
    Instant firstRun = calculator.nextRun(expression.trim(), zone, clock.instant());
    return Schedule.cron(jobId, expression, zone.getId(), policy, firstRun);
  }

  private Schedule oneTimeSchedule(UUID jobId, ScheduleRequest request, ZoneId zone) {
    Instant runAt = request.runAt();
    if (runAt == null) {
      throw new InvalidScheduleException("runAt is required for a ONE_TIME schedule");
    }
    if (!runAt.isAfter(clock.instant())) {
      throw new InvalidScheduleException("runAt must be in the future");
    }
    return Schedule.oneTime(jobId, runAt, zone.getId());
  }

  private static ZoneId parseZone(String timezone) {
    if (timezone == null || timezone.isBlank()) {
      return ZoneId.of(DEFAULT_ZONE);
    }
    try {
      return ZoneId.of(timezone.trim());
    } catch (DateTimeException e) {
      throw new InvalidScheduleException("unknown time zone: " + timezone, e);
    }
  }

  private static int valueOrDefault(Integer value, int fallback) {
    return value == null ? fallback : value;
  }
}
