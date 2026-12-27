# What the files test finds on its server. Run once, as root.
set -e
umask 022
mkdir -p /srv/shop-web/public/img /srv/shop-web/.git /srv/shop-api/logs /srv/mailer /srv/preview /srv/scripts \
  /srv/backups /srv/metrics /srv/postgres /srv/drop/copies /srv/drop/moved /srv/many /srv/keys /srv/locked /srv/old /mnt/data

# Two sites: one served from its folder, one handed to a program.
echo '<h1>shop</h1>' > /srv/shop-web/public/index.html
echo '{ "name": "shop-web", "version": "2.1.0" }' > /srv/shop-web/package.json
echo iVBORw0KGgoAAAANSUhEUgAAABAAAAAQCAIAAACQkWg2AAAAFklEQVR42mP4rxtKEmIY1TCqYfhqAABXooEQ9PjaNAAAAABJRU5ErkJggg== | base64 -d > /srv/shop-web/public/img/logo.png
cat > /etc/nginx/sites-enabled/shop <<'CONF'
server {
  listen 80;
  server_name shop.example.com www.shop.example.com;
  root /srv/shop-web/public;
}
server {
  listen 80;
  server_name api.shop.example.com;
  location / { proxy_pass http://127.0.0.1:3000; }
}
CONF

# A program that answers on a port, kept up by a service.
cat > /srv/shop-api/server.pl <<'PERL'
use IO::Socket::INET;
my $port = shift || 3000;
my $s = IO::Socket::INET->new(LocalAddr => '127.0.0.1', LocalPort => $port, Listen => 5, ReuseAddr => 1) or die $!;
while (my $c = $s->accept) { print $c "HTTP/1.0 200 OK\r\n\r\nok\n"; close $c }
PERL
echo '{ "name": "shop-api" }' > /srv/shop-api/package.json
printf 'PORT=3000\nSESSION_SECRET=%s%s\nMAIL_FROM=shop@example.com\n' not-a- real-one > /srv/shop-api/.env
i=0; while [ $i -lt 400 ]; do
  echo "2026-12-25T10:$((i / 60 % 60)):$((i % 60))Z INFO GET /api/orders/$i 200"; i=$((i + 1))
done > /srv/shop-api/server.log
echo '2026-12-25T11:00:00Z ERROR payment refused order=8822' >> /srv/shop-api/server.log
echo '2026-12-25T11:00:01Z INFO the last line' >> /srv/shop-api/server.log
printf 'first\n// payment is asked here\nlast payment\n' > /srv/shop-api/pay.js
head -c 300000 /dev/zero > /srv/shop-api/logs/one.bin
head -c 200000 /dev/zero > /srv/shop-api/dump.bin
cat > /etc/systemd/system/shop-api.service <<'UNIT'
[Unit]
Description=Shop API
[Service]
User=deploy
WorkingDirectory=/srv/shop-api
ExecStart=/usr/bin/perl /srv/shop-api/server.pl
Restart=always
[Install]
WantedBy=multi-user.target
UNIT
printf '#!/bin/sh\necho no mail server answers >&2\nexit 3\n' > /srv/mailer/run.sh; chmod 755 /srv/mailer/run.sh
printf '[Unit]\nDescription=Shop mail\n[Service]\nWorkingDirectory=/srv/mailer\nExecStart=/srv/mailer/run.sh\n' > /etc/systemd/system/shop-mailer.service

# A script cron runs.
printf '#!/bin/sh\ntar czf /srv/backups/shop.tar.gz /srv/shop-web\n' > /srv/scripts/backup.sh; chmod 755 /srv/scripts/backup.sh
echo '15 3 * * * deploy /srv/scripts/backup.sh >> /home/deploy/backup.log 2>&1' > /etc/cron.d/shop

# What docker says of its containers, in its words: there is none in this server.
cat > /usr/local/bin/docker <<'DOCKER'
#!/bin/sh
case "$1" in
  ps) echo 4f1c0a; echo 9e2b77 ;;
  inspect) printf 'compose|/srv/metrics|metrics|running\nvolume|/var/lib/docker/volumes/metrics_data/_data|/metrics-web-1|running\n\nbind|/srv/postgres|/shop-db|exited\n\n' ;;
  *) exit 1 ;;
esac
DOCKER
chmod 755 /usr/local/bin/docker
printf 'services:\n  web:\n    image: grafana/grafana\n' > /srv/metrics/compose.yml

# Things to pick, to copy, to throw away, their names as people write them.
cd /srv/drop
for n in one two three four five; do echo "$n" > "$n.txt"; done
echo odd > "it's 100% \"été\".txt"
echo two-lines > "$(printf 'a\nb.txt')"
mkdir -p folder/deep; echo inside > folder/deep/inside.txt; chmod 640 five.txt
ln -s /etc/hostname link-out
i=1; while [ $i -le 500 ]; do echo "$i" > "/srv/many/report-2026-$(printf %04d $i).csv"; i=$((i + 1)); done
echo secret > /srv/keys/one; chmod 700 /srv/keys
echo kept > /srv/locked/kept.txt
echo old > /srv/old/old.txt
echo far > /mnt/data/far.txt
install -d -o deploy -g deploy -m 700 /home/deploy/.ssh
printf -- '-----BEGIN OPENSSH %s-----\nnothing\n' 'PRIVATE KEY' > /home/deploy/.ssh/id_ed25519
chown -R deploy:deploy /srv/shop-web /srv/shop-api /srv/mailer /srv/preview /srv/scripts /srv/backups /srv/metrics \
  /srv/drop /srv/many /srv/old /mnt/data /home/deploy
chown root:root /srv/locked /srv/keys

systemctl daemon-reload
systemctl enable -q --now shop-api nginx
systemctl start shop-mailer || true
cp /srv/shop-api/server.pl /srv/preview/app.pl
systemd-run -q --scope --uid=deploy --working-directory=/srv/preview setsid perl app.pl 4173 >/dev/null 2>&1 < /dev/null &
sleep 1
systemctl is-active shop-api shop-mailer nginx || true
