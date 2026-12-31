# A server for the Docker screen's test, with a Docker of its own inside, a firewall, a registry to fetch new versions
# from, an account in the docker group and one that is not. Thrown away after each run.
FROM debian:13
RUN apt-get update \
 && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends systemd systemd-sysv dbus \
    openssh-server sudo procps iproute2 iptables ufw docker.io docker-cli docker-compose docker-registry busybox-static \
    ca-certificates \
 && rm -rf /var/lib/apt/lists/* \
 && systemctl mask getty@tty1.service console-getty.service systemd-udevd.service systemd-logind.service \
    systemd-timesyncd.service \
 && systemctl enable ssh docker docker-registry \
 && useradd -m -s /bin/bash deploy && useradd -m -s /bin/bash lea \
 && echo 'deploy:kubo-test-pass' | chpasswd && echo 'lea:kubo-test-pass' | chpasswd && echo 'root:kubo-test-pass' | chpasswd \
 && echo 'PermitRootLogin yes' > /etc/ssh/sshd_config.d/lab.conf \
 && usermod -aG sudo deploy && usermod -aG docker lea \
 && sed -i 's/^MANAGE_BUILTINS=.*/MANAGE_BUILTINS=no/' /etc/default/ufw \
 && printf 'version: 0.1\nstorage:\n  filesystem:\n    rootdirectory: /var/lib/docker-registry\nhttp:\n  addr: :5000\n' \
    > /etc/docker/registry/config.yml
# For the home, which opens the github screen on this server too.
RUN apt-get update && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends git && rm -rf /var/lib/apt/lists/*
COPY yard.sh serve /usr/local/lib/yard/
VOLUME /var/lib/docker
STOPSIGNAL SIGRTMIN+3
CMD ["/sbin/init"]
