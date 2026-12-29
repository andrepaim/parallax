#!/bin/bash
# Administrator only. Use a reviewed checkout at the deployed revision.
set -euo pipefail
[[ $# == 3 && $1 =~ ^(bootstrap|configure)$ && $3 == /* ]] || {
    echo 'Usage: bash deploy/setup.sh bootstrap|configure HOST /absolute/config/path' >&2
    exit 2
}
cd "$(dirname "$0")/.."
mapfile -t images < deploy/release
bash deploy/switch.sh verify "$2" "${images[@]}"
export PARALLAX_HOST=$2 PARALLAX_SERVER=${images[0]} PARALLAX_WEB=${images[1]}
compose() { docker compose --env-file /dev/null -f deploy/compose.yaml "$@"; }
exec 9>/run/lock/parallax-switch.lock
flock -n 9
volumes=(parallax-preview_data parallax-preview-google parallax-preview_codex parallax-backups)
if [[ $1 == bootstrap ]]; then
    existing=$(docker volume ls -q)
    for volume in "${volumes[@]}"; do
        if grep -Fxq "$volume" <<< "$existing"; then
            echo "Refusing to initialize an existing volume: $volume" >&2
            exit 1
        fi
    done
    compose pull
    for volume in "${volumes[@]}"; do docker volume create "$volume" >/dev/null; done
else
    for volume in "${volumes[@]}"; do docker volume inspect "$volume" >/dev/null; done
fi
bash deploy/configure.sh "$PARALLAX_SERVER" "$2" parallax-preview-google "$3"
if [[ $1 == bootstrap ]]; then
    compose up -d --wait --wait-timeout 120
else
    compose restart server
fi
