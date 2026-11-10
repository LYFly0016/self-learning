#!/usr/bin/env bash
set -Eeuo pipefail

APP_DIR="/home/joker/linux-server-learning/houseprice"
cd "$APP_DIR"

mapfile -t JARS < <(
  find target -maxdepth 1 -type f -name '*.jar' \
    ! -name '*.original' \
    ! -name '*-sources.jar' \
    ! -name '*-javadoc.jar'
)

if [[ ${#JARS[@]} -ne 1 ]]; then
  echo "错误：预期找到一个可执行 JAR，实际找到 ${#JARS[@]} 个。" >&2
  printf '%s\n' "${JARS[@]}" >&2
  exit 1
fi

exec /usr/bin/java -jar "${JARS[0]}"
