#!/bin/bash
# Shared by the administrator and the installed deployment service.
set -euo pipefail
cd "$(dirname "$0")/.."
[[ $# == 4 && $1 =~ ^(verify|preflight|drill|update)$ ]] || {
    echo "Usage: bash deploy/switch.sh verify|preflight|drill|update HOST SERVER@sha256:... WEB@sha256:..." >&2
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
for volume in parallax-preview-google parallax-preview_data parallax-preview_codex parallax-backups; do
    docker volume inspect "$volume" >/dev/null
done
current_main() {
    [[ -n ${PARALLAX_REVISION:-} ]] || return 0
    local ref
    ref=$(GIT_TERMINAL_PROMPT=0 git ls-remote --exit-code https://github.com/andrepaim/parallax.git refs/heads/main)
    [[ ${ref%%[[:space:]]*} == "$PARALLAX_REVISION" ]] || { echo "main moved. Start a new workflow run." >&2; exit 1; }
}
healthy() {
    local url="https://$PARALLAX_HOST"
    local -a get=(curl -fsS --noproxy '*' --resolve "$PARALLAX_HOST:443:127.0.0.1" --max-time 5)
    "${get[@]}" "$url/sign-in.html" | grep -q 'Sign in with Google' || return 1
    local code
    code=$(curl -sS --noproxy '*' --resolve "$PARALLAX_HOST:443:127.0.0.1" --max-time 5 \
        -o /dev/null -w '%{http_code}' "$url/api/v1/desk") || return 1
    [[ $code == 401 ]] || return 1
    "${get[@]}" "$url/api/v1/health" | grep -q '"ok":true' || return 1
    "${get[@]}" "$url/" | grep -q 'data-api="v1"' || return 1
    "${get[@]}" "$url/manifest.webmanifest" | grep -q '"theme_color"' || return 1
}
check() {
    for i in {1..30}; do
        if healthy; then return 0; fi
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
live_ref() {
    local id
    id=$(compose ps -q "$1") || return 1
    [[ $id =~ ^[0-9a-f]{12,64}$ ]] || return 1
    docker inspect --format '{{.Config.Image}}' "$id"
}
# Use the image's own read-only validator. Never start a writer on an
# incompatible schema, including during automatic rollback after a migration.
compatible() {
    docker run --rm --network none --read-only --cap-drop ALL --security-opt no-new-privileges \
        -v parallax-preview_data:/data:ro --entrypoint node "$1" --input-type=module -e '
            import {validate} from "./dist/src/store.js";
            import {readDesk} from "./dist/src/database.js";
            try { readDesk("/data/parallax/desk.db", validate); }
            catch { console.error("Incompatible or invalid desk. Inspect the snapshot before recovery."); process.exit(1); }
        '
}
start_pair() {
    compose up -d --wait --wait-timeout 90 server || return 1
    compose up -d --wait --wait-timeout 120 web backup || return 1
    [[ $(live_ref server) == "$PARALLAX_SERVER" && $(live_ref web) == "$PARALLAX_WEB" ]] || return 1
    check
}
previous_server=$(live_ref server)
previous_web=$(live_ref web)
valid_pair "$previous_server" "$previous_web"
check
current_main
case $1 in
    preflight)
        echo "PASS installed Compose, release references, volumes and live routes"
        echo "Running $previous_server and $previous_web"
        ;;
    drill)
        bash deploy/restore-drill.sh "$previous_server" parallax-preview_data parallax-backups
        check
        ;;
    update)
        compose pull
        current_main
        [[ $(live_ref server) == "$previous_server" && $(live_ref web) == "$previous_web" ]]
        compatible "$PARALLAX_SERVER"
        # Web-only releases leave the writer and its sessions alone.
        if [[ $previous_server != "$PARALLAX_SERVER" ]]; then
            compose stop -t 60 server
            if ! snapshot before-update; then
                compose start server
                check
                exit 1
            fi
        fi
        if ! start_pair; then
            echo "Update failed. Restoring $previous_server and $previous_web." >&2
            if [[ $previous_server != "$PARALLAX_SERVER" ]]; then
                compose stop -t 60 web server
                snapshot before-rollback || echo "Rollback snapshot failed. Keep the verified pre-update backup." >&2
            fi
            if ! compatible "$previous_server"; then
                echo "Automatic rollback blocked. Keep the current volume and verified snapshots." >&2
                exit 1
            fi
            export PARALLAX_SERVER=$previous_server PARALLAX_WEB=$previous_web
            start_pair
            exit 1
        fi
        ;;
esac
