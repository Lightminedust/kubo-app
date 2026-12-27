#!/bin/bash
# web-01 of the filmed demonstrations: a small shop, on a throwaway machine of this computer. Its names are the ones
# kept for examples (example.com, 203.0.113.0/24), its people and its orders are made up. Run as root. The first part
# happens once; the second puts back, before each film, what a film changes.
set -e
export DEBIAN_FRONTEND=noninteractive LC_ALL=C.UTF-8 COMPOSE_ANSI=never
apt_get() { apt-get -o DPkg::Lock::Timeout=300 "$@" >/dev/null 2>&1; }
# A home connection drops now and then: what is there already is not asked for again, the rest is tried again.
pull() { for try in 1 2 3 4 5; do docker image inspect "$1" >/dev/null 2>&1 && return; docker pull -q "$1" >/dev/null 2>&1 || sleep 3; done; docker image inspect "$1" >/dev/null; }
as() { runuser -u "$1" -- "${@:2}"; }
DB=${1:-10.0.0.20}
# Multipass writes this file anew each time the machine starts: its names are put back each time too.
sed -i '/example\.com/d; / db-01$/d' /etc/hosts
printf '127.0.0.1 registry.example.com shop.example.com blog.example.com\n%s db-01\n' "$DB" >> /etc/hosts

if [ ! -e /var/lib/demo-built ]; then
  hostnamectl set-hostname web-01
  apt_get update
  apt_get install -y --no-install-recommends nginx docker.io docker-compose-v2 docker-buildx docker-registry acl zip \
      unzip shellcheck supervisor fail2ban ufw cron rsync jq ssl-cert git python3 rsyslog
  # A registry on the machine, under a name of its own: pulling the shop needs no other server.
  cat > /etc/docker/registry/config.yml <<'END'
version: 0.1
storage: {filesystem: {rootdirectory: /var/lib/docker-registry}, delete: {enabled: true}}
http: {addr: "127.0.0.1:5000"}
END
  mkdir -p /etc/docker
  echo '{"insecure-registries": ["registry.example.com:5000"]}' > /etc/docker/daemon.json
  systemctl restart docker docker-registry

  # Who works here.
  for who in alice marc backup-agent; do id $who >/dev/null 2>&1 || useradd -m -s /bin/bash $who; done
  usermod -aG sudo alice; echo 'alice:!' | chpasswd -e; echo 'marc:!' | chpasswd -e; echo 'backup-agent:!' | chpasswd -e
  for who in deploy alice marc; do
    install -d -m 700 -o $who -g $who /home/$who/.ssh
    ssh-keygen -q -t ed25519 -N '' -C "$who@laptop" -f /tmp/$who.key
    install -m 600 -o $who -g $who /tmp/$who.key.pub /home/$who/.ssh/authorized_keys; rm -f /tmp/$who.key*
  done

  # What the shop is made of.
  mkdir -p /opt/build/front/public /opt/build/api
  cat > /opt/build/front/public/index.html <<'END'
<!doctype html><html lang="en"><meta charset="utf-8"><title>Shop</title><body><h1>Shop</h1></body></html>
END
  cat > /opt/build/front/Dockerfile <<'END'
FROM nginx:1.27-alpine
COPY public /usr/share/nginx/html
END
  cat > /opt/build/api/server.py <<'END'
import http.server, json, os, random, socket, sys, time
name = os.environ.get("ROLE", "api")
def say(level, words): print(time.strftime("%H:%M:%S"), level, words, flush=True)
def cache(command):
    try:
        with socket.create_connection(("cache", 6379), 1) as at:
            at.sendall(command.encode() + b"\r\n"); return at.recv(200).decode().strip()
    except OSError as why: say("error", f"cache: {why}"); return ""
if name == "worker":
    say("info", "worker ready, queue orders")
    kinds = ["invoice", "confirmation mail", "stock update", "parcel label"]
    order = 48210
    while True:
        time.sleep(random.uniform(1.5, 5)); order += 1
        cache("INCR jobs:done"); say("info", f"order {order}  {random.choice(kinds)} done in {random.randint(20, 400)} ms")
class Shop(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        start = time.time(); cache("INCR views:" + self.path.strip("/").replace("/", ":").split("?")[0])
        time.sleep(random.uniform(0.004, 0.05))
        body = json.dumps({"status": "ok", "path": self.path}).encode()
        self.send_response(200); self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body))); self.end_headers(); self.wfile.write(body)
        say("info", f"GET {self.path} 200 {round((time.time() - start) * 1000)} ms")
    def log_message(self, *_): pass
say("info", "api listening on :8080")
http.server.ThreadingHTTPServer(("", 8080), Shop).serve_forever()
END
  cat > /opt/build/api/Dockerfile <<'END'
FROM python:3.13-alpine
COPY server.py /app/server.py
CMD ["python", "/app/server.py"]
HEALTHCHECK --interval=10s --timeout=3s CMD wget -qO- http://127.0.0.1:8080/health || exit 1
END
  R=registry.example.com:5000/shop
  docker build -q -t $R/front:1.4 /opt/build/front >/dev/null
  docker build -q -t $R/api:1.4 /opt/build/api >/dev/null
  docker push -q $R/front:1.4 >/dev/null; docker push -q $R/api:1.4 >/dev/null
  # The same version published again with a correction: what an update finds waiting.
  sed -i 's/api listening on :8080/api listening on :8080, 4 workers/' /opt/build/api/server.py
  docker tag $R/api:1.4 $R/api:kept
  docker build -q -t $R/api:next /opt/build/api >/dev/null; docker push -q $R/api:next >/dev/null
  docker push -q $R/api:kept >/dev/null
  docker tag $R/front:1.4 registry.example.com:5000/tools/stats:2.1; docker push -q registry.example.com:5000/tools/stats:2.1 >/dev/null
  for i in postgres:17-alpine redis:7-alpine; do pull $i; done
  docker builder prune -af >/dev/null

  # The sites.
  mkdir -p /etc/letsencrypt/live/{shop,blog}.example.com /var/www/{shop,blog}/public
  openssl req -x509 -newkey rsa:2048 -nodes -days 71 -subj /CN=blog.example.com -addext 'subjectAltName=DNS:blog.example.com' \
      -keyout /etc/letsencrypt/live/blog.example.com/privkey.pem -out /etc/letsencrypt/live/blog.example.com/fullchain.pem 2>/dev/null
  for i in 'launch' 'spring-collection' 'our-workshop' 'shipping'; do
    echo "<!doctype html><title>$i</title><h1>$i</h1>" > /var/www/blog/public/$i.html
  done
  echo '<!doctype html><title>Blog</title><h1>Blog</h1>' > /var/www/blog/public/index.html
  mkdir -p /var/www/shop/public/{css,images,js}
  echo 'body { margin: 0; font-family: sans-serif }' > /var/www/shop/public/css/main.css
  echo 'document.title = "Shop";' > /var/www/shop/public/js/app.js
  chown -R deploy:www-data /var/www/shop /var/www/blog

  # What is kept running beside the containers, and one that is not.
  mkdir -p /opt/shop/bin
  cat > /opt/shop/bin/thumbnails.py <<'END'
import random, time
n = 3120
while True:
    time.sleep(random.uniform(2, 6)); n += 1
    print(time.strftime("%H:%M:%S"), f"product-{n}.jpg  3 sizes  {random.randint(40, 190)} ms", flush=True)
END
  cat > /opt/shop/bin/webhooks.py <<'END'
import random, time
while True:
    time.sleep(random.uniform(3, 9))
    print(time.strftime("%H:%M:%S"), "received", random.choice(["payment.succeeded", "parcel.delivered", "payment.refunded"]), flush=True)
END
  for i in thumbnails webhooks; do
    printf '[program:%s]\ncommand=/usr/bin/python3 -u /opt/shop/bin/%s.py\nuser=deploy\nautostart=true\nautorestart=true\nredirect_stderr=true\nstdout_logfile=/var/log/supervisor/%s.log\n' $i $i $i > /etc/supervisor/conf.d/$i.conf
  done
  cat > /etc/systemd/system/shop-mailer.service <<'END'
[Unit]
Description=Shop mailer
After=network-online.target

[Service]
User=deploy
ExecStart=/usr/bin/python3 /opt/shop/bin/mailer.py --config /etc/shop/mailer.env
Restart=on-failure
RestartSec=2
StartLimitBurst=3

[Install]
WantedBy=multi-user.target
END
  cat > /opt/shop/bin/mailer.py <<'END'
import os, sys, time
at = sys.argv[-1]
if not os.path.exists(at):
    print(f"error: {at}: no such file", file=sys.stderr); sys.exit(1)
print("mailer ready, 0 mails waiting", flush=True)
while True: time.sleep(3600)
END
  systemctl daemon-reload; systemctl enable -q shop-mailer 2>/dev/null

  # Its tasks.
  cat > /etc/cron.d/shop <<'END'
SHELL=/bin/bash
PATH=/usr/sbin:/usr/bin:/sbin:/bin
30 2 * * * root /srv/shop/scripts/backup.sh >> /var/log/shop-backup.log 2>&1
*/5 * * * * deploy curl -fsS https://shop.example.com/api/health -k -o /dev/null
0 6 * * 1 deploy /srv/shop/scripts/report.sh
END
  ufw --force reset >/dev/null; ufw allow 22/tcp >/dev/null; ufw allow 80/tcp >/dev/null; ufw allow 443/tcp >/dev/null
  ufw --force enable >/dev/null
  rm -f /etc/nginx/sites-enabled/default
  systemctl disable -q --now apt-daily.timer apt-daily-upgrade.timer unattended-upgrades 2>/dev/null || true
  touch /var/lib/demo-built
fi

# Before each film.
ip addr add 203.0.113.10/24 dev eth0 2>/dev/null || true
ip addr add 10.0.0.10/24 dev eth0 2>/dev/null || true
resolvectl dns eth0 9.9.9.9
sysctl -qw vm.overcommit_memory=1
R=registry.example.com:5000/shop
mkdir -p /srv/shop/{scripts,config} /srv/backups /srv/stats
cat > /srv/shop/compose.yml <<'END'
services:
  front:
    image: registry.example.com:5000/shop/front:1.4
    ports: ["127.0.0.1:8080:80"]
    depends_on: [api]
    restart: unless-stopped

  api:
    image: registry.example.com:5000/shop/api:1.4
    ports: ["127.0.0.1:8081:8080"]
    environment:
      DATABASE_URL: postgres://shop@db:5432/shop
      CACHE_URL: redis://cache:6379
      LOG_LEVEL: info
    depends_on: [db, cache]
    stop_grace_period: 1s
    restart: unless-stopped

  worker:
    image: registry.example.com:5000/shop/api:1.4
    environment:
      ROLE: worker
      CACHE_URL: redis://cache:6379
    healthcheck: {disable: true}
    depends_on: [cache]
    stop_grace_period: 1s
    restart: unless-stopped

  db:
    image: registry.example.com:5000/postgres:17-alpine
    environment:
      POSTGRES_USER: shop
      POSTGRES_DB: shop
      POSTGRES_PASSWORD: ${DB_PASSWORD}
    volumes: ["db-data:/var/lib/postgresql/data"]
    healthcheck: {test: ["CMD", "pg_isready", "-U", "shop"], interval: 10s}
    restart: unless-stopped

  cache:
    image: registry.example.com:5000/redis:7-alpine
    ports: ["6379:6379"]
    volumes: ["cache-data:/data"]
    restart: unless-stopped

volumes:
  db-data:
  cache-data:
END
echo 'DB_PASSWORD=demo-only' > /srv/shop/.env; chmod 600 /srv/shop/.env
cat > /srv/stats/compose.yml <<'END'
services:
  stats:
    image: registry.example.com:5000/tools/stats:2.1
    ports: ["127.0.0.1:8090:80"]
    restart: unless-stopped
END
cat > /srv/shop/scripts/backup.sh <<'END'
#!/bin/bash
# Every night: the database, then the pictures, kept 14 days.
set -euo pipefail

TARGET=/srv/backups
DAY=$(date +%F)

echo "== database"
docker compose -f /srv/shop/compose.yml exec -T db pg_dump -U shop shop | gzip > "$TARGET/shop-$DAY.sql.gz"

echo "== pictures"
tar -czf "$TARGET/photos-$DAY.tgz" -C /var/www/shop/public images

echo "== old copies"
find "$TARGET" -type f -mtime +14 -delete

du -h "$TARGET"/*"$DAY"*
echo "$(ls $TARGET | wc -l) copies kept"
END
cat > /srv/shop/scripts/deploy.sh <<'END'
#!/bin/bash
# Brings the version asked for: ./deploy.sh 1.5
set -euo pipefail

VERSION=${1:-1.4}
cd /srv/shop

docker compose pull --quiet
docker compose up -d --remove-orphans
curl -fsS http://127.0.0.1:8081/health
echo "version $VERSION is live"
END
cat > /srv/shop/scripts/report.sh <<'END'
#!/bin/bash
echo "weekly report"
docker compose -f /srv/shop/compose.yml logs --since 168h worker | grep -c done
END
chmod 755 /srv/shop/scripts/*.sh
cat > /srv/shop/config/shipping.json <<'END'
{
  "carriers": [
    {"name": "Express", "days": 1, "price": 9.9},
    {"name": "Standard", "days": 3, "price": 4.5},
    {"name": "Pick up", "days": 2, "price": 0}
  ],
  "free_from": 60
}
END
cat > /srv/shop/config/products.csv <<'END'
id,name,room,price,stock,supplier
101,Oak table,dining,420,6,North Workshop
102,Linen lamp,living,89,41,Lumen & Co
103,Wool rug,living,260,12,Woolhouse
104,Desk chair,office,180,0,North Workshop
105,Ceramic vase,living,35,77,Clayworks
106,Walnut shelf,office,145,18,North Workshop
107,Cotton throw,bedroom,48,63,Woolhouse
108,Brass hook,hall,12,210,Forge 21
109,Bedside table,bedroom,130,9,North Workshop
110,Paper lantern,dining,29,54,Lumen & Co
111,Stoneware plate,dining,18,320,Clayworks
112,Reading lamp,office,96,22,Lumen & Co
113,Coat rack,hall,110,14,Forge 21
114,Linen curtain,bedroom,75,37,Woolhouse
115,Pine bench,hall,160,5,North Workshop
116,Glass carafe,dining,24,88,Clayworks
117,Felt basket,living,32,46,Woolhouse
118,Iron stool,dining,85,19,Forge 21
119,Round mirror,hall,140,11,Forge 21
120,Wool cushion,living,39,72,Woolhouse
121,Candle holder,living,16,130,Forge 21
122,Writing desk,office,390,4,North Workshop
END
chown -R deploy:deploy /srv/shop /srv/stats
rm -f /srv/backups/*"$(date +%F)"*
drawn=$(cksum < /home/ubuntu/pictures.py)
if [ "$drawn" != "$(cat /var/lib/demo-pictures 2>/dev/null)" ]; then
  python3 /home/ubuntu/pictures.py /var/www/shop/public/images
  touch -d '-19 days 10:42' /var/www/shop/public/images/*
  chown deploy:www-data /var/www/shop/public/images/*
  rm -f /srv/backups/*
  echo "$drawn" > /var/lib/demo-pictures
fi
if [ ! -e "/srv/backups/shop-$(date -d '-1 day' +%F).sql.gz" ]; then
  rm -f /srv/backups/*
  for d in 6 5 4 3 2 1; do day=$(date -d "-$d day" +%F)
    head -c $((2300000 - d * 21000)) /dev/urandom | gzip > /srv/backups/shop-$day.sql.gz
    tar -czf /srv/backups/photos-$day.tgz -C /var/www/shop/public images
    touch -d "$day 02:31" /srv/backups/*-$day.*
  done
fi
cat > /etc/nginx/sites-available/shop.example.com <<'END'
# The shop: its pages, and its API behind /api/
upstream shop_api {
    server 127.0.0.1:8081;
}

server {
    listen 80;
    server_name shop.example.com;
    return 301 https://$host$request_uri;
}

server {
    listen 443 ssl;
    http2 on;
    server_name shop.example.com;

    ssl_certificate /etc/letsencrypt/live/shop.example.com/fullchain.pem;
    ssl_certificate_key /etc/letsencrypt/live/shop.example.com/privkey.pem;
    ssl_protocols TLSv1.2 TLSv1.3;

    root /var/www/shop/public;
    client_max_body_size 8m;

    location / {
        proxy_pass http://127.0.0.1:8080;
        proxy_set_header Host $host;
    }

    location /api/ {
        proxy_pass http://shop_api/;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
    }

    location /images/ {
        expires 30d;
    }
}
END
cat > /etc/nginx/sites-available/blog.example.com <<'END'
server {
    listen 80;
    listen 443 ssl;
    server_name blog.example.com;

    ssl_certificate /etc/letsencrypt/live/blog.example.com/fullchain.pem;
    ssl_certificate_key /etc/letsencrypt/live/blog.example.com/privkey.pem;

    root /var/www/blog/public;
    index index.html;
}
END
# Nine days left, whatever the day of the film.
openssl req -x509 -newkey rsa:2048 -nodes -days 9 -subj /CN=shop.example.com -addext 'subjectAltName=DNS:shop.example.com' \
    -keyout /etc/letsencrypt/live/shop.example.com/privkey.pem -out /etc/letsencrypt/live/shop.example.com/fullchain.pem 2>/dev/null
ln -sf ../sites-available/shop.example.com ../sites-available/blog.example.com /etc/nginx/sites-enabled/
systemctl reload nginx || systemctl restart nginx
rm -rf /etc/shop; systemctl reset-failed shop-mailer 2>/dev/null || true; systemctl restart shop-mailer 2>/dev/null || true
systemctl start supervisor

# Every image comes from the machine's own registry: an update never waits for the internet.
for i in postgres:17-alpine redis:7-alpine; do
  docker image inspect registry.example.com:5000/$i >/dev/null 2>&1 || { docker tag $i registry.example.com:5000/$i; docker push -q registry.example.com:5000/$i >/dev/null; }
done
# What runs is the first 1.4; the registry already has the corrected one.
if [ "$(docker inspect -f '{{.Image}}' shop-api-1 2>/dev/null)" != "$(docker inspect -f '{{.Id}}' $R/api:kept 2>/dev/null)" ]; then
  docker tag $R/api:kept $R/api:1.4; docker push -q $R/api:1.4 >/dev/null; docker rmi $R/api:1.4 >/dev/null 2>&1 || true
  docker pull -q $R/api:1.4 >/dev/null
fi
# The last stack started comes first on the screen.
(cd /srv/stats && docker compose up -d >/dev/null 2>&1)
(cd /srv/shop && docker compose up -d --remove-orphans >/dev/null 2>&1)
# The shop's own database, large enough for its backup to be worth watching.
for i in $(seq 1 30); do docker exec shop-db-1 pg_isready -q -U shop && break; sleep 1; done
docker exec shop-db-1 psql -qU shop shop -c "select 1 from orders limit 1" >/dev/null 2>&1 || docker exec -i shop-db-1 psql -qU shop shop <<'END'
create table customers (id serial primary key, name text, email text);
create table orders (id serial primary key, customer int references customers, placed timestamptz, total numeric(10,2), state text);
insert into customers (name, email) select 'Customer ' || i, 'customer' || i || '@example.com' from generate_series(1, 9000) i;
insert into orders (customer, placed, total, state) select 1 + i * 7 % 9000, now() - i * interval '7 minutes', (random() * 400)::numeric(10,2),
  (array['paid','sent','delivered'])[1 + i % 3] from generate_series(1, 160000) i;
END
# People come to the shop, from addresses set aside for documentation.
cat > /etc/nginx/conf.d/real-ip.conf <<'END'
set_real_ip_from 127.0.0.1;
real_ip_header X-Forwarded-For;
END
cat > /usr/local/bin/visitors <<'END'
#!/bin/bash
while :; do
  for page in / /api/products /images/oak-table.png /api/products/102 / /api/cart /images/linen-lamp.png /api/orders; do
    curl -sk -A 'Mozilla/5.0 (X11; Linux x86_64)' -o /dev/null -H "X-Forwarded-For: 198.51.100.$((RANDOM % 200 + 10))" --resolve shop.example.com:443:127.0.0.1 "https://shop.example.com$page"
    sleep "0.$((RANDOM % 9))"; [ $((RANDOM % 3)) = 0 ] && sleep 1
  done
done
END
chmod 755 /usr/local/bin/visitors
rm -f /etc/nginx/sites-available/default; systemctl reload nginx
systemctl stop visitors 2>/dev/null || true; systemd-run -q --unit=visitors /usr/local/bin/visitors
docker tag $R/api:next $R/api:1.4; docker push -q $R/api:1.4 >/dev/null
docker tag $R/api:kept $R/api:1.4
docker ps --format '{{.Names}}  {{.Status}}'
