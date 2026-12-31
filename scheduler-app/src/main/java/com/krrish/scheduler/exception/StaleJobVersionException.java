package com.krrish.scheduler.exception;

import java.util.UUID;

/** Thrown when an update was based on an old version of the job. Mapped to HTTP 409. */
public class StaleJobVersionException extends RuntimeException {

  public StaleJobVersionException(UUID id, long suppliedVersion) {
    super(
        "job "
            + id
            + " was changed by someone else since version "
            + suppliedVersion
            + "; reload it and try again");
  }
}
