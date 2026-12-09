-- Durable, workflow-scoped remote budget reservations. Apply after 001_studio_foundation.sql.
BEGIN;
SET LOCAL lock_timeout = '5s';
SET LOCAL search_path = public, pg_catalog;

CREATE TABLE IF NOT EXISTS remote_generation_ledger (
    project_id uuid NOT NULL,
    workflow_id uuid NOT NULL,
    request_count integer NOT NULL CHECK (request_count >= 0),
    reserved_tokens bigint NOT NULL CHECK (reserved_tokens >= 0),
    estimated_cost numeric(30,12) NOT NULL CHECK (estimated_cost >= 0),
    app_requests integer NOT NULL CHECK (app_requests >= 0),
    style_requests integer NOT NULL CHECK (style_requests >= 0),
    unavailable_failures integer NOT NULL CHECK (unavailable_failures >= 0),
    unavailable_since timestamptz,
    blocked boolean NOT NULL DEFAULT false,
    updated_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (project_id, workflow_id),
    FOREIGN KEY (workflow_id, project_id)
        REFERENCES workflow_runs(id, project_id) ON DELETE CASCADE
);

COMMIT;
