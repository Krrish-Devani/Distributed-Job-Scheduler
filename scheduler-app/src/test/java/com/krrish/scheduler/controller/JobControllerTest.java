package com.krrish.scheduler.controller;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.krrish.scheduler.dto.CreateJobRequest;
import com.krrish.scheduler.dto.JobResponse;
import com.krrish.scheduler.dto.PageResponse;
import com.krrish.scheduler.dto.ScheduleResponse;
import com.krrish.scheduler.entity.MisfirePolicy;
import com.krrish.scheduler.entity.ScheduleType;
import com.krrish.scheduler.exception.DuplicateJobNameException;
import com.krrish.scheduler.exception.InvalidScheduleException;
import com.krrish.scheduler.exception.JobNotFoundException;
import com.krrish.scheduler.service.JobService;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Web layer only: no database, no real service. Checks routes, status codes, validation and the
 * shape of error responses. The advice class is picked up automatically by {@code @WebMvcTest}.
 */
@WebMvcTest(JobController.class)
class JobControllerTest {

  private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
  private static final String VALID_BODY =
      """
      {
        "name": "daily-report",
        "handlerType": "http-call",
        "payload": {"url": "https://example.com"},
        "schedule": {"type": "CRON", "cronExpression": "0 0 9 * * *", "timezone": "UTC"}
      }
      """;

  @Autowired MockMvc mvc;
  @MockitoBean JobService jobService;

  @Test
  void create_validRequest_returns201WithLocationAndBody() throws Exception {
    UUID id = UUID.randomUUID();
    when(jobService.create(any(CreateJobRequest.class))).thenReturn(response(id, "daily-report"));

    mvc.perform(post("/api/v1/jobs").contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
        .andExpect(status().isCreated())
        .andExpect(header().string("Location", endsWith("/api/v1/jobs/" + id)))
        .andExpect(jsonPath("$.id").value(id.toString()))
        .andExpect(jsonPath("$.name").value("daily-report"))
        .andExpect(jsonPath("$.schedule.type").value("CRON"));
  }

  @Test
  void create_blankName_returns400ListingTheField() throws Exception {
    String body =
        """
        {"name": " ", "handlerType": "http-call", "schedule": {"type": "MANUAL"}}
        """;

    mvc.perform(post("/api/v1/jobs").contentType(MediaType.APPLICATION_JSON).content(body))
        .andExpect(status().isBadRequest())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.status").value(400))
        .andExpect(jsonPath("$.title").value("Validation failed"))
        .andExpect(jsonPath("$.errors[?(@.field=='name')]").exists());
  }

  @Test
  void create_missingSchedule_returns400() throws Exception {
    String body =
        """
        {"name": "no-schedule", "handlerType": "http-call"}
        """;

    mvc.perform(post("/api/v1/jobs").contentType(MediaType.APPLICATION_JSON).content(body))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[?(@.field=='schedule')]").exists());
  }

  @Test
  void create_invalidNestedField_reportsDottedPath() throws Exception {
    String body =
        """
        {"name": "j", "handlerType": "h", "schedule": {}}
        """;

    mvc.perform(post("/api/v1/jobs").contentType(MediaType.APPLICATION_JSON).content(body))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[?(@.field=='schedule.type')]").exists());
  }

  @Test
  void create_malformedJson_returns400AsProblemJson() throws Exception {
    mvc.perform(post("/api/v1/jobs").contentType(MediaType.APPLICATION_JSON).content("{not json"))
        .andExpect(status().isBadRequest())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
  }

  @Test
  void create_unknownScheduleType_returns400() throws Exception {
    String body =
        """
        {"name": "j", "handlerType": "h", "schedule": {"type": "WEEKLY"}}
        """;

    mvc.perform(post("/api/v1/jobs").contentType(MediaType.APPLICATION_JSON).content(body))
        .andExpect(status().isBadRequest());
  }

  @Test
  void create_duplicateName_returns409() throws Exception {
    when(jobService.create(any(CreateJobRequest.class)))
        .thenThrow(new DuplicateJobNameException("daily-report"));

    mvc.perform(post("/api/v1/jobs").contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
        .andExpect(status().isConflict())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.title").value("Duplicate job name"))
        .andExpect(jsonPath("$.detail").value("a job named 'daily-report' already exists"));
  }

  @Test
  void create_invalidSchedule_returns400WithServiceMessage() throws Exception {
    when(jobService.create(any(CreateJobRequest.class)))
        .thenThrow(new InvalidScheduleException("runAt must be in the future"));

    mvc.perform(post("/api/v1/jobs").contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.title").value("Invalid schedule"))
        .andExpect(jsonPath("$.detail").value("runAt must be in the future"));
  }

  @Test
  void get_existingJob_returns200() throws Exception {
    UUID id = UUID.randomUUID();
    when(jobService.get(id)).thenReturn(response(id, "daily-report"));

    mvc.perform(get("/api/v1/jobs/{id}", id))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(id.toString()))
        .andExpect(jsonPath("$.schedule.cronExpression").value("0 0 9 * * *"));
  }

  @Test
  void get_unknownJob_returns404AsProblemJson() throws Exception {
    UUID id = UUID.randomUUID();
    when(jobService.get(id)).thenThrow(new JobNotFoundException(id));

    mvc.perform(get("/api/v1/jobs/{id}", id))
        .andExpect(status().isNotFound())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.status").value(404))
        .andExpect(jsonPath("$.detail").value("job not found: " + id));
  }

  @Test
  void get_idIsNotAUuid_returns400() throws Exception {
    mvc.perform(get("/api/v1/jobs/{id}", "not-a-uuid")).andExpect(status().isBadRequest());
  }

  @Test
  void list_noParameters_usesDefaults() throws Exception {
    when(jobService.list(null, 0, 20)).thenReturn(new PageResponse<>(List.of(), 0, 20, 0, 0));

    mvc.perform(get("/api/v1/jobs"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items").isArray())
        .andExpect(jsonPath("$.size").value(20))
        .andExpect(jsonPath("$.totalElements").value(0));

    verify(jobService).list(null, 0, 20);
  }

  @Test
  void list_withParameters_passesThemToTheService() throws Exception {
    UUID id = UUID.randomUUID();
    when(jobService.list(true, 2, 5))
        .thenReturn(new PageResponse<>(List.of(response(id, "a")), 2, 5, 11, 3));

    mvc.perform(get("/api/v1/jobs").param("enabled", "true").param("page", "2").param("size", "5"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].id").value(id.toString()))
        .andExpect(jsonPath("$.page").value(2))
        .andExpect(jsonPath("$.totalPages").value(3));

    verify(jobService).list(true, 2, 5);
  }

  @Test
  void anyRequest_unexpectedFailure_returns500WithoutLeakingTheCause() throws Exception {
    when(jobService.get(any(UUID.class)))
        .thenThrow(new IllegalStateException("db password is hunter2"));

    mvc.perform(get("/api/v1/jobs/{id}", UUID.randomUUID()))
        .andExpect(status().isInternalServerError())
        .andExpect(jsonPath("$.title").value("Internal server error"))
        .andExpect(content().string(not(containsString("hunter2"))));
  }

  private static JobResponse response(UUID id, String name) {
    ScheduleResponse schedule =
        new ScheduleResponse(
            UUID.randomUUID(),
            ScheduleType.CRON,
            "0 0 9 * * *",
            "UTC",
            NOW.plusSeconds(32_400),
            MisfirePolicy.RUN_ONCE,
            true,
            0L);
    return new JobResponse(
        id,
        name,
        "http-call",
        Map.of("url", "https://example.com"),
        true,
        5,
        300,
        0L,
        NOW,
        NOW,
        schedule);
  }
}
