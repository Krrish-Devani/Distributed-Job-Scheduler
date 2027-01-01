package com.krrish.scheduler.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.krrish.scheduler.dto.JobResponse;
import com.krrish.scheduler.dto.ScheduleResponse;
import com.krrish.scheduler.dto.UpdateJobRequest;
import com.krrish.scheduler.entity.Job;
import com.krrish.scheduler.entity.MisfirePolicy;
import com.krrish.scheduler.entity.ScheduleType;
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
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Web layer only, for update, pause, resume and delete. The service is a mock. */
@WebMvcTest(JobController.class)
class JobControllerLifecycleTest {

  private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
  private static final String UPDATE_BODY =
      """
      {"name": "daily-v2", "handlerType": "shell", "payload": {"k": "v"}, "version": 3}
      """;

  @Autowired MockMvc mvc;
  @MockitoBean JobService jobService;

  @Test
  void update_validRequest_returns200AndPassesTheBodyToTheService() throws Exception {
    UUID id = UUID.randomUUID();
    when(jobService.update(eq(id), any(UpdateJobRequest.class))).thenReturn(response(id, true));

    mvc.perform(
            put("/api/v1/jobs/{id}", id)
                .contentType(MediaType.APPLICATION_JSON)
                .content(UPDATE_BODY))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(id.toString()));

    verify(jobService)
        .update(
            eq(id),
            argThat(
                r -> r.name().equals("daily-v2") && r.version() == 3L && r.maxAttempts() == null));
  }

  @Test
  void update_missingVersion_returns400ListingTheField() throws Exception {
    String body =
        """
        {"name": "daily-v2", "handlerType": "shell"}
        """;

    mvc.perform(
            put("/api/v1/jobs/{id}", UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[?(@.field=='version')]").exists());
  }

  @Test
  void update_blankName_returns400() throws Exception {
    String body =
        """
        {"name": "", "handlerType": "shell", "version": 0}
        """;

    mvc.perform(
            put("/api/v1/jobs/{id}", UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[?(@.field=='name')]").exists());
  }

  @Test
  void update_staleVersion_returns409() throws Exception {
    UUID id = UUID.randomUUID();
    when(jobService.update(eq(id), any(UpdateJobRequest.class)))
        .thenThrow(new StaleJobVersionException(id, 3));

    mvc.perform(
            put("/api/v1/jobs/{id}", id)
                .contentType(MediaType.APPLICATION_JSON)
                .content(UPDATE_BODY))
        .andExpect(status().isConflict())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.title").value("Version conflict"));
  }

  @Test
  void update_lostRaceInTheDatabase_returns409() throws Exception {
    UUID id = UUID.randomUUID();
    when(jobService.update(eq(id), any(UpdateJobRequest.class)))
        .thenThrow(new ObjectOptimisticLockingFailureException(Job.class, id));

    mvc.perform(
            put("/api/v1/jobs/{id}", id)
                .contentType(MediaType.APPLICATION_JSON)
                .content(UPDATE_BODY))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.title").value("Version conflict"));
  }

  @Test
  void update_unknownJob_returns404() throws Exception {
    UUID id = UUID.randomUUID();
    when(jobService.update(eq(id), any(UpdateJobRequest.class)))
        .thenThrow(new JobNotFoundException(id));

    mvc.perform(
            put("/api/v1/jobs/{id}", id)
                .contentType(MediaType.APPLICATION_JSON)
                .content(UPDATE_BODY))
        .andExpect(status().isNotFound());
  }

  @Test
  void pause_existingJob_returns200WithTheDisabledJob() throws Exception {
    UUID id = UUID.randomUUID();
    when(jobService.pause(id)).thenReturn(response(id, false));

    mvc.perform(post("/api/v1/jobs/{id}/pause", id))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.enabled").value(false))
        .andExpect(jsonPath("$.schedule.enabled").value(false));
  }

  @Test
  void pause_unknownJob_returns404() throws Exception {
    UUID id = UUID.randomUUID();
    when(jobService.pause(id)).thenThrow(new JobNotFoundException(id));

    mvc.perform(post("/api/v1/jobs/{id}/pause", id)).andExpect(status().isNotFound());
  }

  @Test
  void resume_existingJob_returns200WithTheEnabledJob() throws Exception {
    UUID id = UUID.randomUUID();
    when(jobService.resume(id)).thenReturn(response(id, true));

    mvc.perform(post("/api/v1/jobs/{id}/resume", id))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.enabled").value(true));
  }

  @Test
  void delete_existingJob_returns204() throws Exception {
    UUID id = UUID.randomUUID();

    mvc.perform(delete("/api/v1/jobs/{id}", id)).andExpect(status().isNoContent());

    verify(jobService).delete(id);
  }

  @Test
  void delete_unknownJob_returns404() throws Exception {
    UUID id = UUID.randomUUID();
    doThrow(new JobNotFoundException(id)).when(jobService).delete(id);

    mvc.perform(delete("/api/v1/jobs/{id}", id)).andExpect(status().isNotFound());
  }

  private static JobResponse response(UUID id, boolean enabled) {
    ScheduleResponse schedule =
        new ScheduleResponse(
            UUID.randomUUID(),
            ScheduleType.CRON,
            "0 0 9 * * *",
            "UTC",
            NOW.plusSeconds(32_400),
            MisfirePolicy.RUN_ONCE,
            enabled,
            0L);
    return new JobResponse(
        id, "daily-report", "http-call", Map.of(), enabled, 5, 300, 1L, NOW, NOW, schedule);
  }
}
