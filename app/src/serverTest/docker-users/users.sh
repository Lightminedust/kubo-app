#!/bin/bash
# Accounts as a server has them, for the users screen: people who are root in one way or another, who run one command, who
# only have their folder, one suspended, one of a program that opens a session; some of them are there, some asked root for
# something, and somebody tried a few names. Run as root, on the lab's container.
set -e
cd /root
PASS=kubo-test-pass
groupadd -f docker
people() { id "$1" >/dev/null 2>&1 || useradd -m -s /bin/bash "$1"; }
for one in nell alex ci lea sam old; do people "$one"; done
useradd -r -m -d /var/lib/shop-db -s /bin/bash shop-db
for one in alex sam old; do echo "$one:$PASS" | chpasswd; done
usermod -aG sudo,docker alex
usermod -aG adm lea
echo 'nell ALL=(ALL) NOPASSWD: ALL' > /etc/sudoers.d/nell
echo 'ci ALL=(root) NOPASSWD: /usr/bin/systemctl restart ssh' > /etc/sudoers.d/ci
chmod 440 /etc/sudoers.d/nell /etc/sudoers.d/ci
usermod -e 1 old

# A key each, kept in /root/keys, which only this script uses.
mkdir -p /root/keys /root/.ssh
key() {
    [ -f "/root/keys/$1" ] || ssh-keygen -q -t ed25519 -N '' -C "$1" -f "/root/keys/$1"
}
gives() { # account, key, options
    home=$(getent passwd "$1" | cut -d: -f6)
    key "$2"
    install -d -m 700 -o "$1" "$home/.ssh"
    printf '%s%s\n' "${3:+$3 }" "$(cat "/root/keys/$2.pub")" >> "$home/.ssh/authorized_keys"
    chown "$1" "$home/.ssh/authorized_keys"
    chmod 600 "$home/.ssh/authorized_keys"
}
gives root nell@laptop
gives nell nell@laptop
gives alex alex@laptop
gives alex alex@phone
gives alex old-tablet 'expiry-time="202601010000"'
gives ci ci-runner 'from="127.0.0.1,::1"'
gives lea lea@studio
gives shop-db copy@backup 'restrict,command="internal-sftp"'

lets() { ssh -q -i "/root/keys/$2" -o StrictHostKeyChecking=no -o UserKnownHostsFile=/dev/null -o BatchMode=yes "$1@127.0.0.1" true </dev/null; }
for i in $(seq 40); do lets nell nell@laptop && break; sleep 0.3; done
lets alex alex@phone

# Who is there: one with a program in front of it, one that moves files, one on two terminals.
setsid -f bash -c "sleep 3600 | TERM=xterm ssh -q -tt -i /root/keys/alex@laptop -o StrictHostKeyChecking=no -o UserKnownHostsFile=/dev/null alex@127.0.0.1 top" >/dev/null 2>&1
setsid -f bash -c "sleep 3600 | sftp -q -i /root/keys/lea@studio -o StrictHostKeyChecking=no -o UserKnownHostsFile=/dev/null lea@127.0.0.1" >/dev/null 2>&1
setsid -f bash -c "sleep 3600 | ssh -q -tt -i /root/keys/nell@laptop -o StrictHostKeyChecking=no -o UserKnownHostsFile=/dev/null nell@127.0.0.1" >/dev/null 2>&1

# What was asked of root.
su - alex -c "echo $PASS | sudo -S -p '' systemctl reload ssh" || true
su - alex -c "echo wrong | sudo -S -p '' cat /etc/shadow" >/dev/null 2>&1 || true
su - lea -c "echo $PASS | sudo -S -p '' cat /etc/shadow" >/dev/null 2>&1 || true
su - nell -c "sudo MYSQL_PWD=not-to-be-read ls /root" >/dev/null 2>&1 || true
su - ci -c "sudo /usr/bin/systemctl restart ssh" >/dev/null 2>&1 || true

# Somebody who tries names.
for one in admin admin oracle test root; do
    ssh -q -o BatchMode=yes -o StrictHostKeyChecking=no -o UserKnownHostsFile=/dev/null -o PubkeyAuthentication=no "$one@127.0.0.1" true </dev/null >/dev/null 2>&1 || true
done
sleep 1
echo ready
