#!/usr/bin/env bash
# Run as the owner of the Google files. Only Docker commands need elevated access.
set -euo pipefail
cd "$(dirname "$0")/.."
host=${1:?Usage: bash deploy/preview.sh HOSTNAME [up|validate|check|monid|login|down]}
[[ $host =~ ^[a-z0-9]([a-z0-9.-]*[a-z0-9])?$ ]] || { echo "Supply a hostname without https:// or a path." >&2; exit 2; }
config=${XDG_CONFIG_HOME:-$HOME/.config}/parallax/google
image=parallax-desk:login-preview

# Probe the local HTTPS listener using the real hostname, SNI and certificate trust.
check() {
    local url="https://$host" code
    local -a probe=(curl --noproxy '*' --resolve "$host:443:127.0.0.1" --max-time 5 -sS)
    "${probe[@]}" -f "$url/sign-in.html" | grep -q 'Sign in with Google' || return 1
    code=$("${probe[@]}" -o /dev/null -w '%{http_code}' "$url/api/desk") || return 1
    [[ $code == 401 ]] || { echo "Expected anonymous HTTP 401, got $code." >&2; return 1; }
    echo "PASS trusted HTTPS and anonymous API rejection at $url"
}

if [[ ${2:-up} == check ]]; then check; exit; fi
elevate=()
if [[ ${2:-up} != validate ]] && ! docker info >/dev/null 2>&1; then elevate=(sudo); fi
# Only the hostname enters Compose. Credentials go through stdin after building.
compose() {
    "${elevate[@]}" env PARALLAX_HOST="$host" docker compose -f deploy/preview.yaml "$@"
}
# Update the running preview's private configuration without rebuilding the image.
install_monid() {
    set +x
    local key
    export -n key
    "${elevate[@]}" docker volume inspect parallax-preview-google >/dev/null
    IFS= read -rsp "Monid API key (hidden): " key
    echo
    key=${key#MONID_API_KEY=}
    if [[ -z $key || $key == *[[:space:]]* || $key == *\"* || $key == *\'* ]]; then
        echo "Expected a single nonempty key without whitespace." >&2
        return 2
    fi
    printf 'MONID_API_KEY=%s\n' "$key" | "${elevate[@]}" docker run --rm -i --network none \
        --read-only --cap-drop ALL --security-opt no-new-privileges --user 10001:10001 \
        -v parallax-preview-google:/config/parallax --entrypoint sh "$image" -ec '
            umask 077
            cd /config/parallax
            test -s google/client.json && test -s google/owner-email || exit 1
            stage=$(mktemp ./.retrieval.XXXXXXXXXX)
            cat > "$stage"
            grep -q "^MONID_API_KEY=." "$stage"
            mv -f "$stage" retrieval.env
        '
    unset key
    echo "Key stored. Restarting the preview. Sign in again after the HTTPS check."
    "${elevate[@]}" docker restart parallax-preview-desk-1
}

# Keep the server and the sign-in helper from refreshing the same credentials.
login_codex() {
    echo "Pausing the web desk during device sign-in. Keep the device code private."
    compose stop desk
    trap 'compose start desk' EXIT
    compose run --rm --no-deps --pull never --name parallax-preview-login codex login --device-auth
    # Verify a new container can read the session before replacing the old desk.
    compose run --rm --no-deps --pull never --name parallax-preview-login codex login status
    compose up -d --no-build --pull never desk
    trap - EXIT
}

wait_for_preview() {
    echo "Waiting for Traefik and the certificate..."
    for ((i=0; i<30; i++)); do
        if check 2>/dev/null; then exit 0; fi
        sleep 3
    done
    compose ps
    check
}

case ${2:-up} in
    down) compose down; exit ;;
    monid) install_monid; wait_for_preview; exit ;;
    up|validate|login) ;;
    *) echo "Use up, validate, check, monid, login or down." >&2; exit 2 ;;
esac

python3 - "$config" "$host" <<'PY'
import json, pathlib, re, sys
directory = pathlib.Path(sys.argv[1])
callback = 'https://' + sys.argv[2] + '/api/v1/auth/google/callback'
owner = (directory/'owner-email').read_text().strip()
client = json.loads((directory/'client.json').read_text()).get('web', {})
if not re.fullmatch(r'[a-zA-Z0-9.]+@gmail\.com', owner):
    sys.exit('Expected one personal Gmail address.')
if not client.get('client_secret') or not client.get('client_id', '').endswith('.apps.googleusercontent.com') or callback not in client.get('redirect_uris', []):
    sys.exit('The Google client must be a web client registered for ' + callback)
PY
compose --profile auth config --quiet
if [[ ${2:-up} == login ]]; then login_codex; wait_for_preview; exit; fi
if [[ ${2:-up} == validate ]]; then echo "PASS owner, Google client, callback and Compose configuration"; exit 0; fi
compose build desk
# Docker initializes the volume from the image's private directory owned by UID 10001.
# Stage files before replacing the previous configuration and mount it read-only in the desk.
tar -C "$config" -cf - owner-email client.json | "${elevate[@]}" docker run --rm -i --network none \
    --read-only --cap-drop ALL --security-opt no-new-privileges --user 10001:10001 \
    -v parallax-preview-google:/config/parallax --entrypoint sh "$image" -ec '
        umask 077
        cd /config/parallax
        mkdir -p google
        cd google
        # The root filesystem, including /tmp, is read-only.
        stage=$(mktemp -d ./.stage.XXXXXXXXXX)
        tar --no-same-owner -xf - -C "$stage" owner-email client.json
        chmod 600 "$stage/owner-email" "$stage/client.json"
        mv "$stage/owner-email" "$stage/client.json" .
        rmdir "$stage"
    '
compose up -d --no-build --force-recreate desk
wait_for_preview
