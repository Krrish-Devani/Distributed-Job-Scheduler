package com.krrish.scheduler.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class JobTest {

  private static Job validJob() {
    return new Job("daily-report", "LOG", Map.of("message", "hi"), 5, 300);
  }

  @Test
  void constructor_withValidValues_createsAnEnabledJob() {
    Job job = validJob();

    assertThat(job.getName()).isEqualTo("daily-report");
    assertThat(job.getHandlerType()).isEqualTo("LOG");
    assertThat(job.getMaxAttempts()).isEqualTo(5);
    assertThat(job.getTimeoutSeconds()).isEqualTo(300);
    assertThat(job.isEnabled()).isTrue();
  }

  @Test
  void constructor_trimsNameAndHandlerType() {
    Job job = new Job("  report  ", " LOG ", null, 5, 300);

    assertThat(job.getName()).isEqualTo("report");
    assertThat(job.getHandlerType()).isEqualTo("LOG");
  }

  @Test
  void constructor_withNullPayload_usesAnEmptyPayload() {
    Job job = new Job("report", "LOG", null, 5, 300);

    assertThat(job.getPayload()).isEmpty();
  }

  @Test
  void constructor_copiesThePayload_soLaterChangesByTheCallerDoNotLeakIn() {
    Map<String, Object> payload = new HashMap<>();
    payload.put("a", 1);

    Job job = new Job("report", "LOG", payload, 5, 300);
    payload.put("b", 2);

    assertThat(job.getPayload()).containsOnlyKeys("a");
  }

  @Test
  void getPayload_isReadOnly() {
    Job job = validJob();

    assertThatThrownBy(() -> job.getPayload().put("x", 1))
        .isInstanceOf(UnsupportedOperationException.class);
  }

  @Test
  void constructor_withBlankName_isRejected() {
    assertThatThrownBy(() -> new Job("  ", "LOG", null, 5, 300))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("name");
  }

  @Test
  void constructor_withBlankHandlerType_isRejected() {
    assertThatThrownBy(() -> new Job("report", "", null, 5, 300))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("handlerType");
  }

  @Test
  void constructor_withMaxAttemptsOutsideTheAllowedRange_isRejected() {
    assertThatThrownBy(() -> new Job("report", "LOG", null, 0, 300))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new Job("report", "LOG", null, 21, 300))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void constructor_withNonPositiveTimeout_isRejected() {
    assertThatThrownBy(() -> new Job("report", "LOG", null, 5, 0))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("timeoutSeconds");
  }

  @Test
  void pauseAndResume_toggleTheEnabledFlag() {
    Job job = validJob();

    job.pause();
    assertThat(job.isEnabled()).isFalse();

    job.resume();
    assertThat(job.isEnabled()).isTrue();
  }

  @Test
  void redefine_replacesTheDefinitionButKeepsTheEnabledFlag() {
    Job job = validJob();
    job.pause();

    job.redefine("renamed", "WEBHOOK", Map.of("url", "http://x"), 3, 60);

    assertThat(job.getName()).isEqualTo("renamed");
    assertThat(job.getHandlerType()).isEqualTo("WEBHOOK");
    assertThat(job.getPayload()).containsEntry("url", "http://x");
    assertThat(job.getMaxAttempts()).isEqualTo(3);
    assertThat(job.getTimeoutSeconds()).isEqualTo(60);
    assertThat(job.isEnabled()).isFalse();
  }

  @Test
  void redefine_withInvalidValues_leavesTheJobUnchanged() {
    Job job = validJob();

    assertThatThrownBy(() -> job.redefine("renamed", "LOG", null, 99, 300))
        .isInstanceOf(IllegalArgumentException.class);

    assertThat(job.getName()).isEqualTo("daily-report");
  }
}
