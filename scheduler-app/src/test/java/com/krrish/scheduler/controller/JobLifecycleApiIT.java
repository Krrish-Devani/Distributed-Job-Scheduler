package com.krrish.scheduler.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Update, pause, resume and delete through real HTTP, real JSON and a real PostgreSQL. Nothing here
 * is wrapped in a test transaction, so every request commits (or rolls back) for real.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
@AutoConfigureMockMvc
class JobLifecycleApiIT {

  @Container @ServiceConnection
  static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

  @Autowired MockMvc mvc;
  @Autowired JdbcTemplate jdbc;

  @Test
  void update_withCurrentVersion_returns200BumpsVersionAndKeepsTheSchedule() throws Exception {
    String id = createCronJob(uniqueName());
    String newName = uniqueName();

    mvc.perform(
            put("/api/v1/jobs/{id}", id)
                .contentType(MediaType.APPLICATION_JSON)
                .content(updateBody(newName, 0)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value(newName))
        .andExpect(jsonPath("$.handlerType").value("shell"))
        .andExpect(jsonPath("$.version").value(1))
        .andExpect(jsonPath("$.schedule.type").value("CRON"));

    mvc.perform(get("/api/v1/jobs/{id}", id))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value(newName))
        .andExpect(jsonPath("$.version").value(1));
  }

  @Test
  void update_withStaleVersion_returns409AndLeavesTheJobUntouched() throws Exception {
    String id = createCronJob(uniqueName());
    String firstName = uniqueName();
    mvc.perform(
            put("/api/v1/jobs/{id}", id)
                .contentType(MediaType.APPLICATION_JSON)
                .content(updateBody(firstName, 0)))
        .andExpect(status().isOk());

    mvc.perform(
            put("/api/v1/jobs/{id}", id)
                .contentType(MediaType.APPLICATION_JSON)
                .content(updateBody(uniqueName(), 0)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.title").value("Version conflict"));

    mvc.perform(get("/api/v1/jobs/{id}", id)).andExpect(jsonPath("$.name").value(firstName));
  }

  @Test
  void update_withoutVersion_returns400() throws Exception {
    String id = createCronJob(uniqueName());

    mvc.perform(
            put("/api/v1/jobs/{id}", id)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"x\", \"handlerType\": \"shell\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[?(@.field=='version')]").exists());
  }

  @Test
  void update_toAnotherJobsName_returns409() throws Exception {
    String takenName = uniqueName();
    createCronJob(takenName);
    String id = createCronJob(uniqueName());

    mvc.perform(
            put("/api/v1/jobs/{id}", id)
                .contentType(MediaType.APPLICATION_JSON)
                .content(updateBody(takenName, 0)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.title").value("Duplicate job name"));
  }

  @Test
  void pauseThenResume_flipsTheJobAndScheduleFlags() throws Exception {
    String id = createCronJob(uniqueName());

    mvc.perform(post("/api/v1/jobs/{id}/pause", id))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.enabled").value(false))
        .andExpect(jsonPath("$.schedule.enabled").value(false));

    mvc.perform(get("/api/v1/jobs/{id}", id))
        .andExpect(jsonPath("$.enabled").value(false))
        .andExpect(jsonPath("$.schedule.enabled").value(false));

    mvc.perform(post("/api/v1/jobs/{id}/resume", id))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.enabled").value(true))
        .andExpect(jsonPath("$.schedule.enabled").value(true))
        .andExpect(jsonPath("$.schedule.nextRunAt", notNullValue()));
  }

  @Test
  void pause_unknownId_returns404() throws Exception {
    mvc.perform(post("/api/v1/jobs/{id}/pause", UUID.randomUUID()))
        .andExpect(status().isNotFound());
  }

  @Test
  void delete_existingJob_returns204AndGetIsNowNotFound() throws Exception {
    String id = createCronJob(uniqueName());

    mvc.perform(delete("/api/v1/jobs/{id}", id)).andExpect(status().isNoContent());

    mvc.perform(get("/api/v1/jobs/{id}", id)).andExpect(status().isNotFound());
  }

  @Test
  void delete_jobWithRunHistory_returns204AndKeepsTheExecution() throws Exception {
    String id = createCronJob(uniqueName());
    jdbc.update(
        "INSERT INTO job_executions (job_id, scheduled_for, status, max_attempts, leader_epoch)"
            + " VALUES (?, now(), 'SUCCEEDED', 5, 1)",
        UUID.fromString(id));

    mvc.perform(delete("/api/v1/jobs/{id}", id)).andExpect(status().isNoContent());

    mvc.perform(get("/api/v1/jobs/{id}", id)).andExpect(status().isNotFound());
    Integer executions =
        jdbc.queryForObject(
            "SELECT count(*) FROM job_executions WHERE job_id = ?",
            Integer.class,
            UUID.fromString(id));
    assertThat(executions).isEqualTo(1);
  }

  @Test
  void delete_calledTwice_secondReturns404() throws Exception {
    String id = createCronJob(uniqueName());
    mvc.perform(delete("/api/v1/jobs/{id}", id)).andExpect(status().isNoContent());

    mvc.perform(delete("/api/v1/jobs/{id}", id)).andExpect(status().isNotFound());
  }

  @Test
  void delete_thenCreateWithTheSameName_returns201() throws Exception {
    String name = uniqueName();
    String id = createCronJob(name);
    mvc.perform(delete("/api/v1/jobs/{id}", id)).andExpect(status().isNoContent());

    createCronJob(name);
  }

  @Test
  void delete_deletedJobIsMissingFromTheList() throws Exception {
    String name = uniqueName();
    String id = createCronJob(name);
    mvc.perform(delete("/api/v1/jobs/{id}", id)).andExpect(status().isNoContent());

    String list =
        mvc.perform(get("/api/v1/jobs").param("size", "100"))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();

    assertThat(list).doesNotContain(id);
  }

  private String createCronJob(String name) throws Exception {
    String body =
        """
        {
          "name": "%s",
          "handlerType": "http-call",
          "payload": {"url": "https://example.com"},
          "schedule": {"type": "CRON", "cronExpression": "0 0 9 * * *", "timezone": "UTC"}
        }
        """
            .formatted(name);
    String response =
        mvc.perform(post("/api/v1/jobs").contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return JsonPath.read(response, "$.id");
  }

  private static String updateBody(String name, long version) {
    return """
        {"name": "%s", "handlerType": "shell", "payload": {"k": "v"}, "version": %d}
        """
        .formatted(name, version);
  }

  private static String uniqueName() {
    return "job-" + UUID.randomUUID();
  }
}
