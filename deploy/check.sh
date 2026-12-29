#!/bin/bash
# Disposable CI only. The login fixture and self-signed TLS never touch a real desk.
set -euo pipefail
[[ ${GITHUB_ACTIONS:-} == true ]]
cd "$(dirname "$0")/../server"
work=$(mktemp -d)
name=desk-ci-$$
base=https://127.0.0.1:4843
cleanup() {
    if [[ -n ${events:-} ]]; then kill "$events" 2>/dev/null || true; fi
    docker rm -f "$name-edge" "$name-api" "$name-web" >/dev/null 2>&1 || true
    docker network rm "$name" >/dev/null 2>&1 || true
    rm -rf "$work"
}
trap cleanup EXIT
docker network create "$name" >/dev/null
cat > "$work/routes.yml" <<'YAML'
http:
  routers:
    api:
      rule: "Host(`127.0.0.1`) && PathPrefix(`/api/`)"
      service: api
      middlewares: [compressed]
      tls: {}
    web:
      rule: "Host(`127.0.0.1`)"
      service: web
      middlewares: [compressed]
      tls: {}
  middlewares:
    compressed:
      compress:
        excludedContentTypes: [text/event-stream]
  services:
    api:
      loadBalancer:
        responseForwarding:
          flushInterval: -1ms
        servers:
          - url: http://api:4747
    web:
      loadBalancer:
        servers:
          - url: http://web:8080
YAML
chmod 644 "$work/routes.yml" dist/test/{demo,fixtures}.js
opts=(--rm -d --network "$name" --read-only --cap-drop ALL --security-opt no-new-privileges)
docker run "${opts[@]}" --name "$name-api" --network-alias api --tmpfs /tmp \
    -e DEMO_API_ONLY=1 -v "$PWD/dist/test/fixtures.js:/opt/desk/dist/test/fixtures.js:ro" \
    -v "$PWD/dist/test/demo.js:/opt/desk/dist/test/demo.js:ro" \
    --entrypoint node parallax-server:test dist/test/demo.js
start_web() {
    docker run "${opts[@]}" --name "$name-web" --network-alias web parallax-web:test
}
start_web
docker run "${opts[@]}" --name "$name-edge" -p 127.0.0.1:4843:8443 \
    -v "$work/routes.yml:/etc/traefik/routes.yml:ro" traefik:v3.6 \
    --entrypoints.websecure.address=:8443 --providers.file.filename=/etc/traefik/routes.yml
for service in api web; do
    test -z "$(docker port "$name-$service")"
    test "$(docker inspect -f '{{.HostConfig.ReadonlyRootfs}}:{{.Config.User}}' "$name-$service")" = true:10001:10001
done
address=$(docker inspect -f '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' "$name-api")
docker run --rm --network bridge --entrypoint node parallax-server:test -e "
  const connection=require('net').connect(4747,'$address',()=>process.exit(1));
  connection.on('error',()=>process.exit(0)).setTimeout(2000,()=>process.exit(0));"
curl -ksSf --retry 15 --retry-all-errors --retry-delay 1 "$base/api/v1/health"
test "$(curl -ksS -o /dev/null -w '%{http_code}' "$base/api/v1/desk")" = 401
# Traefik normalizes dot segments. Also check the raw request at the asset server.
docker exec "$name-web" node -e '
  require("http").get({host:"127.0.0.1",port:8080,path:"/../"},res=>process.exit(res.statusCode===404?0:1))'
for path in '/.env' '/../.env' '/Dockerfile'; do
    test "$(curl -ksS --path-as-is -o /dev/null -w '%{http_code}' "$base$path")" = 404
done
curl -kfsS -D "$work/headers" -H 'Accept-Encoding: gzip' "$base/desk.js" -o /dev/null
grep -qi '^content-encoding: gzip' "$work/headers"
grep -qi '^content-security-policy: .*frame-ancestors' "$work/headers"
grep -qi '^x-content-type-options: nosniff' "$work/headers"
PARALLAX_TEST_URL=$base node ../tests/browser/check-page.mjs
# With no activity for a full minute, only heartbeats should arrive.
curl -kfsSL -c "$work/cookie" "$base/api/v1/auth/google" -o /dev/null
client=(curl -ksSf -b "$work/cookie")
"${client[@]}" --http1.1 -H 'Accept-Encoding: gzip' -N --max-time 90 "$base/api/v1/events" >"$work/events" &
events=$!
sleep 62
grep -q ': still here' "$work/events"
session=$("${client[@]}" "$base/api/v1/me" | node -pe 'JSON.parse(require("fs").readFileSync(0)).session')
id=$("${client[@]}" -H "X-Parallax-Session: $session" -H "Origin: $base" -H 'Content-Type: application/json' \
    -d '{"text":"Restart test while the fixture is still creating a story on the server."}' "$base/api/v1/save" | node -pe 'JSON.parse(require("fs").readFileSync(0)).saved[0].id')
for i in {1..20}; do
    if grep -qx "data: $id" "$work/events"; then break; fi
    sleep 0.1
done
grep -qx "data: $id" "$work/events"
"${client[@]}" "$base/api/v1/story/$id" | node -e 'require("assert")(JSON.parse(require("fs").readFileSync(0)).builtAt == 0)'
docker stop -t 1 "$name-web" >/dev/null
# With --rm the daemon can release the container name after stop returns.
for i in {1..30}; do
    docker container inspect "$name-web" >/dev/null 2>&1 || break
    sleep 0.2
done
start_web
curl -ksSf --retry 10 --retry-all-errors --retry-delay 1 "$base/" -o /dev/null
sleep 9
"${client[@]}" "$base/api/v1/story/$id" | node -e 'require("assert")(JSON.parse(require("fs").readFileSync(0)).builtAt > 0)'
kill -0 "$events"
echo 'PASS HTTPS browser, network separation, compression, idle events and independent web restart'
