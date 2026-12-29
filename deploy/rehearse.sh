#!/bin/bash
# Build and exercise only disposable containers. No Traefik, accounts or production volumes.
set -euo pipefail
cd "$(dirname "$0")/.."
export PARALLAX_HOST=desk.invalid
export PARALLAX_SERVER=parallax-server:test PARALLAX_WEB=parallax-web:test
docker compose -f deploy/compose.yaml config --quiet
docker build -t "$PARALLAX_WEB" -f web/Dockerfile .
docker build -t "$PARALLAX_SERVER" server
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
work=$(mktemp -d)
mkdir "$work/google"
echo demo@gmail.com > "$work/google/owner-email"
echo '{"web":{"client_id":"demo.apps.googleusercontent.com","client_secret":"fixture","redirect_uris":["https://desk.invalid/api/v1/auth/google/callback"]}}' > "$work/google/client.json"
echo MONID_API_KEY=fixture > "$work/retrieval.env"
if bash deploy/configure.sh "$PARALLAX_SERVER" wrong.invalid "$prefix-config" "$work"; then exit 1; fi
bash deploy/configure.sh "$PARALLAX_SERVER" desk.invalid "$prefix-config" "$work"
rm -rf -- "$work"
start_api() {
  docker run "${opts[@]}" -d --name "$prefix-api" -e PARALLAX_ORIGIN=https://desk.invalid -e PARALLAX_BIND=0.0.0.0 \
  -v "$prefix-config:/config/parallax:ro" -v "$prefix-data:/data" "$PARALLAX_SERVER" serve 4747
}
start_api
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
        (await get("/api/v1/desk")).status !== 404) process.exit(1);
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
# With --rm the daemon can release the container name after stop returns.
for i in {1..30}; do
    docker container inspect "$prefix-web" >/dev/null 2>&1 || break
    sleep 0.2
done
start_web
docker stop "$prefix-api" >/dev/null
for i in {1..30}; do
    docker container inspect "$prefix-api" >/dev/null 2>&1 || break
    sleep 0.2
done
users() {
  docker run "${opts[@]}" -e PARALLAX_ORIGIN=https://desk.invalid \
    -v "$prefix-config:/config/parallax:ro" -v "$prefix-data:/data" "$PARALLAX_SERVER" users "$@"
}
users add second@gmail.com
users disable second@gmail.com
users list | grep -Fx 'second@gmail.com disabled'
users enable second@gmail.com
users list | grep -Fx 'second@gmail.com enabled'
# Exercise the read-only snapshot against a live WAL, as on the VPS.
start_api
wait_ready "$prefix-api" 4747
bash deploy/restore-drill.sh "$PARALLAX_SERVER" "$prefix-data" "$prefix-backups"
docker volume create "$prefix-codex" >/dev/null
fixture_compose up -d --no-deps --wait --wait-timeout 120 backup
[[ -z $(fixture_compose ps -aq server web) ]]
[[ $(docker inspect --format '{{.HostConfig.NetworkMode}}' "$(fixture_compose ps -q backup)") == none ]]
echo "PASS hosted authentication boundary, independent web restart, restore and daily backups"
