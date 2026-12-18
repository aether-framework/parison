#!/bin/bash
#
# Tries the Docker image and compose.yaml for real: starts Parison with PostgreSQL, sets it up, stops it, takes it
# down and up again, and restores a backup into empty volumes with the commands of docs/docker.md.
#
# Usage: scripts/docker-smoke.sh <tag>
#
# <tag> is a local image ghcr.io/aether-framework/parison:<tag>. The run uses a Compose project of its own, so it
# never touches an installation on the same machine, and removes what it created.
#
set -euo pipefail

tag="${1:?usage: scripts/docker-smoke.sh <tag>}"
root="$(cd "$(dirname "$0")/.." && pwd)"
work="$(mktemp -d)"
port="${SMOKE_PORT:-18080}"
url="http://127.0.0.1:$port"
password='container-smoke-7431'

compose() {
  docker compose --project-name parison-smoke --project-directory "$root" --file "$root/compose.yaml" \
    --env-file "$work/env" "$@"
}

fail() {
  echo "FAILED: $*" >&2
  exit 1
}

# The state is printed before it is removed; without it a failure on a build machine cannot be explained.
finish() {
  status=$?
  if [ "$status" -ne 0 ]; then
    compose ps --all || true
    compose logs --no-color --tail 200 || true
  fi
  compose down --volumes --timeout 30 >/dev/null 2>&1 || true
  rm -rf "$work"
  exit "$status"
}

# Sends JSON as the browser does: the answer of /api/v1/setup sets the token that every change has to repeat.
post() {
  curl --silent --show-error --fail --output /dev/null --cookie-jar "$work/cookies" "$url/api/v1/setup"
  token="$(awk '$6 == "XSRF-TOKEN" { print $7 }' "$work/cookies")"
  curl --silent --show-error --output /dev/null --write-out '%{http_code}' --cookie "$work/cookies" \
    --header "X-XSRF-TOKEN: $token" --header 'Content-Type: application/json' --data "$2" "$url$1"
}

# The account is in the database, the marker in the data directory: both have to be there.
check_data() {
  [ "$(curl --silent --show-error --fail "$url/api/v1/setup")" = '{"required":false}' ] || fail "$1: the account is gone"
  [ "$(post /api/v1/session "{\"username\":\"smoke\",\"password\":\"$password\"}")" = 200 ] || fail "$1: cannot sign in"
  [ "$(compose exec -T parison cat data/marker)" = smoke ] || fail "$1: the data directory lost a file"
}

# 143 is the exit code of a Java program that ended on SIGTERM; 137 is a kill.
check_stopped() {
  container="$(compose ps --all --quiet parison)"
  state="$(docker inspect --format '{{.State.ExitCode}} {{.State.OOMKilled}}' "$container")"
  [ "$state" = '143 false' ] || fail "the server did not stop cleanly: exit code and out-of-memory flag are $state"
  compose logs --no-color parison > "$work/log"
  grep -q 'HikariPool-1 - Shutdown completed' "$work/log" || fail 'the server did not close the database'
}

trap finish EXIT

echo '== Compose refuses to start without a database password'
printf 'PARISON_VERSION=%s\nPARISON_PORT=%s\n' "$tag" "$port" > "$work/env"
if env -u POSTGRES_PASSWORD docker compose --project-name parison-smoke --file "$root/compose.yaml" \
    --env-file "$work/env" config --quiet 2> "$work/refusal"; then
  fail 'compose.yaml is valid without POSTGRES_PASSWORD'
fi
grep -q POSTGRES_PASSWORD "$work/refusal" || fail "the refusal does not name the password: $(cat "$work/refusal")"
echo "POSTGRES_PASSWORD=$(openssl rand -hex 32)" >> "$work/env"

echo '== Start'
compose up --detach --wait --wait-timeout 300
curl --silent --show-error --fail "$url/" > "$work/page"
grep -qi '<!doctype html>' "$work/page" || fail 'the start page is no HTML'
[ "$(compose exec -T parison id -u)" = 10001 ] || fail 'the server does not run as 10001'
[ -z "$(docker inspect --format '{{range .NetworkSettings.Ports}}{{range .}}{{.HostPort}}{{end}}{{end}}' \
  "$(compose ps --quiet db)")" ] || fail 'the database is published on the host'

echo '== Every module in the image loads'
compose logs --no-color parison > "$work/log"
jars="$(compose exec -T parison sh -c 'ls modules/*.jar | wc -l')"
loaded="$(grep -cE 'Module \S+ \S+ loaded from' "$work/log" || true)"
[ "$jars" -gt 0 ] && [ "$jars" -eq "$loaded" ] || fail "$loaded of $jars modules loaded"

echo '== Set up, and print a recovery link'
[ "$(post /api/v1/setup "{\"username\":\"smoke\",\"displayName\":\"Smoke\",\"password\":\"$password\"}")" = 201 ] \
  || fail 'the setup was refused'
compose exec -T parison sh -c 'echo smoke > data/marker'
compose exec -T parison java -jar parison-server.jar admin reset-link smoke > "$work/link"
grep -q '/reset/' "$work/link" || fail 'admin reset-link printed no link'
check_data 'after the setup'

echo '== Back up'
compose exec -T db pg_dump -U parison -Fc parison > "$work/parison.dump"
compose exec -T parison tar -C /opt/parison --exclude=data/tmp -cf - data > "$work/parison-data.tar"

echo '== Stop, take down, start again'
compose stop parison
check_stopped
compose down
compose up --detach --wait --wait-timeout 300
check_data 'after down and up'

echo '== Restore the backup into empty volumes'
compose down --volumes
compose up --detach --wait db
compose exec -T db pg_restore -U parison -d parison --exit-on-error < "$work/parison.dump"
compose run --rm --no-deps -T --entrypoint tar parison -C /opt/parison -xf - < "$work/parison-data.tar"
compose up --detach --wait --wait-timeout 300
check_data 'after the restore'

echo 'The image and compose.yaml work.'
