#!/bin/bash
# Applications as a server has them, for the apps screen: a cluster behind nginx that calls redis, one open to
# everybody that fell once, one that cannot start, one that is stopped, and programs of supervisor beside them.
# Run as root, on the lab's container or on a throwaway virtual machine; everything is in /srv/shop.
set -e
command -v nginx >/dev/null || { apt-get -o DPkg::Lock::Timeout=180 update -q; DEBIAN_FRONTEND=noninteractive apt-get \
    -o DPkg::Lock::Timeout=180 install -y -q --no-install-recommends nodejs npm supervisor nginx redis-server curl; } >/dev/null 2>&1
# The end of an earlier run on the same machine left it with neither manager.
[ ! -e /root/supervisorctl.off ] || mv /root/supervisorctl.off /usr/bin/supervisorctl
command -v pm2 >/dev/null || npm install -g pm2 --no-fund --no-audit >/dev/null 2>&1
mkdir -p /srv/shop
cat > /srv/shop/api.js <<'JS'
const http = require('http'), net = require('net');
const redis = net.connect(6379, '127.0.0.1');
redis.on('error', () => {});
setInterval(() => redis.write('PING\r\n'), 2000);
// It takes a moment to be ready, as they do.
setTimeout(() => http.createServer((ask, answer) => answer.end('api\n')).listen(process.env.PORT || 3000, '127.0.0.1',
    () => console.log('process ' + process.env.NODE_APP_INSTANCE + ' listening')), 500);
JS
cat > /srv/shop/admin.js <<'JS'
require('http').createServer((ask, answer) => {
    if (ask.url === '/fall') { console.error('Error: the page fell'); process.exit(1); }
    answer.end('admin\n');
}).listen(3080, '0.0.0.0', () => console.log('admin listening'));
JS
echo "require('./orders');" > /srv/shop/worker.js
# On a busy computer it takes more than the second PM2 allows before it falls, and PM2 would never give up on it.
echo '{"apps":[{"name":"shop-worker","script":"worker.js","cwd":"/srv/shop","min_uptime":20000}]}' > /srv/shop/worker.json
echo "console.log('waiting'); setInterval(() => {}, 1000);" > /srv/shop/queue.js
echo "console.error('no database'); process.exit(3);" > /srv/shop/report.js
# A site that npm start only runs with node, from its folder; another whose start is a script of its own.
mkdir -p /srv/shop/site/dist /srv/shop/front
echo '{"name":"site","scripts":{"start":"NODE_ENV=production node dist/main"}}' > /srv/shop/site/package.json
cat > /srv/shop/site/dist/main.js <<'JS'
require('http').createServer((ask, answer) => answer.end(process.env.NODE_ENV + ' ' + process.cwd() + '\n'))
    .listen(process.env.PORT || 3200, '127.0.0.1');
JS
echo '{"name":"front","scripts":{"start":"sh run.sh"}}' > /srv/shop/front/package.json
printf 'import time\nwhile True:\n    time.sleep(1)\n' > /srv/shop/clean.py
# Calls the application every 10 ms, whatever becomes of the calls before, then says how many had no answer and for how
# long nobody had one.
cat > /srv/shop/calls.js <<'JS'
const http = require('http'), answered = [Date.now()];
let sent = 0;
const every = setInterval(() => {
    http.get({ host: '127.0.0.1', port: 3000, agent: false }, answer => answer.resume().on('end', () => answered.push(Date.now())))
        .on('error', () => { });
    if (++sent < 400) return;
    clearInterval(every);
    setTimeout(() => {
        console.log((sent + 1 - answered.length) + ' ' + Math.max(...answered.slice(1).map((at, i) => at - answered[i])));
        process.exit(0);
    }, 1500);
}, 10);
JS
chown -R deploy:deploy /srv/shop

cat > /etc/supervisor/conf.d/shop.conf <<CONF
[program:shop-queue]
command=$(command -v node) /srv/shop/queue.js
user=deploy
[program:shop-report]
command=$(command -v node) /srv/shop/report.js
user=deploy
startretries=1
[program:shop-seasonal]
command=$(command -v node) /srv/shop/queue.js
user=deploy
autostart=false
CONF
cat > /etc/nginx/conf.d/shop.conf <<'CONF'
server { listen 80; server_name shop.example.com; location / { proxy_pass http://127.0.0.1:3000; } }
CONF
rm -f /etc/nginx/sites-enabled/default
systemctl restart nginx supervisor
# PM2 does not start with the server yet, whatever an earlier run left on a machine.
systemctl disable --now pm2-deploy >/dev/null 2>&1 || true
rm -f /etc/systemd/system/pm2-deploy.service
systemctl daemon-reload

runuser -l deploy -c 'bash -s' <<'APPS'
cd /srv/shop
pm2 kill >/dev/null 2>&1; rm -rf ~/.pm2
{
    PORT=3000 pm2 start api.js --name shop-api -i 3
    pm2 start queue.js --name shop-mailer
    pm2 start queue.js --name shop-old && pm2 stop shop-old
    pm2 start worker.json
} >/dev/null 2>&1
for i in $(seq 120); do pm2 jlist 2>/dev/null | grep -q '"status":"errored"' && break; sleep 0.5; done
pm2 save >/dev/null 2>&1
# Started since the list was saved, and it fell once.
pm2 start admin.js --name shop-admin >/dev/null 2>&1
for i in $(seq 20); do curl -s -o /dev/null http://127.0.0.1:3080/ && break; sleep 0.3; done
curl -s -o /dev/null http://127.0.0.1:3080/fall || true
sleep 1
APPS
echo "$(runuser -l deploy -c 'pm2 -v' | tail -1) of pm2, node $(node -v)"
