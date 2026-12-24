#!/usr/bin/env bash
# Run from the repository root with full tag history.
set -euo pipefail
tag=${1:?Specify the Android release tag}
apk=${2:-}
version=$(sed -n 's/^parallaxVersionName=//p' android/gradle.properties)
code=$(sed -n 's/^parallaxVersionCode=//p' android/gradle.properties)
if [[ ! $version =~ ^(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)(-alpha\.[1-9][0-9]*)?$ || $tag != "android-v$version" || ! $code =~ ^[1-9][0-9]*$ ]]; then
  echo "Expected a stable or alpha tag matching android/gradle.properties and a positive version code." >&2
  exit 1
fi
test -s "docs/releases/$version.md"
git merge-base --is-ancestor HEAD origin/main
for previous in $(git tag --list 'android-v*'); do
  [[ $previous != "$tag" ]] || continue
  old=$(git show "$previous:android/gradle.properties" | sed -n 's/^parallaxVersionCode=//p')
  if [[ ! $old =~ ^[1-9][0-9]*$ ]] || (( old >= code )); then
    echo "Version code $code must exceed the code at $previous." >&2
    exit 1
  fi
done
if [[ -n $apk ]]; then
  manifest=$("$ANDROID_HOME/build-tools/35.0.0/aapt" dump badging "$apk")
  grep -Fq "package: name='dev.parallax.app' versionCode='$code' versionName='$version'" <<< "$manifest"
  if grep -q '^application-debuggable' <<< "$manifest"; then
    echo "Refusing to sign a debuggable APK." >&2
    exit 1
  fi
fi
echo "Validated $tag (version code $code)"
