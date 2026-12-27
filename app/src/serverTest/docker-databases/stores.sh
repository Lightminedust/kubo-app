#!/bin/sh
# The databases of the test. A shop: a Redis open to everybody without a password, a PostgreSQL, and the programs that call them. Films: a
# Redis that wants a password and copies nothing. Notes: a MongoDB without a volume.
# $1: the address of a Redis that is elsewhere, which the shop's worker calls
set -e
echo "$1 far-cache.example.net" >> /etc/hosts
# A program made out of an image, with nothing left of what that image says of itself.
plain() {
    docker run -d --rm --name "from-$2" "$1" sleep 60 >/dev/null
    docker export "from-$2" | docker import --change 'ENV PATH=/usr/local/bin:/usr/bin:/bin' --change 'CMD ["sleep","99999"]' - "$3" >/dev/null
    docker kill "from-$2" >/dev/null
}
plain redis:7-alpine r shop/api:1.4 &
plain postgres:17-alpine p shop/reports:2.0 &
wait
docker tag shop/api:1.4 shop/worker:1.4; docker tag shop/api:1.4 notes/app:3.1; docker tag shop/api:1.4 mongo:8.0
mkdir -p /srv/shop /srv/films /srv/notes
cat > /srv/shop/compose.yml <<'Y'
services:
  cache:
    image: redis:7-alpine
    restart: unless-stopped
    ports: ["6379:6379"]
    volumes: ["cache-data:/data"]
  db:
    image: postgres:17-alpine
    restart: unless-stopped
    environment: { POSTGRES_USER: shop, POSTGRES_DB: shop, POSTGRES_PASSWORD: not-a-real-one }
    volumes: ["db-data:/var/lib/postgresql/data"]
  api:
    image: shop/api:1.4
    restart: unless-stopped
    command:
      - sh
      - -c
      - >-
        while :; do (while :; do echo "HGET product:$$((RANDOM % 180 + 1)) name"; echo 'HINCRBY stats:pages home 1'; sleep 0.3; done)
        | redis-cli -h cache >/dev/null 2>&1; sleep 1; done
  worker:
    image: shop/worker:1.4
    restart: unless-stopped
    environment: { REDIS_URL: "redis://default:far-pass@far-cache.example.net:6379/0" }
    extra_hosts: ["far-cache.example.net:FAR"]
    command:
      - sh
      - -c
      - >-
        (while :; do echo 'RPOPLPUSH queue:mail queue:mail'; sleep 0.5; done) | redis-cli -h cache >/dev/null 2>&1 &
        while :; do (while :; do echo 'INCR jobs:done'; sleep 0.5; done) | redis-cli -u $$REDIS_URL >/dev/null 2>&1; sleep 1; done
  reports:
    image: shop/reports:2.0
    restart: unless-stopped
    environment: { PGPASSWORD: not-a-real-one }
    command:
      - sh
      - -c
      - >-
        while :; do (while :; do echo 'select count(*) from orders;'; sleep 2; done) | psql -h db -U shop shop >/dev/null 2>&1; sleep 1; done
volumes: { cache-data: {}, db-data: {} }
Y
sed -i "s/FAR/$1/" /srv/shop/compose.yml
cat > /srv/films/compose.yml <<'Y'
services:
  cache:
    image: redis:7-alpine
    restart: unless-stopped
    command: ["redis-server", "--requirepass", "films-pass", "--save", ""]
Y
cat > /srv/notes/compose.yml <<'Y'
services:
  mongo:
    image: mongo:8.0
    command: ["sh", "-c", "exec nc -lk -p 27017 -e cat"]
  app:
    image: notes/app:3.1
    command: ["sh", "-c", "mkfifo /tmp/f; while :; do sleep 9999 > /tmp/f & nc mongo 27017 < /tmp/f; kill $$!; sleep 1; done"]
Y
for one in shop films notes; do (cd /srv/$one && docker compose up -d >/dev/null 2>&1) & done; wait
until docker exec shop-cache-1 redis-cli ping 2>/dev/null | grep -q PONG; do sleep 0.2; done
docker exec -i shop-cache-1 sh -c 'cat > /tmp/seed.lua; redis-cli --eval /tmp/seed.lua' < /usr/local/lib/stores/seed.lua
redis-cli -p 6380 -a host-pass --no-auth-warning SET greeting hello >/dev/null
sql() { docker exec shop-db-1 psql -U shop shop -c "$1" >/dev/null 2>&1; }
until sql 'create table if not exists customers (id serial primary key, name text not null, city text)'; do sleep 0.3; done
sql "insert into customers (name, city) select 'Customer ' || i, (array['Lyon', 'Nantes', 'Lille'])[1 + i % 3] from generate_series(1, 300) i"
sql "create table orders (id serial primary key, customer_id integer not null references customers, state text not null, total numeric(10,2),
    placed timestamptz default now())"
sql "insert into orders (customer_id, state, total) select 1 + i % 300, (array['paid', 'sent', 'new'])[1 + i % 3], (i * 7 % 40000) / 100.0
    from generate_series(1, 5000) i"
sql 'analyze'
mariadb -e "create database if not exists wordpress; create table if not exists wordpress.posts (id int auto_increment primary key,
    title text); insert into wordpress.posts (title) values ('hello'), ('again');"
docker ps --format '{{.Names}} {{.Status}}'
