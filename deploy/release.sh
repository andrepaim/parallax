#!/bin/bash
# Executed by systemd with a clean environment and a reviewed, installed bundle.
set -euo pipefail
cd -P "$(dirname "$0")"
[[ $# == 2 && $1 =~ ^(verify|drill|promote|update)$ && $2 =~ ^[a-f0-9]{40}$ ]] || exit 2
export PARALLAX_REVISION=$2
ref=$(GIT_TERMINAL_PROMPT=0 git ls-remote --exit-code https://github.com/andrepaim/parallax.git refs/heads/main)
[[ ${ref%%[[:space:]]*} == "$2" ]] || { echo 'Run the workflow again on current main.' >&2; exit 1; }
# Fetch data only. Never execute a script or Compose file from the remote repository.
pins=$(curl -fsS --max-time 20 --retry 2 --max-filesize 512 \
    "https://raw.githubusercontent.com/andrepaim/parallax/$2/deploy/release")
mapfile -t images <<< "$pins"
[[ ${#images[@]} == 2 ]] || exit 2
echo "Selected $1 at $2 with $pins"
action=$1
if [[ $action == verify ]]; then action=preflight; fi
exec /bin/bash -p ./switch.sh "$action" "$(<hostname)" "${images[@]}"
