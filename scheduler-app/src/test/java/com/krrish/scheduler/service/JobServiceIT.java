package com.krrish.scheduler.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.krrish.scheduler.config.JpaAuditingConfig;
import com.krrish.scheduler.config.PropertiesConfig;
import com.krrish.scheduler.dto.CreateJobRequest;
import com.krrish.scheduler.dto.JobResponse;
import com.krrish.scheduler.dto.PageResponse;
import com.krrish.scheduler.dto.ScheduleRequest;
import com.krrish.scheduler.entity.Job;
import com.krrish.scheduler.entity.MisfirePolicy;
import com.krrish.scheduler.entity.ScheduleType;
import com.krrish.scheduler.exception.DuplicateJobNameException;
import com.krrish.scheduler.exception.InvalidScheduleException;
import com.krrish.scheduler.exception.JobNotFoundException;
import com.krrish.scheduler.repository.JobRepository;
import com.krrish.scheduler.scheduling.ScheduleCalculator;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** Runs the real JobService against a real PostgreSQL, with the clock frozen at {@code NOW}. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers(disabledWithoutDocker = true)
@Import({
  JpaAuditingConfig.class,
  PropertiesConfig.class,
  JobService.class,
  ScheduleCalculator.class
})
class JobServiceIT {

  private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

  @Container @ServiceConnection
  static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

  @TestConfiguration
  static class TestClockConfig {
    @Bean
    Clock clock() {
      return Clock.fixed(NOW, ZoneOffset.UTC);
    }
  }

  private final JobService service;
  private final JobRepository jobs;
  private final TestEntityManager em;

  @Autowired
  JobServiceIT(JobService service, JobRepository jobs, TestEntityManager em) {
    this.service = service;
    this.jobs = jobs;
    this.em = em;
  }

  private static ScheduleRequest cron(String expression, String timezone) {
    return new ScheduleRequest(ScheduleType.CRON, expression, timezone, null, null);
  }

  private static CreateJobRequest request(String name, ScheduleRequest schedule) {
    return new CreateJobRequest(name, "LOG", Map.of("message", "hi"), null, null, schedule);
  }

  private static ScheduleRequest manual() {
    return new ScheduleRequest(ScheduleType.MANUAL, null, null, null, null);
  }

  @Test
  void create_cronJob_savesJobAndScheduleWithTheFirstRunComputed() {
    JobResponse created =
        service.create(request("daily-report", cron("0 0 9 * * *", "Asia/Kolkata")));

    assertThat(created.id()).isNotNull();
    assertThat(created.name()).isEqualTo("daily-report");
    assertThat(created.enabled()).isTrue();
    assertThat(created.version()).isZero();
    assertThat(created.createdAt()).isEqualTo(NOW);
    assertThat(created.schedule().type()).isEqualTo(ScheduleType.CRON);
    assertThat(created.schedule().timezone()).isEqualTo("Asia/Kolkata");
    assertThat(created.schedule().nextRunAt()).isEqualTo(Instant.parse("2026-01-01T03:30:00Z"));
    assertThat(created.schedule().misfirePolicy()).isEqualTo(MisfirePolicy.RUN_ONCE);
  }

  @Test
  void create_withoutAttemptsOrTimeout_usesTheConfiguredDefaults() {
    JobResponse created = service.create(request("a", manual()));

    assertThat(created.maxAttempts()).isEqualTo(5);
    assertThat(created.timeoutSeconds()).isEqualTo(300);
  }

  @Test
  void create_withExplicitAttemptsAndTimeout_keepsThem() {
    CreateJobRequest request = new CreateJobRequest("a", "LOG", Map.of(), 3, 60, manual());

    JobResponse created = service.create(request);

    assertThat(created.maxAttempts()).isEqualTo(3);
    assertThat(created.timeoutSeconds()).isEqualTo(60);
  }

  @Test
  void create_manualJob_hasNoNextRunTime() {
    JobResponse created = service.create(request("a", manual()));

    assertThat(created.schedule().type()).isEqualTo(ScheduleType.MANUAL);
    assertThat(created.schedule().nextRunAt()).isNull();
  }

  @Test
  void create_oneTimeJobInTheFuture_runsAtThatTime() {
    Instant runAt = Instant.parse("2026-03-01T10:00:00Z");
    ScheduleRequest schedule = new ScheduleRequest(ScheduleType.ONE_TIME, null, null, runAt, null);

    JobResponse created = service.create(request("a", schedule));

    assertThat(created.schedule().nextRunAt()).isEqualTo(runAt);
  }

  @Test
  void create_oneTimeJobInThePast_isRejected() {
    Instant past = Instant.parse("2025-12-31T23:59:59Z");
    ScheduleRequest schedule = new ScheduleRequest(ScheduleType.ONE_TIME, null, null, past, null);

    assertThatThrownBy(() -> service.create(request("a", schedule)))
        .isInstanceOf(InvalidScheduleException.class)
        .hasMessageContaining("future");
  }

  @Test
  void create_oneTimeJobWithoutRunAt_isRejected() {
    ScheduleRequest schedule = new ScheduleRequest(ScheduleType.ONE_TIME, null, null, null, null);

    assertThatThrownBy(() -> service.create(request("a", schedule)))
        .isInstanceOf(InvalidScheduleException.class)
        .hasMessageContaining("runAt");
  }

  @Test
  void create_cronJobWithoutAnExpression_isRejected() {
    assertThatThrownBy(() -> service.create(request("a", cron(null, "UTC"))))
        .isInstanceOf(InvalidScheduleException.class)
        .hasMessageContaining("cronExpression");
  }

  @Test
  void create_cronJobWithAnInvalidExpression_isRejected() {
    assertThatThrownBy(() -> service.create(request("a", cron("not a cron", "UTC"))))
        .isInstanceOf(InvalidScheduleException.class);
  }

  @Test
  void create_withAnUnknownTimeZone_isRejected() {
    assertThatThrownBy(() -> service.create(request("a", cron("0 0 9 * * *", "Mars/Olympus"))))
        .isInstanceOf(InvalidScheduleException.class)
        .hasMessageContaining("Mars/Olympus");
  }

  @Test
  void create_withADuplicateName_isRejected() {
    service.create(request("daily-report", manual()));

    assertThatThrownBy(() -> service.create(request("daily-report", manual())))
        .isInstanceOf(DuplicateJobNameException.class);
  }

  @Test
  void get_returnsTheJobWithItsSchedule() {
    UUID id = service.create(request("daily-report", cron("0 0 9 * * *", "UTC"))).id();
    em.flush();
    em.clear();

    JobResponse found = service.get(id);

    assertThat(found.name()).isEqualTo("daily-report");
    assertThat(found.payload()).containsEntry("message", "hi");
    assertThat(found.schedule().cronExpression()).isEqualTo("0 0 9 * * *");
  }

  @Test
  void get_withAnUnknownId_throwsNotFound() {
    UUID unknown = UUID.randomUUID();

    assertThatThrownBy(() -> service.get(unknown)).isInstanceOf(JobNotFoundException.class);
  }

  @Test
  void list_returnsPagesWithTotals() {
    for (int i = 1; i <= 3; i++) {
      service.create(request("job-" + i, manual()));
    }

    PageResponse<JobResponse> first = service.list(null, 0, 2);
    PageResponse<JobResponse> second = service.list(null, 1, 2);

    assertThat(first.items()).hasSize(2);
    assertThat(second.items()).hasSize(1);
    assertThat(first.totalElements()).isEqualTo(3);
    assertThat(first.totalPages()).isEqualTo(2);
    assertThat(first.items().get(0).schedule()).isNotNull();
  }

  @Test
  void list_filtersByEnabled() {
    service.create(request("active", manual()));
    UUID pausedId = service.create(request("paused", manual())).id();
    Job paused = jobs.findById(pausedId).orElseThrow();
    paused.pause();
    jobs.saveAndFlush(paused);

    PageResponse<JobResponse> enabled = service.list(true, 0, 10);
    PageResponse<JobResponse> disabled = service.list(false, 0, 10);

    assertThat(enabled.items()).extracting(JobResponse::name).containsExactly("active");
    assertThat(disabled.items()).extracting(JobResponse::name).containsExactly("paused");
  }

  @Test
  void list_cutsAnOversizedPageDownToTheMaximum() {
    PageResponse<JobResponse> page = service.list(null, 0, 1000);

    assertThat(page.size()).isEqualTo(JobService.MAX_PAGE_SIZE);
  }

  @Test
  void list_withNoJobs_returnsAnEmptyPage() {
    PageResponse<JobResponse> page = service.list(null, 0, 10);

    assertThat(page.items()).isEmpty();
    assertThat(page.totalElements()).isZero();
  }
}
