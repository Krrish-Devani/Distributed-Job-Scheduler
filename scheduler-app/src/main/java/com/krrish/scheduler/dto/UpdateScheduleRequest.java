package com.krrish.scheduler.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * Body of PUT /api/v1/jobs/{id}/schedule. It replaces the whole schedule, so send every field the
 * type needs (an omitted time zone becomes UTC, an omitted misfire policy becomes RUN_ONCE). {@code
 * version} is the schedule's own version, from {@code schedule.version} in the job response. It is
 * separate from the job's version, because a job and its schedule change independently.
 */
public record UpdateScheduleRequest(
    @NotNull @Valid ScheduleRequest schedule, @NotNull @Min(0) Long version) {}
