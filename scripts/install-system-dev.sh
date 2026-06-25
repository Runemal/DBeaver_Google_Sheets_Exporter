#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
PLUGIN_ID="com.runemal.dbeaver.googlesheets"
PLUGIN_VERSION="0.1.9"
PLUGIN_JAR="$ROOT_DIR/dist/${PLUGIN_ID}_${PLUGIN_VERSION}.jar"
DBEAVER_HOME="${DBEAVER_HOME:-/usr/lib/dbeaver}"
BUNDLES_INFO="${BUNDLES_INFO:-/etc/dbeaver/bundles.info}"
TARGET_JAR="$DBEAVER_HOME/plugins/${PLUGIN_ID}_${PLUGIN_VERSION}.jar"
BACKUP_FILE="${BUNDLES_INFO}.bak.$(date +%Y%m%d%H%M%S)"

if [[ ! -f "$PLUGIN_JAR" ]]; then
  "$ROOT_DIR/scripts/build-local.sh" >/dev/null
fi

if [[ ! -d "$DBEAVER_HOME/plugins" ]]; then
  echo "DBeaver plugins directory not found: $DBEAVER_HOME/plugins" >&2
  exit 1
fi

if [[ ! -f "$BUNDLES_INFO" ]]; then
  echo "bundles.info not found: $BUNDLES_INFO" >&2
  exit 1
fi

sudo install -m 0644 "$PLUGIN_JAR" "$TARGET_JAR"
sudo cp "$BUNDLES_INFO" "$BACKUP_FILE"

find "$DBEAVER_HOME/plugins" -maxdepth 1 -name "${PLUGIN_ID}_*.jar" ! -name "${PLUGIN_ID}_${PLUGIN_VERSION}.jar" -print0 |
  xargs -0 --no-run-if-empty sudo rm -f

LINE="${PLUGIN_ID},${PLUGIN_VERSION},plugins/${PLUGIN_ID}_${PLUGIN_VERSION}.jar,4,false"
if ! grep -q "^${PLUGIN_ID}," "$BUNDLES_INFO"; then
  printf '%s\n' "$LINE" | sudo tee -a "$BUNDLES_INFO" >/dev/null
else
  sudo sed -i "s|^${PLUGIN_ID},.*|${LINE}|" "$BUNDLES_INFO"
fi

echo "Installed $TARGET_JAR"
echo "Updated $BUNDLES_INFO"
echo "Backup: $BACKUP_FILE"
echo "Restart DBeaver with: dbeaver -clean"
