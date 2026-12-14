#!/usr/bin/env bash
set -euo pipefail

# Backup nocturno incremental de SQLite + fotos hacia Cloudflare R2 usando rclone.
PROJECT_DIR="${PROJECT_DIR:-/home/ubuntu/juntos}"
HOST_DATA_DIR="${HOST_DATA_DIR:-$PROJECT_DIR/data}"

# Cargar variables de .env si existe (sin sobreescribir HOST_DATA_DIR)
if [ -f "$PROJECT_DIR/.env" ]; then
  set -a
  # shellcheck disable=SC1091
  source "$PROJECT_DIR/.env"
  set +a
fi

R2_BUCKET="${R2_BUCKET:-juntos-backup}"
RCLONE_REMOTE="${RCLONE_REMOTE:-r2}"

# Configurar remoto r2 dinámicamente desde .env si están definidas las claves
if [ -n "${R2_ACCESS_KEY_ID:-}" ] && [ -n "${R2_SECRET_ACCESS_KEY:-}" ] && [ -n "${R2_ENDPOINT:-}" ]; then
  export RCLONE_CONFIG_R2_TYPE="s3"
  export RCLONE_CONFIG_R2_PROVIDER="Cloudflare"
  export RCLONE_CONFIG_R2_ACCESS_KEY_ID="$R2_ACCESS_KEY_ID"
  export RCLONE_CONFIG_R2_SECRET_ACCESS_KEY="$R2_SECRET_ACCESS_KEY"
  export RCLONE_CONFIG_R2_ENDPOINT="$R2_ENDPOINT"
  export RCLONE_CONFIG_R2_ACL="private"
fi

TMP_DB="/tmp/juntos_backup_$(date +%Y%m%d_%H%M%S).db"
cleanup() {
  rm -f "$TMP_DB"
}
trap cleanup EXIT

if [ ! -f "$HOST_DATA_DIR/juntos.db" ]; then
  echo "No se encontró $HOST_DATA_DIR/juntos.db" >&2
  exit 1
fi

# Snapshot consistente de SQLite sin bloquear escrituras
python3 - "$HOST_DATA_DIR/juntos.db" "$TMP_DB" <<'PY'
import sqlite3, sys
src = sqlite3.connect(sys.argv[1])
dst = sqlite3.connect(sys.argv[2])
with dst:
    src.backup(dst)
dst.close()
src.close()
PY

rclone copyto --s3-no-check-bucket "$TMP_DB" "${RCLONE_REMOTE}:${R2_BUCKET}/db/juntos.db"
rclone copyto --s3-no-check-bucket "$TMP_DB" "${RCLONE_REMOTE}:${R2_BUCKET}/db/history/juntos_$(date +%Y%m%d).db"
if [ -d "$HOST_DATA_DIR/media" ] && [ -n "$(ls -A "$HOST_DATA_DIR/media" 2>/dev/null)" ]; then
  rclone copy --s3-no-check-bucket "$HOST_DATA_DIR/media" "${RCLONE_REMOTE}:${R2_BUCKET}/media" --fast-list
fi
echo "Backup completado: $(date -Is)"
