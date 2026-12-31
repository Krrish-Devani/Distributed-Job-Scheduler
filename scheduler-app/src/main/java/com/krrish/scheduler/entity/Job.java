package com.krrish.scheduler.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.type.SqlTypes;

/**
 * WHAT to run: the definition of a job. When it runs is described by {@link Schedule}.
 *
 * <p>Deleting a job is a soft delete: the row stays (its run history points at it) and {@code
 * deleted_at} is set. The restriction below hides such rows from every query on this entity, so the
 * rest of the code never has to remember to filter them out.
 */
@Entity
@Table(name = "jobs")
@SQLRestriction("deleted_at IS NULL")
public class Job extends AuditedEntity {

  /** Same limits as the CHECK constraints in the database. */
  public static final int MIN_ATTEMPTS = 1;

  public static final int MAX_ATTEMPTS = 20;

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @Column(name = "name", nullable = false)
  private String name;

  @Column(name = "handler_type", nullable = false)
  private String handlerType;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "payload", nullable = false, columnDefinition = "jsonb")
  private Map<String, Object> payload = new HashMap<>();

  @Column(name = "enabled", nullable = false)
  private boolean enabled;

  @Column(name = "max_attempts", nullable = false)
  private int maxAttempts;

  @Column(name = "timeout_seconds", nullable = false)
  private int timeoutSeconds;

  @Column(name = "deleted_at", columnDefinition = "timestamptz")
  private Instant deletedAt;

  /** Optimistic locking: a save fails if someone else changed the row since it was loaded. */
  @Version
  @Column(name = "version", nullable = false)
  private Long version;

  /** Required by JPA. Do not use. */
  protected Job() {}

  public Job(
      String name,
      String handlerType,
      Map<String, Object> payload,
      int maxAttempts,
      int timeoutSeconds) {
    apply(name, handlerType, payload, maxAttempts, timeoutSeconds);
    this.enabled = true;
  }

  /** Replaces the whole definition (used by PUT). Keeps id, enabled flag and history. */
  public void redefine(
      String name,
      String handlerType,
      Map<String, Object> payload,
      int maxAttempts,
      int timeoutSeconds) {
    apply(name, handlerType, payload, maxAttempts, timeoutSeconds);
  }

  public void pause() {
    this.enabled = false;
  }

  public void resume() {
    this.enabled = true;
  }

  /** Soft delete: hides the job everywhere and makes sure it is never scheduled again. */
  public void markDeleted(Instant at) {
    if (at == null) {
      throw new IllegalArgumentException("at must not be null");
    }
    this.deletedAt = at;
    this.enabled = false;
  }

  private void apply(
      String name,
      String handlerType,
      Map<String, Object> payload,
      int maxAttempts,
      int timeoutSeconds) {
    requireText(name, "name");
    requireText(handlerType, "handlerType");
    if (maxAttempts < MIN_ATTEMPTS || maxAttempts > MAX_ATTEMPTS) {
      throw new IllegalArgumentException(
          "maxAttempts must be between " + MIN_ATTEMPTS + " and " + MAX_ATTEMPTS);
    }
    if (timeoutSeconds <= 0) {
      throw new IllegalArgumentException("timeoutSeconds must be greater than 0");
    }
    this.name = name.trim();
    this.handlerType = handlerType.trim();
    this.payload = payload == null ? new HashMap<>() : new HashMap<>(payload);
    this.maxAttempts = maxAttempts;
    this.timeoutSeconds = timeoutSeconds;
  }

  private static void requireText(String value, String field) {
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException(field + " must not be blank");
    }
  }

  public UUID getId() {
    return id;
  }

  public String getName() {
    return name;
  }

  public String getHandlerType() {
    return handlerType;
  }

  public Map<String, Object> getPayload() {
    return Collections.unmodifiableMap(payload);
  }

  public boolean isEnabled() {
    return enabled;
  }

  public int getMaxAttempts() {
    return maxAttempts;
  }

  public int getTimeoutSeconds() {
    return timeoutSeconds;
  }

  public Instant getDeletedAt() {
    return deletedAt;
  }

  public Long getVersion() {
    return version;
  }
}
