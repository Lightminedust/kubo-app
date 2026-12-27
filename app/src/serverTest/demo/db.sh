#!/bin/bash
# db-01 of the filmed demonstrations: the databases of the shop, on a throwaway machine of this computer. The customers
# and their orders are made up. Run as root, with the shop's own rows on its input at the first run.
set -e
export DEBIAN_FRONTEND=noninteractive LC_ALL=C.UTF-8
apt_get() { apt-get -o DPkg::Lock::Timeout=300 "$@" >/dev/null 2>&1; }
psql() { runuser -u postgres -- psql -X -q -v ON_ERROR_STOP=1 "$@"; }

if [ ! -e /var/lib/demo-built ]; then
  hostnamectl set-hostname db-01
  apt_get update
  apt_get install -y --no-install-recommends postgresql postgresql-contrib mariadb-server ufw cron acl rsyslog python3
  runuser -u postgres -- createdb shop
  psql -d shop <<'SQL'
create table customers (id serial primary key, name text not null, email text unique not null, city text, created_at timestamptz default now());
insert into customers (name, email, city, created_at)
  select f || ' ' || l, lower(f) || '.' || lower(l) || i || '@example.com', (array['London','Bristol','Leeds','Dublin','Boston','Austin','Toronto','Sydney'])[1 + i % 8], now() - (i || ' minutes')::interval
  from (select i, (array['Emma','Lewis','Jade','Hugh','Alice','Noah','Lena','Adam','Rose','George','Anna','Julian'])[1 + i % 12] f,
        (array['Martin','Barnes','Roberts','Parker','Dunn','Moore','Simmons','Lawson','Garcia','Reed','Foster'])[1 + i % 11] l from generate_series(1, 38000) i) x;
create table products (id serial primary key, name text, price numeric(8,2), stock int, category text);
insert into products (name, price, stock, category)
  select (array['Oak','Linen','Wool','Walnut','Ceramic','Brass','Glass','Cotton'])[1 + i % 8] || ' ' || (array['table','lamp','rug','chair','vase','shelf','mirror'])[1 + i % 7] || ' ' || i,
         19 + (i * 37) % 480, (i * 13) % 90, (array['living room','kitchen','bedroom','office'])[1 + i % 4] from generate_series(1, 940) i;
create table orders (id serial primary key, customer_id int references customers, status text, total numeric(10,2), created_at timestamptz default now());
insert into orders (customer_id, status, total, created_at)
  select 1 + (i * 7) % 38000, (array['paid','paid','sent','sent','sent','new','refunded'])[1 + i % 7], 19 + (i * 31) % 900, now() - (i * 2 || ' minutes')::interval from generate_series(1, 240000) i;
create table order_lines (order_id int, product_id int, quantity int, price numeric(8,2));
insert into order_lines select 1 + i % 240000, 1 + (i * 17) % 940, 1 + i % 4, 19 + (i * 37) % 480 from generate_series(1, 620000) i;
create table carts (id serial primary key, customer_id int, items jsonb, touched_at timestamptz default now()) with (autovacuum_enabled = false);
insert into carts (customer_id, items) select i, jsonb_build_array(i % 940, (i * 3) % 940) from generate_series(1, 30000) i;
create table sessions (token text primary key, customer_id int, expires_at timestamptz);
insert into sessions select md5(i::text), 1 + i % 38000, now() + interval '1 day' from generate_series(1, 21000) i;
create index orders_status_idx on orders (status, created_at);
create role shop login password 'demo-only';
grant all on all tables in schema public to shop; grant all on all sequences in schema public to shop;
SQL
  mariadb <<'SQL'
create database blog;
use blog;
create table posts (id int auto_increment primary key, author int, title varchar(200), body text, status varchar(20), created timestamp default current_timestamp, key status_idx (status), key author_idx (author));
create table authors (id int auto_increment primary key, login varchar(60) unique, email varchar(100));
create table comments (id int auto_increment primary key, post_id int, author varchar(80), body text, created timestamp default current_timestamp, key post_idx (post_id));
insert into authors (login, email) values ('alice', 'alice@example.com'), ('marc', 'marc@example.com');
insert into posts (author, title, body, status) select 1 + seq % 2, concat('Workshop notes ', seq), repeat('words ', 120), if(seq % 5, 'publish', 'draft') from seq_1_to_4200;
insert into comments (post_id, author, body) select 1 + seq % 4200, concat('reader', seq % 900), repeat('thanks ', 12) from seq_1_to_26000;
analyze table posts, authors, comments;
SQL
  conf=$(ls -d /etc/postgresql/*/main)
  echo "listen_addresses = '*'" > $conf/conf.d/shop.conf
  echo 'host shop shop 10.0.0.0/24 scram-sha-256' >> $conf/pg_hba.conf
  echo 'host shop shop 10.97.0.0/16 scram-sha-256' >> $conf/pg_hba.conf
  mkdir -p /opt/shop /srv/backups /srv/reports
  printf 'name,rows\norders,240000\ncustomers,38000\n' > /srv/reports/tables.csv
  chown deploy /srv/reports /srv/reports/*
  cat > /etc/systemd/system/shop-queries.service <<'END'
[Unit]
Description=Shop queries
After=postgresql.service
[Service]
User=deploy
ExecStart=/opt/shop/load.sh
Restart=always
[Install]
WantedBy=multi-user.target
END
  systemctl daemon-reload; systemctl enable -q shop-queries
  echo '15 2 * * * postgres pg_dump -Fc shop > /srv/backups/shop.dump' > /etc/cron.d/shop-dump
  chown postgres /srv/backups
  ufw --force reset >/dev/null; ufw allow 22/tcp >/dev/null
  ufw allow from 10.0.0.0/24 to any port 5432 proto tcp >/dev/null
  ufw --force enable >/dev/null
  systemctl disable -q --now apt-daily.timer apt-daily-upgrade.timer unattended-upgrades 2>/dev/null || true
  touch /var/lib/demo-built
fi

# Before each film: a table full of dead rows, an index nobody reads, and somebody who forgot to finish: their
# transaction holds an order that the worker waits for.
cat > /opt/shop/load.sh <<'END'
#!/bin/bash
export PGPASSWORD=demo-only
# keep <who> <seconds between two> <what they ask>: one connection that stays open, like a program's.
keep() { while :; do echo "$3"; sleep "$2"; done | PGAPPNAME=$1 psql -h 127.0.0.1 -U shop -d shop -Atq >/dev/null 2>&1; }
keep shop-api 0.4 "select * from orders where customer_id = (random() * 38000)::int order by created_at desc limit 20;" &
keep shop-api 1.7 "select p.category, sum(l.quantity * l.price) from order_lines l join products p on p.id = l.product_id group by 1;" &
keep shop-api 2.3 "update carts set touched_at = now() where id % 97 = (random() * 97)::int;" &
keep shop-api 3.1 "select * from products where category = 'lamps' order by price limit 12;" &
keep reports 5 "select * from sales_by_city(date_trunc('month', now()));" &
( echo "begin; update orders set status = 'refunded' where id = 4242;"; sleep 7200 ) | PGAPPNAME=admin psql -h 127.0.0.1 -U shop -d shop -Atq >/dev/null 2>&1 &
sleep 2
keep shop-worker 6 "update orders set status = 'shipped' where id = 4242;" &
wait
END
chmod 755 /opt/shop/load.sh
conf=$(ls -d /etc/postgresql/*/main)
printf "listen_addresses = '*'\nshared_preload_libraries = 'pg_stat_statements'\n" > $conf/conf.d/shop.conf
ip addr add 10.0.0.20/24 dev eth0 2>/dev/null || true
resolvectl dns eth0 9.9.9.9
systemctl restart postgresql mariadb
until runuser -u postgres -- pg_isready -q; do sleep 1; done
psql -d shop -c 'alter table carts set (autovacuum_enabled = false)'
psql -d shop -c 'create index if not exists orders_status_idx on orders (status, created_at)' -c 'update carts set touched_at = now()' -c 'update carts set touched_at = now()' -c 'analyze'
psql -d shop <<'SQL'
create or replace function sales_by_city(since timestamptz) returns table (city text, orders bigint, total numeric) language plpgsql as $$
begin
  perform pg_sleep(9);
  return query select c.city, count(*), sum(o.total) from orders o join customers c on c.id = o.customer_id where o.created_at >= since group by 1;
end $$;
drop extension if exists pg_stat_statements;
SQL
# Measured from the start of the film on, and not made yet as far as Kubo can tell: that is one of its gestures.
psql -d postgres -c 'create extension if not exists pg_stat_statements' -c 'select pg_stat_statements_reset()' -c 'drop extension pg_stat_statements'
systemctl restart shop-queries
systemctl is-active postgresql mariadb shop-queries
