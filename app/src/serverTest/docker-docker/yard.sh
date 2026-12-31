#!/bin/sh
# The containers of the test: a shop, a blog that does not answer any more, two started by hand and some figures. Every image is
# made here out of busybox, and the shop's are in the registry of this server in several versions.
set -e
until docker info >/dev/null 2>&1; do sleep 0.3; done
W=$(mktemp -d); mkdir -p "$W/root/bin" "$W/root/tmp" "$W/root/var/lib/data"
cp /usr/bin/busybox /usr/local/lib/yard/serve "$W/root/bin"; chmod 755 "$W"/root/bin/*
for one in $(busybox --list); do [ "$one" = busybox ] || ln -s busybox "$W/root/bin/$one"; done
tar -C "$W/root" -cf "$W/plain.tar" .
# make NAME VERSION INSTRUCTION...: +N as the first one puts N megabytes in it that no other image has
make() {
    name=$1 version=$2; shift 2; from=$W/plain.tar
    case $1 in +*) from=$W/$version.tar; mkdir -p "$W/more/opt"; dd if=/dev/urandom of="$W/more/opt/$version" bs=1M count="${1#+}" 2>/dev/null
        cp "$W/plain.tar" "$from"; tar -C "$W/more" -rf "$from" "opt/$version"; shift;; esac
    line="docker import --change 'ENV PATH=/bin SAID=$name:$version' --change 'LABEL org.opencontainers.image.version=$version'"
    for one in "$@"; do line="$line --change '$one'"; done
    eval "$line $from $name:$version" >/dev/null
}
D='ENV DATA=/var/lib/data'; V='VOLUME /var/lib/data'
R=localhost:5000
make $R/shop/web 1.27.1 'CMD ["serve","4","80","api:3000"]' &
make $R/shop/api 1.4 'CMD ["serve","30","3000","db:5432","cache:6379"]' &
make $R/shop/api 1.5 +3 'CMD ["serve","20","3000","db:5432","cache:6379"]' &
make $R/shop/api 1.6 'CMD ["sh","-c","echo error: no such table projects; exit 3"]' &
make $R/shop/db 16.3 "$D" "$V" 'CMD ["serve","16","5432"]' &
make $R/shop/db 16.4 +2 "$D" "$V" 'CMD ["serve","16","5432"]' &
make $R/shop/db 17.2 "$D" "$V" 'CMD ["serve","16","5432"]' &
wait
make redis 7.4 'CMD ["serve","2","6379"]' &
make shop/worker 1.4 'CMD ["sh","-c","sleep 1; echo error: connect ECONNREFUSED cache:6379; exit 1"]' &
make ghost 5.96 'HEALTHCHECK --interval=2s --timeout=1s --retries=2 CMD ["sh","-c","echo 502 on /; exit 1"]' 'CMD ["serve","40","2368","db:3306"]' &
make mysql 8.4 "$D" 'CMD ["serve","12","3306"]' &
make portainer 2.21 'CMD ["serve","3","9443"]' &
make kuma 1.23 "$D" "$V" 'CMD ["serve","6","3001"]' &
make grafana 11.2 'CMD ["serve","8","3000","prometheus:9090"]' &
make prometheus 2.54 'CMD ["serve","14","9090","node:9100"]' &
make node 1.8 'CMD ["serve","1","9100"]' &
make base 1 'CMD ["true"]' &
wait
until busybox wget -q -O /dev/null http://localhost:5000/v2/ 2>/dev/null; do sleep 0.3; done
for one in shop/web:1.27.1 shop/api:1.4 shop/api:1.5 shop/api:1.6 shop/db:16.3 shop/db:16.4 shop/db:17.2; do docker push -q $R/$one >/dev/null & done; wait
docker rmi $R/shop/api:1.5 $R/shop/api:1.6 $R/shop/db:16.4 $R/shop/db:17.2 >/dev/null
mkdir -p /srv/shop /srv/blog /srv/figures /srv/shop/conf
echo 'theme=light' > /srv/shop/conf/shop.ini
cat > /srv/shop/compose.yml <<'Y'
# the shop
services:
  web:
    image: localhost:5000/shop/web:1.27.1
    restart: unless-stopped
    ports:
      - "443:80"
    depends_on: [api]
  api:
    image: localhost:5000/shop/api:1.4   # kept in step with the web page
    restart: unless-stopped
    environment:
      GRUMBLES: "1"
      API_PASSWORD: not-a-real-one
    volumes:
      - uploads:/uploads
      - ./conf:/conf:ro
    depends_on:
      - db
      - cache
  worker:
    image: shop/worker:1.4
    restart: always
    depends_on: [cache]
  db:
    image: localhost:5000/shop/db:16.3
    restart: unless-stopped
    volumes:
      - pg-data:/var/lib/data
  cache:
    image: redis:7.4
    restart: unless-stopped
volumes:
  pg-data:
  uploads:
Y
cat > /srv/blog/compose.yml <<'Y'
services:
  web:
    image: ghost:5.96
    restart: unless-stopped
    ports: ["8080:2368"]
    volumes: ["content:/var/lib/ghost/content"]
    depends_on: [db]
  db:
    image: mysql:8.4
    restart: unless-stopped
    volumes: ["mysql:/var/lib/data"]
volumes:
  mysql:
  content:
Y
cat > /srv/figures/compose.yml <<'Y'
services:
  grafana:
    image: grafana:11.2
    restart: unless-stopped
    ports: ["127.0.0.1:3000:3000"]
  prometheus:
    image: prometheus:2.54
    restart: unless-stopped
    volumes: ["metrics:/prometheus"]
  node:
    image: node:1.8
    restart: unless-stopped
volumes:
  metrics:
Y
if command -v ufw >/dev/null; then ufw allow 22/tcp >/dev/null; ufw allow 443/tcp >/dev/null; ufw --force enable >/dev/null
else firewall-cmd -q --add-port=443/tcp; firewall-cmd -q --permanent --add-port=443/tcp; fi
for one in shop blog figures; do (cd /srv/$one && docker compose up -d >/dev/null 2>&1) & done; wait
docker run -d --name portainer --restart always -p 9443:9443 -v /var/run/docker.sock:/var/run/docker.sock -v portainer:/data portainer:2.21 >/dev/null
docker run -d --name kuma -p 127.0.0.1:3001:3001 -e TZ=Europe/Paris -e KUMA_TOKEN=not-a-real-one kuma:1.23 >/dev/null
docker run --name sandbox base:1 true
rm -rf "$W"
docker ps -a --format '{{.Names}} {{.Status}}'
