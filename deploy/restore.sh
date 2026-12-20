#!/bin/bash
# Puts back a backup made by backup.sh. Everything saved since that backup is lost.
#   bash restore.sh ../backups/2026-12-20_031500
#   bash restore.sh ../backups/2026-12-20_031500 --yes    without asking
# On a new machine, first put back deploy/.env, from your password manager.
set -euo pipefail
cd "$(dirname "$0")"

backup=${1:?"which backup? For example: bash restore.sh ../backups/2026-12-20_031500"}
store=$(dirname "$backup")/images

echo "[restore] checking $backup"
(cd "$backup" && sha256sum --quiet -c SHA256SUMS)
while read -r size name; do
  if [ "$(stat -c %s "$store/$name" 2>/dev/null)" != "$size" ]; then
    echo "[restore] image missing or damaged in the backup: $name. Nothing was changed." >&2
    exit 1
  fi
done < "$backup/images.txt"

if [ "${2:-}" != "--yes" ]; then
  read -r -p "Replace ALL the data of this server with this backup? Type yes: " answer
  [ "$answer" = yes ] || { echo "Nothing was changed."; exit 1; }
fi

docker compose stop web oauth2-proxy worker api keycloak
docker compose up -d --wait postgres

sql() { docker compose exec -T postgres psql -v ON_ERROR_STOP=1 -q -U postgres "$@" </dev/null; }
for db in savefordidine keycloak; do
  echo "[restore] database $db"
  sql -d postgres -c "DROP DATABASE IF EXISTS $db WITH (FORCE)" -c "CREATE DATABASE $db OWNER $db" \
    -c "REVOKE CONNECT ON DATABASE $db FROM PUBLIC"
  docker compose exec -T postgres pg_restore -U postgres -d "$db" --no-owner --role="$db" --exit-on-error < "$backup/$db.dump"
done

# Phones compare this number: a new one makes them download the library again
sql -d savefordidine -c "UPDATE library SET epoch = gen_random_uuid()"

echo "[restore] images"
cut -d' ' -f2 "$backup/images.txt" | tar -C "$store" -cf - -T - |
  docker compose run --rm -T --no-deps --entrypoint sh api -c \
    'rm -rf /data/images /data/incoming /data/backup-running && mkdir /data/images && tar -C /data/images --no-same-owner -xf -'

docker compose up -d
echo "[restore] done. Sign in and open an image to check."
