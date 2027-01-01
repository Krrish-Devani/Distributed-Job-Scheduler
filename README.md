# Distributed Job Scheduler

A fault-tolerant distributed job scheduler: cron, one-time and manual jobs, run by many workers,
with leader election, a transactional outbox, lease-based crash recovery, retries and a
dead-letter queue.

**Stack:** Java 21, Spring Boot 3.5, PostgreSQL, RabbitMQ, React, Docker, Prometheus, Grafana.

**Status:** Phase 0 (foundation) done. Phase 1 (data model and job API) in progress: jobs can be
created, listed, updated, paused, resumed and deleted over REST, with generated API docs. Scheduling and execution arrive
in the next phases.

## Layout

```
common/          shared enums and message formats
scheduler-app/   REST API, scheduler loop, leader election, outbox relay, lease reaper
worker-app/      RabbitMQ consumer, job handlers, heartbeat, lease renewal
ops/             Docker Compose, nginx, Prometheus, Grafana
docs/adr/        architecture decision records
```

## Requirements

- JDK 21
- Maven 3.9+
- Docker (for the Compose stack and integration tests)

## Run it

```bash
# 1. Format the code once, then build and run all tests
mvn spotless:apply
mvn verify

# 2. Start everything: PostgreSQL, RabbitMQ, 3 schedulers, 10 workers, nginx, Prometheus, Grafana
docker compose -f ops/docker-compose.yml up --build --scale worker=10
```

| What | URL |
| --- | --- |
| Scheduler API (load balanced) | http://localhost:8080/api/v1/jobs (health: /actuator/health) |
| API docs (Swagger UI) | http://localhost:8080/swagger-ui.html |
| OpenAPI spec (JSON) | http://localhost:8080/v3/api-docs |
| RabbitMQ management | http://localhost:15672 (scheduler / scheduler) |
| Prometheus | http://localhost:9090 |
| Grafana | http://localhost:3000 (admin / admin) |

To run only the infrastructure and start the apps from your IDE:

```bash
docker compose -f ops/docker-compose.yml up postgres rabbitmq
```

## Job API

All endpoints are under `/api/v1/jobs`. Errors are RFC 7807 `application/problem+json`.

| Method and path | What it does |
| --- | --- |
| `POST /api/v1/jobs` | Create a job with its schedule (201 and a `Location` header) |
| `GET /api/v1/jobs?enabled=&page=&size=` | List jobs, newest first (size is capped at 100) |
| `GET /api/v1/jobs/{id}` | Get one job with its schedule |
| `PUT /api/v1/jobs/{id}` | Replace the job definition; send the job's `version` (409 if it is stale) |
| `PUT /api/v1/jobs/{id}/schedule` | Replace the schedule; send the schedule's own `version` (409 if stale) |
| `POST /api/v1/jobs/{id}/pause` | Stop scheduling the job (safe to repeat) |
| `POST /api/v1/jobs/{id}/resume` | Schedule it again; a cron job continues from the next occurrence |
| `DELETE /api/v1/jobs/{id}` | Soft delete: hidden and disabled, run history is kept |

Example (Git Bash):

```bash
curl -i -X POST localhost:8080/api/v1/jobs -H "Content-Type: application/json" \
  -d '{"name":"daily-report","handlerType":"http-call","schedule":{"type":"CRON","cronExpression":"0 0 9 * * *","timezone":"Asia/Kolkata"}}'
```

Cron expressions have six fields: second, minute, hour, day of month, month, day of week.
The design decisions behind versions and soft delete are in
`docs/adr/0002-job-api-versions-and-soft-delete.md`.

## Tests

- `mvn test` runs unit tests (`*Test`).
- `mvn verify` also runs integration tests (`*IT`), which start a PostgreSQL container with
  Testcontainers and are skipped when Docker is not running.
- Coverage report: `target/site/jacoco/index.html` in each module.
