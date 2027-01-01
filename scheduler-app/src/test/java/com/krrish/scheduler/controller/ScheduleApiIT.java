package com.krrish.scheduler.controller;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * PUT /api/v1/jobs/{id}/schedule through real HTTP, real JSON and a real PostgreSQL. Nothing here
 * is wrapped in a test transaction, so every request commits (or rolls back) for real.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
@AutoConfigureMockMvc
class ScheduleApiIT {

  @Container @ServiceConnection
  static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

  @Autowired MockMvc mvc;

  @Test
  void newJob_startsWithScheduleVersionZero() throws Exception {
    String id = createCronJob();

    mvc.perform(get("/api/v1/jobs/{id}", id)).andExpect(jsonPath("$.schedule.version").value(0));
  }

  @Test
  void updateSchedule_cronToManual_returns200AndBumpsTheScheduleVersion() throws Exception {
    String id = createCronJob();

    mvc.perform(
            put("/api/v1/jobs/{id}/schedule", id)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\": 0, \"schedule\": {\"type\": \"MANUAL\"}}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.schedule.type").value("MANUAL"))
        .andExpect(jsonPath("$.schedule.cronExpression").doesNotExist())
        .andExpect(jsonPath("$.schedule.nextRunAt").doesNotExist())
        .andExpect(jsonPath("$.schedule.version").value(1))
        .andExpect(jsonPath("$.version").value(0));

    mvc.perform(get("/api/v1/jobs/{id}", id))
        .andExpect(jsonPath("$.schedule.type").value("MANUAL"))
        .andExpect(jsonPath("$.schedule.version").value(1));
  }

  @Test
  void updateSchedule_cronToOneTime_returns200() throws Exception {
    String id = createCronJob();
    String runAt =
        Instant.now().plus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS).toString();

    mvc.perform(
            put("/api/v1/jobs/{id}/schedule", id)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"version\": 0, \"schedule\": {\"type\": \"ONE_TIME\", \"runAt\": \""
                        + runAt
                        + "\"}}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.schedule.type").value("ONE_TIME"))
        .andExpect(jsonPath("$.schedule.nextRunAt").value(runAt));
  }

  @Test
  void updateSchedule_staleVersion_returns409AndKeepsTheCurrentSchedule() throws Exception {
    String id = createCronJob();
    mvc.perform(
            put("/api/v1/jobs/{id}/schedule", id)
                .contentType(MediaType.APPLICATION_JSON)
                .content(cronBody(0, "0 0 10 * * *")))
        .andExpect(status().isOk());

    mvc.perform(
            put("/api/v1/jobs/{id}/schedule", id)
                .contentType(MediaType.APPLICATION_JSON)
                .content(cronBody(0, "0 0 11 * * *")))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.title").value("Version conflict"));

    mvc.perform(get("/api/v1/jobs/{id}", id))
        .andExpect(jsonPath("$.schedule.cronExpression").value("0 0 10 * * *"));
  }

  @Test
  void updateSchedule_invalidCron_returns400AndKeepsTheOldSchedule() throws Exception {
    String id = createCronJob();

    mvc.perform(
            put("/api/v1/jobs/{id}/schedule", id)
                .contentType(MediaType.APPLICATION_JSON)
                .content(cronBody(0, "not a cron")))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.title").value("Invalid schedule"));

    mvc.perform(get("/api/v1/jobs/{id}", id))
        .andExpect(jsonPath("$.schedule.cronExpression").value("0 0 9 * * *"))
        .andExpect(jsonPath("$.schedule.version").value(0));
  }

  @Test
  void updateSchedule_withoutVersion_returns400() throws Exception {
    String id = createCronJob();

    mvc.perform(
            put("/api/v1/jobs/{id}/schedule", id)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"schedule\": {\"type\": \"MANUAL\"}}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[?(@.field=='version')]").exists());
  }

  @Test
  void updateSchedule_onAPausedJob_keepsItPaused() throws Exception {
    String id = createCronJob();
    mvc.perform(post("/api/v1/jobs/{id}/pause", id)).andExpect(status().isOk());
    // Pausing changed the schedule too, so its version is now 1.

    mvc.perform(
            put("/api/v1/jobs/{id}/schedule", id)
                .contentType(MediaType.APPLICATION_JSON)
                .content(cronBody(1, "0 0 12 * * *")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.enabled").value(false))
        .andExpect(jsonPath("$.schedule.enabled").value(false))
        .andExpect(jsonPath("$.schedule.cronExpression").value("0 0 12 * * *"));
  }

  @Test
  void updateSchedule_unknownJob_returns404() throws Exception {
    mvc.perform(
            put("/api/v1/jobs/{id}/schedule", UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON)
                .content(cronBody(0, "0 0 9 * * *")))
        .andExpect(status().isNotFound());
  }

  private String createCronJob() throws Exception {
    String body =
        """
        {
          "name": "%s",
          "handlerType": "http-call",
          "schedule": {"type": "CRON", "cronExpression": "0 0 9 * * *", "timezone": "UTC"}
        }
        """
            .formatted("job-" + UUID.randomUUID());
    String response =
        mvc.perform(post("/api/v1/jobs").contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return JsonPath.read(response, "$.id");
  }

  private static String cronBody(long version, String expression) {
    return """
        {"version": %d, "schedule": {"type": "CRON", "cronExpression": "%s", "timezone": "UTC"}}
        """
        .formatted(version, expression);
  }
}
