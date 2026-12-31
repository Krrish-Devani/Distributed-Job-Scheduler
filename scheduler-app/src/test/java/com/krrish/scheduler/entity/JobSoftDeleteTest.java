package com.krrish.scheduler.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;

class JobSoftDeleteTest {

  private static Job newJob() {
    return new Job("daily", "http-call", Map.of(), 5, 300);
  }

  @Test
  void markDeleted_setsTheTimestampAndDisablesTheJob() {
    Job job = newJob();
    Instant at = Instant.parse("2026-01-01T00:00:00Z");

    job.markDeleted(at);

    assertThat(job.getDeletedAt()).isEqualTo(at);
    assertThat(job.isEnabled()).isFalse();
  }

  @Test
  void markDeleted_withoutATime_isRejected() {
    assertThatThrownBy(() -> newJob().markDeleted(null))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void newJob_isNotDeleted() {
    assertThat(newJob().getDeletedAt()).isNull();
  }
}
