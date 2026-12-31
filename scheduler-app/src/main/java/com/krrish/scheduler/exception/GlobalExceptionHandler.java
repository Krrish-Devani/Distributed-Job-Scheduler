package com.krrish.scheduler.exception;

import java.util.Comparator;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Turns every error into an RFC 7807 {@code application/problem+json} response, so clients always
 * get the same shape: type, title, status, detail, instance (and {@code errors} for validation).
 *
 * <p>The base class already handles the standard Spring errors: malformed JSON, a bad UUID in the
 * path, an unsupported method, and so on. We add our own exceptions and a safe catch-all.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

  private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

  private static final String VERSION_CONFLICT = "Version conflict";

  /** One field that failed validation. */
  public record FieldViolation(String field, String message) {}

  @ExceptionHandler(JobNotFoundException.class)
  public ResponseEntity<ProblemDetail> handleNotFound(JobNotFoundException ex) {
    return problem(HttpStatus.NOT_FOUND, "Job not found", ex.getMessage());
  }

  @ExceptionHandler(DuplicateJobNameException.class)
  public ResponseEntity<ProblemDetail> handleDuplicate(DuplicateJobNameException ex) {
    return problem(HttpStatus.CONFLICT, "Duplicate job name", ex.getMessage());
  }

  @ExceptionHandler(InvalidScheduleException.class)
  public ResponseEntity<ProblemDetail> handleInvalidSchedule(InvalidScheduleException ex) {
    return problem(HttpStatus.BAD_REQUEST, "Invalid schedule", ex.getMessage());
  }

  @ExceptionHandler(StaleJobVersionException.class)
  public ResponseEntity<ProblemDetail> handleStaleVersion(StaleJobVersionException ex) {
    return problem(HttpStatus.CONFLICT, VERSION_CONFLICT, ex.getMessage());
  }

  /** A lost race that only the database could see, for example two saves in the same instant. */
  @ExceptionHandler(OptimisticLockingFailureException.class)
  public ResponseEntity<ProblemDetail> handleOptimisticLock(OptimisticLockingFailureException ex) {
    return problem(
        HttpStatus.CONFLICT,
        VERSION_CONFLICT,
        "The job was changed by someone else; reload it and try again");
  }

  /** Last line of defence. The client gets a generic message; the real cause goes to the log. */
  @ExceptionHandler(Exception.class)
  public ResponseEntity<ProblemDetail> handleUnexpected(Exception ex) {
    log.error("Unhandled exception", ex);
    return problem(
        HttpStatus.INTERNAL_SERVER_ERROR, "Internal server error", "An unexpected error occurred.");
  }

  @Override
  protected ResponseEntity<Object> handleMethodArgumentNotValid(
      MethodArgumentNotValidException ex,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    List<FieldViolation> violations =
        ex.getBindingResult().getFieldErrors().stream()
            .map(error -> new FieldViolation(error.getField(), error.getDefaultMessage()))
            .sorted(Comparator.comparing(FieldViolation::field))
            .toList();
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, "Request validation failed");
    problem.setTitle("Validation failed");
    problem.setProperty("errors", violations);
    return handleExceptionInternal(ex, problem, headers, status, request);
  }

  private static ResponseEntity<ProblemDetail> problem(
      HttpStatus status, String title, String detail) {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
    problem.setTitle(title);
    return ResponseEntity.status(status).body(problem);
  }
}
