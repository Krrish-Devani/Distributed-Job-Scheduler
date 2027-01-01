package com.krrish.scheduler.controller;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.krrish.scheduler.dto.JobResponse;
import com.krrish.scheduler.dto.ScheduleResponse;
import com.krrish.scheduler.dto.UpdateScheduleRequest;
import com.krrish.scheduler.entity.MisfirePolicy;
import com.krrish.scheduler.entity.ScheduleType;
import com.krrish.scheduler.exception.InvalidScheduleException;
import com.krrish.scheduler.exception.JobNotFoundException;
import com.krrish.scheduler.exception.StaleJobVersionException;
import com.krrish.scheduler.service.JobService;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Web layer only, for PUT /api/v1/jobs/{id}/schedule. The service is a mock. */
@WebMvcTest(JobController.class)
class JobControllerScheduleTest {

  private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
  private static final String BODY =
      """
      {"version": 2,
       "schedule": {"type": "CRON", "cronExpression": "0 0 12 * * *", "timezone": "UTC"}}
      """;

  @Autowired MockMvc mvc;
  @MockitoBean JobService jobService;

  @Test
  void updateSchedule_validRequest_returns200WithTheNewScheduleAndItsVersion() throws Exception {
    UUID id = UUID.randomUUID();
    when(jobService.updateSchedule(eq(id), any(UpdateScheduleRequest.class)))
        .thenReturn(response(id));

    mvc.perform(
            put("/api/v1/jobs/{id}/schedule", id)
                .contentType(MediaType.APPLICATION_JSON)
                .content(BODY))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(id.toString()))
        .andExpect(jsonPath("$.schedule.cronExpression").value("0 0 12 * * *"))
        .andExpect(jsonPath("$.schedule.version").value(3));

    verify(jobService)
        .updateSchedule(
            eq(id),
            argThat(
                r ->
                    r.version() == 2L
                        && r.schedule().type() == ScheduleType.CRON
                        && "0 0 12 * * *".equals(r.schedule().cronExpression())));
  }

  @Test
  void updateSchedule_missingVersion_returns400ListingTheField() throws Exception {
    String body =
        """
        {"schedule": {"type": "MANUAL"}}
        """;

    mvc.perform(
            put("/api/v1/jobs/{id}/schedule", UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[?(@.field=='version')]").exists());
  }

  @Test
  void updateSchedule_missingSchedule_returns400ListingTheField() throws Exception {
    mvc.perform(
            put("/api/v1/jobs/{id}/schedule", UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\": 0}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[?(@.field=='schedule')]").exists());
  }

  @Test
  void updateSchedule_scheduleWithoutType_reportsTheDottedPath() throws Exception {
    mvc.perform(
            put("/api/v1/jobs/{id}/schedule", UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\": 0, \"schedule\": {}}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[?(@.field=='schedule.type')]").exists());
  }

  @Test
  void updateSchedule_staleVersion_returns409MentioningTheSchedule() throws Exception {
    UUID id = UUID.randomUUID();
    when(jobService.updateSchedule(eq(id), any(UpdateScheduleRequest.class)))
        .thenThrow(StaleJobVersionException.forSchedule(id, 2));

    mvc.perform(
            put("/api/v1/jobs/{id}/schedule", id)
                .contentType(MediaType.APPLICATION_JSON)
                .content(BODY))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.title").value("Version conflict"))
        .andExpect(jsonPath("$.detail", containsString("schedule")));
  }

  @Test
  void updateSchedule_invalidSchedule_returns400() throws Exception {
    UUID id = UUID.randomUUID();
    when(jobService.updateSchedule(eq(id), any(UpdateScheduleRequest.class)))
        .thenThrow(new InvalidScheduleException("invalid cron expression: nope"));

    mvc.perform(
            put("/api/v1/jobs/{id}/schedule", id)
                .contentType(MediaType.APPLICATION_JSON)
                .content(BODY))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.title").value("Invalid schedule"));
  }

  @Test
  void updateSchedule_unknownJob_returns404() throws Exception {
    UUID id = UUID.randomUUID();
    when(jobService.updateSchedule(eq(id), any(UpdateScheduleRequest.class)))
        .thenThrow(new JobNotFoundException(id));

    mvc.perform(
            put("/api/v1/jobs/{id}/schedule", id)
                .contentType(MediaType.APPLICATION_JSON)
                .content(BODY))
        .andExpect(status().isNotFound());
  }

  private static JobResponse response(UUID id) {
    ScheduleResponse schedule =
        new ScheduleResponse(
            UUID.randomUUID(),
            ScheduleType.CRON,
            "0 0 12 * * *",
            "UTC",
            NOW.plusSeconds(43_200),
            MisfirePolicy.RUN_ONCE,
            true,
            3L);
    return new JobResponse(
        id, "daily-report", "http-call", Map.of(), true, 5, 300, 0L, NOW, NOW, schedule);
  }
}
