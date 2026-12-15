BEGIN;
SET LOCAL lock_timeout = '5s';
SET LOCAL search_path = public, pg_catalog;

-- Keep the live ledger's workflow FK and its cascade. No project content or
-- credentials are retained here. The original scope is a permanent tombstone.
CREATE TABLE remote_generation_archive (
    LIKE remote_generation_ledger INCLUDING CONSTRAINTS,
    archived_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    reconstructed boolean NOT NULL,
    PRIMARY KEY (project_id, workflow_id)
);

CREATE FUNCTION reject_archived_generation_scope() RETURNS trigger
LANGUAGE plpgsql SET search_path = pg_catalog, public AS $$
BEGIN
    IF EXISTS (SELECT FROM public.remote_generation_archive
               WHERE project_id = NEW.project_id AND workflow_id = NEW.workflow_id) THEN
        RAISE EXCEPTION 'Generation scope was retired' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER protect_retired_generation_scope
BEFORE INSERT OR UPDATE OF project_id, workflow_id ON remote_generation_ledger
FOR EACH ROW EXECUTE FUNCTION reject_archived_generation_scope();

COMMIT;
