#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
cache="${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1"
classes="../../android/app/build/tmp/kotlin-classes/debug"
test -f "$classes/dev/parallax/app/discovery/ArticleText.class" || {
  echo 'Run :app:compileDebugKotlin in android first' >&2
  exit 1
}
for path in com.google.code.gson/gson/2.11.0 org.jsoup/jsoup/1.18.3 org.json/json/20240303 \
    org.jetbrains.kotlin/kotlin-stdlib/2.1.20 com.squareup.okio/okio-jvm/3.6.0 \
    com.squareup.okhttp3/okhttp/4.12.0 org.jetbrains.kotlinx/kotlinx-coroutines-core-jvm/1.10.1; do
  jar=$(find "$cache/$path" -name '*.jar' ! -name '*-sources.jar' ! -name '*-javadoc.jar' -print -quit)
  test -n "$jar" || exit 1
  classes="$classes:$jar"
done
unset MONID_API_KEY
exec "${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$classes" Reader.java "$@"
