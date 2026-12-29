#!/bin/bash
# Shared by the administrator and the installed deployment service.
set -euo pipefail
cd "$(dirname "$0")/.."
[[ $# == 4 && $1 =~ ^(verify|preflight|drill|promote|update|rollback)$ ]] || {
    echo "Usage: bash deploy/switch.sh verify|preflight|drill|promote|update|rollback HOST SERVER@sha256:... WEB@sha256:..." >&2
    exit 2
}
[[ $2 =~ ^[a-z0-9][a-z0-9.-]*[a-z0-9]$ && $2 != *..* ]]
valid_pair() {
    [[ $1 =~ ^ghcr\.io/andrepaim/parallax-server@sha256:[0-9a-f]{64}$ &&
       $2 =~ ^ghcr\.io/andrepaim/parallax-web@sha256:[0-9a-f]{64}$ ]]
}
valid_pair "$3" "$4" || exit 2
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
current_main() {
    [[ -n ${PARALLAX_REVISION:-} ]] || return 0
    local ref
    ref=$(GIT_TERMINAL_PROMPT=0 git ls-remote --exit-code https://github.com/andrepaim/parallax.git refs/heads/main)
    [[ ${ref%%[[:space:]]*} == "$PARALLAX_REVISION" ]] || { echo "main moved. Start a new workflow run." >&2; exit 1; }
}
check_split() {
    local url="https://$PARALLAX_HOST"
    local -a get=(curl -fsS --noproxy '*' --resolve "$PARALLAX_HOST:443:127.0.0.1" --max-time 5)
    "${get[@]}" "$url/api/v1/health" | grep -q '"ok":true' || return 1
    "${get[@]}" "$url/" | grep -q 'data-api="v1"' || return 1
    "${get[@]}" "$url/manifest.webmanifest" | grep -q '"theme_color"' || return 1
}
check() {
    for i in {1..30}; do
        if bash deploy/preview.sh "$PARALLAX_HOST" check 2>/dev/null; then
            if [[ ${1:-} != split ]] || check_split; then return 0; fi
        fi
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
preview_state() {
    local running
    running=$(docker inspect --format '{{.State.Running}}' "$preview") || return 1
    [[ $running == "$1" ]]
}
# Never mistake a Docker failure for an empty service list.
require_preview() {
    local active
    preview_state true
    active=$(compose ps -q server web)
    [[ -z $active ]]
}
live_ref() {
    local id
    id=$(compose ps -q "$1") || return 1
    [[ $id =~ ^[0-9a-f]{12,64}$ ]] || return 1
    docker inspect --format '{{.Config.Image}}' "$id"
}
start_split() {
    preview_state false || return 1
    compose up -d --wait --wait-timeout 90 server || return 1
    compose up -d --wait --wait-timeout 120 web backup || return 1
    [[ $(live_ref server) == "$PARALLAX_SERVER" && $(live_ref web) == "$PARALLAX_WEB" ]] || return 1
    check split
}
restore_preview() {
    preview_state false
    compose stop -t 60 web server
    snapshot before-rollback
    docker start "$preview"
    check
}
drill() {
    bash deploy/restore-drill.sh "$PARALLAX_SERVER" parallax-preview_data parallax-backups
    compose up --no-deps -d --wait --wait-timeout 120 backup
    check
}
case $1 in
    preflight)
        if preview_state true; then
            require_preview
            check
        else
            preview_state false
            check split
        fi
        current_main
        echo 'PASS installed Compose, release references, volumes and live routes'
        ;;
    drill|promote)
        require_preview
        check
        compose pull
        current_main
        drill
        if [[ $1 == drill ]]; then exit; fi
        current_main
        require_preview
        docker stop -t 60 "$preview"
        if ! snapshot before-node; then
            docker start "$preview"
            check
            exit 1
        fi
        if ! start_split; then
            echo 'Promotion failed. Stopping the candidate before returning to Kotlin.' >&2
            restore_preview
            exit 1
        fi
        ;;
    update)
        preview_state false
        previous_server=$(live_ref server)
        previous_web=$(live_ref web)
        valid_pair "$previous_server" "$previous_web"
        check split
        compose pull
        current_main
        preview_state false
        [[ $(live_ref server) == "$previous_server" && $(live_ref web) == "$previous_web" ]]
        # Web-only releases leave the writer and its sessions alone.
        if [[ $previous_server != "$PARALLAX_SERVER" ]]; then
            compose stop -t 60 server
            if ! snapshot before-update; then
                compose start server
                check split
                exit 1
            fi
        fi
        if ! start_split; then
            echo "Update failed. Restoring $previous_server and $previous_web." >&2
            if [[ $previous_server != "$PARALLAX_SERVER" ]]; then
                compose stop -t 60 web server
                snapshot before-rollback
            fi
            export PARALLAX_SERVER=$previous_server PARALLAX_WEB=$previous_web
            start_split
            exit 1
        fi
        ;;
    rollback)
        restore_preview
        ;;
esac
