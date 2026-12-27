# A server for the applications test, which starts with systemd and can be restarted as a real one: nginx, redis,
# supervisor and PM2, and an account with sudo and a password. Thrown away after each run.
FROM node:22-bookworm-slim
RUN apt-get update \
 && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends systemd systemd-sysv dbus \
    openssh-server sudo procps iproute2 supervisor nginx redis-server curl \
 && rm -rf /var/lib/apt/lists/* /etc/nginx/sites-enabled/default \
 && npm install -g pm2 --no-fund --no-audit \
 && systemctl mask getty@tty1.service console-getty.service systemd-udevd.service systemd-logind.service \
    systemd-timesyncd.service apt-daily.timer apt-daily-upgrade.timer \
 && systemctl enable ssh nginx redis-server supervisor \
 && useradd -m -s /bin/bash deploy \
 && echo 'deploy:kubo-test-pass' | chpasswd \
 && usermod -aG sudo deploy
STOPSIGNAL SIGRTMIN+3
CMD ["/sbin/init"]
