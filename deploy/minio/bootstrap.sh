#!/bin/sh
set -eu
[ "$MINIO_ROOT_USER" != minioadmin ] && [ "$MINIO_ROOT_PASSWORD" != minioadmin ] || exit 1
[ "$MINIO_ACCESS_KEY" != "$MINIO_ROOT_USER" ] || exit 1
for i in $(seq 1 60); do
    if mc alias set storage http://minio:9000 "$MINIO_ROOT_USER" "$MINIO_ROOT_PASSWORD" >/dev/null 2>&1; then
        break
    fi
    sleep 1
done
mc mb --ignore-existing storage/vedu
mc anonymous set none storage/vedu
mc admin policy create storage vedu-files /opt/minio/policy.json
mc admin user add storage "$MINIO_ACCESS_KEY" "$MINIO_SECRET_KEY" >/dev/null
mc admin policy attach storage vedu-files --user "$MINIO_ACCESS_KEY" >/dev/null
