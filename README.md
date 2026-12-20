# Distributed Job Scheduler

A fault-tolerant distributed job scheduler: cron, one-time and manual jobs, run by many workers,
with leader election, a transactional outbox, lease-based crash recovery, retries and a
dead-letter queue.

**Stack:** Java 21, Spring Boot 3.5, PostgreSQL, RabbitMQ, React, Docker, Prometheus, Grafana.

**Status:** Phase 0 (foundation) done. Features arrive phase by phase; see the project plan.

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
| Scheduler API (load balanced) | http://localhost:8080/actuator/health |
| RabbitMQ management | http://localhost:15672 (scheduler / scheduler) |
| Prometheus | http://localhost:9090 |
| Grafana | http://localhost:3000 (admin / admin) |

To run only the infrastructure and start the apps from your IDE:

```bash
docker compose -f ops/docker-compose.yml up postgres rabbitmq
```

## Tests

- `mvn test` runs unit tests (`*Test`).
- `mvn verify` also runs integration tests (`*IT`), which start a PostgreSQL container with
  Testcontainers and are skipped when Docker is not running.
- Coverage report: `target/site/jacoco/index.html` in each module.
