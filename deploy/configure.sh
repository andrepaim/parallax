#!/bin/bash
# Copy only the owner files to the configuration volume. The server mounts it read-only.
set -euo pipefail
[[ $# == 4 && $3 =~ ^[a-zA-Z0-9_-]+$ ]] || exit 2
files=(google/client.json google/owner-email)
if [[ -s $4/retrieval.env ]]; then files+=(retrieval.env); fi
for file in "${files[@]}"; do
    [[ -f $4/$file && ! -L $4/$file && -s $4/$file ]]
done
tar -C "$4" -cf - "${files[@]}" | docker run --rm -i --network none --read-only \
    --cap-drop ALL --security-opt no-new-privileges --user 10001:10001 \
    -v "$3:/config/parallax" -e "PARALLAX_ORIGIN=https://$2" --entrypoint sh "$1" -ec '
        umask 077
        stage=$(mktemp -d /config/parallax/.stage.XXXXXXXX)
        trap "rm -rf -- $stage" EXIT
        tar --no-same-owner -xf - -C "$stage"
        node --input-type=module -e "
          import {access} from \"./dist/src/auth.js\";
          import {keyFile} from \"./dist/src/monid.js\";
          import {existsSync} from \"node:fs\";
          const file = process.argv[1] + \"/retrieval.env\";
          try {
            access(process.argv[1]);
            if (existsSync(file) && !keyFile(file)) process.exit(1);
          } catch { process.exit(1); }
        " "$stage" || { echo "Check the owner, client, callback and optional Monid file." >&2; exit 1; }
        cd /config/parallax
        mkdir -p google
        chmod 600 "$stage"/google/*
        mv "$stage"/google/* google/
        if [ -f "$stage/retrieval.env" ]; then
            chmod 600 "$stage/retrieval.env"
            mv "$stage/retrieval.env" .
        fi
    '
