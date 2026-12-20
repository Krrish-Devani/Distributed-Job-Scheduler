# ADR 0001: Maven multi-module project on Java 21 and Spring Boot 3.5

## Status
Accepted

## Context
The system has two deployable services (scheduler and worker) that share some types
(execution statuses, message formats). We want one repository, one build, and independent
Docker images.

## Decision
- Maven multi-module build with three modules: `common` (shared types), `scheduler-app`, `worker-app`.
- Java 21 and Spring Boot 3.5.
- PostgreSQL for state, RabbitMQ for dispatch, Flyway for schema migrations.
- Inside each app, plain layered packages: `controller`, `service`, `repository`, `messaging`, `config`.

## Consequences
- Both apps build and test together, and CI needs only one pipeline.
- `common` must stay small so the two apps stay loosely coupled.
