package com.krrish.scheduler.scheduling;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.krrish.scheduler.exception.InvalidScheduleException;
import java.time.Instant;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;

class ScheduleCalculatorTest {

  private static final String DAILY_AT_NINE = "0 0 9 * * *";

  private final ScheduleCalculator calculator = new ScheduleCalculator();

  @Test
  void nextRun_inKolkata_isNineLocalWhichIsThreeThirtyUtc() {
    Instant after = Instant.parse("2026-01-01T00:00:00Z");

    Instant next = calculator.nextRun(DAILY_AT_NINE, ZoneId.of("Asia/Kolkata"), after);

    assertThat(next).isEqualTo(Instant.parse("2026-01-01T03:30:00Z"));
  }

  @Test
  void nextRun_inUtc_isNineUtc() {
    Instant after = Instant.parse("2026-01-01T00:00:00Z");

    Instant next = calculator.nextRun(DAILY_AT_NINE, ZoneId.of("UTC"), after);

    assertThat(next).isEqualTo(Instant.parse("2026-01-01T09:00:00Z"));
  }

  @Test
  void nextRun_isStrictlyAfterTheGivenInstant() {
    Instant exactlyOnTheRun = Instant.parse("2026-01-01T03:30:00Z");

    Instant next = calculator.nextRun(DAILY_AT_NINE, ZoneId.of("Asia/Kolkata"), exactlyOnTheRun);

    assertThat(next).isEqualTo(Instant.parse("2026-01-02T03:30:00Z"));
  }

  @Test
  void nextRun_whenTodaysRunHasPassed_returnsTomorrows() {
    Instant afterToday = Instant.parse("2026-01-01T10:00:00Z");

    Instant next = calculator.nextRun(DAILY_AT_NINE, ZoneId.of("UTC"), afterToday);

    assertThat(next).isEqualTo(Instant.parse("2026-01-02T09:00:00Z"));
  }

  @Test
  void nextRun_withAnInvalidExpression_isRejected() {
    assertThatThrownBy(
            () ->
                calculator.nextRun(
                    "not a cron", ZoneId.of("UTC"), Instant.parse("2026-01-01T00:00:00Z")))
        .isInstanceOf(InvalidScheduleException.class)
        .hasMessageContaining("not a cron");
  }

  @Test
  void nextRun_withADateThatNeverExists_isRejected() {
    assertThatThrownBy(
            () ->
                calculator.nextRun(
                    "0 0 0 30 2 *", ZoneId.of("UTC"), Instant.parse("2026-01-01T00:00:00Z")))
        .isInstanceOf(InvalidScheduleException.class)
        .hasMessageContaining("never fires");
  }
}
