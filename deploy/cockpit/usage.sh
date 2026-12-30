#!/bin/bash
# Disk space used by SaveForDidine on this server, as JSON. Run as root, by the page of Cockpit.
set -euo pipefail

container() {
  docker ps -q --filter "label=com.docker.compose.project=savefordidine" --filter "label=com.docker.compose.service=$1" | head -n 1
}
# In bytes; 0 for a folder that does not exist
size() { if [ -d "$1" ]; then du -sb "$1" | cut -f1; else echo 0; fi; }

api=$(container api)
postgres=$(container postgres)
if [ -z "$api" ] || [ -z "$postgres" ]; then
  echo "SaveForDidine is not running" >&2
  exit 1
fi

libraries=$(docker exec "$api" python -m savefordidine.admin usage --json)
databases=$(docker inspect -f '{{range .Mounts}}{{if eq .Destination "/var/lib/postgresql"}}{{.Source}}{{end}}{{end}}' "$postgres")
# install.sh writes the folder of the backups here when it is not the usual one
backups=$(cat "$(dirname "$0")/backups" 2>/dev/null) ||
  backups=$(docker inspect -f '{{index .Config.Labels "com.docker.compose.project.working_dir"}}' "$api")/../backups

printf '{"libraries": %s, "postgres": %s, "backups": %s}\n' "$libraries" "$(size "$databases")" "$(size "$backups")"
