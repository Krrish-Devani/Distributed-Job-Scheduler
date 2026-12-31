-- Phase 1, task 5b: soft delete for jobs.
-- DELETE /jobs/{id} must keep the run history, so a deleted job stays in the table with
-- deleted_at set. Every query on jobs hides such rows (see @SQLRestriction on the Job entity).

ALTER TABLE jobs ADD COLUMN deleted_at timestamptz;

-- A name must be unique among live jobs only; a deleted job's name can be used again.
ALTER TABLE jobs DROP CONSTRAINT jobs_name_key;
CREATE UNIQUE INDEX uq_jobs_name_live ON jobs (name) WHERE deleted_at IS NULL;
