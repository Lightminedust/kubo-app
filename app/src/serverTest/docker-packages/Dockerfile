# A server for the packages test, which starts with systemd. Its system dates from the first days of its release, so that
# real corrections wait for it; a shop of its own offers programs that behave badly on purpose. Thrown away after each run.
ARG SYSTEM=ubuntu:noble-20240605
FROM ${SYSTEM}
ENV DEBIAN_FRONTEND=noninteractive
RUN apt-get update \
 && apt-get install -y --no-install-recommends systemd systemd-sysv dbus openssh-server sudo procps iproute2 python3 \
    nginx cron distro-info-data gpg memcached cowsay \
 && systemctl mask getty@tty1.service console-getty.service systemd-udevd.service systemd-timesyncd.service \
    apt-daily.timer apt-daily-upgrade.timer memcached.service \
 && useradd -m -s /bin/bash deploy && echo 'deploy:kubo-test-pass' | chpasswd && usermod -aG sudo deploy \
 && useradd -m -s /bin/bash guest && echo 'guest:kubo-test-pass' | chpasswd
COPY make-shop.sh /opt/make-shop.sh
# What nobody asked for any more, what was removed and left its settings, what no source follows.
RUN sh /opt/make-shop.sh \
 && apt-get update && apt-get install -y shop-api=1.0 shop-agent=1.0 && echo 'workers = 8' >> /etc/shop-agent.conf \
 && dpkg -i /opt/shop-loose_0.9_all.deb \
 && apt-mark auto cowsay && apt-get remove -y memcached \
 && rm -f /usr/sbin/policy-rc.d \
 && systemctl enable ssh nginx cron shop-api shop-agent
STOPSIGNAL SIGRTMIN+3
CMD ["/sbin/init"]
