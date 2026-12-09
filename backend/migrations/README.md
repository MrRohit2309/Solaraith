# Phase 2A PostgreSQL foundation

The platform uses Hibernate schema management. It has no automatic migration runner.
This directory is outside the application classpath. The script is opt-in and requires
the base Solaraith projects, workflow_runs and workflow_tasks tables in public.
A pre-Studio database can lack projects.studio and application_builds.

## Before using this revision

1. Obtain approval for the specific target. Check the effective database, host,
   port and user. SPRING_DATASOURCE_URL overrides DB_URL. Take and verify a backup.
2. Keep workers idle for the migration. Check the workflow mode and task status
   constraint names against the script. Review any custom checks before proceeding.
3. Run `psql -X -v ON_ERROR_STOP=1 -d "$APPROVED_DATABASE" -f backend/migrations/001_studio_foundation.sql`
   and then `psql -X -v ON_ERROR_STOP=1 -d "$APPROVED_DATABASE" -f backend/migrations/002_remote_generation_ledger.sql`
   from the repository root with an explicitly selected PostgreSQL connection.
   The first transaction replaces the two Hibernate enum checks and validates existing
   values; the second adds durable, exact workflow-scoped remote reservations. Lock
   acquisition times out after five seconds. Investigate errors before retrying.
4. Check prior row counts, release hashes and null links. Use `JPA_DDL_AUTO=validate`
   on the migrated installation. The default Hibernate update setting can add mapped
   fields on startup but cannot install all the relational constraints or the private
   JDBC artifact store. Do not start a revised backend against an unapproved database.

## Compatibility and rollback

The Studio builder creates linked STUDIO runs and eight tasks only when
`SOLARAITH_STUDIO_ORCHESTRATION_ENABLED=true`. The application default is `false`;
keep it disabled until this migration and the integrated execution path have been
verified against an isolated database. No historical run, task, build, or artifact
is backfilled. Browser-only workflow deferrals are new enum values. DevOps completion
covers delivery preparation only. Cloud deployment stays deferred.

The integrated path invokes the existing agent services and Studio compiler. Agent
reports use the configured AI capabilities; the optional Studio planner remains
separate. Remote inference remains disabled unless separately approved for the exact
project/workflow scope. Reservations are persisted before dispatch and remain
cumulative across backend restarts; recovery authorization does not reset request,
token or cost totals. Browser-only backend services and database implementation
are recorded as deferred, and only validated builds are published.

Before new enum values are written, the previous application can read the expanded
schema with automatic schema updates disabled. After such writes, an older binary
may reject STUDIO, DEFERRED or CANCELLED. Keep a compatible reader or restore the
verified pre-upgrade backup to a separate database for recovery. Preserve all newer
records for reconciliation. Never rewrite historical states to fit an old binary.

## Isolated verification

StudioMigrationIT connects only to 127.0.0.1 port 55482 as phase2a, using a disposable
phase2a_test control database and PHASE2A_TEST_PASSWORD. The test role must be able to
create databases on that private cluster. Each test uses a fresh randomly named
database. Dispose of the whole test cluster after verification.
From backend, include the integration suite with
`mvn -o test '-Dtest=*Test,StudioMigrationIT' -Dsolaraith.test.website-tooling="$PWD/.."`.
The normal Maven test selector runs unit tests without connecting to PostgreSQL.

AgentArtifact.Type defines the v1 handoff graph. AgentArtifactStore accepts typed
entries, validates the producer and ownership scope, and verifies SHA-256 over the
exact UTF-8 JSON text. Identity references include the upstream type, UUID and digest.
Diagnostics are enumerated codes. The store has no HTTP route. Application releases,
source and ZIPs continue to come from the existing delivery stores.
