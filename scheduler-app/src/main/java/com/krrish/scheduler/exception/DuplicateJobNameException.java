package com.krrish.scheduler.exception;

/** Thrown when a job with the same name already exists. Mapped to HTTP 409. */
public class DuplicateJobNameException extends RuntimeException {

  public DuplicateJobNameException(String name) {
    super("a job named '" + name + "' already exists");
  }
}
