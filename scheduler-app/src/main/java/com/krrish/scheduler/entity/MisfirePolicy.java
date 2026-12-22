package com.krrish.scheduler.entity;

/** What to do when the scheduler was down and one or more run times were missed. */
public enum MisfirePolicy {
  /** Ignore the missed runs and continue from now. */
  SKIP,
  /** Run once to catch up, however many were missed. */
  RUN_ONCE,
  /** Create every missed run (capped by the claimer). */
  CATCH_UP
}
