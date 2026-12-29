#!/bin/bash
# Build and exercise only disposable containers. No Traefik, accounts or preview mounts.
set -euo pipefail
cd "$(dirname "$0")/.."
export PARALLAX_HOST=desk.invalid
export PARALLAX_SERVER=parallax-server:test PARALLAX_WEB=parallax-web:test
docker compose -f deploy/compose.yaml config --quiet
docker build -t "$PARALLAX_WEB" -f desk/web/Dockerfile desk
docker build -t "$PARALLAX_SERVER" desk/server
prefix=parallax-check-$(cat /proc/sys/kernel/random/uuid)
opts=(--rm --read-only --network none --cap-drop ALL --security-opt no-new-privileges --tmpfs /tmp:rw,nosuid,nodev,size=256m)
# Exercise the same daily service and override every external volume for this test.
fixture_compose() {
  docker compose --env-file /dev/null -p "$prefix" -f deploy/compose.yaml -f - "$@" <<YAML
volumes:
  data:
    name: $prefix-data
  backups:
    name: $prefix-backups
  config:
    name: $prefix-config
  codex:
    name: $prefix-codex
YAML
}
cleanup() {
  fixture_compose down -t 2 >/dev/null 2>&1 || true
  docker rm -f "$prefix-web" "$prefix-api" >/dev/null 2>&1 || true
  for volume in config data backups codex; do
    docker volume rm "$prefix-$volume" >/dev/null 2>&1 || true
  done
}
trap cleanup EXIT
docker run "${opts[@]}" -v "$prefix-config:/config/parallax" --entrypoint /bin/sh "$PARALLAX_SERVER" -ec '
  cd /config/parallax
  mkdir google
  echo demo@gmail.com >google/owner-email
  echo "{\"web\":{\"client_id\":\"demo.apps.googleusercontent.com\",\"client_secret\":\"fixture\",\"redirect_uris\":[\"https://desk.invalid/api/v1/auth/google/callback\"]}}" >google/client.json
'
docker run "${opts[@]}" -d --name "$prefix-api" -e PARALLAX_ORIGIN=https://desk.invalid -e PARALLAX_BIND=0.0.0.0 \
  -v "$prefix-config:/config/parallax:ro" -v "$prefix-data:/data" "$PARALLAX_SERVER" serve 4747
wait_ready() {
  for i in {1..30}; do
    if docker exec "$1" node -e "require('net').connect($2,'127.0.0.1',()=>process.exit(0)).on('error',()=>process.exit(1))"; then return 0; fi
    sleep 1
  done
  docker logs "$1"
  return 1
}
wait_ready "$prefix-api" 4747
start_web() {
  docker run "${opts[@]}" -d --name "$prefix-web" "$PARALLAX_WEB"
  wait_ready "$prefix-web" 8080
  docker exec "$prefix-web" node -e '
    (async () => {
      const get = path => fetch("http://127.0.0.1:8080" + path);
      const page = await get("/?url=test");
      if (!page.headers.get("content-security-policy")?.includes("manifest-src") ||
        !(await page.text()).includes("data-api=\"v1\"") ||
        !(await get("/manifest.webmanifest")).ok ||
        (await get("/Dockerfile")).status !== 404 ||
        (await get("/api/desk")).status !== 404) process.exit(1);
    })()'
}
start_web
docker exec "$prefix-api" node -e '
  const check=(path,expected,host="desk.invalid")=>new Promise((resolve,reject)=>{
    require("node:http").get("http://127.0.0.1:4747"+path,{headers:{Host:host}},res=>{
      res.resume();
      if(res.statusCode!==expected)reject(Error(path+" returned "+res.statusCode));
      else resolve();
    }).on("error",reject);
  });
  (async()=>{
    await check("/api/v1/health",200);
    await check("/api/v1/desk",401);
    await check("/api/v1/events",401);
    await check("/api/v1/health",403,"wrong.invalid");
    await check("/api/v1/auth/google",303);
  })()'
docker stop "$prefix-web" >/dev/null
start_web
bash deploy/rc4.sh verify desk.invalid
bash deploy/restore-drill.sh "$PARALLAX_SERVER" "$prefix-data" "$prefix-backups"
docker volume create "$prefix-codex" >/dev/null
fixture_compose up -d --no-deps --wait --wait-timeout 120 backup
[[ -z $(fixture_compose ps -aq server web) ]]
[[ $(docker inspect --format '{{.HostConfig.NetworkMode}}' "$(fixture_compose ps -q backup)") == none ]]
echo "PASS hosted authentication boundary, independent web restart, restore and daily backups"
