#!/usr/bin/env bash
# Only the verified APK leaves the temporary directory.
set -euo pipefail
tag=${1:?Missing release tag}
candidate=${2:?Missing unsigned APK}
out=${3:?Missing output directory}
: "${KEYSTORE_BASE64:?Missing alpha signing keystore}"
: "${KEYSTORE_PASSWORD:?Missing alpha signing password}"
tools="$ANDROID_HOME/build-tools/35.0.0"
expected=b55bae7565f70d9cf04e93e54fabf6cfd7d71f338f3b1334a6519a97bb43b0bd
tools/check-android-release.sh "$tag" "$candidate"
umask 077
temp=$(mktemp -d)
cleanup_signing_files() {
  for file in key.p12 aligned.apk signed.apk signed.apk.idsig; do
    if [[ -f "$temp/$file" ]]; then unlink "$temp/$file"; fi
  done
  rmdir "$temp"
}
trap cleanup_signing_files EXIT
printf '%s' "$KEYSTORE_BASE64" | base64 --decode > "$temp/key.p12"
unset KEYSTORE_BASE64
"$tools/zipalign" -P 16 -f 4 "$candidate" "$temp/aligned.apk"
"$tools/apksigner" sign --ks "$temp/key.p12" --ks-key-alias parallax-alpha \
  --ks-pass env:KEYSTORE_PASSWORD --key-pass env:KEYSTORE_PASSWORD \
  --out "$temp/signed.apk" "$temp/aligned.apk"
unset KEYSTORE_PASSWORD
"$tools/zipalign" -c -P 16 4 "$temp/signed.apk"
cert=$("$tools/apksigner" verify --print-certs "$temp/signed.apk" | sed -n 's/^Signer #[0-9]* certificate SHA-256 digest: //p')
if [[ $cert != "$expected" ]]; then
  echo "Unexpected signing certificate." >&2
  exit 1
fi
mkdir -p "$out"
mv "$temp/signed.apk" "$out/parallax-${tag#android-v}.apk"
echo "Verified signing certificate $cert"
