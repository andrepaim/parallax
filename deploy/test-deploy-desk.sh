#!/bin/bash
# Exercise the forced command, pin validation and switching without root, network or Docker.
set -euo pipefail
cd "$(dirname "$0")"
tmp=$(mktemp -d)
trap 'rm -rf -- "$tmp"' EXIT
mkdir "$tmp/deploy"
cp release.sh preview.sh compose.yaml restore-drill.sh compare-snapshot.mjs "$tmp/deploy/"
sed "s|/run/lock/parallax-switch.lock|$tmp/lock|" switch.sh > "$tmp/deploy/switch.sh"
sed "s|/usr/bin/systemd-run|systemd-run|;s|/usr/local/libexec/parallax-deploy|$tmp|" deploy-desk > "$tmp/forced"
cd "$tmp"
echo desk.invalid > deploy/hostname
export PATH="$tmp:$PATH" state="$tmp"
export revision=0123456789012345678901234567890123456789
export server=ghcr.io/andrepaim/parallax-server@sha256:$(printf '1%.0s' {1..64})
export web=ghcr.io/andrepaim/parallax-web@sha256:$(printf '2%.0s' {1..64})
export old_server=${server%:*}:$(printf '3%.0s' {1..64})
export old_web=${web%:*}:$(printf '4%.0s' {1..64})
cat >systemd-run <<'STUB'
#!/bin/bash
while [[ $1 == --* ]]; do shift; done
exec "$@"
STUB
cat >git <<'STUB'
#!/bin/bash
if [[ $scenario == stale || ( $scenario == moved && -f $state/pulled ) ]]; then exit 1; fi
echo "$revision refs/heads/main"
STUB
cat >curl <<'STUB'
#!/bin/bash
cd "$state"
case "${!#}" in
  https://raw.githubusercontent.com/andrepaim/parallax/"$revision"/deploy/release)
    if [[ $scenario == bad-pin ]]; then echo "${server/ghcr.io/ghcrXio}"; else echo "$server"; fi
    echo "$web" ;;
  https://desk.invalid/sign-in.html) echo 'Sign in with Google' ;;
  https://desk.invalid/api/desk) echo 401 ;;
  https://desk.invalid/api/v1/health)
    [[ $(cat preview) == false && -s live-server ]] || exit 1
    echo '{"ok":true}' ;;
  https://desk.invalid/) echo 'data-api="v1"' ;;
  https://desk.invalid/manifest.webmanifest)
    if [[ $scenario == *unhealthy && $(cat live-web) == "$web" ]]; then exit 1; fi
    echo '{"theme_color":"#17181c"}' ;;
  *) exit 2 ;;
esac
STUB
cat >docker <<'STUB'
#!/bin/bash
set -eu
cd "$state"
echo "$*" >> calls
case $1 in
  inspect)
    case $3 in
      '{{.State.Running}}') cat preview ;;
      '{{.Config.Image}}') if [[ $4 == aaaaaaaaaaaa ]]; then cat live-server; else cat live-web; fi ;;
      'Rollback container '*) ;;
      *) exit 2 ;;
    esac ;;
  volume) if [[ $2 == create ]]; then echo scratch; fi ;;
  run)
    if [[ $* == *'before-node-'* && $scenario == snapshot-failure ]]; then exit 1; fi
    if [[ $* == *' restore '* && $scenario == restore-failure ]]; then exit 1; fi ;;
  stop) echo false > preview ;;
  start) [[ ! -s live-server ]]; echo true > preview ;;
  compose)
    shift 5
    case $1 in
      config) ;;
      ps)
        [[ $scenario != ps-failure ]] || exit 1
        if [[ $3 == server && -s live-server ]]; then echo aaaaaaaaaaaa; fi
        if [[ ${!#} == web && -s live-web ]]; then echo bbbbbbbbbbbb; fi ;;
      pull) touch pulled ;;
      stop) : > live-server; if [[ $* == *web* ]]; then : > live-web; fi ;;
      up)
        if [[ ${!#} == server ]]; then
          [[ $(cat preview) == false ]]
          echo "$PARALLAX_SERVER" > live-server
        elif [[ $* == *'web backup' ]]; then
          echo "$PARALLAX_WEB" > live-web
        fi ;;
      *) exit 2 ;;
    esac ;;
  *) exit 2 ;;
esac
STUB
printf '#!/bin/bash\nexit 0\n' > sleep
chmod +x docker curl git sleep systemd-run
export scenario
for scenario in invalid stale bad-pin ps-failure busy moved verify restore-failure drill snapshot-failure unhealthy promote update-on-preview update-unhealthy update; do
    echo true > preview
    : > calls
    : > live-web
    : > live-server
    rm -f pulled
    op=promote
    case $scenario in
        invalid) op=rollback ;;
        drill|verify) op=$scenario ;;
        busy) echo "$old_server" > live-server ;;
        update-on-preview) op=update ;;
        update*)
            op=update
            echo false > preview
            echo "$old_server" > live-server
            echo "$old_web" > live-web ;;
    esac
    status=0
    env -u HOME -u XDG_CONFIG_HOME bash -p forced <<< "$op $revision" > log 2>&1 || status=$?
    case $scenario in
        verify|drill|promote|update) [[ $status == 0 ]] || { cat log; exit 1; } ;;
        *) [[ $status != 0 ]] ;;
    esac
    case $scenario in
        promote|update)
            [[ $(cat preview) == false && $(cat live-server) == "$server" && $(cat live-web) == "$web" ]]
            grep -q 'backup /backups/before-' calls ;;
        update-unhealthy)
            [[ $(cat preview) == false && $(cat live-server) == "$old_server" && $(cat live-web) == "$old_web" ]]
            grep -q 'before-rollback' calls ;;
        snapshot-failure|unhealthy)
            [[ $(cat preview) == true && ! -s live-server ]]
            grep -q '^start ' calls
            if [[ $scenario == unhealthy ]]; then grep -q 'before-rollback' calls; fi ;;
        drill)
            grep -q ' restore ' calls
            grep -q 'up --no-deps .* backup' calls
            if grep -q '^stop ' calls; then exit 1; fi ;;
        *)
            if grep -Eq '^(stop |start |compose .* up )' calls; then exit 1; fi
            if [[ $scenario == verify ]]; then
                if grep -Eq '^(run |compose .* pull)' calls; then exit 1; fi
            fi ;;
    esac
    echo "PASS $scenario"
done
