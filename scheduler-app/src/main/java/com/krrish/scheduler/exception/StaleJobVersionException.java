package com.krrish.scheduler.exception;

import java.util.UUID;

/**
 * Thrown when an update was based on an old version, of the job or of its schedule. Mapped to HTTP
 * 409.
 */
public class StaleJobVersionException extends RuntimeException {

  public StaleJobVersionException(UUID id, long suppliedVersion) {
    super(message("job " + id, suppliedVersion));
  }

  private StaleJobVersionException(String message) {
    super(message);
  }

  public static StaleJobVersionException forSchedule(UUID jobId, long suppliedVersion) {
    return new StaleJobVersionException(message("the schedule of job " + jobId, suppliedVersion));
  }

  private static String message(String subject, long suppliedVersion) {
    return subject
        + " was changed by someone else since version "
        + suppliedVersion
        + "; reload it and try again";
  }
}
