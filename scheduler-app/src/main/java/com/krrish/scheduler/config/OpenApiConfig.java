package com.krrish.scheduler.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Title and description shown at the top of the OpenAPI spec and Swagger UI. */
@Configuration
public class OpenApiConfig {

  @Bean
  OpenAPI schedulerOpenApi() {
    return new OpenAPI()
        .info(
            new Info()
                .title("Distributed Job Scheduler API")
                .version("v1")
                .description(
                    "Create and manage cron, one-time and manual jobs. Errors are RFC 7807 "
                        + "application/problem+json: type, title, status, detail and instance, "
                        + "plus an errors list (field and message) when validation fails. "
                        + "Updates carry a version and answer 409 when it is stale."));
  }
}
