package com.krrish.scheduler.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Values used when a create-job request leaves a field out. Override with the environment, for
 * example SCHEDULER_JOB_DEFAULTS_MAX_ATTEMPTS=3.
 */
@ConfigurationProperties(prefix = "scheduler.job-defaults")
public record JobDefaultsProperties(
    @DefaultValue("5") int maxAttempts, @DefaultValue("300") int timeoutSeconds) {}
