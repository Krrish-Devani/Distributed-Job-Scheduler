package com.krrish.scheduler.dto;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** A job with its schedule. The schedule is null only if the job has none. */
public record JobResponse(
    UUID id,
    String name,
    String handlerType,
    Map<String, Object> payload,
    boolean enabled,
    int maxAttempts,
    int timeoutSeconds,
    long version,
    Instant createdAt,
    Instant updatedAt,
    ScheduleResponse schedule) {}
