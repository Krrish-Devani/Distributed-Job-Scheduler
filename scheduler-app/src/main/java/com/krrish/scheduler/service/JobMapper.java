package com.krrish.scheduler.service;

import com.krrish.scheduler.dto.JobResponse;
import com.krrish.scheduler.dto.ScheduleResponse;
import com.krrish.scheduler.entity.Job;
import com.krrish.scheduler.entity.Schedule;

/** Turns entities into response DTOs. Entities never leave the service layer. */
final class JobMapper {

  private JobMapper() {}

  static JobResponse toResponse(Job job, Schedule schedule) {
    return new JobResponse(
        job.getId(),
        job.getName(),
        job.getHandlerType(),
        job.getPayload(),
        job.isEnabled(),
        job.getMaxAttempts(),
        job.getTimeoutSeconds(),
        job.getVersion(),
        job.getCreatedAt(),
        job.getUpdatedAt(),
        schedule == null ? null : toResponse(schedule));
  }

  private static ScheduleResponse toResponse(Schedule schedule) {
    return new ScheduleResponse(
        schedule.getId(),
        schedule.getType(),
        schedule.getCronExpression(),
        schedule.getTimezone(),
        schedule.getNextRunAt(),
        schedule.getMisfirePolicy(),
        schedule.isEnabled(),
        schedule.getVersion());
  }
}
