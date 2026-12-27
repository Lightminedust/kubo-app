#!/bin/bash
# Prepares a throwaway Ubuntu machine for hardwareTest: eight disks backed by files, a RAID 1, a btrfs and a ZFS pool
# on them, one disk alone and one with nothing on it, containers and a service that write there. Run as root. Its disks
# go with a reboot: run again, it makes them anew.
export DEBIAN_FRONTEND=noninteractive
if ! command -v targetcli mdadm zpool docker >/dev/null || ! command -v mkfs.btrfs >/dev/null; then
  apt-get -o DPkg::Lock::Timeout=180 update -q >/dev/null
  apt-get -o DPkg::Lock::Timeout=180 install -y -q --no-install-recommends targetcli-fb mdadm btrfs-progs zfsutils-linux docker.io >/dev/null 2>&1
fi
disks() { lsblk -dn -o NAME,VENDOR | awk '/LIO/ { print "/dev/" $1 }'; }
if [ "$(disks | wc -l)" != 8 ]; then
  modprobe tcm_loop; mkdir -p /var/lab
  wwn=$(targetcli /loopback create | grep -oE 'naa\.[0-9a-f]+' | head -n1)
  for i in 1 2 3 4 5 6 7 8; do
    targetcli /backstores/fileio create disk$i /var/lab/d$i.img 220M sparse=true write_back=false >/dev/null
    targetcli /loopback/$wwn/luns create /backstores/fileio/disk$i >/dev/null
  done
  sleep 1
fi
D=($(disks))
if [ ! -e /dev/md0 ]; then
  yes | mdadm --create /dev/md0 --level=1 --raid-devices=2 ${D[0]} ${D[1]} --metadata=1.2 --run >/dev/null 2>&1
  mkfs.ext4 -q /dev/md0
fi
mkdir -p /srv/media /srv/photos /mnt/old
mountpoint -q /srv/media || mount /dev/md0 /srv/media
[ -n "$(blkid -s LABEL -o value ${D[2]})" ] || mkfs.btrfs -q -f -L photos -d raid1 -m raid1 ${D[2]} ${D[3]}
mountpoint -q /srv/photos || mount ${D[2]} /srv/photos
if ! zpool list tank >/dev/null 2>&1; then
  docker rm -f backup >/dev/null 2>&1; rm -rf /tank
  zpool create -f tank mirror ${D[4]} ${D[5]} && zfs create tank/backup
fi
blkid ${D[6]} >/dev/null || mkfs.ext4 -q ${D[6]}
mountpoint -q /mnt/old || mount ${D[6]} /mnt/old
mkdir -p /srv/media/films /srv/media/music /srv/photos/library
[ -e /srv/media/films/a.bin ] || dd if=/dev/urandom of=/srv/media/films/a.bin bs=1M count=60 status=none
box() { name=$1; shift; docker inspect "$name" >/dev/null 2>&1 || docker run -d --name "$name" "$@" busybox sleep infinity >/dev/null; docker start "$name" >/dev/null; }
box jellyfin -v /srv/media/films:/films:ro -v /srv/media/music:/music
box immich -v /srv/photos/library:/upload
box backup -v /tank/backup:/backup -v /srv/photos:/from:ro
systemctl is-active -q recorder || systemd-run -q --unit=recorder sh -c 'exec 3>/srv/media/rec.log; while :; do date >&3; dd if=/dev/urandom of=/srv/media/flow bs=64k count=20 oflag=direct status=none; sleep 1; done'
grep -A1 '^md0' /proc/mdstat; zpool list -H; docker ps --format '{{.Names}}'
