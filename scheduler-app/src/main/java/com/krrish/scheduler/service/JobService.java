package com.krrish.scheduler.service;

import com.krrish.scheduler.config.JobDefaultsProperties;
import com.krrish.scheduler.dto.CreateJobRequest;
import com.krrish.scheduler.dto.JobResponse;
import com.krrish.scheduler.dto.PageResponse;
import com.krrish.scheduler.dto.ScheduleRequest;
import com.krrish.scheduler.dto.UpdateJobRequest;
import com.krrish.scheduler.dto.UpdateScheduleRequest;
import com.krrish.scheduler.entity.Job;
import com.krrish.scheduler.entity.MisfirePolicy;
import com.krrish.scheduler.entity.Schedule;
import com.krrish.scheduler.entity.ScheduleType;
import com.krrish.scheduler.exception.DuplicateJobNameException;
import com.krrish.scheduler.exception.InvalidScheduleException;
import com.krrish.scheduler.exception.JobNotFoundException;
import com.krrish.scheduler.exception.StaleJobVersionException;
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
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Business rules for jobs. Controllers call this; they never touch a repository. */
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
    Schedule schedule = schedules.saveAndFlush(buildSchedule(saved.getId(), request.schedule()));
    return JobMapper.toResponse(saved, schedule);
  }

  @Transactional(readOnly = true)
  public JobResponse get(UUID id) {
    Job job = findJob(id);
    return JobMapper.toResponse(job, firstSchedule(id));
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

  /**
   * Replaces the job definition. The request must carry the version the client last read; if the
   * job has changed since, nothing is written and the caller gets a 409. The schedule is left
   * alone.
   */
  @Transactional
  public JobResponse update(UUID id, UpdateJobRequest request) {
    Job job = findJob(id);
    if (!job.getVersion().equals(request.version())) {
      throw new StaleJobVersionException(id, request.version());
    }
    String name = request.name().trim();
    if (!name.equals(job.getName()) && jobs.existsByName(name)) {
      throw new DuplicateJobNameException(name);
    }
    job.redefine(
        name,
        request.handlerType(),
        request.payload(),
        valueOrDefault(request.maxAttempts(), defaults.maxAttempts()),
        valueOrDefault(request.timeoutSeconds(), defaults.timeoutSeconds()));
    Job saved = flushUpdate(job, name, request.version());
    return JobMapper.toResponse(saved, firstSchedule(id));
  }

  /**
   * Replaces the schedule of a job. The request carries the schedule's own version (see {@code
   * schedule.version} in the job response); if it is no longer current, nothing is written and the
   * caller gets a 409. The enabled flag is kept, so a paused job stays paused.
   */
  @Transactional
  public JobResponse updateSchedule(UUID id, UpdateScheduleRequest request) {
    Job job = findJob(id);
    Schedule schedule = requireSchedule(id);
    if (!schedule.getVersion().equals(request.version())) {
      throw StaleJobVersionException.forSchedule(id, request.version());
    }
    schedule.redefineFrom(buildSchedule(id, request.schedule()));
    return JobMapper.toResponse(job, flushSchedule(schedule, id, request.version()));
  }

  /**
   * Stops the job from being scheduled. Safe to call twice. Runs already queued are not touched.
   */
  @Transactional
  public JobResponse pause(UUID id) {
    Job job = findJob(id);
    Schedule schedule = firstSchedule(id);
    job.pause();
    if (schedule != null) {
      schedule.pause();
    }
    return flushAndMap(job, schedule);
  }

  /**
   * Lets a paused job be scheduled again. A cron job continues from the next occurrence after now;
   * runs it missed while paused are not replayed. Calling it on a job that is not paused changes
   * nothing.
   */
  @Transactional
  public JobResponse resume(UUID id) {
    Job job = findJob(id);
    Schedule schedule = firstSchedule(id);
    boolean wasPaused = !job.isEnabled() || (schedule != null && !schedule.isEnabled());
    if (wasPaused) {
      job.resume();
      if (schedule != null) {
        schedule.resume();
        skipMissedCronRuns(schedule);
      }
    }
    return flushAndMap(job, schedule);
  }

  /**
   * Soft delete: the job disappears from the API and is never scheduled again, but its row and its
   * run history stay in the database. A deleted job's name can be used by a new job.
   */
  @Transactional
  public void delete(UUID id) {
    Job job = findJob(id);
    Schedule schedule = firstSchedule(id);
    job.markDeleted(clock.instant());
    if (schedule != null) {
      schedule.pause(); // a disabled schedule is never picked up by the due-query
    }
    jobs.saveAndFlush(job);
  }

  private Job findJob(UUID id) {
    return jobs.findById(id).orElseThrow(() -> new JobNotFoundException(id));
  }

  private Schedule firstSchedule(UUID jobId) {
    return schedules.findByJobId(jobId).stream().findFirst().orElse(null);
  }

  private Schedule requireSchedule(UUID jobId) {
    Schedule schedule = firstSchedule(jobId);
    if (schedule == null) {
      throw new IllegalStateException("job " + jobId + " has no schedule");
    }
    return schedule;
  }

  private Schedule flushSchedule(Schedule schedule, UUID jobId, long suppliedVersion) {
    try {
      return schedules.saveAndFlush(schedule);
    } catch (OptimisticLockingFailureException e) {
      // Someone saved between our version check and our flush: same outcome as a stale version.
      throw StaleJobVersionException.forSchedule(jobId, suppliedVersion);
    }
  }

  private JobResponse flushAndMap(Job job, Schedule schedule) {
    // Flushing first makes Hibernate bump the version, so the response shows the new one.
    Job saved = jobs.saveAndFlush(job);
    return JobMapper.toResponse(saved, schedule);
  }

  private void skipMissedCronRuns(Schedule schedule) {
    if (schedule.getType() == ScheduleType.CRON) {
      schedule.rescheduleTo(
          calculator.nextRun(
              schedule.getCronExpression(), ZoneId.of(schedule.getTimezone()), clock.instant()));
    }
  }

  private Job saveJob(Job job, String name) {
    try {
      return jobs.saveAndFlush(job);
    } catch (DataIntegrityViolationException e) {
      // Two requests with the same name at the same moment: the unique constraint decides.
      throw new DuplicateJobNameException(name);
    }
  }

  private Job flushUpdate(Job job, String name, long suppliedVersion) {
    try {
      return jobs.saveAndFlush(job);
    } catch (DataIntegrityViolationException e) {
      throw new DuplicateJobNameException(name);
    } catch (OptimisticLockingFailureException e) {
      // Someone saved between our version check and our flush: same outcome as a stale version.
      throw new StaleJobVersionException(job.getId(), suppliedVersion);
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
