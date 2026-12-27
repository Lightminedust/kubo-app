#!/bin/bash
# Compose stacks as a home server has them, for the Docker screen: one with a file, dependencies and data, one behind
# Traefik, one behind Caddy, one never started, one whose file lives in a manager's container. A registry of its own on
# this machine serves the image that gets a new version. Everything is under /srv/stacks and named lab-*.
set -e
export COMPOSE_ANSI=never
command -v docker >/dev/null && docker compose version >/dev/null 2>&1 || { apt-get -o DPkg::Lock::Timeout=180 update -q; DEBIAN_FRONTEND=noninteractive apt-get -o DPkg::Lock::Timeout=180 install -y -q \
    --no-install-recommends docker.io docker-compose-v2 docker-buildx; } >/dev/null 2>&1
for f in media edge front portal; do
    [ -f /srv/stacks/$f/compose.yml ] && (cd /srv/stacks/$f && docker compose down -v --remove-orphans >/dev/null 2>&1) || true
done
docker rm -f lab-registry lab-npm >/dev/null 2>&1 || true
docker volume rm -f lab-npm-data >/dev/null 2>&1 || true
rm -rf /srv/stacks
mkdir -p /srv/stacks/{media,edge,front,notes,portal} /srv/stacks/media/web-data /srv/stacks/front/hosts

for i in registry:2 nginx:1.27-alpine redis:7-alpine traefik:v3.3 caddy:2-alpine busybox:latest; do
    docker image inspect $i >/dev/null 2>&1 || docker pull -q $i >/dev/null &
done; wait
docker run -d --name lab-registry -p 127.0.0.1:5000:5000 registry:2 >/dev/null
sleep 1
# Every image of the media stack comes from that registry: pulling them needs no other server.
# Taken back from there at once, so that what runs is what the registry has.
give() {
    docker tag "$1" "localhost:5000/lab/$2" && docker push -q "localhost:5000/lab/$2" >/dev/null
    docker rmi "localhost:5000/lab/$2" >/dev/null && docker pull -q "localhost:5000/lab/$2" >/dev/null
}
give nginx:1.27-alpine web:latest
give nginx:1.27-alpine api:latest
give redis:7-alpine cache:latest

# What the media stack is: a site that needs an api, which needs a cache.
cat > /srv/stacks/media/compose.yml <<'YML'
services:
  web:
    image: localhost:5000/lab/web:latest
    ports: ["8096:80"]
    volumes: ["./web-data:/usr/share/nginx/html"]
    depends_on: [api]
    labels:
      traefik.enable: "true"
      traefik.http.routers.web.rule: Host(`films.example.com`)
      traefik.http.services.web.loadbalancer.server.port: "80"
  api:
    image: localhost:5000/lab/api:latest
    depends_on: [cache]
    environment:
      API_KEY: ${LAB_API_KEY}
    volumes: ["api-files:/var/lib/api", "/var/scratch"]
  cache:
    image: localhost:5000/lab/cache:latest
    volumes: ["cache:/data"]
volumes:
  cache:
  api-files:
YML

cat > /srv/stacks/edge/compose.yml <<'YML'
services:
  traefik:
    image: traefik:v3.3
    command: ["--providers.docker=true", "--providers.docker.exposedbydefault=false", "--entrypoints.web.address=:80"]
    ports: ["8080:80"]
    volumes: ["/var/run/docker.sock:/var/run/docker.sock:ro"]
YML

# Caddy in front of a container by its name, with a token that must never leave the server.
cat > /srv/stacks/front/Caddyfile <<'CADDY'
{
	http_port 80
	auto_https off
}
http://notes.example.com {
	header X-Lab-Token LEAKME-caddy
	reverse_proxy portal:80
}
http://*.home.example.com {
	@cache host cache.home.example.com
	handle @cache {
		reverse_proxy portal:80
	}
}
CADDY
cat > /srv/stacks/front/compose.yml <<'YML'
services:
  caddy:
    image: caddy:2-alpine
    ports: ["8081:80"]
    volumes: ["./Caddyfile:/etc/caddy/Caddyfile:ro"]
  portal:
    image: nginx:1.27-alpine
YML

cat > /srv/stacks/notes/compose.yml <<'YML'
name: lab-notes
services:
  notes:
    image: nginx:1.27-alpine
YML

# A stack whose file is gone from the server, as one started from a manager's own folder.
cat > /srv/stacks/portal/compose.yml <<'YML'
services:
  page:
    image: nginx:1.27-alpine
YML

# Nginx Proxy Manager keeps one file a name, written as it writes them, with an access list and a key in a header.
docker tag busybox:latest lab/nginx-proxy-manager:latest
docker run -d --name lab-npm --network bridge -v lab-npm-data:/data -p 8443:443 lab/nginx-proxy-manager:latest \
    sleep infinity >/dev/null
at=$(docker volume inspect -f '{{.Mountpoint}}' lab-npm-data)/nginx/proxy_host
mkdir -p "$at"
cat > "$at/1.conf" <<'NPM'
# ------------------------------------------------------------
# music.home.example.com
# ------------------------------------------------------------

map $scheme $hsts_header {
    https   "max-age=63072000; preload";
}

server {
  set $forward_scheme http;
  set $server         "jellyfin";
  set $port           8096;

  listen 80;
listen [::]:80;

listen 443 ssl;
listen [::]:443 ssl;

  server_name music.home.example.com;

  http2 on;

  # Let's Encrypt SSL
  include conf.d/include/letsencrypt-acme-challenge.conf;
  include conf.d/include/ssl-ciphers.conf;
  ssl_certificate /etc/letsencrypt/live/npm-1/fullchain.pem;
  ssl_certificate_key /etc/letsencrypt/live/npm-1/privkey.pem;

  access_log /data/logs/proxy-host-1_access.log proxy;
  error_log /data/logs/proxy-host-1_error.log warn;

  proxy_set_header X-Api-Key "LEAKME-npm";

  location / {
    # Authorization
    auth_basic            "Authorization required";
    auth_basic_user_file  /data/access/1;

    # Proxy!
    include conf.d/include/proxy.conf;
  }

  # Custom
  include /data/nginx/custom/server_proxy[.]conf;
}
NPM

for f in media edge front portal; do (cd /srv/stacks/$f && docker compose -p lab-$f up -d >/dev/null 2>&1); done
mv /srv/stacks/portal/compose.yml /srv/stacks/portal.kept
docker exec lab-media-cache-1 redis-cli set lab kept >/dev/null
docker exec lab-media-cache-1 redis-cli save >/dev/null
docker exec lab-media-api-1 sh -c 'echo kept > /var/scratch/note'
docker ps --format '{{.Names}} {{.Status}}'
