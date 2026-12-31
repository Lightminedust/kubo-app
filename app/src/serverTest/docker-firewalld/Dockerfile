# The server of the Docker screen's test behind firewalld instead of ufw: Docker's networks are in a zone of their own there.
FROM kubo-docker-test
RUN apt-get update \
 && DEBIAN_FRONTEND=noninteractive apt-get purge -y ufw \
 && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends firewalld nftables \
 && rm -rf /var/lib/apt/lists/* \
 && systemctl enable firewalld
