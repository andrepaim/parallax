#!/bin/bash
# Exercise the forced command, pin validation and switching without root, network or Docker.
set -euo pipefail
cd "$(dirname "$0")"
tmp=$(mktemp -d)
trap 'rm -rf -- "$tmp"' EXIT
mkdir "$tmp/deploy"
cp release.sh compose.yaml restore-drill.sh compare-snapshot.mjs "$tmp/deploy/"
sed "s|/run/lock/parallax-switch.lock|$tmp/lock|" setup.sh > "$tmp/deploy/setup.sh"
cp release configure.sh "$tmp/deploy/"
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
  https://desk.invalid/api/v1/desk) if [[ $scenario == exposed ]]; then echo 200; else echo 401; fi ;;
  https://desk.invalid/api/v1/health)
    [[ -s live-server ]] || exit 1
    echo '{"ok":true}' ;;
  https://desk.invalid/) echo 'data-api="v1"' ;;
  https://desk.invalid/manifest.webmanifest)
    if [[ ( $scenario == incompatible-rollback || $scenario == unhealthy || $scenario == rollback-snapshot ) && $(cat live-web) == "$web" ]]; then exit 1; fi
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
      '{{.Config.Image}}') if [[ $4 == aaaaaaaaaaaa ]]; then cat live-server; else cat live-web; fi ;;
      *) exit 2 ;;
    esac ;;
  volume)
    if [[ $2 == create ]]; then echo scratch; fi
    if [[ $2 == ls && $scenario == existing ]]; then echo parallax-preview_data; fi ;;
  run)
    if [[ $* == *'--entrypoint node'* && $* == *'readDesk('* ]]; then
      [[ $scenario != incompatible && ( $scenario != incompatible-rollback || $* != *"$old_server"* ) ]] || exit 1
      exit 0
    fi
    if [[ $* == *" --entrypoint sh "* ]]; then cat > config.tar; fi
    if [[ $* == *'before-update-'* && $scenario == snapshot-failure ]]; then exit 1; fi
    if [[ $* == *'before-rollback-'* && $scenario == rollback-snapshot ]]; then exit 1; fi
    if [[ $* == *' restore '* && $scenario == restore-failure ]]; then exit 1; fi ;;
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
      start) echo "$old_server" > live-server ;;
      up)
        if [[ ${!#} == server ]]; then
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
for scenario in invalid stale bad-pin ps-failure missing exposed moved verify restore-failure drill snapshot-failure incompatible incompatible-rollback unhealthy rollback-snapshot web-only update; do
    : > calls
    echo "$old_server" > live-server
    echo "$old_web" > live-web
    rm -f pulled
    op=update
    case $scenario in
        invalid) op=unknown ;;
        drill|verify) op=$scenario ;;
        restore-failure) op=drill ;;
        web-only) echo "$server" > live-server ;;
        missing) : > live-server ;;
    esac
    status=0
    env -u HOME -u XDG_CONFIG_HOME bash -p forced <<< "$op $revision" > log 2>&1 || status=$?
    case $scenario in
        verify|drill|web-only|update) [[ $status == 0 ]] || { cat log; exit 1; } ;;
        *) [[ $status != 0 ]] ;;
    esac
    case $scenario in
        web-only|update)
            [[ $(cat live-server) == "$server" && $(cat live-web) == "$web" ]]
            if [[ $scenario == update ]]; then
                grep -q 'backup /backups/before-update' calls
            elif grep -Eq '^(run .* backup |compose .* stop )' calls; then exit 1; fi ;;
        incompatible)
            grep -q "readDesk(" calls
            if grep -Eq "compose .* (stop|start|up) " calls; then exit 1; fi ;;
        incompatible-rollback)
            [[ ! -s live-server && ! -s live-web ]]
            grep -q 'Automatic rollback blocked' log ;;
        unhealthy|rollback-snapshot|snapshot-failure)
            [[ $(cat live-server) == "$old_server" && $(cat live-web) == "$old_web" ]]
            if [[ $scenario == snapshot-failure ]]; then
                grep -q ' start server' calls
            else
                grep -q 'before-rollback' calls
            fi ;;
        drill|restore-failure)
            grep -q ' restore ' calls
            grep -q 'volume rm scratch' calls
            if grep -q 'compose .* stop ' calls; then exit 1; fi ;;
        *)
            if grep -Eq '^(run |compose .* (stop|start|up) )' calls; then exit 1; fi
            if [[ $scenario == verify ]] && grep -q 'compose .* pull' calls; then exit 1; fi ;;
    esac
    echo "PASS $scenario"
done
mkdir -p config/google
echo fixture > config/google/client.json
echo demo@gmail.com > config/google/owner-email
echo private > config/other
scenario=existing
: > calls
if bash deploy/setup.sh bootstrap desk.invalid "$tmp/config" > log 2>&1; then exit 1; fi
if grep -Eq 'volume create|compose .* (up|pull)|^run ' calls; then exit 1; fi
scenario=fresh
bash deploy/setup.sh bootstrap desk.invalid "$tmp/config"
[[ $(grep -c '^volume create' calls) == 4 ]]
[[ $(tar -tf config.tar) == $'google/client.json\ngoogle/owner-email' ]]
grep -q 'compose .* up ' calls
echo "PASS bootstrap and refuse existing volumes"
