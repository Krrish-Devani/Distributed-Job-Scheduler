package com.krrish.scheduler.controller;

import com.krrish.scheduler.dto.CreateJobRequest;
import com.krrish.scheduler.dto.JobResponse;
import com.krrish.scheduler.dto.PageResponse;
import com.krrish.scheduler.dto.UpdateJobRequest;
import com.krrish.scheduler.dto.UpdateScheduleRequest;
import com.krrish.scheduler.service.JobService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

/**
 * HTTP entry point for jobs. It only translates HTTP to service calls and back; business rules live
 * in {@link JobService} and error responses live in {@code GlobalExceptionHandler}.
 */
@RestController
@Tag(name = "Jobs", description = "Create, read, update, pause, resume and delete jobs")
@RequestMapping("/api/v1/jobs")
public class JobController {

  private static final String DEFAULT_PAGE = "0";
  private static final String DEFAULT_PAGE_SIZE = "20";

  private final JobService jobService;

  public JobController(JobService jobService) {
    this.jobService = jobService;
  }

  /** 201 with a Location header pointing at the new job. */
  @Operation(summary = "Create a job together with its schedule")
  @ApiResponse(responseCode = "400", description = "Validation failed, or the schedule is invalid")
  @ApiResponse(responseCode = "409", description = "A job with this name already exists")
  @ResponseStatus(HttpStatus.CREATED)
  @PostMapping
  public ResponseEntity<JobResponse> create(@Valid @RequestBody CreateJobRequest request) {
    JobResponse created = jobService.create(request);
    URI location =
        ServletUriComponentsBuilder.fromCurrentRequest()
            .path("/{id}")
            .buildAndExpand(created.id())
            .toUri();
    return ResponseEntity.created(location).body(created);
  }

  @Operation(summary = "Get one job with its schedule")
  @ApiResponse(responseCode = "404", description = "No such job")
  @GetMapping("/{id}")
  public JobResponse get(@PathVariable UUID id) {
    return jobService.get(id);
  }

  /** Newest first. The service caps {@code size} at its maximum page size. */
  @Operation(summary = "List jobs, newest first")
  @GetMapping
  public PageResponse<JobResponse> list(
      @Parameter(description = "Only jobs with this enabled flag; leave out for all jobs")
          @RequestParam(required = false)
          Boolean enabled,
      @Parameter(description = "Page number, starting at 0")
          @RequestParam(defaultValue = DEFAULT_PAGE)
          int page,
      @Parameter(description = "Page size, at most 100")
          @RequestParam(defaultValue = DEFAULT_PAGE_SIZE)
          int size) {
    return jobService.list(enabled, page, size);
  }

  /** Replaces the job definition. 409 if {@code version} is no longer the current one. */
  @Operation(summary = "Replace the job definition (the schedule is not touched)")
  @ApiResponse(responseCode = "400", description = "Validation failed")
  @ApiResponse(responseCode = "404", description = "No such job")
  @ApiResponse(responseCode = "409", description = "The version is stale, or the name is taken")
  @PutMapping("/{id}")
  public JobResponse update(@PathVariable UUID id, @Valid @RequestBody UpdateJobRequest request) {
    return jobService.update(id, request);
  }

  /** Replaces the schedule. 409 if {@code version} is no longer the schedule's current one. */
  @Operation(summary = "Replace the schedule; send the schedule's own version")
  @ApiResponse(responseCode = "400", description = "Validation failed, or the schedule is invalid")
  @ApiResponse(responseCode = "404", description = "No such job")
  @ApiResponse(responseCode = "409", description = "The schedule version is stale")
  @PutMapping("/{id}/schedule")
  public JobResponse updateSchedule(
      @PathVariable UUID id, @Valid @RequestBody UpdateScheduleRequest request) {
    return jobService.updateSchedule(id, request);
  }

  @Operation(summary = "Stop scheduling the job; safe to repeat")
  @ApiResponse(responseCode = "404", description = "No such job")
  @PostMapping("/{id}/pause")
  public JobResponse pause(@PathVariable UUID id) {
    return jobService.pause(id);
  }

  @Operation(summary = "Schedule the job again; a cron job continues from its next occurrence")
  @ApiResponse(responseCode = "404", description = "No such job")
  @PostMapping("/{id}/resume")
  public JobResponse resume(@PathVariable UUID id) {
    return jobService.resume(id);
  }

  /**
   * Soft delete: 204 on success, run history is kept. 404 if the job is unknown or already deleted.
   */
  @Operation(summary = "Delete the job (soft delete; its run history is kept)")
  @ApiResponse(responseCode = "404", description = "No such job, or already deleted")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @DeleteMapping("/{id}")
  public void delete(@PathVariable UUID id) {
    jobService.delete(id);
  }
}
