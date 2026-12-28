#!/usr/bin/env bash
# Run at the repository root. No account or network is needed by the check container.
set -euo pipefail
cd "$(dirname "$0")/.."
image=parallax-desk:phase0
opts=(--read-only --cap-drop=ALL --security-opt=no-new-privileges
      --tmpfs /tmp:rw,exec,nosuid,nodev,size=256m,mode=1777 --pids-limit=256)
if [[ ${1:-} == check ]]; then
  docker build -f desk/Dockerfile -t "$image" .
  docker run --rm "${opts[@]}" --network none --tmpfs /codex:uid=10001,gid=10001,mode=0700 --tmpfs /data:uid=10001,gid=10001,mode=0700 "$image" phase0 check
  exit
fi
echo "Expected check" >&2
exit 2
