package com.krrish.scheduler.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.krrish.scheduler.config.JpaAuditingConfig;
import com.krrish.scheduler.entity.Job;
import com.krrish.scheduler.entity.MisfirePolicy;
import com.krrish.scheduler.entity.Schedule;
import com.krrish.scheduler.entity.ScheduleType;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Checks that the entities match the real schema (Hibernate validates it at startup) and that the
 * repositories behave on a real PostgreSQL. Each test runs in a transaction that is rolled back.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers(disabledWithoutDocker = true)
@Import(JpaAuditingConfig.class)
class JobAndScheduleRepositoryIT {

  private static final Instant NOW = Instant.parse("2026-01-01T09:00:00Z");

  @Container @ServiceConnection
  static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

  /** A frozen clock, so the audit timestamps can be asserted exactly. */
  @TestConfiguration
  static class TestClockConfig {
    @Bean
    Clock clock() {
      return Clock.fixed(NOW, ZoneOffset.UTC);
    }
  }

  private final JobRepository jobs;
  private final ScheduleRepository schedules;
  private final TestEntityManager em;

  @Autowired
  JobAndScheduleRepositoryIT(
      JobRepository jobs, ScheduleRepository schedules, TestEntityManager em) {
    this.jobs = jobs;
    this.schedules = schedules;
    this.em = em;
  }

  private static Job newJob(String name) {
    return new Job(name, "LOG", Map.of("message", "hello", "retries", 3), 5, 300);
  }

  @Test
  void save_assignsIdAndVersionZero_andFillsTimestampsFromTheClock() {
    Job saved = jobs.saveAndFlush(newJob("daily-report"));

    assertThat(saved.getId()).isNotNull();
    assertThat(saved.getVersion()).isZero();
    assertThat(saved.getCreatedAt()).isEqualTo(NOW);
    assertThat(saved.getUpdatedAt()).isEqualTo(NOW);
  }

  @Test
  void findById_afterReload_returnsEveryFieldIncludingTheJsonPayload() {
    UUID id = jobs.saveAndFlush(newJob("daily-report")).getId();
    em.clear();

    Job loaded = jobs.findById(id).orElseThrow();

    assertThat(loaded.getName()).isEqualTo("daily-report");
    assertThat(loaded.getHandlerType()).isEqualTo("LOG");
    assertThat(loaded.getMaxAttempts()).isEqualTo(5);
    assertThat(loaded.getTimeoutSeconds()).isEqualTo(300);
    assertThat(loaded.isEnabled()).isTrue();
    assertThat(loaded.getPayload()).containsEntry("message", "hello").containsEntry("retries", 3);
  }

  @Test
  void findByName_returnsTheJob_andEmptyForAnUnknownName() {
    jobs.saveAndFlush(newJob("daily-report"));

    assertThat(jobs.findByName("daily-report")).isPresent();
    assertThat(jobs.findByName("nope")).isEmpty();
    assertThat(jobs.existsByName("daily-report")).isTrue();
    assertThat(jobs.existsByName("nope")).isFalse();
  }

  @Test
  void save_withADuplicateName_isRejectedByTheDatabase() {
    jobs.saveAndFlush(newJob("daily-report"));

    assertThatThrownBy(() -> jobs.saveAndFlush(newJob("daily-report")))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void pause_isPersisted_andBumpsTheVersion() {
    Job job = jobs.saveAndFlush(newJob("daily-report"));
    UUID id = job.getId();

    job.pause();
    jobs.saveAndFlush(job);
    em.clear();

    Job loaded = jobs.findById(id).orElseThrow();
    assertThat(loaded.isEnabled()).isFalse();
    assertThat(loaded.getVersion()).isEqualTo(1L);
  }

  @Test
  void save_ofAStaleCopy_failsWithAnOptimisticLockingError() {
    Job job = jobs.saveAndFlush(newJob("daily-report"));
    em.getEntityManager()
        .createNativeQuery("UPDATE jobs SET version = version + 1 WHERE id = ?1")
        .setParameter(1, job.getId())
        .executeUpdate();

    job.pause();

    assertThatThrownBy(() -> jobs.saveAndFlush(job))
        .isInstanceOf(OptimisticLockingFailureException.class);
  }

  @Test
  void schedule_isSavedAndReloaded_withTimeZoneAndNextRunTime() {
    UUID jobId = jobs.saveAndFlush(newJob("daily-report")).getId();
    Instant firstRun = Instant.parse("2026-01-02T03:30:00Z");
    schedules.saveAndFlush(
        Schedule.cron(jobId, "0 0 9 * * *", "Asia/Kolkata", MisfirePolicy.SKIP, firstRun));
    em.clear();

    List<Schedule> found = schedules.findByJobId(jobId);

    assertThat(found).hasSize(1);
    Schedule schedule = found.get(0);
    assertThat(schedule.getType()).isEqualTo(ScheduleType.CRON);
    assertThat(schedule.getCronExpression()).isEqualTo("0 0 9 * * *");
    assertThat(schedule.getTimezone()).isEqualTo("Asia/Kolkata");
    assertThat(schedule.getMisfirePolicy()).isEqualTo(MisfirePolicy.SKIP);
    assertThat(schedule.getNextRunAt()).isEqualTo(firstRun);
    assertThat(schedule.isEnabled()).isTrue();
    assertThat(schedule.getCreatedAt()).isEqualTo(NOW);
  }

  @Test
  void manualSchedule_isSavedWithoutANextRunTime() {
    UUID jobId = jobs.saveAndFlush(newJob("daily-report")).getId();
    schedules.saveAndFlush(Schedule.manual(jobId));
    em.clear();

    Schedule loaded = schedules.findByJobId(jobId).get(0);

    assertThat(loaded.getType()).isEqualTo(ScheduleType.MANUAL);
    assertThat(loaded.getNextRunAt()).isNull();
  }

  @Test
  void schedule_forAJobThatDoesNotExist_isRejectedByTheForeignKey() {
    Schedule orphan = Schedule.manual(UUID.randomUUID());

    assertThatThrownBy(() -> schedules.saveAndFlush(orphan))
        .isInstanceOf(DataIntegrityViolationException.class);
  }
}
