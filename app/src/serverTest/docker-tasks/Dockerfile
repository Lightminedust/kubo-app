# A server for the tasks test, which starts with systemd: cron, timers and a journal, on the clock of another country,
# and an account with sudo and a password. Thrown away after each run.
FROM debian:13
RUN apt-get update \
 && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends systemd systemd-sysv dbus \
    openssh-server sudo procps cron tzdata \
 && rm -rf /var/lib/apt/lists/* \
 && ln -sf /usr/share/zoneinfo/Asia/Tokyo /etc/localtime && echo Asia/Tokyo > /etc/timezone \
 && systemctl mask getty@tty1.service console-getty.service systemd-udevd.service systemd-logind.service \
    systemd-timesyncd.service apt-daily.timer apt-daily-upgrade.timer \
 && systemctl enable ssh cron \
 && useradd -m -s /bin/bash deploy \
 && echo 'deploy:kubo-test-pass' | chpasswd \
 && usermod -aG sudo deploy
STOPSIGNAL SIGRTMIN+3
CMD ["/sbin/init"]
