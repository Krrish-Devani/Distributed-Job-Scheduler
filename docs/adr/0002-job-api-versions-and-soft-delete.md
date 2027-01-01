# ADR 0002: Job API: version fields for concurrent edits, and soft delete

## Status
Accepted

## Context
Two people (or a dashboard and a script) can edit the same job at the same time. A plain "last write
wins" update would silently throw one of the edits away. Separately, a job that has already run
has execution history that must stay readable, so the row cannot simply be deleted.

## Decision
- **Optimistic locking with a `version` field.** The job and its schedule are separate rows, each
  with its own JPA `@Version`. `PUT /jobs/{id}` carries the job's `version`;
  `PUT /jobs/{id}/schedule` carries the schedule's `version` (returned as `schedule.version`). If
  the number is no longer current, nothing is written and the answer is 409 "Version conflict". The
  service checks the version first for a clear message, and Hibernate's `WHERE version = ?` on the
  update catches a race between the check and the write; both give the same 409.
- **The version is in the body, not in an ETag header.** It is simpler to use from a script and
  from the typed client generated for the dashboard.
- **Soft delete.** `DELETE /jobs/{id}` sets `jobs.deleted_at`, disables the job and its schedule,
  and keeps every other row. `@SQLRestriction("deleted_at IS NULL")` on the `Job` entity hides
  deleted jobs from every query, so a deleted job is a 404 everywhere. The unique name rule is a
  partial unique index on live jobs only, so a deleted job's name can be reused.
- **Pause mirrors the flag to the schedule.** The scheduler's due-query reads only
  `schedules.enabled`, so pause, resume and delete update the job and its schedule in one
  transaction.
- **Resume skips missed cron runs.** A resumed cron job continues from the next occurrence after
  now. Runs missed because the scheduler itself was down are a different case, handled by the
  misfire policy in Phase 2.

## Consequences
- Clients must send back the version they read, and handle 409 by reloading and retrying.
- Soft-deleted rows stay until a retention job removes them (Phase 10).
- Queries that join to `jobs` through the `Job` entity do not see deleted jobs. The dashboard's
  execution history (Phase 8) must read job names through a native or projection query.
