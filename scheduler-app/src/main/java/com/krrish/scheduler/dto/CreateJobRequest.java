package com.krrish.scheduler.dto;

import com.krrish.scheduler.entity.Job;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.Map;

/** Body of POST /api/v1/jobs. maxAttempts and timeoutSeconds fall back to configured defaults. */
public record CreateJobRequest(
    @NotBlank @Size(max = 200) String name,
    @NotBlank @Size(max = 100) String handlerType,
    Map<String, Object> payload,
    @Min(Job.MIN_ATTEMPTS) @Max(Job.MAX_ATTEMPTS) Integer maxAttempts,
    @Min(1) Integer timeoutSeconds,
    @NotNull @Valid ScheduleRequest schedule) {}
