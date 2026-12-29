#!/bin/bash
# Manual administrator operation, separate from the passwordless Phase 0 helper.
set -euo pipefail
cd "$(dirname "$0")/.."
[[ $# == 4 && $1 =~ ^(verify|drill|promote|rollback)$ ]] || {
    echo "Usage: bash deploy/switch.sh verify|drill|promote|rollback HOST SERVER@sha256:... WEB@sha256:..." >&2
    exit 2
}
[[ $2 =~ ^[a-z0-9][a-z0-9.-]*[a-z0-9]$ && $2 != *..* ]]
for part in server web; do
    ref=$3
    if [[ $part == web ]]; then ref=$4; fi
    [[ $ref =~ ^ghcr.io/andrepaim/parallax-$part@sha256:[0-9a-f]{64}$ ]] || exit 2
done
export PARALLAX_HOST=$2 PARALLAX_SERVER=$3 PARALLAX_WEB=$4
compose() { docker compose --env-file /dev/null -f deploy/compose.yaml "$@"; }
compose config --quiet
if [[ $1 == verify ]]; then exit; fi
exec 9>/run/lock/parallax-switch.lock
flock -n 9
preview=parallax-preview-desk-1
docker inspect --format 'Rollback container {{.Id}} on {{.Image}}' "$preview"
for volume in parallax-preview-google parallax-preview_data parallax-preview_codex; do
    docker volume inspect "$volume" >/dev/null
done
check() {
    for i in {1..30}; do
        if bash deploy/preview.sh "$PARALLAX_HOST" check 2>/dev/null; then return 0; fi
        sleep 2
    done
    return 1
}
snapshot() {
    local target="/backups/$1-$(date -u +%Y%m%dT%H%M%SZ).db"
    docker run --rm --network none --read-only --cap-drop ALL --security-opt no-new-privileges \
        --tmpfs /tmp:rw,nosuid,nodev,size=256m -v parallax-preview_data:/data -v parallax-backups:/backups \
        "$PARALLAX_SERVER" backup "$target" || return 1
    echo "Verified $target on parallax-backups"
}
case $1 in
    drill)
        [[ $(docker inspect --format '{{.State.Running}}' "$preview") == true ]]
        [[ -z $(compose ps -q server web) ]]
        check
        docker pull "$PARALLAX_SERVER"
        bash deploy/restore-drill.sh "$PARALLAX_SERVER" parallax-preview_data parallax-backups
        compose up --no-deps -d --wait --wait-timeout 120 backup
        check
        ;;
    promote)
        [[ $(docker inspect --format '{{.State.Running}}' "$preview") == true ]]
        [[ -z $(compose ps -q server web) ]]
        compose pull
        docker stop -t 60 "$preview"
        # Until this point the reference owns all writes. A failed snapshot leaves the original intact.
        if ! snapshot before-node; then
            docker start "$preview"
            exit 1
        fi
        compose up -d --wait --wait-timeout 90 server
        compose up -d --wait --wait-timeout 90 web backup
        check
        curl -fsS --noproxy '*' --resolve "$PARALLAX_HOST:443:127.0.0.1" --max-time 5 \
            "https://$PARALLAX_HOST/api/v1/health" | grep -q '"ok":true'
        ;;
    rollback)
        [[ $(docker inspect --format '{{.State.Running}}' "$preview") == false ]]
        compose stop -t 60 web server
        snapshot before-rollback
        # Keep latest stories and usage. Never replace the volume with an older snapshot.
        docker start "$preview"
        check
        ;;
esac
