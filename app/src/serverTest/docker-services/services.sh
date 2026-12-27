#!/bin/bash
# Services as a server has them, for the services screen: an api that answers, and one of each kind that does not run,
# each for a reason of its own. Run as root, on the lab's container.
set -e
mkdir -p /srv/shop /opt/shop

# Answers on the port it is given, one line for each call.
cat > /srv/shop/api.pl <<'PERL'
use IO::Socket::INET;
$| = 1;
my $port = $ENV{PORT} || shift;
my $server = IO::Socket::INET->new(LocalAddr => '0.0.0.0', LocalPort => $port, Listen => 5, ReuseAddr => 1)
    or die "bind 0.0.0.0:$port failed: $!\n";
$SIG{HUP} = sub { print "settings read again\n" };
print "listening on $port\n";
while (1) { my $caller = $server->accept or next; print $caller "ok\n"; close $caller; }
PERL
printf 'PORT=3000\n' > /srv/shop/shop.env
printf '#!/bin/sh\necho "3 mails to send"\necho "no mail server answers" >&2\nexit 3\n' > /opt/shop/mail.sh
printf '#!/bin/sh\necho "report written"\nexec sleep infinity\n' > /opt/shop/report.sh
printf '#!/bin/sh\r\necho "stock read"\r\nexec sleep infinity\r\n' > /opt/shop/stock.sh
printf '#!/bin/sh\necho "no queue on this server"\nsleep 1\nexit 1\n' > /opt/shop/queue.sh
printf '#!/bin/sh\necho "old carts removed"\n' > /opt/shop/carts.sh
chmod 755 /opt/shop/*.sh
chmod 644 /opt/shop/report.sh
chown -R shop: /srv/shop

unit() { cat > "/etc/systemd/system/$1.service"; }
unit shop-api <<'UNIT'
[Unit]
Description=Orders of the shop
[Service]
User=shop
WorkingDirectory=/srv/shop
EnvironmentFile=/srv/shop/shop.env
ExecStart=/usr/bin/perl /srv/shop/api.pl
ExecReload=/bin/kill -HUP $MAINPID
Restart=on-failure
[Install]
WantedBy=multi-user.target
UNIT
unit shop-admin <<'UNIT'
[Unit]
Description=Back office
[Service]
ExecStart=/usr/bin/perl /srv/shop/api.pl 3000
[Install]
WantedBy=multi-user.target
UNIT
unit shop-mail <<'UNIT'
[Service]
ExecStart=/opt/shop/mail.sh
[Install]
WantedBy=multi-user.target
UNIT
unit shop-report <<'UNIT'
[Service]
ExecStart=/opt/shop/report.sh
[Install]
WantedBy=multi-user.target
UNIT
unit shop-stock <<'UNIT'
[Service]
ExecStart=/opt/shop/stock.sh
[Install]
WantedBy=multi-user.target
UNIT
unit shop-queue <<'UNIT'
[Unit]
StartLimitIntervalSec=0
[Service]
ExecStart=/opt/shop/queue.sh
Restart=always
RestartSec=2
[Install]
WantedBy=multi-user.target
UNIT
unit shop-search <<'UNIT'
[Unit]
Description=Search of the shop
[Service]
ExecStart=/usr/bin/sleep infinity
[Install]
WantedBy=multi-user.target
UNIT
unit shop-index <<'UNIT'
[Unit]
Requires=shop-search.service
After=shop-search.service
[Service]
ExecStart=/usr/bin/sleep infinity
[Install]
WantedBy=multi-user.target
UNIT
unit shop-chat <<'UNIT'
[Service]
ExecStart=/usr/bin/sleep infinity
[Install]
WantedBy=multi-user.target
UNIT
unit shop-carts <<'UNIT'
[Service]
Type=oneshot
ExecStart=/opt/shop/carts.sh
UNIT
unit shop-legacy <<'UNIT'
[Service]
ExecStart=/usr/bin/sleep infinity
UNIT
# systemd writes a dash in a name of its own as \x2d, which a shell then takes for something else.
unit 'shop\x2dold' <<'UNIT'
[Service]
ExecStart=/opt/shop/old/run.sh
WorkingDirectory=/opt/shop/old
UNIT
mkdir -p /opt/shop/old
printf '#!/bin/sh\necho "the old shop"\nexec sleep infinity\n' > /opt/shop/old/run.sh
chmod 755 /opt/shop/old/run.sh

mv /etc/systemd/system/shop-legacy.service /usr/lib/systemd/system/
systemctl daemon-reload
systemctl -q mask shop-legacy
systemctl -q enable shop-api shop-admin shop-mail shop-report shop-stock shop-queue shop-search shop-index
systemctl start shop-api shop-search shop-index shop-chat 'shop\x2dold' shop-carts
sleep 1
systemctl start shop-admin shop-mail shop-report shop-stock shop-queue 2> /dev/null || true
# Turned on, and stopped since with what needs it.
systemctl stop shop-search
echo "services ready"
