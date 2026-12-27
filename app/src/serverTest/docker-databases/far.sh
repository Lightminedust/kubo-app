#!/bin/sh
# A Redis that is on no server of Kubo: one port in clear, one that is encrypted with a certificate nobody vouches for. And a MariaDB.
cd /tmp
openssl req -x509 -newkey rsa:2048 -nodes -keyout key.pem -out cert.pem -days 2 -subj /CN=far-cache.example.net 2>/dev/null
mkdir -p /run/mysqld; chown mysql /run/mysqld
mariadbd --user=mysql --bind-address=0.0.0.0 >/dev/null 2>&1 &
( until mariadb -e 'select 1' >/dev/null 2>&1; do sleep 0.3; done
  mariadb -e "create database ledger; create user books@'%' identified by 'far-pass'; grant all on ledger.* to books@'%';
    create table ledger.invoices (id int auto_increment primary key, client varchar(80), total decimal(10,2));
    insert into ledger.invoices (client, total) values ('acme', 120.50), ('atelier nord', 80);" ) &
exec redis-server --port 6379 --tls-port 6390 --tls-cert-file /tmp/cert.pem --tls-key-file /tmp/key.pem --tls-auth-clients no \
    --protected-mode no --requirepass far-pass --save ''
