#!/bin/bash
# Administrator only. Use the deployed checkout and the running server image.
set -euo pipefail
if ! { [[ $# == 1 && $1 == list ]] || [[ $# == 2 && $1 =~ ^(add|enable|disable)$ && $2 =~ ^[A-Za-z0-9.]+@gmail\.com$ ]]; }; then
    echo "Usage: sudo bash deploy/users.sh list | add|enable|disable EMAIL" >&2
    exit 2
fi
cd "$(dirname "$0")/.."
exec 9>/run/lock/parallax-switch.lock
flock -n 9
PARALLAX_HOST=$(</usr/local/libexec/parallax-deploy/deploy/hostname)
export PARALLAX_HOST
mapfile -t images < deploy/release
export PARALLAX_SERVER=${images[0]} PARALLAX_WEB=${images[1]}
compose() { docker compose --env-file /dev/null -f deploy/compose.yaml "$@"; }
id=$(compose ps -q server)
[[ $id =~ ^[0-9a-f]{12,64}$ && $(docker inspect --format '{{.Config.Image}}' "$id") == "$PARALLAX_SERVER" ]] || {
    echo "Check that the running server matches deploy/release." >&2
    exit 1
}
compose stop -t 60 server
trap 'compose start server' EXIT
compose run --rm --no-deps -T server users "$@"
