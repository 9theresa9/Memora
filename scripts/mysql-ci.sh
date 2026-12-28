#!/usr/bin/env bash
# Disposable real MySQL acceptance. Creates only its own short-lived container and schemas.
# Build frontend/dist first. Requires Docker, Java/Maven, Python 3 and pexpect.
set -euo pipefail
cd "$(dirname "$0")/.."
command -v docker >/dev/null || { echo 'Docker is required for genuine MySQL CI; no H2 substitution is performed.' >&2; exit 1; }
name="jianzhang-mysql-ci-${GITHUB_RUN_ID:-$$}-${GITHUB_RUN_ATTEMPT:-1}"
if docker inspect "$name" >/dev/null 2>&1; then echo 'Refusing to replace an existing test container.' >&2; exit 1; fi
umask 077
secrets_dir=$(mktemp -d)
started=false
cleanup() {
  code=$?
  trap - EXIT
  if [[ "$started" == true ]]; then docker rm -f "$name" >/dev/null 2>&1 || true; fi
  rm -f "$secrets_dir/root-password" "$secrets_dir/app-password" "$secrets_dir/root.cnf" "$secrets_dir/app.cnf"
  rmdir "$secrets_dir"
  exit "$code"
}
trap cleanup EXIT
openssl rand -hex 32 > "$secrets_dir/root-password"
openssl rand -hex 32 > "$secrets_dir/app-password"
export MYSQL_ROOT_PASSWORD="$(cat "$secrets_dir/root-password")"
export MYSQL_PASSWORD="$(cat "$secrets_dir/app-password")"
export MYSQL_TEST_USERNAME=journal_ci
export MYSQL_TEST_PASSWORD="$(cat "$secrets_dir/app-password")"
# Password files remain private and temporary; only this disposable CI container receives random credentials through its environment.
docker run -d --name "$name" -p 127.0.0.1::3306 \
  -e MYSQL_ROOT_PASSWORD \
  -e MYSQL_DATABASE=journal_test -e MYSQL_USER=journal_ci \
  -e MYSQL_PASSWORD \
  -v "$PWD/deploy/mysql.cnf:/etc/mysql/conf.d/journal.cnf:ro" \
  mysql:8.4.11 >/dev/null
started=true
ready=false
for attempt in $(seq 1 120); do
  if MYSQL_PWD="$MYSQL_ROOT_PASSWORD" docker exec -e MYSQL_PWD "$name" mysql --user=root --protocol=tcp --host=127.0.0.1 -Nse 'SELECT 1' >/dev/null 2>&1; then ready=true; break; fi
  sleep 1
done
[[ "$ready" == true ]] || { echo 'Disposable MySQL did not become ready.' >&2; exit 1; }
MYSQL_PWD="$MYSQL_ROOT_PASSWORD" docker exec -e MYSQL_PWD "$name" mysql --user=root -e "
 CREATE DATABASE journal_restore CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;
 CREATE DATABASE journal_migration_test CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;
 CREATE DATABASE journal_backup_source CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;
 CREATE DATABASE journal_backup_target CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;
 GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX, REFERENCES ON journal_restore.* TO 'journal_ci'@'%';
 GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX, REFERENCES ON journal_migration_test.* TO 'journal_ci'@'%';
 GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX, REFERENCES ON journal_backup_source.* TO 'journal_ci'@'%';
 GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX, REFERENCES ON journal_backup_target.* TO 'journal_ci'@'%';"
port=$(docker port "$name" 3306/tcp | sed -n 's/^127\.0\.0\.1://p')
[[ "$port" =~ ^[0-9]+$ ]] || { echo 'Expected one loopback-only MySQL port.' >&2; exit 1; }
base="jdbc:mysql://127.0.0.1:$port"
options='sslMode=REQUIRED&connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true'
export MYSQL_TEST_URL="$base/journal_test?$options"
export MYSQL_RESTORE_URL="$base/journal_restore?$options"
export MYSQL_MIGRATION_TEST_URL="$base/journal_migration_test?$options"
export MYSQL_BACKUP_SOURCE_URL="$base/journal_backup_source?$options"
export MYSQL_BACKUP_TARGET_URL="$base/journal_backup_target?$options"
mvn -B -ntp clean verify "$@"
# This target exists only in the disposable container created above.
MYSQL_PWD="$MYSQL_PASSWORD" docker exec -e MYSQL_PWD "$name" mysql --user=journal_ci journal_restore -e 'DELETE FROM draft_write_limits; DELETE FROM draft_tombstones; DELETE FROM server_drafts; DELETE FROM security_events; DELETE FROM export_generations; DELETE FROM topic_entries; DELETE FROM fragment_photos; DELETE FROM fragments; DELETE FROM topics; DELETE FROM photos; DELETE FROM photo_assets; DELETE FROM reflections; DELETE FROM entries; DELETE FROM stages; DELETE FROM users;'
export JOURNAL_DB_URL="$MYSQL_RESTORE_URL" JOURNAL_DB_USERNAME="$MYSQL_TEST_USERNAME" JOURNAL_DB_PASSWORD="$MYSQL_TEST_PASSWORD"
python3 scripts/http-smoke.py target/personal-journal-2.0.0.jar --database mysql

# Full encrypted photo backup drill: two fresh schemas, two private media roots.
python3 scripts/encrypted-photo-restore-smoke.py target/personal-journal-2.0.0.jar --database mysql

# Optional real browser acceptance against this same disposable MySQL server.
if [[ "${JOURNAL_BROWSER_QA:-false}" == "true" ]]; then
MYSQL_PWD="$MYSQL_PASSWORD" docker exec -e MYSQL_PWD "$name" mysql --user=journal_ci journal_restore -e 'DELETE FROM draft_write_limits; DELETE FROM draft_tombstones; DELETE FROM server_drafts; DELETE FROM security_events; DELETE FROM export_generations; DELETE FROM topic_entries; DELETE FROM fragment_photos; DELETE FROM fragments; DELETE FROM topics; DELETE FROM photos; DELETE FROM photo_assets; DELETE FROM reflections; DELETE FROM entries; DELETE FROM stages; DELETE FROM users;'
  python3 scripts/browser-photo-smoke.py target/personal-journal-2.0.0.jar --database mysql
fi

