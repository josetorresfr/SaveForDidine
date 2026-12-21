#!/bin/bash
# Copies the two databases and the images, while the server keeps running.
#   bash backup.sh            into ../backups, keeping the last 14
# Each backup is a folder named after its date. Images never change, so they are copied once and shared by all
# the backups, in ../backups/images. The file .env is not
# included: keep it in a password manager, a backup cannot be restored on another machine without it.
# With BACKUP_COPY_TO in .env, everything is then sent elsewhere with rsync.
set -euo pipefail
cd "$(dirname "$0")"
umask 077

KEEP=${BACKUP_KEEP:-14}
FOLDER=${BACKUP_FOLDER:-../backups}
NAME=$(date +%Y-%m-%d_%H%M%S)
PARTIAL=$FOLDER/partial-$NAME
STORE=$FOLDER/images

mkdir -p "$PARTIAL" "$STORE"
api() { docker compose exec -T api sh -c "$1"; }
finish() { api 'rm -f /data/backup-running' </dev/null || true; rm -rf "$PARTIAL" "$STORE.new"; }
trap finish EXIT

# The worker deletes nothing while this file exists
api 'touch /data/backup-running' </dev/null

for db in savefordidine keycloak; do
  docker compose exec -T postgres pg_dump -U postgres -Fc "$db" </dev/null > "$PARTIAL/$db.dump"
done

# After the databases: every image they mention is already there
api 'mkdir -p /data/images && cd /data/images && find . -type f -printf "%s %f\n"' </dev/null | LC_ALL=C sort > "$PARTIAL/images.txt"
cut -d' ' -f2 "$PARTIAL/images.txt" | LC_ALL=C sort > "$PARTIAL/names"
find "$STORE" -type f -printf '%f\n' | LC_ALL=C sort > "$PARTIAL/have"
LC_ALL=C comm -23 "$PARTIAL/names" "$PARTIAL/have" > "$PARTIAL/missing"
if [ -s "$PARTIAL/missing" ]; then
  rm -rf "$STORE.new" && mkdir "$STORE.new"
  api 'tar -C /data/images -cf - -T -' < "$PARTIAL/missing" | tar -C "$STORE.new" -xf -
  find "$STORE.new" -type f -exec mv -t "$STORE" {} +
fi
added=$(wc -l < "$PARTIAL/missing")
rm "$PARTIAL/names" "$PARTIAL/have" "$PARTIAL/missing"

(cd "$PARTIAL" && sha256sum savefordidine.dump keycloak.dump images.txt > SHA256SUMS)
mv "$PARTIAL" "$FOLDER/$NAME"

# Older backups, then the images that no remaining backup mentions
find "$FOLDER" -maxdepth 1 -type d -name '20*' | LC_ALL=C sort | head -n "-$KEEP" | while read -r old; do rm -rf "$old"; done
cat "$FOLDER"/20*/images.txt | cut -d' ' -f2 | LC_ALL=C sort -u > "$FOLDER/wanted"
find "$STORE" -type f -printf '%f\n' | LC_ALL=C sort | LC_ALL=C comm -23 - "$FOLDER/wanted" | while read -r name; do rm "$STORE/$name"; done
rm "$FOLDER/wanted"

echo "[backup] $NAME: $(wc -l < "$FOLDER/$NAME/images.txt") image files, $added new"

target=$(sed -n 's/^BACKUP_COPY_TO=//p' .env)
if [ -n "$target" ]; then
  # Nothing is deleted there: a damaged or emptied server must not empty the copy too
  rsync -a --exclude 'partial-*' "$FOLDER/" "$target/"
  echo "[backup] copied to $target"
else
  echo "[backup] WARNING: only on this machine. Set BACKUP_COPY_TO in .env, see README.md" >&2
fi
