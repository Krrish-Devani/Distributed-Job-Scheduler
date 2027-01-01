package com.krrish.scheduler.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ScheduleRedefineTest {

  private static final Instant NINE_AM = Instant.parse("2026-01-01T09:00:00Z");
  private static final Instant LATER = Instant.parse("2026-02-01T00:00:00Z");

  private final UUID jobId = UUID.randomUUID();

  private Schedule cron() {
    return Schedule.cron(jobId, "0 0 9 * * *", "UTC", MisfirePolicy.RUN_ONCE, NINE_AM);
  }

  @Test
  void redefineFrom_oneTime_takesOverTheWholeDefinition() {
    Schedule schedule = cron();

    schedule.redefineFrom(Schedule.oneTime(jobId, LATER, "Asia/Kolkata"));

    assertThat(schedule.getType()).isEqualTo(ScheduleType.ONE_TIME);
    assertThat(schedule.getCronExpression()).isNull();
    assertThat(schedule.getTimezone()).isEqualTo("Asia/Kolkata");
    assertThat(schedule.getNextRunAt()).isEqualTo(LATER);
    assertThat(schedule.getJobId()).isEqualTo(jobId);
  }

  @Test
  void redefineFrom_manual_clearsTheCronExpressionAndTheNextRun() {
    Schedule schedule = cron();

    schedule.redefineFrom(Schedule.manual(jobId));

    assertThat(schedule.getType()).isEqualTo(ScheduleType.MANUAL);
    assertThat(schedule.getCronExpression()).isNull();
    assertThat(schedule.getNextRunAt()).isNull();
  }

  @Test
  void redefineFrom_cron_takesOverExpressionZoneAndPolicy() {
    Schedule schedule = cron();

    schedule.redefineFrom(
        Schedule.cron(jobId, "0 30 18 * * *", "Asia/Kolkata", MisfirePolicy.SKIP, LATER));

    assertThat(schedule.getCronExpression()).isEqualTo("0 30 18 * * *");
    assertThat(schedule.getTimezone()).isEqualTo("Asia/Kolkata");
    assertThat(schedule.getMisfirePolicy()).isEqualTo(MisfirePolicy.SKIP);
    assertThat(schedule.getNextRunAt()).isEqualTo(LATER);
  }

  @Test
  void redefineFrom_keepsThePausedState() {
    Schedule schedule = cron();
    schedule.pause();

    schedule.redefineFrom(Schedule.manual(jobId));

    assertThat(schedule.isEnabled()).isFalse();
  }

  @Test
  void redefineFrom_scheduleOfAnotherJob_isRejected() {
    Schedule schedule = cron();
    Schedule foreign = Schedule.manual(UUID.randomUUID());

    assertThatThrownBy(() -> schedule.redefineFrom(foreign))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
