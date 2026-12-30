#!/bin/bash
# Adds a "SaveForDidine" page to Cockpit, with the disk space used in total and per person. Run as root.
#   bash install.sh                     the backups are in ../../backups, where backup.sh puts them
#   bash install.sh /path/to/backups    they are elsewhere
# Run it again after an update. To remove the page: rm -r /usr/local/share/cockpit/savefordidine
set -euo pipefail
cd "$(dirname "$0")"

[ "$(id -u)" -eq 0 ] || { echo "Run as root: sudo bash install.sh" >&2; exit 1; }
[ -d /usr/share/cockpit ] || { echo "Cockpit is not installed on this server: sudo apt install cockpit" >&2; exit 1; }

page=/usr/local/share/cockpit/savefordidine
install -d -m 755 "$page"
install -m 644 manifest.json index.html usage.css usage.js usage.sh "$page/"
if [ $# -gt 0 ]; then
  [ -d "$1" ] || { echo "No such folder: $1" >&2; exit 1; }
  realpath "$1" > "$page/backups"
else
  rm -f "$page/backups"
fi
echo "Done. Sign in to Cockpit again: the page is under Tools, SaveForDidine."
