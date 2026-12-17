#!/usr/bin/env bash
# TownActivityBonus のビルド（Gradle 不使用。サーバー API に対して直接コンパイルする）
#
# 使い方:
#   bash build.sh
#
# 出力:
#   dist/TownActivityBonus-<version>.jar   （version は src/main/resources/plugin.yml から読む）
#
# 依存（どちらも compileOnly。jar には入れない）:
#   - サーバー API  … 既定は開発サーバーの purpur-api。SERVER_API で差し替えられる
#   - Towny 0.103.2.0 … TOWNY_JAR で差し替えられる
#
# ビルドの最後に計算部分の自己検査（SelfCheck）を走らせる。失敗したら jar を作らない。
set -e

ROOT="$(cd "$(dirname "$0")" && pwd)"
MODULE="$ROOT/townactivitybonus"
SRC="$MODULE/src/main/java"
RES="$MODULE/src/main/resources"
OUT="$ROOT/build"
DIST="$ROOT/dist"

JAVA_HOME="${JAVA_HOME:-/usr/lib/jvm/java-21-openjdk-amd64}"
JAVAC="$JAVA_HOME/bin/javac"
JAR_BIN="$JAVA_HOME/bin/jar"
JAVA_BIN="$JAVA_HOME/bin/java"

SERVER_API="${SERVER_API:-/opt/minecraft/libraries/org/purpurmc/purpur/purpur-api/1.21.8-R0.1-SNAPSHOT/purpur-api-1.21.8-R0.1-SNAPSHOT.jar}"

# Towny の jar は再配布しないのでリポジトリには入っていない。
# TOWNY_JAR で直接指すか、下のどれかに Towny-*.jar を置く（または symlink する）。
if [ -z "${TOWNY_JAR:-}" ]; then
  for d in "$ROOT/libs" "$LIBS_DIR" /opt/minecraft/plugins; do
    [ -n "$d" ] || continue
    f="$(find "$d" -maxdepth 1 -iname 'Towny-*.jar' 2>/dev/null | sort -V | tail -1)"
    [ -n "$f" ] && { TOWNY_JAR="$f"; break; }
  done
fi
[ -n "${TOWNY_JAR:-}" ] || {
  echo "Towny の jar が見つかりません。TOWNY_JAR=<path> を指定するか libs/ に置いてください" >&2
  exit 1
}

for f in "$JAVAC" "$JAR_BIN" "$SERVER_API" "$TOWNY_JAR"; do
  [ -e "$f" ] || { echo "見つかりません: $f" >&2; exit 1; }
done

# plugin.yml が CRLF で保存されていると version に \r が混ざり、
# ls には見えるのに開けない jar ができる。tr で必ず落とす。
VERSION="$(grep -E '^version:' "$RES/plugin.yml" | head -1 | tr -d '\r' | awk '{print $2}' | tr -d "'\"")"
[ -n "$VERSION" ] || { echo "plugin.yml から version を読めませんでした" >&2; exit 1; }

CP="$SERVER_API:$TOWNY_JAR"

# purpur-api は jar 単体では閉じていない。JavaPlugin / CommandSender の継承元をたどるのに
# 下のものが要る。無いと「cannot access Namespaced / Audience / BaseComponent」で落ちる。
#   guava              … Material 等の型注釈（Multimap not found）
#   adventure-api/key  … CommandSender が実装している Audience / Namespaced
#   bungeecord-chat    … 非推奨の sendMessage(BaseComponent) の署名
LIBROOT="${LIBROOT:-/opt/minecraft/libraries}"
add_newest() {
  local j
  j="$(find "$LIBROOT" "$HOME/.gradle/caches" -iname "$1" 2>/dev/null | sort -V | tail -1)"
  [ -n "$j" ] || { echo "依存が見つかりません: $1" >&2; exit 1; }
  CP="$CP:$j"
}
add_newest 'guava-*-jre.jar'
add_newest 'adventure-api-*.jar'
add_newest 'adventure-key-*.jar'
add_newest 'bungeecord-chat-*.jar'

rm -rf "$OUT"
mkdir -p "$OUT/classes" "$DIST"

echo "== version: $VERSION"
echo "== compile: $SRC"
find "$SRC" -name '*.java' > "$OUT/sources.txt"
"$JAVAC" -nowarn -encoding UTF-8 --release 21 -cp "$CP" -d "$OUT/classes" @"$OUT/sources.txt"

# --- 自己検査（Bukkit も Towny も要らない部分だけ） --------------------------
echo "== selftest"
"$JAVA_BIN" -cp "$OUT/classes" net.domcraft.townbonus.SelfCheck

# --- パッケージング ----------------------------------------------------------
cp -r "$RES/." "$OUT/classes/"
JAR="$DIST/TownActivityBonus-$VERSION.jar"
rm -f "$JAR"
(cd "$OUT/classes" && "$JAR_BIN" --create --file "$JAR" .)

echo "== built: $JAR"
echo "OK"
