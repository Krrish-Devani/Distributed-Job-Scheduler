package com.krrish.scheduler.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.krrish.scheduler.config.JpaAuditingConfig;
import com.krrish.scheduler.config.PropertiesConfig;
import com.krrish.scheduler.dto.CreateJobRequest;
import com.krrish.scheduler.dto.JobResponse;
import com.krrish.scheduler.dto.ScheduleRequest;
import com.krrish.scheduler.dto.UpdateJobRequest;
import com.krrish.scheduler.entity.Schedule;
import com.krrish.scheduler.entity.ScheduleType;
import com.krrish.scheduler.exception.DuplicateJobNameException;
import com.krrish.scheduler.exception.JobNotFoundException;
import com.krrish.scheduler.exception.StaleJobVersionException;
import com.krrish.scheduler.repository.JobRepository;
import com.krrish.scheduler.repository.ScheduleRepository;
import com.krrish.scheduler.scheduling.ScheduleCalculator;
import jakarta.persistence.Query;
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

/**
 * Update, pause, resume and delete against a real PostgreSQL, clock frozen at {@code NOW}. Every
 * test flushes and clears the persistence context after creating data, so each service call starts
 * from what is really in the database, like a separate HTTP request would.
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
class JobLifecycleServiceIT {

  private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
  private static final Instant TODAY_AT_NINE = Instant.parse("2026-01-01T09:00:00Z");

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
  private final ScheduleRepository schedules;
  private final TestEntityManager em;

  @Autowired
  JobLifecycleServiceIT(
      JobService service, JobRepository jobs, ScheduleRepository schedules, TestEntityManager em) {
    this.service = service;
    this.jobs = jobs;
    this.schedules = schedules;
    this.em = em;
  }

  // ---------------------------------------------------------------- update

  @Test
  void update_withCurrentVersion_changesFieldsAndBumpsVersion() {
    UUID id = createCronJob("daily");

    JobResponse updated =
        service.update(id, new UpdateJobRequest("daily-v2", "shell", Map.of("k", "v"), 3, 60, 0L));

    assertThat(updated.name()).isEqualTo("daily-v2");
    assertThat(updated.handlerType()).isEqualTo("shell");
    assertThat(updated.payload()).containsEntry("k", "v");
    assertThat(updated.maxAttempts()).isEqualTo(3);
    assertThat(updated.timeoutSeconds()).isEqualTo(60);
    assertThat(updated.version()).isEqualTo(1L);
    assertThat(updated.schedule()).isNotNull();
    detach();
    assertThat(jobs.findById(id).orElseThrow().getVersion()).isEqualTo(1L);
  }

  @Test
  void update_withStaleVersion_throwsAndWritesNothing() {
    UUID id = createCronJob("daily");
    service.update(id, change("daily-v2", 0L));
    detach();

    assertThatThrownBy(() -> service.update(id, change("daily-v3", 0L)))
        .isInstanceOf(StaleJobVersionException.class);

    detach();
    assertThat(service.get(id).name()).isEqualTo("daily-v2");
  }

  @Test
  void update_renamingToAnExistingName_throwsDuplicate() {
    createCronJob("first");
    UUID second = createCronJob("second");

    assertThatThrownBy(() -> service.update(second, change("first", 0L)))
        .isInstanceOf(DuplicateJobNameException.class);
  }

  @Test
  void update_keepingTheSameName_isAllowed() {
    UUID id = createCronJob("daily");

    JobResponse updated =
        service.update(id, new UpdateJobRequest("daily", "http-call", null, null, 60, 0L));

    assertThat(updated.name()).isEqualTo("daily");
    assertThat(updated.timeoutSeconds()).isEqualTo(60);
  }

  @Test
  void update_unknownId_throwsNotFound() {
    assertThatThrownBy(() -> service.update(UUID.randomUUID(), change("x", 0L)))
        .isInstanceOf(JobNotFoundException.class);
  }

  @Test
  void update_deletedJob_throwsNotFound() {
    UUID id = createCronJob("daily");
    service.delete(id);
    detach();

    assertThatThrownBy(() -> service.update(id, change("daily-v2", 0L)))
        .isInstanceOf(JobNotFoundException.class);
  }

  @Test
  void update_omittedAttemptsAndTimeout_fallBackToDefaults() {
    UUID id = service.create(new CreateJobRequest("custom", "http-call", null, 3, 60, cron())).id();
    detach();

    JobResponse updated =
        service.update(id, new UpdateJobRequest("custom", "http-call", null, null, null, 0L));

    assertThat(updated.maxAttempts()).isEqualTo(5);
    assertThat(updated.timeoutSeconds()).isEqualTo(300);
  }

  // ----------------------------------------------------------------- pause

  @Test
  void pause_disablesBothTheJobAndItsSchedule() {
    UUID id = createCronJob("daily");

    JobResponse paused = service.pause(id);

    assertThat(paused.enabled()).isFalse();
    assertThat(paused.schedule().enabled()).isFalse();
    detach();
    JobResponse reloaded = service.get(id);
    assertThat(reloaded.enabled()).isFalse();
    assertThat(reloaded.schedule().enabled()).isFalse();
  }

  @Test
  void pause_calledTwice_doesNotChangeTheVersionAgain() {
    UUID id = createCronJob("daily");
    service.pause(id);
    detach();
    long versionAfterFirstPause = service.get(id).version();

    service.pause(id);
    detach();

    assertThat(service.get(id).version()).isEqualTo(versionAfterFirstPause);
  }

  @Test
  void pause_unknownId_throwsNotFound() {
    assertThatThrownBy(() -> service.pause(UUID.randomUUID()))
        .isInstanceOf(JobNotFoundException.class);
  }

  // ---------------------------------------------------------------- resume

  @Test
  void resume_afterPause_enablesAndRecalculatesTheNextCronRun() {
    UUID id = createCronJob("daily");
    service.pause(id);
    detach();
    setNextRunAt(id, NOW.minusSeconds(3600)); // pretend the schedule fell behind while paused

    JobResponse resumed = service.resume(id);

    assertThat(resumed.enabled()).isTrue();
    assertThat(resumed.schedule().enabled()).isTrue();
    assertThat(resumed.schedule().nextRunAt()).isEqualTo(TODAY_AT_NINE);
  }

  @Test
  void resume_whenNotPaused_leavesTheNextRunAlone() {
    UUID id = createCronJob("daily");
    Instant custom = NOW.plusSeconds(12_345);
    setNextRunAt(id, custom);

    JobResponse resumed = service.resume(id);

    assertThat(resumed.schedule().nextRunAt()).isEqualTo(custom);
  }

  @Test
  void resume_manualJob_enablesItWithoutANextRun() {
    UUID id =
        service
            .create(
                new CreateJobRequest(
                    "manual-one",
                    "http-call",
                    null,
                    null,
                    null,
                    new ScheduleRequest(ScheduleType.MANUAL, null, null, null, null)))
            .id();
    detach();
    service.pause(id);
    detach();

    JobResponse resumed = service.resume(id);

    assertThat(resumed.enabled()).isTrue();
    assertThat(resumed.schedule().nextRunAt()).isNull();
  }

  // ---------------------------------------------------------------- delete

  @Test
  void delete_hidesTheJobFromEveryReadButKeepsTheRow() {
    UUID id = createCronJob("daily");

    service.delete(id);
    detach();

    assertThat(jobs.findById(id)).isEmpty();
    assertThat(jobs.existsByName("daily")).isFalse();
    assertThatThrownBy(() -> service.get(id)).isInstanceOf(JobNotFoundException.class);
    assertThat(
            count(
                "select count(*) from jobs where id = ?1 and deleted_at is not null and enabled = false",
                id))
        .isEqualTo(1L);
  }

  @Test
  void delete_disablesTheSchedule() {
    UUID id = createCronJob("daily");

    service.delete(id);
    detach();

    Schedule schedule = schedules.findByJobId(id).get(0);
    assertThat(schedule.isEnabled()).isFalse();
  }

  @Test
  void delete_jobWithRunHistory_succeedsAndKeepsTheExecution() {
    UUID id = createCronJob("daily");
    em.getEntityManager()
        .createNativeQuery(
            "insert into job_executions (job_id, scheduled_for, status, max_attempts, leader_epoch)"
                + " values (?1, now(), 'SUCCEEDED', 5, 1)")
        .setParameter(1, id)
        .executeUpdate();

    service.delete(id);
    detach();

    assertThat(count("select count(*) from job_executions where job_id = ?1", id)).isEqualTo(1L);
  }

  @Test
  void delete_calledTwice_secondCallThrowsNotFound() {
    UUID id = createCronJob("daily");
    service.delete(id);
    detach();

    assertThatThrownBy(() -> service.delete(id)).isInstanceOf(JobNotFoundException.class);
  }

  @Test
  void delete_unknownId_throwsNotFound() {
    assertThatThrownBy(() -> service.delete(UUID.randomUUID()))
        .isInstanceOf(JobNotFoundException.class);
  }

  @Test
  void delete_thenCreatingAJobWithTheSameName_succeeds() {
    UUID id = createCronJob("daily");
    service.delete(id);
    detach();

    JobResponse again =
        service.create(new CreateJobRequest("daily", "http-call", null, null, null, cron()));

    assertThat(again.id()).isNotEqualTo(id);
    assertThat(again.name()).isEqualTo("daily");
  }

  // --------------------------------------------------------------- helpers

  private UUID createCronJob(String name) {
    UUID id =
        service
            .create(
                new CreateJobRequest(
                    name, "http-call", Map.of("message", "hi"), null, null, cron()))
            .id();
    detach();
    return id;
  }

  private static ScheduleRequest cron() {
    return new ScheduleRequest(ScheduleType.CRON, "0 0 9 * * *", "UTC", null, null);
  }

  private static UpdateJobRequest change(String name, long version) {
    return new UpdateJobRequest(name, "http-call", Map.of("message", "hi"), null, null, version);
  }

  private void setNextRunAt(UUID jobId, Instant nextRunAt) {
    Schedule schedule = schedules.findByJobId(jobId).get(0);
    schedule.rescheduleTo(nextRunAt);
    schedules.saveAndFlush(schedule);
    detach();
  }

  private long count(String sql, UUID id) {
    Query query = em.getEntityManager().createNativeQuery(sql).setParameter(1, id);
    return ((Number) query.getSingleResult()).longValue();
  }

  /** Writes pending changes and forgets loaded entities, so the next read hits the database. */
  private void detach() {
    em.flush();
    em.clear();
  }
}
