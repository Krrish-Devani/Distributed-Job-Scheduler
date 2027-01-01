package com.krrish.scheduler.controller;

import com.krrish.scheduler.dto.CreateJobRequest;
import com.krrish.scheduler.dto.JobResponse;
import com.krrish.scheduler.dto.PageResponse;
import com.krrish.scheduler.dto.UpdateJobRequest;
import com.krrish.scheduler.dto.UpdateScheduleRequest;
import com.krrish.scheduler.service.JobService;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

/**
 * HTTP entry point for jobs. It only translates HTTP to service calls and back; business rules live
 * in {@link JobService} and error responses live in {@code GlobalExceptionHandler}.
 */
@RestController
@RequestMapping("/api/v1/jobs")
public class JobController {

  private static final String DEFAULT_PAGE = "0";
  private static final String DEFAULT_PAGE_SIZE = "20";

  private final JobService jobService;

  public JobController(JobService jobService) {
    this.jobService = jobService;
  }

  /** 201 with a Location header pointing at the new job. */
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

  @GetMapping("/{id}")
  public JobResponse get(@PathVariable UUID id) {
    return jobService.get(id);
  }

  /** Newest first. The service caps {@code size} at its maximum page size. */
  @GetMapping
  public PageResponse<JobResponse> list(
      @RequestParam(required = false) Boolean enabled,
      @RequestParam(defaultValue = DEFAULT_PAGE) int page,
      @RequestParam(defaultValue = DEFAULT_PAGE_SIZE) int size) {
    return jobService.list(enabled, page, size);
  }

  /** Replaces the job definition. 409 if {@code version} is no longer the current one. */
  @PutMapping("/{id}")
  public JobResponse update(@PathVariable UUID id, @Valid @RequestBody UpdateJobRequest request) {
    return jobService.update(id, request);
  }

  /** Replaces the schedule. 409 if {@code version} is no longer the schedule's current one. */
  @PutMapping("/{id}/schedule")
  public JobResponse updateSchedule(
      @PathVariable UUID id, @Valid @RequestBody UpdateScheduleRequest request) {
    return jobService.updateSchedule(id, request);
  }

  @PostMapping("/{id}/pause")
  public JobResponse pause(@PathVariable UUID id) {
    return jobService.pause(id);
  }

  @PostMapping("/{id}/resume")
  public JobResponse resume(@PathVariable UUID id) {
    return jobService.resume(id);
  }

  /**
   * Soft delete: 204 on success, run history is kept. 404 if the job is unknown or already deleted.
   */
  @DeleteMapping("/{id}")
  public ResponseEntity<Void> delete(@PathVariable UUID id) {
    jobService.delete(id);
    return ResponseEntity.noContent().build();
  }
}
