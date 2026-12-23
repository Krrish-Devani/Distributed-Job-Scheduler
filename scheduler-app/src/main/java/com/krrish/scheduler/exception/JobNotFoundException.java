package com.krrish.scheduler.exception;

import java.util.UUID;

/** Thrown when a job id does not exist. Mapped to HTTP 404 by the error handler. */
public class JobNotFoundException extends RuntimeException {

  public JobNotFoundException(UUID id) {
    super("job not found: " + id);
  }
}
