package com.krrish.scheduler.common;

/** Every state a single job execution can be in. Phase 1 adds the allowed transitions. */
public enum ExecutionStatus {
  QUEUED,
  RUNNING,
  RETRYING,
  SUCCEEDED,
  DEAD,
  CANCELLED;

  /** A terminal execution never changes state again (unless an operator replays it). */
  public boolean isTerminal() {
    return this == SUCCEEDED || this == DEAD || this == CANCELLED;
  }
}
