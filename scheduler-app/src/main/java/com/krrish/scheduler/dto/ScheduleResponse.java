package com.krrish.scheduler.dto;

import com.krrish.scheduler.entity.MisfirePolicy;
import com.krrish.scheduler.entity.ScheduleType;
import java.time.Instant;
import java.util.UUID;

public record ScheduleResponse(
    UUID id,
    ScheduleType type,
    String cronExpression,
    String timezone,
    Instant nextRunAt,
    MisfirePolicy misfirePolicy,
    boolean enabled) {}
