package com.krrish.scheduler.dto;

import com.krrish.scheduler.entity.Job;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.Map;

/**
 * Body of PUT /api/v1/jobs/{id}. It replaces the job definition, so send every field. {@code
 * version} is the version the client last read: if the job changed since then, the update is
 * rejected with 409 instead of silently overwriting the newer change. The schedule is not part of
 * this request.
 */
public record UpdateJobRequest(
    @NotBlank @Size(max = 200) String name,
    @NotBlank @Size(max = 100) String handlerType,
    Map<String, Object> payload,
    @Min(Job.MIN_ATTEMPTS) @Max(Job.MAX_ATTEMPTS) Integer maxAttempts,
    @Min(1) Integer timeoutSeconds,
    @NotNull @Min(0) Long version) {}
