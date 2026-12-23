package com.krrish.scheduler.exception;

/** Thrown when a schedule is inconsistent or cannot produce a run time. Mapped to HTTP 400. */
public class InvalidScheduleException extends RuntimeException {

  public InvalidScheduleException(String message) {
    super(message);
  }

  public InvalidScheduleException(String message, Throwable cause) {
    super(message, cause);
  }
}
