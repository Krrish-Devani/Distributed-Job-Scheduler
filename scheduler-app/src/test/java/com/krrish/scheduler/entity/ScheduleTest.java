package com.krrish.scheduler.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ScheduleTest {

  private static final UUID JOB_ID = UUID.randomUUID();
  private static final Instant FIRST_RUN = Instant.parse("2026-01-02T03:30:00Z");

  @Test
  void cron_withValidValues_createsAnEnabledCronSchedule() {
    Schedule schedule =
        Schedule.cron(JOB_ID, "0 0 9 * * *", "Asia/Kolkata", MisfirePolicy.SKIP, FIRST_RUN);

    assertThat(schedule.getType()).isEqualTo(ScheduleType.CRON);
    assertThat(schedule.getJobId()).isEqualTo(JOB_ID);
    assertThat(schedule.getCronExpression()).isEqualTo("0 0 9 * * *");
    assertThat(schedule.getTimezone()).isEqualTo("Asia/Kolkata");
    assertThat(schedule.getMisfirePolicy()).isEqualTo(MisfirePolicy.SKIP);
    assertThat(schedule.getNextRunAt()).isEqualTo(FIRST_RUN);
    assertThat(schedule.isEnabled()).isTrue();
  }

  @Test
  void cron_withBlankExpression_isRejected() {
    assertThatThrownBy(() -> Schedule.cron(JOB_ID, " ", "UTC", MisfirePolicy.SKIP, FIRST_RUN))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("cronExpression");
  }

  @Test
  void cron_withUnknownTimeZone_isRejected() {
    assertThatThrownBy(
            () ->
                Schedule.cron(JOB_ID, "0 0 9 * * *", "Mars/Olympus", MisfirePolicy.SKIP, FIRST_RUN))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("Mars/Olympus");
  }

  @Test
  void cron_withoutJobId_isRejected() {
    assertThatThrownBy(
            () -> Schedule.cron(null, "0 0 9 * * *", "UTC", MisfirePolicy.SKIP, FIRST_RUN))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("jobId");
  }

  @Test
  void oneTime_createsAOneTimeScheduleThatRunsAtTheGivenInstant() {
    Schedule schedule = Schedule.oneTime(JOB_ID, FIRST_RUN, "UTC");

    assertThat(schedule.getType()).isEqualTo(ScheduleType.ONE_TIME);
    assertThat(schedule.getCronExpression()).isNull();
    assertThat(schedule.getNextRunAt()).isEqualTo(FIRST_RUN);
  }

  @Test
  void oneTime_withoutRunAt_isRejected() {
    assertThatThrownBy(() -> Schedule.oneTime(JOB_ID, null, "UTC"))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void manual_hasNoNextRunTime() {
    Schedule schedule = Schedule.manual(JOB_ID);

    assertThat(schedule.getType()).isEqualTo(ScheduleType.MANUAL);
    assertThat(schedule.getNextRunAt()).isNull();
    assertThat(schedule.getTimezone()).isEqualTo("UTC");
  }

  @Test
  void pauseAndResume_toggleTheEnabledFlag() {
    Schedule schedule = Schedule.manual(JOB_ID);

    schedule.pause();
    assertThat(schedule.isEnabled()).isFalse();

    schedule.resume();
    assertThat(schedule.isEnabled()).isTrue();
  }

  @Test
  void rescheduleTo_movesTheNextRunTime_andNullMeansNothingLeftToRun() {
    Schedule schedule = Schedule.oneTime(JOB_ID, FIRST_RUN, "UTC");

    schedule.rescheduleTo(null);

    assertThat(schedule.getNextRunAt()).isNull();
  }
}
