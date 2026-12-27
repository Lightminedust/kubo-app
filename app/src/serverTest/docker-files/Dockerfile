# A server for the files test, which starts with systemd: sites, services, a program, a task and folders to walk, and an
# account with sudo and a password. Thrown away after each run.
FROM debian:13
RUN apt-get update \
 && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends systemd systemd-sysv dbus \
    openssh-server sudo procps iproute2 cron file nginx-light \
 && rm -rf /var/lib/apt/lists/* \
 && systemctl mask getty@tty1.service console-getty.service systemd-udevd.service systemd-logind.service \
    systemd-timesyncd.service apt-daily.timer apt-daily-upgrade.timer \
 && systemctl enable ssh cron \
 && useradd -m -s /bin/bash deploy \
 && echo 'deploy:kubo-test-pass' | chpasswd \
 && usermod -aG sudo deploy
STOPSIGNAL SIGRTMIN+3
CMD ["/sbin/init"]
