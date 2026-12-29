#!/bin/bash
# Called with the pinned server image and named volumes by switch.sh or the disposable CI rehearsal.
set -euo pipefail
cd "$(dirname "$0")"
[[ $# == 3 && $2 =~ ^[a-zA-Z0-9_-]+$ && $3 =~ ^[a-zA-Z0-9_-]+$ && $2 != "$3" ]] || exit 2
image=$1
data=$2
backups=$3
docker volume inspect "$data" >/dev/null
target="/backups/drill-$(date -u +%Y%m%dT%H%M%SZ).db"
opts=(--rm --network none --read-only --cap-drop ALL --security-opt no-new-privileges
      --user 10001:10001 --tmpfs /tmp:rw,nosuid,nodev,size=256m --memory 512m --cpus 0.5)
docker run "${opts[@]}" -v "$data:/data:ro" -v "$backups:/backups" "$image" backup "$target"
echo "Snapshot retained at $target on $backups"
# A fresh, Docker-assigned volume name ensures cleanup can never remove an existing desk.
scratch=$(docker volume create)
trap 'docker volume rm "$scratch" >/dev/null' EXIT
docker run "${opts[@]}" -v "$scratch:/data" -v "$backups:/backups:ro" "$image" restore "$target"
docker run "${opts[@]}" -i -v "$scratch:/data:ro" -v "$backups:/backups:ro" \
    --entrypoint node "$image" --input-type=module - "$target" /data/parallax/desk.db <compare-snapshot.mjs
