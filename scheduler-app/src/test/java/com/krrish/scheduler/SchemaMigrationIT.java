package com.krrish.scheduler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Runs the Flyway migrations on a clean PostgreSQL and proves that the constraints which carry the
 * system's guarantees really reject bad data. No Spring context, so it starts fast.
 */
@Testcontainers(disabledWithoutDocker = true)
class SchemaMigrationIT {

  @Container
  static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

  static JdbcTemplate jdbc;

  @BeforeAll
  static void migrate() {
    Flyway.configure()
        .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
        .locations("classpath:db/migration")
        .load()
        .migrate();
    jdbc =
        new JdbcTemplate(
            new DriverManagerDataSource(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()));
  }

  @BeforeEach
  void cleanData() {
    jdbc.execute("TRUNCATE jobs, idempotency_records, worker_nodes CASCADE");
    jdbc.update("UPDATE leader_state SET epoch = 0, node_id = NULL, since = NULL");
  }

  @Test
  void migrations_createAllNineTables() {
    List<String> tables =
        jdbc.queryForList(
            "SELECT table_name FROM information_schema.tables WHERE table_schema = 'public'",
            String.class);

    assertThat(tables)
        .contains(
            "jobs",
            "schedules",
            "job_executions",
            "execution_attempts",
            "execution_events",
            "outbox_events",
            "idempotency_records",
            "worker_nodes",
            "leader_state");
  }

  @Test
  void leaderState_isSeededWithOneRowAtEpochZero() {
    Long epoch = jdbc.queryForObject("SELECT epoch FROM leader_state WHERE id = 1", Long.class);
    Integer rows = jdbc.queryForObject("SELECT count(*) FROM leader_state", Integer.class);

    assertThat(epoch).isZero();
    assertThat(rows).isEqualTo(1);
  }

  @Test
  void leaderState_rejectsASecondRow() {
    assertThatThrownBy(() -> jdbc.update("INSERT INTO leader_state (id, epoch) VALUES (2, 0)"))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void epochBump_returnsTheNewValueEachTime() {
    Long first =
        jdbc.queryForObject(
            "UPDATE leader_state SET epoch = epoch + 1 WHERE id = 1 RETURNING epoch", Long.class);
    Long second =
        jdbc.queryForObject(
            "UPDATE leader_state SET epoch = epoch + 1 WHERE id = 1 RETURNING epoch", Long.class);

    assertThat(first).isEqualTo(1L);
    assertThat(second).isEqualTo(2L);
  }

  @Test
  void jobs_rejectDuplicateNames() {
    insertJob("daily-report");

    assertThatThrownBy(() -> insertJob("daily-report")).isInstanceOf(DuplicateKeyException.class);
  }

  @Test
  void schedules_cronWithoutExpression_isRejected() {
    UUID jobId = insertJob("daily-report");

    assertThatThrownBy(
            () -> jdbc.update("INSERT INTO schedules (job_id, type) VALUES (?, 'CRON')", jobId))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void jobExecutions_rejectTheSameOccurrenceTwice() {
    UUID jobId = insertJob("daily-report");
    insertExecution(jobId, "2026-01-01 09:00:00+00", "QUEUED");

    assertThatThrownBy(() -> insertExecution(jobId, "2026-01-01 09:00:00+00", "QUEUED"))
        .isInstanceOf(DuplicateKeyException.class);
  }

  @Test
  void jobExecutions_allowDifferentOccurrencesOfTheSameJob() {
    UUID jobId = insertJob("daily-report");

    insertExecution(jobId, "2026-01-01 09:00:00+00", "QUEUED");
    insertExecution(jobId, "2026-01-02 09:00:00+00", "QUEUED");

    Integer count = jdbc.queryForObject("SELECT count(*) FROM job_executions", Integer.class);
    assertThat(count).isEqualTo(2);
  }

  @Test
  void jobExecutions_rejectUnknownStatus() {
    UUID jobId = insertJob("daily-report");

    assertThatThrownBy(() -> insertExecution(jobId, "2026-01-01 09:00:00+00", "BOGUS"))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void jobExecutions_runningWithoutLease_isRejected() {
    UUID jobId = insertJob("daily-report");

    assertThatThrownBy(() -> insertExecution(jobId, "2026-01-01 09:00:00+00", "RUNNING"))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void jobExecutions_runningWithLease_isAccepted() {
    UUID jobId = insertJob("daily-report");

    jdbc.update(
        "INSERT INTO job_executions (job_id, scheduled_for, status, max_attempts, leader_epoch,"
            + " lease_owner, lease_token, lease_until)"
            + " VALUES (?, '2026-01-01 09:00:00+00', 'RUNNING', 5, 1, 'worker-1',"
            + " gen_random_uuid(), now() + interval '30 seconds')",
        jobId);

    Integer count =
        jdbc.queryForObject(
            "SELECT count(*) FROM job_executions WHERE status = 'RUNNING'", Integer.class);
    assertThat(count).isEqualTo(1);
  }

  @Test
  void executionAttempts_rejectTheSameAttemptNumberTwice() {
    UUID jobId = insertJob("daily-report");
    insertExecution(jobId, "2026-01-01 09:00:00+00", "QUEUED");
    UUID executionId = jdbc.queryForObject("SELECT id FROM job_executions", UUID.class);
    String sql = "INSERT INTO execution_attempts (execution_id, attempt_number) VALUES (?, 1)";
    jdbc.update(sql, executionId);

    assertThatThrownBy(() -> jdbc.update(sql, executionId))
        .isInstanceOf(DuplicateKeyException.class);
  }

  @Test
  void idempotencyRecords_firstWriterWins() {
    String sql =
        "INSERT INTO idempotency_records (idempotency_key, status, expires_at)"
            + " VALUES (?, 'STARTED', now() + interval '1 day') ON CONFLICT DO NOTHING";

    int first = jdbc.update(sql, "exec-1:send-email");
    int second = jdbc.update(sql, "exec-1:send-email");

    assertThat(first).isEqualTo(1);
    assertThat(second).isZero();
  }

  @Test
  void partialIndexes_existForTheHotQueries() {
    List<String> definitions =
        jdbc.queryForList(
            "SELECT indexdef FROM pg_indexes WHERE schemaname = 'public' AND indexname IN"
                + " ('idx_schedules_due', 'idx_executions_running_lease', 'idx_outbox_unsent')",
            String.class);

    assertThat(definitions).hasSize(3).allSatisfy(def -> assertThat(def).contains(" WHERE "));
  }

  private static UUID insertJob(String name) {
    return jdbc.queryForObject(
        "INSERT INTO jobs (name, handler_type) VALUES (?, 'LOG') RETURNING id", UUID.class, name);
  }

  private static void insertExecution(UUID jobId, String scheduledFor, String status) {
    jdbc.update(
        "INSERT INTO job_executions (job_id, scheduled_for, status, max_attempts, leader_epoch)"
            + " VALUES (?, ?::timestamptz, ?, 5, 1)",
        jobId,
        scheduledFor,
        status);
  }
}
