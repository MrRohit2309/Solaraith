#!/usr/bin/env bash
# Rehearse the 002 -> 003 upgrade against a disposable pre-002 Studio test backup.
set -euo pipefail
umask 077
archive=${1:?Supply --fixture or a custom-format backup of an isolated pre-002 Studio database}
dir=$(mktemp -d /private/tmp/solaraith-review.XXXXXXXX)
printf '%s\n' "$dir" >&2
export PGHOST="$dir" PGPORT=55532 PGUSER=review PGDATABASE=phase1_test
printf '%s\n' "$PGPORT" > "$dir/port"
openssl rand -hex 32 > "$dir/db-pass"
openssl rand -hex 48 > "$dir/jwt"
openssl rand -hex 24 > "$dir/login-pass"
initdb -D "$dir/pg" -U review --pwfile="$dir/db-pass" --auth-local=trust --auth-host=scram-sha-256 --no-locale -E UTF8 > "$dir/init.log"
pg_ctl -D "$dir/pg" -l "$dir/pg.log" -o "-h 127.0.0.1 -p $PGPORT -k $dir" -w start >&2
trap 'pg_ctl -D "$dir/pg" -m fast -w stop >&2' ERR
createdb phase1_test
if [[ "$archive" == --fixture ]]; then
  # Bootstrap only this newly initialized empty cluster when no historical archive is available.
  touch "$dir/bootstrap.log"
  env -i PATH="$PATH" HOME="$dir" TMPDIR="$dir" DB_USERNAME=review \
    DB_URL="jdbc:postgresql://127.0.0.1:$PGPORT/phase1_test" DB_PASSWORD="$(cat "$dir/db-pass")" \
    JWT_SECRET="$(cat "$dir/jwt")" JPA_DDL_AUTO=update PORT=0 SERVER_ADDRESS=127.0.0.1 \
    java -Xmx384m -jar backend/target/backend-0.0.1-SNAPSHOT.jar > "$dir/bootstrap.log" 2>&1 &
  bootstrap=$!
  for attempt in {1..60}; do
    if grep -q 'Started SolaraithApplication' "$dir/bootstrap.log"; then break; fi
    kill -0 "$bootstrap"
    sleep 1
  done
  kill "$bootstrap"
  wait "$bootstrap" || true
  grep -q 'Started SolaraithApplication' "$dir/bootstrap.log"
  psql -X -v ON_ERROR_STOP=1 -f backend/migrations/001_studio_foundation.sql > "$dir/001.log"
else
  pg_restore --exit-on-error --no-owner --no-privileges -d phase1_test "$archive" > "$dir/restore.log"
fi
psql -X -v ON_ERROR_STOP=1 -f backend/migrations/002_remote_generation_ledger.sql > "$dir/002.log"
fixture_hash=$(htpasswd -niB reviewhistory < "$dir/login-pass" | cut -d: -f2)
psql -Xq -v ON_ERROR_STOP=1 -v fixture_hash="$fixture_hash" > "$dir/fixtures.log" <<'SQL'
INSERT INTO users(id,created_at,updated_at,username,email,password_hash)
VALUES (gen_random_uuid(),now(),now(),'reviewhistory','reviewhistory@example.test',:'fixture_hash');
INSERT INTO projects(id,created_at,updated_at,name,description,status,studio,user_id)
SELECT gen_random_uuid(),now(),now(),'Historical fixture','Historical browser application','DRAFT',true,id
FROM users WHERE username='reviewhistory';
INSERT INTO application_builds(id,project_id,revision,release_number,created,finished,status,generator,allowance,attempts,tokens,prompt,stages,changed,specification,files)
SELECT gen_random_uuid(),id,0,n,now() + n * interval '1 second',now(),'COMPLETED',label,0,0,0,'Historical example','[]','[]','{}','{"README.md":"Archived source"}'
FROM projects CROSS JOIN (VALUES (1,'Rules'),(2,'AI Agent Development')) v(n,label)
WHERE user_id=(SELECT id FROM users WHERE username='reviewhistory');
INSERT INTO workflow_runs(id,created_at,updated_at,mode,status,project_id)
SELECT gen_random_uuid(),now(),now(),m,'PENDING',id FROM projects CROSS JOIN
  (VALUES ('FULL_STACK'),('FRONTEND_FIRST'),('STUDIO')) modes(m) WHERE name='Historical fixture';
INSERT INTO remote_generation_ledger(project_id,workflow_id,request_count,reserved_tokens,estimated_cost,app_requests,style_requests,unavailable_failures,blocked)
SELECT project_id,id,3,1820,0,1,0,0,false FROM workflow_runs LIMIT 1;
SQL
fingerprint() {
  # Read all pre-migration columns. Record only the aggregate digest on disk.
  for relation in users projects workflow_runs workflow_tasks application_builds generated_files remote_generation_ledger; do
    psql -XAt -v ON_ERROR_STOP=1 -c "select md5(row_to_json(r)::text) from $relation r order by 1"
  done
  psql -XAt -v ON_ERROR_STOP=1 -c "select md5((to_jsonb(r)-'stage_revision_id')::text) from workflow_agent_artifacts r order by 1"
}
fingerprint | shasum -a 256 > "$dir/before.digest"
psql -X -v ON_ERROR_STOP=1 -f backend/migrations/003_stage_reviews.sql > "$dir/003.log"
fingerprint | shasum -a 256 > "$dir/after.digest"
cmp "$dir/before.digest" "$dir/after.digest"
psql -X -c 'select (select count(*) from workflow_runs) workflows,(select count(*) from application_builds) builds,(select count(*) from workflow_agent_artifacts) handoffs,(select count(*) from remote_generation_ledger) ledger_scopes' >&2
printf '%s\n' "$dir"
