#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
JAVA_HOME="${JAVA_HOME:-/usr/lib/jvm/java-21-openjdk-amd64}"
OUT="${OUT_DIR:-$ROOT/build}"
DIST="${DIST_DIR:-$ROOT/dist}"
CP="${COMPILE_CLASSPATH:-}"
if [ -z "$CP" ]; then
  PAPER="$(find "$HOME/.gradle/caches" -name 'paper-api-1.21.8*.jar' -print -quit)"
  SETTINGS_JAR="${DOMSETTINGS_JAR:-$ROOT/../domsettings/dist/domsettings-0.2.1.jar}"
  "$JAVA_HOME/bin/javap" -classpath "$SETTINGS_JAR" 'net.domcraft.domsettings.api.SettingDefinition$Builder' | grep -q 'booleanGuard' || {
    echo "Guard API required: set DOMSETTINGS_JAR to the newly built domsettings candidate" >&2
    exit 1
  }
  CP="$PAPER:$SETTINGS_JAR"
  for name in adventure-api adventure-key examination-api guava annotations snakeyaml bungeecord-chat; do
    found="$(find /opt/minecraft/libraries -name "$name-*.jar" | sort -V | tail -1)"
    CP="$CP:$found"
  done
fi
mkdir -p "$OUT/classes" "$DIST"
find "$ROOT/src/main/java" -name '*.java' > "$OUT/sources.txt"
"$JAVA_HOME/bin/javac" -encoding UTF-8 --release 21 -cp "$CP" -d "$OUT/classes" @"$OUT/sources.txt"
cp -r "$ROOT/src/main/resources/." "$OUT/classes/"
"$JAVA_HOME/bin/jar" --create --file "$DIST/domitemfilter-0.1.0.jar" -C "$OUT/classes" .
