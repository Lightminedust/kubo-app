# The server of the databases and cluster test: PostgreSQL and MariaDB installed on it the Debian way, a docker
# client talking to the machine's engine for the databases in containers, and kubectl for the k3s beside it. An
# account with sudo and a password, and no right of its own on anything. Thrown away after each run.
FROM debian:trixie-slim
RUN apt-get update \
 && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends openssh-server sudo procps iproute2 \
    postgresql postgresql-contrib mariadb-server docker-cli ca-certificates curl \
 && rm -rf /var/lib/apt/lists/* \
 && mkdir -p /run/sshd \
 && useradd -m -s /bin/bash deploy \
 && echo 'deploy:kubo-test-pass' | chpasswd \
 && usermod -aG sudo deploy
COPY --from=rancher/k3s:v1.31.5-k3s1 /bin/k3s /usr/local/bin/kubectl
CMD ["/bin/sh", "-c", "ssh-keygen -A >/dev/null; service postgresql start; service mariadb start; exec /usr/sbin/sshd -D -e"]
