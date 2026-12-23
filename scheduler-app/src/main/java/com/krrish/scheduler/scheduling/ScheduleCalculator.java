package com.krrish.scheduler.scheduling;

import com.krrish.scheduler.exception.InvalidScheduleException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Component;

/**
 * Works out when a cron expression fires next. Pure logic: no database and no clock, so it is
 * tested with plain unit tests. The cron fields are evaluated in the given time zone; the result is
 * an Instant (UTC), which is what the database stores.
 */
@Component
public class ScheduleCalculator {

  /** The first run strictly after {@code after}. */
  public Instant nextRun(String cronExpression, ZoneId zone, Instant after) {
    CronExpression cron = parse(cronExpression);
    ZonedDateTime next = cron.next(ZonedDateTime.ofInstant(after, zone));
    if (next == null) {
      throw new InvalidScheduleException("cron expression never fires: " + cronExpression);
    }
    return next.toInstant();
  }

  private static CronExpression parse(String cronExpression) {
    try {
      return CronExpression.parse(cronExpression);
    } catch (IllegalArgumentException e) {
      throw new InvalidScheduleException("invalid cron expression: " + cronExpression, e);
    }
  }
}
