# A server for the databases screen's test, with a Redis and a MariaDB of its own, and a Docker inside for the others. Its first layer is
# the one of the Docker screen's server, so that it is fetched once. Thrown away after each run.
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
RUN apt-get update \
 && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends redis-server mariadb-server openssl \
 && sed -i -e 's/^port .*/port 6380/' -e 's/^# requirepass .*/requirepass host-pass/' /etc/redis/redis.conf \
 && systemctl enable redis-server mariadb && systemctl disable docker-registry
COPY figures.service /etc/systemd/system/
COPY stores.sh far.sh ask seed.lua /usr/local/lib/stores/
RUN chmod 755 /usr/local/lib/stores/* && systemctl enable figures
VOLUME /var/lib/docker
STOPSIGNAL SIGRTMIN+3
CMD ["/sbin/init"]
