-- Opt-in PostgreSQL migration. Run with psql -X -v ON_ERROR_STOP=1 -f against an
-- approved Solaraith database. The base projects/workflow_runs/workflow_tasks must exist.
BEGIN;
SET LOCAL lock_timeout = '5s';
SET LOCAL search_path = public, pg_catalog;
LOCK TABLE projects, workflow_runs, workflow_tasks IN SHARE ROW EXCLUSIVE MODE;

-- Older installations predate Studio. No historical rows are assigned a mode or a link.
ALTER TABLE projects ADD COLUMN IF NOT EXISTS studio boolean;
CREATE TABLE IF NOT EXISTS application_builds (
    id uuid PRIMARY KEY, project_id uuid NOT NULL REFERENCES projects(id) ON DELETE CASCADE,
    revision bigint, parent_id uuid, restored_from uuid, release_number integer,
    created timestamptz, finished timestamptz, status varchar(255), generator varchar(255),
    allowance integer NOT NULL, attempts integer NOT NULL, tokens integer NOT NULL,
    prompt text, stages text, summary text, specification text, changed text,
    files text, preview text, archive bytea, UNIQUE(project_id, release_number)
);
ALTER TABLE application_builds ADD COLUMN IF NOT EXISTS workflow_run_id uuid;
ALTER TABLE workflow_tasks ADD COLUMN IF NOT EXISTS outcome_reason varchar(40);

-- Replace the two Hibernate enum checks atomically. Any incompatible existing value
-- aborts the transaction. Never remove unrelated checks, even on the same tables.
ALTER TABLE workflow_runs DROP CONSTRAINT IF EXISTS workflow_runs_mode_check,
    ADD CONSTRAINT workflow_runs_mode_check CHECK (mode IN ('FULL_STACK','FRONTEND_FIRST','STUDIO'));
ALTER TABLE workflow_tasks DROP CONSTRAINT IF EXISTS workflow_tasks_status_check,
    ADD CONSTRAINT workflow_tasks_status_check CHECK (status IN
        ('WAITING','RUNNING','COMPLETED','FAILED','DEFERRED','CANCELLED'));

CREATE UNIQUE INDEX IF NOT EXISTS studio_build_run_uq ON application_builds(workflow_run_id);
CREATE UNIQUE INDEX IF NOT EXISTS studio_run_project_uq ON workflow_runs(id,project_id);
CREATE UNIQUE INDEX IF NOT EXISTS studio_build_scope_uq ON application_builds(id,workflow_run_id);
CREATE UNIQUE INDEX IF NOT EXISTS studio_task_stage_uq ON workflow_tasks(id,workflow_run_id,stage);
DO $migration$
BEGIN
    IF NOT EXISTS (SELECT FROM pg_constraint WHERE conrelid='application_builds'::regclass
                   AND conname='studio_build_scope_fk') THEN
        ALTER TABLE application_builds ADD CONSTRAINT studio_build_scope_fk
            FOREIGN KEY (workflow_run_id,project_id) REFERENCES workflow_runs(id,project_id);
    END IF;
    IF NOT EXISTS (SELECT FROM pg_constraint WHERE conrelid='workflow_tasks'::regclass
                   AND conname='studio_task_outcome_check') THEN
        ALTER TABLE workflow_tasks ADD CONSTRAINT studio_task_outcome_check CHECK (
            CASE status
                WHEN 'DEFERRED' THEN stage IN ('BACKEND','DATABASE') AND outcome_reason IS NOT DISTINCT FROM 'BROWSER_ONLY'
                WHEN 'CANCELLED' THEN outcome_reason IS NOT DISTINCT FROM 'CANCELLED_BY_USER'
                WHEN 'COMPLETED' THEN outcome_reason IS NULL OR (stage='DEVOPS' AND outcome_reason='DEPLOYMENT_DEFERRED')
                WHEN 'FAILED' THEN outcome_reason IS NULL OR outcome_reason='STAGE_FAILED'
                ELSE outcome_reason IS NULL
            END);
    END IF;
END
$migration$;

-- Internal, append-only from the application. Never add these records to generated_files.
CREATE TABLE IF NOT EXISTS workflow_agent_artifacts (
    id uuid PRIMARY KEY,
    build_id uuid NOT NULL,
    workflow_run_id uuid NOT NULL,
    task_id uuid NOT NULL,
    producing_agent varchar(40) NOT NULL,
    artifact_type varchar(64) NOT NULL,
    schema_version integer NOT NULL CHECK (schema_version > 0),
    inputs jsonb NOT NULL CHECK (jsonb_typeof(inputs)='array'),
    output_content text NOT NULL CHECK (jsonb_typeof(output_content::jsonb)='object'),
    output_sha256 varchar(64) NOT NULL CHECK (
        output_sha256=encode(sha256(convert_to(output_content,'UTF8')),'hex')),
    generation_method varchar(24) NOT NULL CHECK (generation_method IN ('DETERMINISTIC','AI_ASSISTED','RESTORED')),
    validation_result varchar(16) NOT NULL CHECK (validation_result IN ('PASSED','FAILED','DEFERRED')),
    started_at timestamptz NOT NULL,
    finished_at timestamptz NOT NULL CHECK (finished_at >= started_at),
    diagnostic varchar(64),
    ai_usage jsonb CHECK (jsonb_typeof(ai_usage)='object'),
    FOREIGN KEY (build_id,workflow_run_id) REFERENCES application_builds(id,workflow_run_id) ON DELETE CASCADE,
    FOREIGN KEY (task_id,workflow_run_id,producing_agent) REFERENCES workflow_tasks(id,workflow_run_id,stage) ON DELETE CASCADE,
    UNIQUE (build_id,artifact_type)
);
COMMIT;
