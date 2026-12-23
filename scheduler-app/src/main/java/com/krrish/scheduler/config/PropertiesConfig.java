package com.krrish.scheduler.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** Registers the application's typed configuration classes. */
@Configuration
@EnableConfigurationProperties(JobDefaultsProperties.class)
public class PropertiesConfig {}
