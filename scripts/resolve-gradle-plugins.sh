#!/usr/bin/env bash
# 只在 Maven 返回 429 时重试插件解析；构建配置错误立即失败，不重复运行测试。
set -euo pipefail

log_file="$(mktemp)"
trap 'rm -f -- "$log_file"' EXIT
for attempt in 1 2 3; do
    if bash gradlew --no-daemon --max-workers=1 \
        "-Dorg.gradle.jvmargs=-Xmx3g -XX:MaxMetaspaceSize=768m" help >"$log_file" 2>&1; then
        cat "$log_file"
        exit 0
    else
        status=$?
    fi
    cat "$log_file"
    if ! grep -Eq 'Received status code 429|HTTP[^[:cntrl:]]*429|status[[:space:]]*429' "$log_file"; then
        exit "$status"
    fi
    if [ "$attempt" -eq 3 ]; then
        exit "$status"
    fi
    echo "Maven 返回 429，等待 $((attempt * 15)) 秒后重试插件解析（最多 3 次）。"
    sleep "$((attempt * 15))"
done
