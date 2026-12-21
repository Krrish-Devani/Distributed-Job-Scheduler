-- Phase 1, task 1: the nine core tables.
-- Rules: all timestamps are timestamptz; ids that appear in URLs are UUIDs; status-like columns
-- are text with CHECK constraints (simple to map in Java, and the database still rejects typos).
-- Never edit this file after it has run anywhere. Add V3__... for every later change.

-- ---------------------------------------------------------------------------------------------
-- jobs: WHAT to run
-- ---------------------------------------------------------------------------------------------
CREATE TABLE jobs (
    id              uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    name            text        NOT NULL UNIQUE,
    handler_type    text        NOT NULL,
    payload         jsonb       NOT NULL DEFAULT '{}'::jsonb,
    enabled         boolean     NOT NULL DEFAULT true,
    max_attempts    integer     NOT NULL DEFAULT 5 CHECK (max_attempts BETWEEN 1 AND 20),
    timeout_seconds integer     NOT NULL DEFAULT 300 CHECK (timeout_seconds > 0),
    version         bigint      NOT NULL DEFAULT 0,  -- optimistic locking
    created_at      timestamptz NOT NULL DEFAULT now(),
    updated_at      timestamptz NOT NULL DEFAULT now()
);

-- ---------------------------------------------------------------------------------------------
-- schedules: WHEN to run it. next_run_at is always stored in UTC.
-- "enabled" mirrors jobs.enabled (kept in sync in one transaction) so the claim query needs no join.
-- ---------------------------------------------------------------------------------------------
CREATE TABLE schedules (
    id              uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    job_id          uuid        NOT NULL REFERENCES jobs (id),
    type            text        NOT NULL CHECK (type IN ('CRON', 'ONE_TIME', 'MANUAL')),
    cron_expression text,
    timezone        text        NOT NULL DEFAULT 'UTC',  -- IANA zone, for example Asia/Kolkata
    next_run_at     timestamptz,                         -- null when nothing is left to run
    misfire_policy  text        NOT NULL DEFAULT 'RUN_ONCE'
                    CHECK (misfire_policy IN ('SKIP', 'RUN_ONCE', 'CATCH_UP')),
    enabled         boolean     NOT NULL DEFAULT true,
    version         bigint      NOT NULL DEFAULT 0,
    created_at      timestamptz NOT NULL DEFAULT now(),
    updated_at      timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT cron_schedule_has_expression CHECK (type <> 'CRON' OR cron_expression IS NOT NULL)
);

CREATE INDEX idx_schedules_job_id ON schedules (job_id);

-- Partial index: holds only enabled schedules that still have a next run, sorted by time.
-- The leader's "what is due now" query reads the front of this index and stops.
CREATE INDEX idx_schedules_due ON schedules (next_run_at)
    WHERE enabled AND next_run_at IS NOT NULL;

-- ---------------------------------------------------------------------------------------------
-- job_executions: one run for one scheduled time. Never reused.
-- ---------------------------------------------------------------------------------------------
CREATE TABLE job_executions (
    id                  uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    job_id              uuid        NOT NULL REFERENCES jobs (id),
    scheduled_for       timestamptz NOT NULL,
    status              text        NOT NULL
                        CHECK (status IN ('QUEUED', 'RUNNING', 'RETRYING', 'SUCCEEDED', 'DEAD', 'CANCELLED')),
    attempt_number      integer     NOT NULL DEFAULT 0,
    max_attempts        integer     NOT NULL,
    lease_owner         text,
    lease_token         uuid,
    lease_until         timestamptz,
    cancel_requested_at timestamptz,
    started_at          timestamptz,
    completed_at        timestamptz,
    result              jsonb,
    error_code          text,
    error_message       text,
    leader_epoch        bigint      NOT NULL,  -- the epoch of the leader that created this run
    created_at          timestamptz NOT NULL DEFAULT now(),

    -- The same occurrence can never exist twice. This is what makes duplicate runs impossible.
    CONSTRAINT uq_execution_occurrence UNIQUE (job_id, scheduled_for),

    -- A RUNNING execution always has a lease owner proof and an expiry.
    CONSTRAINT running_has_lease CHECK (status <> 'RUNNING' OR (lease_token IS NOT NULL AND lease_until IS NOT NULL))
);

-- The reaper looks only at RUNNING rows, ordered by lease expiry.
CREATE INDEX idx_executions_running_lease ON job_executions (lease_until)
    WHERE status = 'RUNNING';

CREATE INDEX idx_executions_job_created ON job_executions (job_id, created_at DESC);

-- ---------------------------------------------------------------------------------------------
-- execution_attempts: one try of an execution (history for the dashboard)
-- ---------------------------------------------------------------------------------------------
CREATE TABLE execution_attempts (
    id             bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    execution_id   uuid        NOT NULL REFERENCES job_executions (id),
    attempt_number integer     NOT NULL,
    worker_id      text,
    started_at     timestamptz NOT NULL DEFAULT now(),
    ended_at       timestamptz,
    outcome        text,
    error_code     text,
    error_message  text,
    CONSTRAINT uq_attempt_number UNIQUE (execution_id, attempt_number)
);

-- ---------------------------------------------------------------------------------------------
-- execution_events: ordered log of state changes. Feeds the live dashboard (SSE).
-- The ever-increasing id is the order and the Last-Event-ID the browser sends to resume.
-- ---------------------------------------------------------------------------------------------
CREATE TABLE execution_events (
    id             bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    execution_id   uuid        NOT NULL REFERENCES job_executions (id),
    type           text        NOT NULL,
    worker_id      text,
    attempt_number integer,
    occurred_at    timestamptz NOT NULL DEFAULT now(),
    data           jsonb
);

CREATE INDEX idx_events_execution ON execution_events (execution_id, occurred_at);

-- ---------------------------------------------------------------------------------------------
-- outbox_events: "please announce this" notes, written in the same transaction as the state
-- change. The relay publishes them to RabbitMQ and then sets published_at.
-- available_at lets a note wait (retry delay plus jitter).
-- ---------------------------------------------------------------------------------------------
CREATE TABLE outbox_events (
    id           bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    event_type   text        NOT NULL,
    execution_id uuid        NOT NULL REFERENCES job_executions (id),
    payload      jsonb       NOT NULL,
    routing_key  text        NOT NULL,
    available_at timestamptz NOT NULL DEFAULT now(),
    published_at timestamptz,
    created_at   timestamptz NOT NULL DEFAULT now()
);

-- Only unsent notes are indexed, so the relay never scans the (huge) sent history.
CREATE INDEX idx_outbox_unsent ON outbox_events (available_at, id)
    WHERE published_at IS NULL;

-- ---------------------------------------------------------------------------------------------
-- idempotency_records: "this external effect was already started or completed"
-- The primary key makes the first-writer-wins check atomic.
-- ---------------------------------------------------------------------------------------------
CREATE TABLE idempotency_records (
    idempotency_key text        PRIMARY KEY,
    status          text        NOT NULL CHECK (status IN ('STARTED', 'COMPLETED')),
    result          jsonb,
    created_at      timestamptz NOT NULL DEFAULT now(),
    expires_at      timestamptz NOT NULL
);

CREATE INDEX idx_idempotency_expires ON idempotency_records (expires_at);

-- ---------------------------------------------------------------------------------------------
-- worker_nodes: which workers exist and when each last sent a sign of life
-- ---------------------------------------------------------------------------------------------
CREATE TABLE worker_nodes (
    node_id           text        PRIMARY KEY,
    host              text        NOT NULL,
    version           text,
    status            text        NOT NULL DEFAULT 'ACTIVE',
    last_heartbeat_at timestamptz NOT NULL DEFAULT now(),
    active_executions integer     NOT NULL DEFAULT 0
);

-- ---------------------------------------------------------------------------------------------
-- leader_state: exactly one row. epoch is the fencing token, bumped by every new leader with
--   UPDATE leader_state SET epoch = epoch + 1 ... RETURNING epoch
-- ---------------------------------------------------------------------------------------------
CREATE TABLE leader_state (
    id      smallint    PRIMARY KEY CHECK (id = 1),
    epoch   bigint      NOT NULL DEFAULT 0,
    node_id text,
    since   timestamptz
);

-- The row must exist before the first election, because the election only runs UPDATE.
INSERT INTO leader_state (id, epoch) VALUES (1, 0);
