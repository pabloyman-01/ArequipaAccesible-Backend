#!/bin/sh
set -eu

if [ -n "${SUPABASE_DB_CA_B64:-}" ]; then
  umask 077
  printf '%s' "$SUPABASE_DB_CA_B64" | base64 -d > /tmp/supabase-ca.crt
fi

exec java -jar /app/app.jar --server.address=0.0.0.0 "$@"
