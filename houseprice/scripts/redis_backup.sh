#!/usr/bin/env bash
# Redis RDB 备份脚本。
# 默认备份到 ~/redis-backups，保留最近 14 份；可选上传 OSS。
set -Eeuo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
cd "$PROJECT_DIR"

BACKUP_DIR="${REDIS_BACKUP_DIR:-$HOME/redis-backups}"
RETENTION="${REDIS_BACKUP_RETENTION:-14}"
REDIS_CONTAINER="${REDIS_CONTAINER:-houseprice-redis}"

mkdir -p "$BACKUP_DIR"
chmod 700 "$BACKUP_DIR"

echo "[$(date '+%F %T')] starting Redis BGSAVE"

docker compose exec -T redis redis-cli BGSAVE >/dev/null

for _ in $(seq 1 30); do
    in_progress="$(docker compose exec -T redis sh -c \
        'redis-cli INFO persistence | grep rdb_bgsave_in_progress' \
        | cut -d: -f2 | tr -d '\r')"

    if [[ "$in_progress" == "0" ]]; then
        break
    fi

    sleep 1
done

if [[ "${in_progress:-1}" != "0" ]]; then
    echo "BGSAVE did not finish in time" >&2
    exit 1
fi

timestamp="$(date '+%Y%m%d-%H%M%S')"
destination="$BACKUP_DIR/redis-$timestamp.rdb"

docker cp "$REDIS_CONTAINER:/data/dump.rdb" "$destination"
chmod 600 "$destination"

echo "[$(date '+%F %T')] backup written: $destination"

mapfile -t backups < <(ls -1t "$BACKUP_DIR"/redis-*.rdb 2>/dev/null || true)

if (( ${#backups[@]} > RETENTION )); then
    printf '%s\n' "${backups[@]:RETENTION}" | xargs -r rm -f
fi

if [[ -n "${OSS_BUCKET:-}" ]] && command -v ossutil >/dev/null 2>&1; then
    ossutil cp "$destination" \
        "oss://${OSS_BUCKET}/${OSS_PREFIX:-redis}/$(basename "$destination")" -f
    echo "[$(date '+%F %T')] uploaded to oss://${OSS_BUCKET}/${OSS_PREFIX:-redis}/"
fi

echo "[$(date '+%F %T')] backup complete"
