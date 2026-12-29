#!/bin/bash
# Exercise the installed command without a Docker socket, SSH keys or network.
set -euo pipefail
cd "$(dirname "$0")"
tmp=$(mktemp -d)
trap 'rm -rf -- "$tmp"' EXIT
sed 's|/run/lock/parallax-switch.lock|./switch.lock|' deploy-preview > "$tmp/deploy-preview"
cp preview.sh preview.yaml "$tmp"
cd "$tmp"
echo desk.invalid > hostname
echo 'approved build' > Dockerfile
export PATH="$tmp:$PATH"
export sha=0123456789012345678901234567890123456789
cat > git <<'EOF'
#!/bin/bash
if [[ $scenario == moved && -f built ]]; then echo other; else echo "$sha refs/heads/main"; fi
EOF
cat > docker <<'EOF'
#!/bin/bash
set -eu
echo "$*" >> calls
case "$1" in
    inspect)
        case "$3" in
            '{{.State.Running}}') if [[ $scenario == stopped ]]; then echo false; else echo true; fi ;;
            '{{.Image}}') cat running ;;
            '{{.State.Running}} {{.Image}}') echo "true $(cat running)" ;;
            *) exit 2 ;;
        esac ;;
    build)
        [[ $scenario != build-failure && $* == *"parallax.git#$sha" ]]
        grep -qx 'approved build'
        touch built ;;
    tag)
        if [[ $3 == parallax-desk:login-preview ]]; then echo "$2" > target; fi ;;
    image) cat target ;;
    compose)
        [[ $PARALLAX_HOST == desk.invalid && $* == *'--no-build --pull never --no-deps --force-recreate desk' ]]
        cp target running ;;
    *) exit 2 ;;
esac
EOF
cat > curl <<'EOF'
#!/bin/bash
cd "$(dirname "$0")"
if [[ $scenario == unhealthy && $(cat running) != previous ]]; then exit 1; fi
case "${!#}" in
    https://desk.invalid/sign-in.html) echo 'Sign in with Google' ;;
    https://desk.invalid/api/desk) echo 401 ;;
    *) exit 2 ;;
esac
EOF
printf '#!/bin/bash\nexit 0\n' > sleep
chmod +x git docker curl sleep

export scenario
for scenario in invalid stale stopped build-failure moved unhealthy success; do
    echo previous > running
    : > calls
    rm -f built target
    revision=$sha
    if [[ $scenario == invalid ]]; then revision=main; fi
    if [[ $scenario == stale ]]; then revision=${sha//1/2}; fi
    status=0
    bash -p deploy-preview <<< "$revision" > log 2>&1 || status=$?
    if [[ $scenario == success ]]; then
        [[ $status == 0 && $(cat running) == parallax-desk:pending ]]
        grep -q "Deployed $sha" log
    else
        [[ $status != 0 && $(cat running) == previous ]]
        if [[ $scenario == unhealthy ]]; then
            grep -q 'Previous image restored' log
            [[ $(grep -c '^compose ' calls) == 2 ]]
        else
            if grep -Eq '^(tag|compose) ' calls; then exit 1; fi
        fi
    fi
    echo "PASS $scenario"
done
