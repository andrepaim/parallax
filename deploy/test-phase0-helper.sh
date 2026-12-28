#!/bin/bash
# Disposable GitHub runner only. Use a restricted account, not the runner's administrator.
set -euo pipefail
[[ ${GITHUB_ACTIONS:-} == true ]]
helper=/usr/local/sbin/parallax-phase0
bundle=/usr/local/libexec/parallax-phase0
as_user=(sudo -u phase0-ci -- sudo -n)
run=("${as_user[@]}" "$helper")
sudo visudo -c
test "$(stat -c %u:%g:%a "$helper")" = 0:0:755
test "$(sudo stat -c %u:%g:%a "$bundle")" = 0:0:700
test "$(sudo stat -c %u:%g:%a /etc/sudoers.d/parallax-phase0)" = 0:0:440
for action in check usage preview-usage status read search ai web probe load recovery stats top interrupt; do
    "${as_user[@]}" -l "$helper" "$action" >/dev/null
done
for action in build login monid down shell refresh --refresh-image --typescript --typescript-refresh --restore-worker; do
    if "${as_user[@]}" -l "$helper" "$action"; then exit 1; fi
done
if "${as_user[@]}" -l /usr/bin/docker ps; then exit 1; fi
if "${run[@]}" probe /etc/passwd; then exit 1; fi
if "${run[@]}" load another; then exit 1; fi
if sudo "$helper" usage extra; then exit 1; fi
if sudo "$helper" build; then exit 1; fi
# A moved tag cannot change which image the helper runs.
image=$(sudo cat "$bundle/image")
docker tag "$image" parallax-desk:fixture-pin
docker image rm parallax-desk:phase0
trap 'docker tag "$image" parallax-desk:phase0' EXIT
"${run[@]}" check
docker tag "$image" parallax-desk:phase0
trap - EXIT

name=parallax-phase0-run
batch=$(sudo cat "$bundle/batch")
fixture() {
    docker run --rm -d --network none --read-only --name "$name" --label "parallax.phase0.load=$1-$batch" \
        --entrypoint sleep "$image" 90
}
id=$(fixture load)
trap 'docker rm -f "$id" || true' EXIT
"${run[@]}" stats
"${run[@]}" top
if "${run[@]}" interrupt; then exit 1; fi
test "$(docker inspect -f '{{.State.Running}}' "$id")" = true
docker rm -f "$id"
id=$(fixture recovery)
test "$("${run[@]}" interrupt)" = "$id"
trap - EXIT


# Local builds require administrator authentication. Keep the approved sample and run IDs.
sudo /bin/bash deploy/install-phase0.sh --refresh-image
test "$(sudo cat "$bundle/image")" = "$(docker image inspect --format '{{.Id}}' parallax-desk:phase0)"
test "$(sudo cat "$bundle/batch")" = "$batch"
"${run[@]}" check

# No caller-selected source, tag or Docker arguments. Use main even from outside the checkout.
sudo /bin/bash deploy/install-phase0.sh --enable-refresh phase0-ci
if "${as_user[@]}" -l "$helper" refresh other; then exit 1; fi
if "${as_user[@]}" -l /usr/bin/docker build; then exit 1; fi
if sudo "$helper" refresh other; then exit 1; fi
(cd / && "${run[@]}" refresh)
test "$(sudo cat "$bundle/image")" = "$(docker image inspect --format '{{.Id}}' parallax-desk:phase0-candidate)"
test "$(sudo cat "$bundle/batch")" = "$batch"
"${run[@]}" check


# Use the same ledger with separate story runs and return to the exact Kotlin pin.
previous=$(sudo cat "$bundle/image")
sudo /bin/bash deploy/install-phase0.sh --typescript
test "$(sudo cat "$bundle/image")" = "$(docker image inspect --format '{{.Id}}' parallax-server:test)"
test "$(sudo cat "$bundle/batch")" = "$batch"
"${run[@]}" usage
sudo /bin/bash deploy/install-phase0.sh --typescript-refresh
test "$(sudo cat "$bundle/before-typescript")" = "$previous"
test "$(sudo stat -c %u:%g:%a "$bundle/Dockerfile.typescript")" = 0:0:600
(cd / && "${run[@]}" refresh)
image=$(sudo cat "$bundle/image")
docker run --rm --network none --read-only --entrypoint node "$image" -e '
  require("node:assert")(require("node:tls").getCACertificates("system").length > 0)'
"${run[@]}" usage
sudo /bin/bash deploy/install-phase0.sh --restore-worker
sudo test ! -e "$bundle/Dockerfile.typescript"
test "$(sudo cat "$bundle/image")" = "$previous"
"${run[@]}" usage
