#!/bin/sh
# TASK-022 · Khởi động backend trong container.
# - Railway cấp cổng qua PORT; ứng dụng đọc SERVER_PORT.
# - FIREBASE_SERVICE_ACCOUNT_B64 (khoá service account, base64) ⇒ ghi ra file chỉ user chạy app đọc được rồi trỏ
#   FIREBASE_CONFIG_PATH vào đó. Không in nội dung khoá; không bật set -x.
set -eu

export SERVER_PORT="${SERVER_PORT:-${PORT:-8080}}"

if [ -n "${FIREBASE_SERVICE_ACCOUNT_B64:-}" ]; then
    dir="$(mktemp -d)"
    chmod 700 "$dir"
    umask 077
    if ! printf '%s' "$FIREBASE_SERVICE_ACCOUNT_B64" | base64 -d > "$dir/firebase-service-account.json" 2>/dev/null; then
        echo "FIREBASE_SERVICE_ACCOUNT_B64 is not valid base64" >&2
        exit 1
    fi
    export FIREBASE_CONFIG_PATH="file:$dir/firebase-service-account.json"
    unset FIREBASE_SERVICE_ACCOUNT_B64
fi

exec java -XX:MaxRAMPercentage=75 -jar /app/app.jar "$@"
