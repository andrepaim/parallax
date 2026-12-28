#!/bin/bash
# One-time administrator operation from a reviewed checkout. Never grant sudo for this installer.
set -euo pipefail
umask 077
export PATH=/usr/sbin:/usr/bin:/sbin:/bin
[[ $EUID == 0 ]] || { echo "Run via sudo with ten approved links on stdin." >&2; exit 1; }
cd "$(dirname "$0")/.."
helper=/usr/local/sbin/parallax-phase0
bundle=/usr/local/libexec/parallax-phase0
rule=/etc/sudoers.d/parallax-phase0
# Opt in separately. Only the administrator can install or replace host scripts and the build recipe.
if [[ ${1:-} == --enable-refresh ]]; then
    user=${2:-${SUDO_USER:-}}
    [[ $# -le 2 && $user =~ ^[a-z_][a-z0-9_-]*$ && $(id -u "$user") -gt 0 ]] || exit 2
    [[ -f $bundle/image && -x $helper && -f $rule ]] || { echo "Install the helper first." >&2; exit 1; }
    grep -Fqx "$user ALL=(root) NOPASSWD: NOSETENV: $helper check" "$rule" || exit 1
    visudo -c
    policy=$(mktemp /etc/sudoers.d/.phase0-refresh.XXXXXXXXXX)
    trap 'rm -f -- "$policy"' EXIT
    printf '%s ALL=(root) NOPASSWD: NOSETENV: %s refresh\n' "$user" "$helper" > "$policy"
    chmod 0440 "$policy"
    visudo -cf "$policy"
    install -m 0600 desk/Dockerfile "$bundle/Dockerfile"
    install -m 0600 deploy/phase0-refresh "$bundle/refresh"
    install -m 0600 desk/phase0.sh "$bundle/runner"
    install -m 0755 deploy/phase0-helper "$helper"
    mv -T "$policy" "$rule-refresh"
    trap - EXIT
    visudo -c
    echo "Enabled $helper refresh for $user."
    exit 0
fi

# The same restricted commands can temporarily target the Node candidate.
# Keep the exact previous image available to finish the original recovery run.
if [[ $# == 1 && ( $1 == --typescript || $1 == --typescript-refresh || $1 == --restore-worker ) ]]; then
    [[ -f $bundle/image && -f $rule && -x $helper ]] || { echo "Install the helper first." >&2; exit 1; }
    exec 8>"$bundle/refresh.lock"
    flock -n 8
    previous=$(<"$bundle/image")
    [[ $previous =~ ^sha256:[a-f0-9]{64}$ ]]
    if [[ $1 == --typescript-refresh ]]; then
        [[ -f $rule-refresh && -f $bundle/refresh && -f $bundle/Dockerfile ]] || {
            echo "Enable the existing refresh command first." >&2; exit 1;
        }
    fi
    if [[ $1 != --restore-worker ]]; then
        /bin/bash deploy/rehearse.sh
        image=$(docker image inspect --format '{{.Id}}' parallax-server:test)
    else
        image=$(<"$bundle/before-typescript")
    fi
    [[ $image =~ ^sha256:[a-f0-9]{64}$ ]]
    PARALLAX_PHASE0_IMAGE="$image" /bin/bash "$bundle/runner" smoke
    exec 9>"$bundle/load.lock"
    flock -n 9
    [[ -z $(docker ps -q --filter 'name=^/parallax-phase0-run$') ]] || { echo "Wait for the worker to exit." >&2; exit 1; }
    if [[ $1 != --restore-worker && ! -f $bundle/before-typescript ]]; then
        ln "$bundle/image" "$bundle/before-typescript"
        docker tag "$previous" parallax-desk:before-typescript
    fi
    pin=$(mktemp "$bundle/.image.XXXXXXXXXX")
    trap 'rm -f -- "$pin"' EXIT
    printf '%s\n' "$image" > "$pin"
    mv -T "$pin" "$bundle/image"
    trap - EXIT
    if [[ $1 == --typescript-refresh ]]; then
        # Change the existing refresh recipe only by explicit administrator choice.
        install -m 0600 deploy/phase0-refresh "$bundle/refresh.new"
        mv -T "$bundle/refresh.new" "$bundle/refresh"
        install -m 0600 desk/server/Dockerfile "$bundle/Dockerfile.typescript.new"
        mv -T "$bundle/Dockerfile.typescript.new" "$bundle/Dockerfile.typescript"
    elif [[ $1 == --restore-worker ]]; then
        rm -f "$bundle/Dockerfile.typescript"
        rm "$bundle/before-typescript"
    fi
    echo "Phase 0 checks now use $image. Preview unchanged."
    exit 0
fi

# A local build from a reviewed checkout still requires administrator authentication.
build_image() {
    docker build -f desk/Dockerfile -t parallax-desk:phase0 . </dev/null
    image=$(docker image inspect --format '{{.Id}}' parallax-desk:phase0)
    [[ $image =~ ^sha256:[a-f0-9]{64}$ ]] || exit 1
}
if [[ $# == 1 && $1 == --refresh-image ]]; then
    [[ -f $bundle/image && -f $rule && -x $helper ]] || { echo "Install the helper first." >&2; exit 1; }
    [[ ! -f $bundle/Dockerfile.typescript ]] || { echo "Restore the Kotlin worker before a local Kotlin refresh." >&2; exit 1; }
    build_image
    PARALLAX_PHASE0_IMAGE="$image" /bin/bash desk/phase0.sh smoke
    # An active recovery run still needs its original image ID for the interrupt filter.
    active=$(docker ps -q --filter 'name=^/parallax-phase0-run$' --filter label=parallax.phase0.load)
    [[ -z $active ]] || { echo "Finish the active load test before updating." >&2; exit 1; }
    pin=$(mktemp "$bundle/.image.XXXXXXXXXX")
    trap 'rm -f -- "$pin"' EXIT
    printf '%s\n' "$image" > "$pin"
    mv -T "$pin" "$bundle/image"
    trap - EXIT
    echo "Updated the Phase 0 image for future checks."
    exit 0
fi
user=${1:-${SUDO_USER:-}}
[[ $# -le 1 && $user =~ ^[a-z_][a-z0-9_-]*$ && $(id -u "$user") -gt 0 ]] || exit 2
for file in "$helper" "$bundle" "$rule"; do
    if [[ -e $file || -L $file ]]; then echo "Already present: $file" >&2; exit 1; fi
done
visudo -c
for dir in /usr/local/libexec /usr/local/sbin; do
    if [[ ! -d $dir ]]; then install -d -o root -g root -m 0755 "$dir"; fi
    [[ $(stat -c %u "$dir") == 0 && ! -L $dir && -z $(find "$dir" -maxdepth 0 -perm /022) ]] ||
        { echo "Expected a root-owned directory without group or other write access: $dir" >&2; exit 1; }
done
stage=$(mktemp -d /usr/local/libexec/.phase0.XXXXXXXXXX)
policy=$(mktemp /etc/sudoers.d/.phase0.XXXXXXXXXX)
trap 'rm -rf -- "$stage"; rm -f -- "$policy"' EXIT
# The caller opens the file before sudo. Later invocations cannot choose host paths or inputs.
head -c 65537 > "$stage/links"
[[ $(stat -c %s "$stage/links") -le 65536 ]] || exit 2
awk 'NF != 1 || !/^https:\/\/[^[:space:]]+$/ || seen[$0]++ { bad=1 } END { exit (bad || NR != 10) }' "$stage/links" ||
    { echo "Expected ten distinct HTTPS links, one per line." >&2; exit 2; }
printf '%s\n' "${stage##*.}" > "$stage/batch"
install -m 0600 desk/phase0.sh "$stage/runner"
install -m 0755 deploy/phase0-helper "$stage/helper"
for action in check usage preview-usage status read search ai web probe load recovery stats top interrupt; do
    printf '%s ALL=(root) NOPASSWD: NOSETENV: %s %s\n' "$user" "$helper" "$action"
done > "$policy"
chmod 0440 "$policy"
visudo -cf "$policy"
build_image
printf '%s\n' "$image" > "$stage/image"
mv -T "$stage" "$bundle"
trap 'rm -f -- "$policy" "$rule" "$helper"; rm -rf -- "$bundle"' EXIT
mv -T "$bundle/helper" "$helper"
"$helper" check
mv -T "$policy" "$rule"
visudo -c
(cd / && sudo -u "$user" -- sudo -n "$helper" usage)
trap - EXIT
echo "Installed $helper for $user."
