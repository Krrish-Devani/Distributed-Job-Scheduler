package com.krrish.scheduler.entity;

/** How a schedule decides when a job runs. */
public enum ScheduleType {
  /** Repeats on a cron expression in the schedule's time zone. */
  CRON,
  /** Runs once at one point in time. */
  ONE_TIME,
  /** Never due by itself; only runs when someone calls run-now. */
  MANUAL
}
