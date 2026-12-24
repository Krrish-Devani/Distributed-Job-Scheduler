package com.krrish.scheduler.controller;

import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Whole app, real PostgreSQL, real JSON: the closest thing to calling the API with curl. Each test
 * uses a random job name, so tests do not depend on each other or on the order they run in.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
@AutoConfigureMockMvc
class JobApiIT {

  @Container @ServiceConnection
  static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

  @Autowired MockMvc mvc;

  @Test
  void createThenGet_cronJob_roundTripsThroughHttp() throws Exception {
    String name = uniqueName();
    String body =
        """
        {
          "name": "%s",
          "handlerType": "http-call",
          "payload": {"url": "https://example.com", "retries": 2},
          "schedule": {"type": "CRON", "cronExpression": "0 0 9 * * *", "timezone": "Asia/Kolkata"}
        }
        """
            .formatted(name);

    MvcResult created =
        mvc.perform(post("/api/v1/jobs").contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated())
            .andExpect(header().exists("Location"))
            .andExpect(jsonPath("$.id", notNullValue()))
            .andExpect(jsonPath("$.name").value(name))
            .andExpect(jsonPath("$.enabled").value(true))
            .andExpect(jsonPath("$.maxAttempts").value(5))
            .andExpect(jsonPath("$.timeoutSeconds").value(300))
            .andExpect(jsonPath("$.version").value(0))
            .andExpect(jsonPath("$.schedule.type").value("CRON"))
            .andExpect(jsonPath("$.schedule.timezone").value("Asia/Kolkata"))
            .andExpect(jsonPath("$.schedule.misfirePolicy").value("RUN_ONCE"))
            .andExpect(jsonPath("$.schedule.nextRunAt", notNullValue()))
            .andReturn();

    String location = created.getResponse().getHeader("Location");

    mvc.perform(get(location))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value(name))
        .andExpect(jsonPath("$.payload.url").value("https://example.com"))
        .andExpect(jsonPath("$.payload.retries").value(2))
        .andExpect(jsonPath("$.schedule.cronExpression").value("0 0 9 * * *"));
  }

  @Test
  void create_oneTimeJobInTheFuture_returns201() throws Exception {
    String runAt =
        Instant.now().plus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS).toString();
    String body =
        """
        {
          "name": "%s",
          "handlerType": "http-call",
          "schedule": {"type": "ONE_TIME", "runAt": "%s"}
        }
        """
            .formatted(uniqueName(), runAt);

    mvc.perform(post("/api/v1/jobs").contentType(MediaType.APPLICATION_JSON).content(body))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.schedule.type").value("ONE_TIME"))
        .andExpect(jsonPath("$.schedule.nextRunAt").value(runAt));
  }

  @Test
  void create_sameNameTwice_secondReturns409() throws Exception {
    String body =
        """
        {"name": "%s", "handlerType": "http-call", "schedule": {"type": "MANUAL"}}
        """
            .formatted(uniqueName());

    mvc.perform(post("/api/v1/jobs").contentType(MediaType.APPLICATION_JSON).content(body))
        .andExpect(status().isCreated());
    mvc.perform(post("/api/v1/jobs").contentType(MediaType.APPLICATION_JSON).content(body))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.title").value("Duplicate job name"));
  }

  @Test
  void create_invalidCronExpression_returns400() throws Exception {
    String body =
        """
        {
          "name": "%s",
          "handlerType": "http-call",
          "schedule": {"type": "CRON", "cronExpression": "not a cron"}
        }
        """
            .formatted(uniqueName());

    mvc.perform(post("/api/v1/jobs").contentType(MediaType.APPLICATION_JSON).content(body))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.title").value("Invalid schedule"));
  }

  @Test
  void create_failedScheduleRollsBackTheJob() throws Exception {
    String name = uniqueName();
    String bad =
        """
        {"name": "%s", "handlerType": "h", "schedule": {"type": "CRON", "cronExpression": "nope"}}
        """
            .formatted(name);
    String good =
        """
        {"name": "%s", "handlerType": "h", "schedule": {"type": "MANUAL"}}
        """
            .formatted(name);

    mvc.perform(post("/api/v1/jobs").contentType(MediaType.APPLICATION_JSON).content(bad))
        .andExpect(status().isBadRequest());

    // If the failed request had left a half-created job behind, this would be a 409.
    mvc.perform(post("/api/v1/jobs").contentType(MediaType.APPLICATION_JSON).content(good))
        .andExpect(status().isCreated());
  }

  @Test
  void get_unknownId_returns404() throws Exception {
    mvc.perform(get("/api/v1/jobs/{id}", UUID.randomUUID()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.status").value(404));
  }

  @Test
  void list_returnsPageStructureNewestFirst() throws Exception {
    String first = uniqueName();
    String second = uniqueName();
    for (String name : new String[] {first, second}) {
      String body =
          """
          {"name": "%s", "handlerType": "h", "schedule": {"type": "MANUAL"}}
          """
              .formatted(name);
      mvc.perform(post("/api/v1/jobs").contentType(MediaType.APPLICATION_JSON).content(body))
          .andExpect(status().isCreated());
    }

    mvc.perform(get("/api/v1/jobs").param("size", "2"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items", hasSize(2)))
        .andExpect(jsonPath("$.items[0].name").value(second))
        .andExpect(jsonPath("$.items[1].name").value(first))
        .andExpect(jsonPath("$.size").value(2))
        .andExpect(jsonPath("$.totalElements", greaterThanOrEqualTo(2)));
  }

  private static String uniqueName() {
    return "job-" + UUID.randomUUID();
  }
}
