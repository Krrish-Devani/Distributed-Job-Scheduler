package com.krrish.scheduler.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.util.UUID;

/**
 * WHEN a job runs. next_run_at is always UTC; the time zone only matters when the next cron
 * occurrence is calculated. The job is referenced by id on purpose (no lazy association), so
 * loading a schedule never triggers a hidden second query.
 */
@Entity
@Table(name = "schedules")
public class Schedule extends AuditedEntity {

  private static final String DEFAULT_ZONE = "UTC";

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @Column(name = "job_id", nullable = false, updatable = false)
  private UUID jobId;

  @Enumerated(EnumType.STRING)
  @Column(name = "type", nullable = false)
  private ScheduleType type;

  @Column(name = "cron_expression")
  private String cronExpression;

  @Column(name = "timezone", nullable = false)
  private String timezone;

  @Column(name = "next_run_at", columnDefinition = "timestamptz")
  private Instant nextRunAt;

  @Enumerated(EnumType.STRING)
  @Column(name = "misfire_policy", nullable = false)
  private MisfirePolicy misfirePolicy;

  @Column(name = "enabled", nullable = false)
  private boolean enabled;

  @Version
  @Column(name = "version", nullable = false)
  private Long version;

  /** Required by JPA. Do not use. */
  protected Schedule() {}

  private Schedule(
      UUID jobId,
      ScheduleType type,
      String cronExpression,
      String timezone,
      MisfirePolicy misfirePolicy,
      Instant nextRunAt) {
    if (jobId == null) {
      throw new IllegalArgumentException("jobId must not be null");
    }
    this.jobId = jobId;
    this.type = type;
    this.cronExpression = cronExpression;
    this.timezone = requireValidZone(timezone);
    this.misfirePolicy = misfirePolicy;
    this.nextRunAt = nextRunAt;
    this.enabled = true;
  }

  /** Repeats on a cron expression. The caller supplies the first run time (UTC). */
  public static Schedule cron(
      UUID jobId,
      String cronExpression,
      String timezone,
      MisfirePolicy misfirePolicy,
      Instant firstRunAt) {
    if (cronExpression == null || cronExpression.isBlank()) {
      throw new IllegalArgumentException("cronExpression must not be blank");
    }
    return new Schedule(
        jobId, ScheduleType.CRON, cronExpression.trim(), timezone, misfirePolicy, firstRunAt);
  }

  /** Runs once at {@code runAt}. */
  public static Schedule oneTime(UUID jobId, Instant runAt, String timezone) {
    if (runAt == null) {
      throw new IllegalArgumentException("runAt must not be null");
    }
    return new Schedule(
        jobId, ScheduleType.ONE_TIME, null, timezone, MisfirePolicy.RUN_ONCE, runAt);
  }

  /** Never due by itself; only started with run-now. */
  public static Schedule manual(UUID jobId) {
    return new Schedule(
        jobId, ScheduleType.MANUAL, null, DEFAULT_ZONE, MisfirePolicy.RUN_ONCE, null);
  }

  public void pause() {
    this.enabled = false;
  }

  public void resume() {
    this.enabled = true;
  }

  /**
   * Takes over the definition of another schedule: type, cron expression, time zone, misfire policy
   * and next run. The id, the job, the enabled flag and the version stay as they are, so a change
   * is an update of this row and the optimistic lock keeps protecting it.
   */
  public void redefineFrom(Schedule other) {
    if (!jobId.equals(other.jobId)) {
      throw new IllegalArgumentException("a schedule can only take over one of the same job");
    }
    this.type = other.type;
    this.cronExpression = other.cronExpression;
    this.timezone = other.timezone;
    this.misfirePolicy = other.misfirePolicy;
    this.nextRunAt = other.nextRunAt;
  }

  /**
   * Moves the next due time; null means nothing is left to run (for example a finished one-time).
   */
  public void rescheduleTo(Instant nextRunAt) {
    this.nextRunAt = nextRunAt;
  }

  private static String requireValidZone(String timezone) {
    if (timezone == null || timezone.isBlank()) {
      throw new IllegalArgumentException("timezone must not be blank");
    }
    try {
      return ZoneId.of(timezone.trim()).getId();
    } catch (DateTimeException e) {
      throw new IllegalArgumentException("unknown time zone: " + timezone, e);
    }
  }

  public UUID getId() {
    return id;
  }

  public UUID getJobId() {
    return jobId;
  }

  public ScheduleType getType() {
    return type;
  }

  public String getCronExpression() {
    return cronExpression;
  }

  public String getTimezone() {
    return timezone;
  }

  public Instant getNextRunAt() {
    return nextRunAt;
  }

  public MisfirePolicy getMisfirePolicy() {
    return misfirePolicy;
  }

  public boolean isEnabled() {
    return enabled;
  }

  public Long getVersion() {
    return version;
  }
}
