BEGIN;
SET LOCAL lock_timeout = '5s';
SET LOCAL search_path = public, pg_catalog;

CREATE TABLE studio_reviews (
    build_id uuid PRIMARY KEY REFERENCES application_builds(id) ON DELETE CASCADE,
    remote_consent boolean NOT NULL DEFAULT false,
    last_release uuid REFERENCES application_builds(id)
);
-- A queued revision is also the durable job. Its UUID fences a late worker.
CREATE TABLE studio_stage_revisions (
    id uuid PRIMARY KEY,
    build_id uuid NOT NULL REFERENCES studio_reviews(build_id) ON DELETE CASCADE,
    stage varchar(30) NOT NULL,
    number integer NOT NULL CHECK (number > 0),
    current boolean NOT NULL DEFAULT true,
    state varchar(16) NOT NULL CHECK (state IN ('QUEUED','RUNNING','REVIEW','APPROVED','FAILED')),
    feedback text NOT NULL,
    inputs jsonb NOT NULL CHECK (jsonb_typeof(inputs)='array'),
    output text,
    digest text,
    CHECK ((digest IS NULL) = (output IS NULL)),
    CHECK (digest = encode(sha256(convert_to(output,'UTF8')),'hex')),
    diagnostic text,
    created_at timestamptz NOT NULL DEFAULT now(),
    finished_at timestamptz,
    UNIQUE(build_id,stage,number), UNIQUE(id,build_id,stage),
    CHECK ((output IS NOT NULL) = (state IN ('REVIEW','APPROVED')))
);
CREATE UNIQUE INDEX studio_current_stage ON studio_stage_revisions(build_id,stage) WHERE current;
CREATE INDEX studio_dispatch ON studio_stage_revisions(created_at) WHERE current AND state IN ('RUNNING','QUEUED');

ALTER TABLE workflow_agent_artifacts ADD COLUMN stage_revision_id uuid;
ALTER TABLE workflow_agent_artifacts ADD FOREIGN KEY (stage_revision_id,build_id,producing_agent)
    REFERENCES studio_stage_revisions(id,build_id,stage) ON DELETE CASCADE;
ALTER TABLE workflow_agent_artifacts DROP CONSTRAINT workflow_agent_artifacts_build_id_artifact_type_key;
CREATE UNIQUE INDEX studio_legacy_handoff ON workflow_agent_artifacts(build_id,artifact_type) WHERE stage_revision_id IS NULL;
CREATE UNIQUE INDEX studio_revision_handoff ON workflow_agent_artifacts(stage_revision_id,artifact_type) WHERE stage_revision_id IS NOT NULL;

CREATE TABLE studio_review_decisions (
    build_id uuid NOT NULL REFERENCES studio_reviews(build_id) ON DELETE CASCADE,
    request_id uuid NOT NULL,
    actor uuid NOT NULL REFERENCES users(id),
    action varchar(20) NOT NULL,
    revision_id uuid NOT NULL REFERENCES studio_stage_revisions(id),
    fingerprint text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY(build_id,request_id)
);
COMMIT;
