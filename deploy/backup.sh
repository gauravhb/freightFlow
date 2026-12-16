#!/usr/bin/env bash
# Nightly database backup. Cron: 30 2 * * * /opt/freightflow/deploy/backup.sh
# Keeps 14 days locally; set RCLONE_REMOTE (e.g. r2:freightflow-backups) to copy off the VM.
set -euo pipefail
cd "$(dirname "$0")"
DIR=${BACKUP_DIR:-/var/backups/freightflow}
mkdir -p "$DIR"
FILE="$DIR/freightflow-$(date -u +%Y%m%dT%H%M%SZ).sql.gz"
docker compose exec -T db pg_dump -U freightflow --no-owner freightflow | gzip > "$FILE"
find "$DIR" -name 'freightflow-*.sql.gz' -mtime +14 -delete
if [[ -n "${RCLONE_REMOTE:-}" ]]; then rclone copy "$FILE" "$RCLONE_REMOTE"; fi
echo "Backup written: $FILE"
