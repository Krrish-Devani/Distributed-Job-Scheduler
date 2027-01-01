package com.krrish.scheduler;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Reads the OpenAPI spec the running app serves and checks that it still describes the whole job
 * API. If an endpoint or a required field disappears from the spec, this test fails.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class OpenApiIT {

  private static final String JOBS = "/api/v1/jobs";
  private static final String JOB = "/api/v1/jobs/{id}";

  @Container @ServiceConnection
  static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

  @Autowired TestRestTemplate http;

  private DocumentContext spec;

  @BeforeEach
  void loadSpec() {
    ResponseEntity<String> response = http.getForEntity("/v3/api-docs", String.class);
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    spec = JsonPath.parse(response.getBody());
  }

  @Test
  void apiDocs_describeTheApiWithATitle() {
    assertThat(spec.<String>read("$.info.title")).isEqualTo("Distributed Job Scheduler API");
    assertThat(spec.<String>read("$.info.version")).isEqualTo("v1");
  }

  @Test
  void apiDocs_listEveryJobEndpointWithItsHttpMethod() {
    assertThat(methodsOf(JOBS)).contains("get", "post");
    assertThat(methodsOf(JOB)).contains("get", "put", "delete");
    assertThat(methodsOf(JOB + "/schedule")).contains("put");
    assertThat(methodsOf(JOB + "/pause")).contains("post");
    assertThat(methodsOf(JOB + "/resume")).contains("post");
  }

  @Test
  void apiDocs_createDeclares201AndDeleteDeclares204() {
    assertThat(responseCodes(JOBS, "post")).contains("201", "400", "409");
    assertThat(responseCodes(JOB, "delete")).contains("204", "404");
  }

  @Test
  void apiDocs_updateEndpointsDeclareTheVersionConflict() {
    assertThat(responseCodes(JOB, "put")).contains("409");
    assertThat(responseCodes(JOB + "/schedule", "put")).contains("409");
  }

  @Test
  void apiDocs_requestSchemasMarkTheRequiredFields() {
    assertThat(requiredFields("CreateJobRequest")).contains("name", "handlerType", "schedule");
    assertThat(requiredFields("UpdateJobRequest")).contains("name", "handlerType", "version");
    assertThat(requiredFields("UpdateScheduleRequest")).contains("schedule", "version");
  }

  @Test
  void apiDocs_responseSchemaExposesTheScheduleVersion() {
    Map<String, Object> properties = spec.read("$.components.schemas.ScheduleResponse.properties");

    assertThat(properties).containsKeys("version", "nextRunAt", "enabled");
  }

  @Test
  void swaggerUi_isServed() {
    ResponseEntity<String> page = http.getForEntity("/swagger-ui/index.html", String.class);

    assertThat(page.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(page.getBody()).containsIgnoringCase("swagger");
  }

  private List<String> methodsOf(String path) {
    Map<String, Object> operations = spec.read("$.paths['" + path + "']");
    return List.copyOf(operations.keySet());
  }

  private List<String> responseCodes(String path, String method) {
    Map<String, Object> responses = spec.read("$.paths['" + path + "']." + method + ".responses");
    return List.copyOf(responses.keySet());
  }

  private List<String> requiredFields(String schema) {
    return spec.read("$.components.schemas." + schema + ".required");
  }
}
