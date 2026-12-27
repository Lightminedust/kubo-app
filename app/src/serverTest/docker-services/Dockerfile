# A server for the services test, which starts with systemd, with ss to tell the ports and an account with sudo and a
# password; root signs in with it too. Thrown away after each run.
FROM debian:13
RUN apt-get update \
 && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends systemd systemd-sysv dbus \
    openssh-server sudo procps iproute2 tzdata \
 && rm -rf /var/lib/apt/lists/* \
 && ln -sf /usr/share/zoneinfo/Asia/Tokyo /etc/localtime && echo Asia/Tokyo > /etc/timezone \
 && systemctl mask getty@tty1.service console-getty.service systemd-udevd.service systemd-logind.service \
    systemd-timesyncd.service \
 && systemctl enable ssh \
 && useradd -m -s /bin/bash deploy && useradd -r -s /usr/sbin/nologin shop \
 && echo 'deploy:kubo-test-pass' | chpasswd && echo 'root:kubo-test-pass' | chpasswd \
 && echo 'PermitRootLogin yes' > /etc/ssh/sshd_config.d/lab.conf \
 && usermod -aG sudo deploy
STOPSIGNAL SIGRTMIN+3
CMD ["/sbin/init"]
