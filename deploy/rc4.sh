#!/bin/bash
# Tested pair from https://github.com/andrepaim/parallax/actions/runs/52396663836
set -euo pipefail
[[ $# == 2 ]] || { echo 'Usage: bash deploy/rc4.sh verify|drill|promote|rollback HOST' >&2; exit 2; }
exec /bin/bash "$(dirname "$0")/switch.sh" "$1" "$2" \
  ghcr.io/andrepaim/parallax-server@sha256:78e47f15a0017acb20e029174a89f392a315c2987c6cc9d2724b82166f789f9a \
  ghcr.io/andrepaim/parallax-web@sha256:90ee5a43ad3b6d49c99631888a0b167463889ff6746d204c554b0b400a4375f3
