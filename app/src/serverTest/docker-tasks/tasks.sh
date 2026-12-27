#!/bin/bash
# Tasks as a server has them, for the tasks screen: a backup that works, a mail that fails, a report whose program cron
# does not see, files cron leaves out without a word, a timer that takes its time. Run as root, on the lab's container.
set -e
mkdir -p /opt/shop /srv/shop /srv/backups

# Installed by hand, as node often is: a terminal finds it, cron does not.
printf '#!/bin/sh\necho "digest sent to 48 customers"\n' > /usr/local/bin/node
echo "console.log('digest');" > /srv/shop/digest.js
printf '#!/bin/sh\necho "saving shop"\nhead -c 300000 /dev/urandom | gzip > "$1"\necho "saved $1"\n' > /opt/shop/backup.sh
printf '#!/bin/sh\necho "3 mails to send"\necho "no mail server answers" >&2\nexit 3\n' > /opt/shop/mail.sh
printf '#!/bin/sh\necho "report of the week"\nnode /srv/shop/digest.js\n' > /opt/shop/report.sh
printf '#!/bin/sh\necho "stock $(date +%%T)"\n' > /opt/shop/stock.sh
printf '#!/bin/sh\necho "tables tidied"\n' > /opt/shop/vacuum.sh
printf '#!/bin/sh\nfor i in $(seq 300); do echo "products ${i}000"; sleep 1; done\n' > /opt/shop/index.sh
chmod 755 /usr/local/bin/node /opt/shop/*.sh
printf '#!/bin/sh\r\necho "sitemap written"\r\n' > /opt/shop/sitemap.sh
chmod 644 /opt/shop/sitemap.sh
printf '#!/bin/sh\necho "old carts removed"\n' > /etc/cron.daily/clean-carts.sh
chmod 644 /etc/cron.daily/clean-carts.sh

printf '0 5 * * 0 root /opt/shop/vacuum.sh\n' > /etc/cron.d/vacuum.cron
printf '40 4 * * * root /opt/shop/vacuum.sh --carts' > /etc/cron.d/carts
crontab - <<'CRON'
# database backup
30 2 * * * /opt/shop/backup.sh /srv/backups/shop-$(date +\%F).sql.gz

# mail to the shops
10 6 * * * /opt/shop/mail.sh
CRON
crontab -u deploy - <<'CRON'
# weekly report
0 7 * * 1 /opt/shop/report.sh

# stock
*/20 * * * * /opt/shop/stock.sh >> /home/deploy/stock.log 2>&1

# sitemap
15 1 * * * /opt/shop/sitemap.sh
CRON

cat > /etc/systemd/system/shop-index.service <<'UNIT'
[Unit]
Description=Search index of the shop
[Service]
ExecStart=/opt/shop/index.sh
UNIT
cat > /etc/systemd/system/shop-index.timer <<'UNIT'
[Timer]
OnCalendar=*-*-* 04:00:00
[Install]
WantedBy=timers.target
UNIT
systemctl daemon-reload
systemctl enable --now shop-index.timer

# A power cut leaves files of the journal empty, and journalctl then refuses all of those it is given with them.
for journal in /var/log/journal/*/ /run/log/journal/*/; do
  [ -d "$journal" ] && : > "${journal}system@00000000000000000000000000000001-0000000000000001-0000000000000001.journal"
done
echo "tasks ready"
