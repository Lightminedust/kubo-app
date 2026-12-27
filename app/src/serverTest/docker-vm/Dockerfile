# The server of the virtual machines test: libvirt and qemu the Debian way, without a kernel module, so its machines
# are slow and real. An account with sudo and a password, outside the libvirt group. Thrown away after each run.
FROM debian:trixie-slim
RUN apt-get update \
 && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends openssh-server sudo procps iproute2 \
    libvirt-daemon-system libvirt-clients qemu-system-x86 qemu-utils dnsmasq-base iptables dmidecode \
 && rm -rf /var/lib/apt/lists/* \
 && mkdir -p /run/sshd \
 && useradd -m -s /bin/bash deploy \
 && echo 'deploy:kubo-test-pass' | chpasswd \
 && usermod -aG sudo deploy \
 && echo 'cgroup_controllers = [ ]' >> /etc/libvirt/qemu.conf
ADD --checksum=sha256:07e44a73e54c94d988028515403c1ed762055e01b83a767edf3c2b387f78ce00 https://download.cirros-cloud.net/0.6.2/cirros-0.6.2-x86_64-disk.img /var/lib/libvirt/images/cirros.img
CMD ["/bin/sh", "-c", "ssh-keygen -A >/dev/null; virtlogd -d; libvirtd -d; exec /usr/sbin/sshd -D -e"]
