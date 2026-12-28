#!/usr/bin/env bash
# Live commands share a single ledger and one CLI sign-in. Never mount the PC desk here.
set -euo pipefail
image=${PARALLAX_PHASE0_IMAGE:-parallax-desk:phase0}
opts=(--pull=never --user 10001:10001 --read-only --cap-drop=ALL --security-opt=no-new-privileges
      --tmpfs "/tmp:rw,exec,nosuid,nodev,size=256m,mode=1777" --pids-limit=256 --cpus=1.5 --memory=3g)
scratch=uid=10001,gid=10001,mode=0700
name=parallax-phase0-run
run=(docker run --rm --name "$name" "${opts[@]}" -v parallax-phase0-data:/data)
config=parallax-phase0-config:/config/parallax
auth=parallax-phase0-codex:/codex
case ${1:-} in
  check|smoke)
    if [[ $1 == check ]]; then
      cd "$(dirname "$0")/.."
      docker build -f desk/Dockerfile -t "$image" .
    fi
    docker run --rm --name parallax-phase0-smoke "${opts[@]}" --network none --tmpfs "/codex:$scratch" --tmpfs "/data:$scratch" "$image" phase0 check
    ;;
  login|status)
    if [[ $1 == login ]]; then
      "${run[@]}" -it -v "$auth" --entrypoint codex "$image" login --device-auth
    else
      "${run[@]}" --network none -v "$auth" --entrypoint codex "$image" login status
    fi
    ;;
  monid)
    # The key goes through stdin only, never in the image, command line or environment.
    read -rsp "Monid key: " key
    echo
    [[ -n $key ]] || exit 2
    printf 'MONID_API_KEY=%s\n' "$key" | "${run[@]}" --network none -i -v "$config" --entrypoint sh "$image" \
      -ec 'umask 077; cd /config/parallax; cat > retrieval.env.new; mv retrieval.env.new retrieval.env'
    ;;
  preview-usage)
    # Observe the running desk without opening its lock, network or credential volumes.
    docker volume inspect parallax-preview_data >/dev/null
    docker run --rm --name "$name" "${opts[@]}" --network none -v parallax-preview_data:/data:ro "$image" phase0 snapshot
    ;;
  usage)
    "${run[@]}" --network none "$image" phase0 usage
    ;;
  read|probe|load|ai|web|search)
    args=()
    case $1 in
      read) args=(phase0 read /tmp/links) ;;
      probe) args=(probe /tmp/links "/data/results-$(date -u +%Y%m%dT%H%M%SZ)") ;;
      load)
        args=(phase0 load /tmp/links "${3:?Supply a run name}")
        run+=(--label "parallax.phase0.load=$3")
        ;;
      ai|web|search) args=(phase0 "$1") ;;
    esac
    if [[ $1 == read ]]; then
      run+=(--tmpfs "/codex:$scratch")
    elif [[ $1 == search ]]; then
      run+=(-v "$config:ro" --tmpfs "/codex:$scratch")
    elif [[ $1 == ai || $1 == web ]]; then
      run+=(-v "$auth")
    else
      run+=(-v "$auth" -v "$config:ro")
    fi
    input=/dev/null
    case $1 in read|probe|load) input=${2:?Supply a links file} ;; esac
    # shellcheck disable=SC2016 # Expand these arguments inside the container.
    "${run[@]}" -i --entrypoint sh "$image" -ec '
      umask 077
      cat > /tmp/links
      metrics() {
        for metric in memory.peak cpu.stat memory.events; do
          if [ -r "/sys/fs/cgroup/$metric" ]; then echo "$metric"; cat "/sys/fs/cgroup/$metric"; fi
        done
      }
      trap metrics EXIT
      /opt/desk/bin/parallax-desk "$@"
    ' phase0 "${args[@]}" < "$input"
    ;;
  *) echo 'Usage: phase0.sh check|login|status|monid|usage|preview-usage|search|ai|web|read LINKS|probe LINKS|load LINKS RUN_NAME' >&2; exit 2 ;;
esac
