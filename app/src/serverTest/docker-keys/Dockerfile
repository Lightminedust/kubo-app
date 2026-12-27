# A server for the keys test: two accounts, git, and what serves repositories to those who have the token. Thrown away after each run.
FROM debian:13
RUN apt-get update \
 && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends openssh-server sudo procps git ca-certificates \
 && rm -rf /var/lib/apt/lists/* \
 && mkdir -p /run/sshd \
 && useradd -m -s /bin/bash deploy \
 && echo 'deploy:kubo-test-pass' | chpasswd \
 && usermod -aG sudo deploy
RUN useradd -m -s /bin/bash lea && chmod 700 /home/lea
CMD ["/usr/sbin/sshd", "-D"]
