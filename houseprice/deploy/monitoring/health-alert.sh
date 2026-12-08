#!/usr/bin/env bash
# Cloudfly 站点轻量健康检查 / 告警脚本。
# 检查项：容器健康、公网 HTTPS、磁盘、内存。
# 告警只在状态变化时发送，避免每分钟重复轰炸。
set -Eeuo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_DIR="$(cd "$SCRIPT_DIR/../.." && pwd)"
cd "$PROJECT_DIR"

ALERT_WEBHOOK="${ALERT_WEBHOOK:-}"
DISK_THRESHOLD="${DISK_THRESHOLD:-80}"
MEM_THRESHOLD="${MEM_THRESHOLD:-85}"
STATE_FILE="${ALERT_STATE_FILE:-/tmp/cloudfly-health-state}"

notify() {
    local message="$1"

    echo "$message"

    if [[ -z "$ALERT_WEBHOOK" ]]; then
        return 0
    fi

    local payload
    payload="$(jq -n --arg content "$message" \
        '{msgtype:"text", text:{content:$content}}')"

    curl -fsS --max-time 5 \
        -H 'Content-Type: application/json' \
        -d "$payload" \
        "$ALERT_WEBHOOK" >/dev/null \
        || echo "webhook notification failed" >&2
}

problems=()

for service in app app2 app3 redis; do
    container_id="$(docker compose ps -q "$service" 2>/dev/null || true)"

    if [[ -z "$container_id" ]]; then
        problems+=("$service: not running")
        continue
    fi

    status="$(docker inspect -f \
        '{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}}' \
        "$container_id" 2>/dev/null || echo unknown)"

    if [[ "$status" != "healthy" && "$status" != "running" ]]; then
        problems+=("$service: $status")
    fi
done

# 学习站是独立 compose 项目，用容器名单独检查。
site_status="$(docker inspect -f \
    '{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}}' \
    cloudfly-site 2>/dev/null || echo missing)"

if [[ "$site_status" != "healthy" && "$site_status" != "running" ]]; then
    problems+=("site: $site_status")
fi

http_code="$(curl -ks -o /dev/null -w '%{http_code}' \
    --max-time 5 https://127.0.0.1/ 2>/dev/null || true)"

if [[ "$http_code" != "200" ]]; then
    problems+=("public HTTPS: HTTP ${http_code:-000}")
fi

disk_usage="$(df -P / | awk 'NR==2 {gsub("%","",$5); print $5}')"

if [[ -n "$disk_usage" && "$disk_usage" -ge "$DISK_THRESHOLD" ]]; then
    problems+=("disk: ${disk_usage}% >= ${DISK_THRESHOLD}%")
fi

memory_usage="$(free | awk '/Mem:/ {printf "%.0f", $3/$2*100}')"

if [[ -n "$memory_usage" && "$memory_usage" -ge "$MEM_THRESHOLD" ]]; then
    problems+=("memory: ${memory_usage}% >= ${MEM_THRESHOLD}%")
fi

timestamp="$(date '+%F %T')"
previous_state="$(cat "$STATE_FILE" 2>/dev/null || echo unknown)"

if [[ ${#problems[@]} -eq 0 ]]; then
    state="ok"
    message="[Cloudfly] 健康检查正常 · $timestamp"
else
    state="problem"
    message="[Cloudfly] 健康检查异常 · $timestamp"

    for problem in "${problems[@]}"; do
        message+=$'\n'"- $problem"
    done
fi

if [[ "$state" == "problem" && "$previous_state" != "problem" ]]; then
    notify "$message"
elif [[ "$state" == "ok" && "$previous_state" == "problem" ]]; then
    notify "[Cloudfly] 已恢复 · $timestamp"
elif [[ "$state" == "ok" ]]; then
    echo "[Cloudfly] healthy · $timestamp"
fi

printf '%s' "$state" > "$STATE_FILE"

exit 0
