package com.krrish.scheduler.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.krrish.scheduler.config.JpaAuditingConfig;
import com.krrish.scheduler.config.PropertiesConfig;
import com.krrish.scheduler.dto.CreateJobRequest;
import com.krrish.scheduler.dto.JobResponse;
import com.krrish.scheduler.dto.ScheduleRequest;
import com.krrish.scheduler.dto.ScheduleResponse;
import com.krrish.scheduler.dto.UpdateScheduleRequest;
import com.krrish.scheduler.entity.MisfirePolicy;
import com.krrish.scheduler.entity.ScheduleType;
import com.krrish.scheduler.exception.InvalidScheduleException;
import com.krrish.scheduler.exception.JobNotFoundException;
import com.krrish.scheduler.exception.StaleJobVersionException;
import com.krrish.scheduler.scheduling.ScheduleCalculator;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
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

/**
 * Replacing a job's schedule against a real PostgreSQL, clock frozen at {@code NOW}. Every test
 * flushes and clears the persistence context after creating data, so each service call starts from
 * what is really in the database, like a separate HTTP request would.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers(disabledWithoutDocker = true)
@Import({
  JpaAuditingConfig.class,
  PropertiesConfig.class,
  JobService.class,
  ScheduleCalculator.class
})
class JobScheduleServiceIT {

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
  private final TestEntityManager em;

  @Autowired
  JobScheduleServiceIT(JobService service, TestEntityManager em) {
    this.service = service;
    this.em = em;
  }

  @Test
  void updateSchedule_cronToCron_changesExpressionZonePolicyAndNextRun() {
    UUID id = createCronJob("daily");

    ScheduleResponse updated =
        service
            .updateSchedule(
                id,
                update(
                    0L,
                    new ScheduleRequest(
                        ScheduleType.CRON,
                        "0 30 18 * * *",
                        "Asia/Kolkata",
                        null,
                        MisfirePolicy.SKIP)))
            .schedule();

    assertThat(updated.cronExpression()).isEqualTo("0 30 18 * * *");
    assertThat(updated.timezone()).isEqualTo("Asia/Kolkata");
    assertThat(updated.misfirePolicy()).isEqualTo(MisfirePolicy.SKIP);
    // NOW is 05:30 on 1 January in Kolkata, so the next 18:30 there is 13:00 UTC the same day.
    assertThat(updated.nextRunAt()).isEqualTo(Instant.parse("2026-01-01T13:00:00Z"));
    assertThat(updated.version()).isEqualTo(1L);
  }

  @Test
  void updateSchedule_cronToOneTime_clearsTheCronExpression() {
    UUID id = createCronJob("daily");
    Instant runAt = NOW.plus(1, ChronoUnit.DAYS);

    ScheduleResponse updated =
        service
            .updateSchedule(
                id, update(0L, new ScheduleRequest(ScheduleType.ONE_TIME, null, null, runAt, null)))
            .schedule();

    assertThat(updated.type()).isEqualTo(ScheduleType.ONE_TIME);
    assertThat(updated.cronExpression()).isNull();
    assertThat(updated.nextRunAt()).isEqualTo(runAt);
  }

  @Test
  void updateSchedule_cronToManual_clearsExpressionAndNextRun() {
    UUID id = createCronJob("daily");

    ScheduleResponse updated =
        service
            .updateSchedule(
                id, update(0L, new ScheduleRequest(ScheduleType.MANUAL, null, null, null, null)))
            .schedule();

    assertThat(updated.type()).isEqualTo(ScheduleType.MANUAL);
    assertThat(updated.cronExpression()).isNull();
    assertThat(updated.nextRunAt()).isNull();
  }

  @Test
  void updateSchedule_staleVersion_throwsAndKeepsTheCurrentSchedule() {
    UUID id = createCronJob("daily");
    service.updateSchedule(id, update(0L, cron("0 0 10 * * *")));
    detach();

    assertThatThrownBy(() -> service.updateSchedule(id, update(0L, cron("0 0 11 * * *"))))
        .isInstanceOf(StaleJobVersionException.class);

    detach();
    assertThat(service.get(id).schedule().cronExpression()).isEqualTo("0 0 10 * * *");
  }

  @Test
  void updateSchedule_invalidCron_throwsAndKeepsTheOldSchedule() {
    UUID id = createCronJob("daily");

    assertThatThrownBy(() -> service.updateSchedule(id, update(0L, cron("not a cron"))))
        .isInstanceOf(InvalidScheduleException.class);

    detach();
    ScheduleResponse unchanged = service.get(id).schedule();
    assertThat(unchanged.cronExpression()).isEqualTo("0 0 9 * * *");
    assertThat(unchanged.version()).isZero();
  }

  @Test
  void updateSchedule_oneTimeInThePast_throwsInvalidSchedule() {
    UUID id = createCronJob("daily");
    ScheduleRequest past =
        new ScheduleRequest(ScheduleType.ONE_TIME, null, null, NOW.minusSeconds(60), null);

    assertThatThrownBy(() -> service.updateSchedule(id, update(0L, past)))
        .isInstanceOf(InvalidScheduleException.class);
  }

  @Test
  void updateSchedule_pausedJob_staysPaused() {
    UUID id = createCronJob("daily");
    service.pause(id);
    detach();

    JobResponse updated = service.updateSchedule(id, update(1L, cron("0 0 12 * * *")));

    assertThat(updated.enabled()).isFalse();
    assertThat(updated.schedule().enabled()).isFalse();
    assertThat(updated.schedule().cronExpression()).isEqualTo("0 0 12 * * *");
  }

  @Test
  void updateSchedule_doesNotChangeTheJobVersion() {
    UUID id = createCronJob("daily");

    service.updateSchedule(id, update(0L, cron("0 0 12 * * *")));
    detach();

    assertThat(service.get(id).version()).isZero();
  }

  @Test
  void updateSchedule_unknownJob_throwsNotFound() {
    assertThatThrownBy(
            () -> service.updateSchedule(UUID.randomUUID(), update(0L, cron("0 0 9 * * *"))))
        .isInstanceOf(JobNotFoundException.class);
  }

  @Test
  void updateSchedule_deletedJob_throwsNotFound() {
    UUID id = createCronJob("daily");
    service.delete(id);
    detach();

    assertThatThrownBy(() -> service.updateSchedule(id, update(0L, cron("0 0 9 * * *"))))
        .isInstanceOf(JobNotFoundException.class);
  }

  // --------------------------------------------------------------- helpers

  private UUID createCronJob(String name) {
    UUID id =
        service
            .create(new CreateJobRequest(name, "http-call", null, null, null, cron("0 0 9 * * *")))
            .id();
    detach();
    return id;
  }

  private static ScheduleRequest cron(String expression) {
    return new ScheduleRequest(ScheduleType.CRON, expression, "UTC", null, null);
  }

  private static UpdateScheduleRequest update(long version, ScheduleRequest schedule) {
    return new UpdateScheduleRequest(schedule, version);
  }

  /** Writes pending changes and forgets loaded entities, so the next read hits the database. */
  private void detach() {
    em.flush();
    em.clear();
  }
}
