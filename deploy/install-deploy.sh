#!/bin/bash
# Run once with sudo from a reviewed checkout. Never grant sudo for this script.
set -euo pipefail
umask 077
export PATH=/usr/sbin:/usr/bin:/sbin:/bin
[[ $EUID == 0 && $# == 2 ]] || { echo 'Usage: sudo bash deploy/install-deploy.sh HOST PUBLIC_KEY_FILE' >&2; exit 2; }
host=$1
[[ $host =~ ^[a-z0-9][a-z0-9.-]*[a-z0-9]$ && $host != *..* ]] || exit 2
read -r type key _ < "$2"
[[ $type == ssh-ed25519 && $key =~ ^[A-Za-z0-9+/]{68}$ ]] || exit 2
printf '%s %s\n' "$type" "$key" | ssh-keygen -lf -
cd -P "$(dirname "$0")/.."
bundle=/usr/local/libexec/parallax-deploy
home=/var/lib/parallax-deploy
user=parallax-deploy
rule=/etc/sudoers.d/parallax-deploy
command=$bundle/deploy/deploy-desk
[[ -d /run/systemd/system ]]
exec 9>/run/lock/parallax-switch.lock
flock -n 9
visudo -c
mapfile -t images < deploy/release
bash deploy/switch.sh verify "$host" "${images[@]}"
if id "$user" >/dev/null 2>&1; then
    [[ -f $bundle/installed && $(getent passwd "$user" | cut -d: -f6-) == "$home:/bin/sh" ]] ||
        { echo "Refusing to reuse an unrelated SSH account." >&2; exit 1; }
else
    [[ ! -e $home && ! -L $home && ! -e $rule ]]
    useradd --system --no-create-home --home-dir "$home" --shell /bin/sh "$user"
fi
[[ $(id -Gn "$user") != *docker* ]] || exit 1
install -d -o root -g root -m 0755 "$bundle" "$bundle/deploy" "$home" "$home/.ssh"
install -o root -g root -m 0755 deploy/deploy-desk "$command"
install -o root -g root -m 0644 deploy/{release.sh,switch.sh,preview.sh,compose.yaml,restore-drill.sh,compare-snapshot.mjs} "$bundle/deploy/"
printf '%s\n' "$host" > "$bundle/deploy/hostname"
touch "$bundle/installed"
policy=$(mktemp /etc/sudoers.d/.parallax-deploy.XXXXXXXX)
trap 'rm -f -- "$policy"' EXIT
printf '%s ALL=(root) NOPASSWD: NOSETENV: %s ""\n' "$user" "$command" > "$policy"
chmod 0440 "$policy"
visudo -cf "$policy"
mv -f "$policy" "$rule"
visudo -c
printf 'restrict,command="sudo -n %s" %s %s\n' "$command" "$type" "$key" > "$home/.ssh/key.new"
chmod 0644 "$home/.ssh/key.new"
mv -f "$home/.ssh/key.new" "$home/.ssh/authorized_keys"
echo 'Installed. Run Deploy Desk to VPS on main with verify.'
