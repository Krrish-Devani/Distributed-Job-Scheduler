package com.krrish.scheduler.dto;

import com.krrish.scheduler.entity.MisfirePolicy;
import com.krrish.scheduler.entity.ScheduleType;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;

/**
 * The schedule part of a create request. Which fields are needed depends on the type: CRON needs
 * cronExpression, ONE_TIME needs runAt, MANUAL needs neither. The service checks that rule.
 */
public record ScheduleRequest(
    @NotNull ScheduleType type,
    String cronExpression,
    String timezone,
    Instant runAt,
    MisfirePolicy misfirePolicy) {}
