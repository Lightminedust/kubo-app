-- A shop: tables of very different weights, one read whole again and again, one full of dead rows, one index nobody
-- reads, and a name that needs its quotes.
create table customers (id serial primary key, email text unique not null, password_hash text, name text, created_at timestamptz default now());
insert into customers (email, password_hash, name) select 'client' || i || '@example.test', md5(i::text), 'Client ' || i from generate_series(1, 40000) i;
create table orders (id serial primary key, customer_id int, total numeric(10,2), status text, note text, created_at timestamptz default now());
insert into orders (customer_id, total, status, note) select 1 + i % 40000, (i % 9000) / 10.0, (array['paid','sent','new'])[1 + i % 3], repeat('n', 60) from generate_series(1, 260000) i;
create index orders_status_idx on orders (status, created_at);
create table order_lines (order_id int, product_id int, quantity int, label text);
insert into order_lines select 1 + i % 260000, i % 900, 1 + i % 4, 'article ' || i from generate_series(1, 700000) i;
create table carts (id serial primary key, customer_id int, touched_at timestamptz default now(), body jsonb) with (autovacuum_enabled = false);
insert into carts (customer_id, body) select i, '{"items": [1, 2, 3]}' from generate_series(1, 30000) i;
update carts set touched_at = now(); update carts set touched_at = now();
create table "Price Changes" (id serial primary key, old numeric, new numeric);
insert into "Price Changes" (old, new) select i, i + 1 from generate_series(1, 500) i;
create table settings (key text primary key, value text, api_token text);
insert into settings values ('currency', 'EUR', null), ('mail', E'line one\nline two', 'not-shown');
create table empty_one (id int);
analyze;
do $$ begin for i in 1..70 loop perform count(*) from order_lines; end loop; end $$;
