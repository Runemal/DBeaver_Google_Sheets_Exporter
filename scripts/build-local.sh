#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
PLUGIN_DIR="$ROOT_DIR/bundles/com.runemal.dbeaver.googlesheets"
BUILD_DIR="$ROOT_DIR/build"
CLASSES_DIR="$BUILD_DIR/classes"
DIST_DIR="$ROOT_DIR/dist"
DBEAVER_HOME="${DBEAVER_HOME:-/usr/lib/dbeaver}"
PLUGIN_VERSION="0.1.9"

TRANSFER_JAR="$(find "$DBEAVER_HOME/plugins" -maxdepth 1 -name 'org.jkiss.dbeaver.data.transfer_*.jar' | sort | tail -n 1)"
MODEL_JAR="$(find "$DBEAVER_HOME/plugins" -maxdepth 1 -name 'org.jkiss.dbeaver.model_*.jar' | sort | tail -n 1)"

rm -rf "$BUILD_DIR" "$DIST_DIR"
mkdir -p "$CLASSES_DIR" "$DIST_DIR"

javac \
  --release 21 \
  -cp "$TRANSFER_JAR:$MODEL_JAR" \
  -d "$CLASSES_DIR" \
  $(find "$PLUGIN_DIR/src" -name '*.java' | sort)

cp "$PLUGIN_DIR/plugin.xml" "$CLASSES_DIR/plugin.xml"
mkdir -p "$CLASSES_DIR/META-INF" "$CLASSES_DIR/icons"
cp "$PLUGIN_DIR/META-INF/MANIFEST.MF" "$CLASSES_DIR/META-INF/MANIFEST.MF"
sed -i "s/^Bundle-Version:.*/Bundle-Version: ${PLUGIN_VERSION}/" "$CLASSES_DIR/META-INF/MANIFEST.MF"
cp "$PLUGIN_DIR/icons/"*.svg "$CLASSES_DIR/icons/"

jar cfm "$DIST_DIR/com.runemal.dbeaver.googlesheets_${PLUGIN_VERSION}.jar" \
  "$CLASSES_DIR/META-INF/MANIFEST.MF" \
  -C "$CLASSES_DIR" .

echo "$DIST_DIR/com.runemal.dbeaver.googlesheets_${PLUGIN_VERSION}.jar"
