# A plain Debian server for the end-to-end test: sshd, sudo with a password, ACLs, and an account that signs in
# with a password; cron; the archive programs but zstd, and no shellcheck nor rsync: the tests install what they
# need the way a click does. Thrown away after each run.
FROM debian:bookworm-slim
RUN apt-get update \
 && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends openssh-server openssh-client sudo acl procps \
    zip unzip xz-utils bzip2 file cron \
 && rm -rf /var/lib/apt/lists/* \
 && mkdir -p /run/sshd \
 && useradd -m -s /bin/bash deploy \
 && echo 'deploy:kubo-test-pass' | chpasswd \
 && usermod -aG sudo deploy \
 && mkdir -p /srv/backups /srv/www && echo hello > /srv/www/index.html
CMD ["/bin/sh", "-c", "ssh-keygen -A >/dev/null && exec /usr/sbin/sshd -D -e"]
