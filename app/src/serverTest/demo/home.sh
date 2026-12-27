#!/bin/bash
# home of the filmed demonstrations: a small server in a cupboard, on a throwaway machine of this computer. Its large
# disks are files with nothing in them, its films are names. Run as root. Its disks go with a reboot: run again, it
# makes them anew. The name of the film that comes may follow: its virtual machines only run for theirs.
set -e
film=$1
export DEBIAN_FRONTEND=noninteractive LC_ALL=C.UTF-8 COMPOSE_ANSI=never
apt_get() { apt-get -o DPkg::Lock::Timeout=300 "$@" >/dev/null 2>&1; }
# A home connection drops now and then: what is there already is not asked for again, the rest is tried again.
pull() { for try in 1 2 3 4 5; do docker image inspect "$1" >/dev/null 2>&1 && return; docker pull -q "$1" >/dev/null 2>&1 || sleep 3; done; docker image inspect "$1" >/dev/null; }

if [ ! -e /var/lib/demo-built ]; then
  hostnamectl set-hostname home
  apt_get update
  apt_get install -y --no-install-recommends targetcli-fb mdadm btrfs-progs xfsprogs docker.io docker-compose-v2 ufw cron acl \
      rsyslog python3 curl zip unzip iptables
  systemctl disable -q --now apt-daily.timer apt-daily-upgrade.timer unattended-upgrades 2>/dev/null || true
  for i in nginx:1.27-alpine redis:7-alpine busybox:1.37; do pull $i; done
  mkdir -p /opt/build; curl -sfL https://get.k3s.io -o /opt/build/k3s.sh
  INSTALL_K3S_SKIP_START=true INSTALL_K3S_EXEC='server --disable traefik --disable metrics-server --write-kubeconfig-mode 600' sh /opt/build/k3s.sh >/dev/null 2>&1
  touch /var/lib/demo-built
fi

if [ ! -e /var/lib/demo-house ]; then
  # Libvirt and its machines: a tiny Linux that starts without the help of the processor.
  apt_get update
  apt_get install -y --no-install-recommends libvirt-daemon-system libvirt-clients qemu-system-x86 qemu-utils dnsmasq-base
  curl -sfL --retry 5 -o /var/lib/libvirt/images/base.img https://download.cirros-cloud.net/0.6.2/cirros-0.6.2-x86_64-disk.img
  echo '07e44a73e54c94d988028515403c1ed762055e01b83a767edf3c2b387f78ce00  /var/lib/libvirt/images/base.img' | sha256sum -c --quiet
  touch /var/lib/demo-house
fi

resolvectl dns eth0 9.9.9.9
# Kept for the next start too: the cluster's own name server reads it before this script runs.
mkdir -p /etc/systemd/resolved.conf.d; printf '[Resolve]\nDNS=9.9.9.9\n' > /etc/systemd/resolved.conf.d/dns.conf
# Four disks and what is made of them. What they say of themselves is a recording: see smartctl beside this file.
modprobe tcm_loop; mkdir -p /var/lab
if [ "$(lsblk -dn -o MODEL | grep -cE 'WDC|ST4000')" != 5 ]; then
  wwn=$(targetcli /loopback create | grep -oE 'naa\.[0-9a-f]+' | head -n1)
  n=0
  for model in 'WDC WD40EFPX-68C' 'WDC WD40EFPX-68C' 'ST4000VN006-3CW1' 'ST4000VN006-3CW1' 'WDC WD20EFRX-68E'; do
    n=$((n + 1)); size=4000787030016; [ $n = 5 ] && size=2000398934016
    targetcli /backstores/fileio create disk$n /var/lab/d$n.img $size sparse=true write_back=true >/dev/null
    for at in /sys/kernel/config/target/core/fileio_*/disk$n/wwn; do
      echo -n 'ATA' > $at/vendor_id 2>/dev/null || true; echo -n "$model" > $at/product_id 2>/dev/null || true
    done
    targetcli /loopback/$wwn/luns create /backstores/fileio/disk$n >/dev/null
  done
  sleep 1
fi
D=($(lsblk -dn -o NAME,MODEL | awk '/WDC|ST4000/ { print "/dev/" $1 }'))
# The first start in a while also has the kernel compare both halves of a mirror, for hours.
systemctl mask -q mdcheck_start.timer mdcheck_continue.timer mdcheck_start.service mdcheck_continue.service 2>/dev/null || true
systemctl stop mdcheck_start.service mdcheck_continue.service 2>/dev/null || true
systemctl reset-failed mdcheck_start.service mdcheck_continue.service 2>/dev/null || true
if [ ! -e /dev/md0 ]; then
  # With its bitmap, a mirror cut short by a stop of the machine copies again only what was being written. Without, it
  # copies four terabytes of nothing, which these hollow disks have no room for.
  mdadm --assemble /dev/md0 ${D[0]} ${D[1]} --run >/dev/null 2>&1 || {
    yes | mdadm --create /dev/md0 --level=1 --raid-devices=2 --assume-clean --bitmap=internal ${D[0]} ${D[1]} --metadata=1.2 --run >/dev/null 2>&1
    mkfs.xfs -q -f -K -l size=64m /dev/md0; }
fi
echo idle > /sys/block/md0/md/sync_action 2>/dev/null || true
mkdir -p /srv/media /srv/photos /srv/backup
mountpoint -q /srv/media || mount -o noatime /dev/md0 /srv/media
[ -n "$(blkid -s LABEL -o value ${D[2]})" ] || mkfs.btrfs -q -f -K -L photos -d raid1 -m raid1 ${D[2]} ${D[3]}
btrfs device scan >/dev/null
mountpoint -q /srv/photos || mount ${D[2]} /srv/photos
blkid ${D[4]} >/dev/null || mkfs.xfs -q -f -K -l size=64m ${D[4]}
mountpoint -q /srv/backup || mount -o noatime ${D[4]} /srv/backup
if [ ! -d /srv/media/films ]; then
  mkdir -p /srv/media/{films,series,music} /srv/photos/library/{2023,2024,2025,2026} /srv/backup/{laptop,phone,photos}
  give() { fallocate -l "$1" "$2"; }
  while IFS='|' read -r size name; do give "$size" "/srv/media/films/$name"; done <<'END'
38G|Nosferatu (1922).mkv
44G|Metropolis (1927).mkv
31G|The General (1926).mkv
29G|A Trip to the Moon (1902).mkv
36G|The Gold Rush (1925).mkv
41G|Safety Last (1923).mkv
33G|The Phantom of the Opera (1925).mkv
52G|Sunrise (1927).mkv
END
  for s in 1 2 3 4; do mkdir -p "/srv/media/series/The Workshop/Season $s"; for e in 1 2 3 4 5 6 7 8; do give 58G "/srv/media/series/The Workshop/Season $s/S0${s}E0$e.mkv"; done; done
  for a in 'String Quartet' 'Night Trains' 'Garden'; do mkdir -p "/srv/media/music/$a"; for t in 1 2 3 4 5; do give 42M "/srv/media/music/$a/0$t.flac"; done; done
  for y in 2023 2024 2025 2026; do for i in 1 2 3; do give 95G /srv/photos/library/$y/archive-$i.tar; done; done
  give 1260G /srv/backup/laptop/laptop.img; give 210G /srv/backup/phone/phone.tar; give 180G /srv/backup/photos/photos.tar
fi

# The programs of a home, by their names: each answers a page, and says in its journal what such a program says there.
# A line is the seconds before it, then its words; the last ones come back for as long as it runs.
app() {
  mkdir -p /opt/build/$2; cat > /opt/build/$2/said.new
  cat > /opt/build/$2/start <<'END'
#!/bin/sh
say() { while read -r wait line; do sleep $wait; echo "$(date +%T) $line"; done; }
(say < /said; while :; do tail -n 3 /said | say; done) &
exec nginx -g 'daemon off;'
END
  chmod 755 /opt/build/$2/start
  cat > /opt/build/$2/Dockerfile.new <<END
FROM nginx:1.27-alpine
RUN sed -i 's/ notice;/ error;/' /etc/nginx/nginx.conf
COPY said /said
COPY start $3
ENTRYPOINT ["$3"]
CMD []
END
  if ! cmp -s /opt/build/$2/said.new /opt/build/$2/said || ! cmp -s /opt/build/$2/Dockerfile.new /opt/build/$2/Dockerfile; then
    mv /opt/build/$2/said.new /opt/build/$2/said; mv /opt/build/$2/Dockerfile.new /opt/build/$2/Dockerfile
    docker build -q -t $1 /opt/build/$2 >/dev/null
  fi
  rm -f /opt/build/$2/*.new
}
app jellyfin/jellyfin:10.10 jellyfin /jellyfin/jellyfin <<'END'
0 [INF] Main: Jellyfin version: 10.10.3
1 [INF] Main: Kestrel is listening on 0.0.0.0
1 [INF] LibraryManager: 8 films, 32 episodes, 15 songs
140 [INF] Scan Media Library completed after 4 seconds
210 [INF] SessionManager: playback of Metropolis (1927) started
260 [INF] SessionManager: playback stopped at 00:04:20
END
app immich-app/immich-server:v1.120 immich /usr/src/app/start.sh <<'END'
1 LOG [Api] Immich Server is listening on port 2283
1 LOG [StorageService] /upload is writable
2 LOG [Microservices] queue thumbnails: 12 done, 0 failed
150 LOG [LibraryService] 1 new asset from a phone
170 LOG [Microservices] queue thumbnails: 1 done, 0 failed
230 LOG [Microservices] queue faces: 1 done, 0 failed
END
app home-assistant/home-assistant:stable homeassistant /init <<'END'
1 INFO [homeassistant.core] Starting Home Assistant
2 INFO [homeassistant.components.mqtt] Connected, 14 devices
160 INFO [automation.evening_lights] Running automation actions
190 INFO [climate.living_room] 20.5 °C, heating off
240 INFO [homeassistant.components.sun] Sunset at 16:56
END
app paperless-ngx/paperless-ngx:2.13 paperless /sbin/docker-entrypoint.sh <<'END'
1 [INFO] [paperless.consumer] Watching /consume for new documents
180 [INFO] [paperless.consumer] Consuming invoice-2026-12.pdf
6 [INFO] [paperless.consumer] Document invoice-2026-12 consumed
250 [INFO] [paperless.index] Index optimized
END

mkdir -p /srv/home
pull traefik:v3.6
cat > /srv/home/compose.yml <<'END'
services:
  traefik:
    image: traefik:v3.6
    command: ["--providers.docker=true", "--providers.docker.exposedbydefault=false", "--entrypoints.web.address=:80"]
    ports: ["80:80"]
    volumes: ["/var/run/docker.sock:/var/run/docker.sock:ro"]
    restart: unless-stopped
  jellyfin:
    image: jellyfin/jellyfin:10.10
    ports: ["8096:80"]
    volumes: ["/srv/media:/media:ro", "jellyfin-config:/config"]
    labels:
      traefik.enable: "true"
      traefik.http.routers.films.rule: Host(`films.home.example.com`)
      traefik.http.services.films.loadbalancer.server.port: "80"
    restart: unless-stopped
  immich:
    image: immich-app/immich-server:v1.120
    ports: ["2283:80"]
    volumes: ["/srv/photos/library:/upload"]
    depends_on: [immich-cache]
    labels:
      traefik.enable: "true"
      traefik.http.routers.photos.rule: Host(`photos.home.example.com`)
      traefik.http.services.photos.loadbalancer.server.port: "80"
    restart: unless-stopped
  immich-cache:
    image: redis:7-alpine
    restart: unless-stopped
  homeassistant:
    image: home-assistant/home-assistant:stable
    ports: ["8123:80"]
    volumes: ["ha-config:/config"]
    restart: unless-stopped
  paperless:
    image: paperless-ngx/paperless-ngx:2.13
    ports: ["8010:80"]
    volumes: ["/srv/backup/photos:/export", "paperless-data:/data"]
    labels:
      traefik.enable: "true"
      traefik.http.routers.papers.rule: Host(`papers.home.example.com`)
      traefik.http.services.papers.loadbalancer.server.port: "80"
    restart: unless-stopped
volumes:
  jellyfin-config:
  ha-config:
  paperless-data:
END
# Redis complains in its journal until the machine is set the way it asks.
echo 'vm.overcommit_memory = 1' > /etc/sysctl.d/90-redis.conf; sysctl -q -p /etc/sysctl.d/90-redis.conf
(cd /srv/home && docker compose up -d --remove-orphans >/dev/null 2>&1
 if docker compose logs immich-cache 2>/dev/null | grep -q overcommit; then docker compose up -d --force-recreate immich-cache >/dev/null 2>&1; fi)

# A shop on the same machine's small cluster: what runs well, a worker that lacks a setting, reports that want more
# memory than they are given, and the way in from outside. Its pictures are one small image under the names of the shop.
# It opens fifteen ports of its own and takes a third of the memory: it only runs for its film.
systemctl disable -q k3s 2>/dev/null || true
if [ -n "$film" ] && [ "$film" != cluster ]; then
  if systemctl is-active -q k3s || ip link show cni0 >/dev/null 2>&1; then k3s-killall.sh >/dev/null 2>&1 || true; fi
else
systemctl start k3s
until k3s kubectl get --raw /readyz >/dev/null 2>&1; do sleep 1; done
# Kubernetes throws away the images nothing uses when room runs short: the missing ones are put back.
images=$(k3s ctr images ls -q)
missing() { ! grep -qx "$1" <<< "$images"; }
if missing docker.io/library/busybox:1.37; then docker save busybox:1.37 | k3s ctr images import - >/dev/null; fi
if missing docker.io/library/redis:7-alpine; then docker save redis:7-alpine | k3s ctr images import - >/dev/null; fi
for name in shop/api:2.3 shop/front:2.3 shop/worker:2.3 shop/reports:0.9 tools/uptime:1.23; do
  if missing registry.example.com/$name; then
    k3s ctr images tag docker.io/library/busybox:1.37 registry.example.com/$name >/dev/null
  fi
done
if [ ! -f /var/lib/demo-cluster ]; then
  cat > /root/shop.yaml <<'END'
apiVersion: v1
kind: Namespace
metadata: {name: shop}
---
apiVersion: v1
kind: Namespace
metadata: {name: tools}
---
apiVersion: apps/v1
kind: Deployment
metadata: {name: api, namespace: shop}
spec:
  replicas: 2
  selector: {matchLabels: {app: api}}
  template:
    metadata: {labels: {app: api}}
    spec:
      terminationGracePeriodSeconds: 1
      containers:
        - name: api
          image: registry.example.com/shop/api:2.3
          command: ["sh", "-c", "mkdir -p /w; echo ok > /w/index.html; httpd -p 8080 -h /w; while true; do echo \"$(date -Iseconds) info  GET /products 200\"; sleep 4; done"]
          ports: [{containerPort: 8080}]
          resources: {requests: {cpu: 50m, memory: 32Mi}, limits: {memory: 64Mi}}
---
apiVersion: apps/v1
kind: Deployment
metadata: {name: front, namespace: shop}
spec:
  replicas: 2
  selector: {matchLabels: {app: front}}
  template:
    metadata: {labels: {app: front}}
    spec:
      terminationGracePeriodSeconds: 1
      containers:
        - name: front
          image: registry.example.com/shop/front:2.3
          command: ["sh", "-c", "mkdir -p /w; echo shop > /w/index.html; exec httpd -f -p 80 -h /w"]
          ports: [{containerPort: 80}]
          resources: {requests: {cpu: 20m, memory: 16Mi}, limits: {memory: 48Mi}}
---
apiVersion: apps/v1
kind: Deployment
metadata: {name: worker, namespace: shop}
spec:
  replicas: 1
  selector: {matchLabels: {app: worker}}
  template:
    metadata: {labels: {app: worker}}
    spec:
      terminationGracePeriodSeconds: 1
      containers:
        - name: worker
          image: registry.example.com/shop/worker:2.3
          command: ["sh", "-c", "echo 'info  connected to redis:6379'; sleep 2; echo 'error SMTP_HOST is not set'; exit 3"]
---
apiVersion: apps/v1
kind: Deployment
metadata: {name: reports, namespace: shop}
spec:
  replicas: 1
  selector: {matchLabels: {app: reports}}
  template:
    metadata: {labels: {app: reports}}
    spec:
      terminationGracePeriodSeconds: 1
      containers:
        - name: reports
          image: registry.example.com/shop/reports:0.9
          command: ["sh", "-c", "echo 'info  building the yearly report'; sleep 1; head -c 40m /dev/zero | tail | wc -c; echo 'info  report ready'; sleep 86400"]
          resources: {requests: {memory: 16Mi}, limits: {memory: 24Mi}}
---
apiVersion: apps/v1
kind: StatefulSet
metadata: {name: redis, namespace: shop}
spec:
  serviceName: redis
  replicas: 1
  selector: {matchLabels: {app: redis}}
  template:
    metadata: {labels: {app: redis}}
    spec:
      terminationGracePeriodSeconds: 1
      containers:
        - {name: redis, image: "redis:7-alpine", ports: [{containerPort: 6379}]}
---
apiVersion: apps/v1
kind: Deployment
metadata: {name: uptime, namespace: tools}
spec:
  replicas: 1
  selector: {matchLabels: {app: uptime}}
  template:
    metadata: {labels: {app: uptime}}
    spec:
      terminationGracePeriodSeconds: 1
      containers:
        - {name: uptime, image: registry.example.com/tools/uptime:1.23, command: ["sleep", "864000"]}
---
apiVersion: v1
kind: Service
metadata: {name: api, namespace: shop}
spec: {selector: {app: api}, ports: [{port: 80, targetPort: 8080}]}
---
apiVersion: v1
kind: Service
metadata: {name: front, namespace: shop}
spec: {selector: {app: front}, ports: [{port: 80, targetPort: 80}]}
---
apiVersion: v1
kind: Service
metadata: {name: redis, namespace: shop}
spec: {clusterIP: None, selector: {app: redis}, ports: [{port: 6379}]}
---
apiVersion: networking.k8s.io/v1
kind: Ingress
metadata: {name: shop, namespace: shop}
spec:
  rules:
    - host: shop.home.example.com
      http:
        paths:
          - {path: /api, pathType: Prefix, backend: {service: {name: api, port: {number: 80}}}}
          - {path: /, pathType: Prefix, backend: {service: {name: front, port: {number: 80}}}}
END
  k3s kubectl apply -f /root/shop.yaml >/dev/null
  touch /var/lib/demo-cluster
fi
# As the films left it: what was given to the reports, the copies, and the history of the last film.
k3s kubectl apply -f /root/shop.yaml >/dev/null 2>&1 || true
k3s kubectl delete pods -A --field-selector=status.phase=Failed --wait=false >/dev/null 2>&1 || true
k3s kubectl -n shop wait --for=condition=Available deploy/api deploy/front --timeout=90s >/dev/null 2>&1 || true
fi

if [ -f /home/deploy/smartctl ]; then install -m 755 /home/deploy/smartctl /usr/local/sbin/smartctl; fi
rm -f /tmp/smart-*
# The names and serial numbers of the disks, the way a machine of that kind would give them.
D=($(lsblk -dn -o NAME,MODEL | awk '/WDC|ST4000/ { print $1 }'))
{
  n=0
  for serial in WD-WX42D31 WD-WX42E07 ZW60A1K4 ZW60B7Q2 WD-WCC4M6; do
    echo "KERNEL==\"${D[$n]}\", SUBSYSTEM==\"block\", ENV{SCSI_IDENT_SERIAL}=\"$serial\", ENV{ID_SCSI_SERIAL}=\"$serial\", ENV{ID_SERIAL_SHORT}=\"$serial\""
    n=$((n + 1))
  done
  echo "KERNEL==\"$(lsblk -no PKNAME "$(findmnt -no SOURCE /)")\", SUBSYSTEM==\"block\", ENV{ID_VENDOR}=\"ATA\", ENV{ID_VENDOR_ENC}=\"ATA\", ENV{ID_MODEL}=\"INTEL_SSDSA2VP020G2\", ENV{ID_MODEL_ENC}=\"INTEL SSDSA2VP020G2\", ENV{ID_SERIAL_SHORT}=\"CVLP1204\", ENV{ID_SCSI_SERIAL}=\"CVLP1204\", ATTR{queue/rotational}=\"0\""
} > /etc/udev/rules.d/99-names.rules
udevadm control --reload; udevadm trigger --action=change --subsystem-match=block; udevadm settle
# Something is always being written at home.
systemctl is-active -q recorder || systemd-run -q --unit=recorder sh -c 'while :; do dd if=/dev/urandom of=/srv/media/recording.ts bs=64k count=40 oflag=direct status=none; sleep 1; done'
# The machine says what it is made of; this one says what it stands for.
mkdir -p /run/board; echo 'Dell Inc.' > /run/board/sys_vendor; echo 'OptiPlex 3080 Micro' > /run/board/product_name; echo 35 > /run/board/chassis_type; echo 'ATA     ' > /run/board/vendor
system=$(readlink -f /sys/block/$(lsblk -no PKNAME "$(findmnt -no SOURCE /)")/device)/vendor
mountpoint -q $system || mount --bind /run/board/vendor $system
printf '#!/bin/sh\necho none; exit 1\n' > /usr/local/bin/systemd-detect-virt; chmod 755 /usr/local/bin/systemd-detect-virt
for f in sys_vendor product_name chassis_type; do mountpoint -q /sys/class/dmi/id/$f || mount --bind /run/board/$f /sys/devices/virtual/dmi/id/$f; done

# What a machine in a house has and a rented one has not. Its heat, its fan and the battery that keeps it on answer
# like the real ones; nothing here is ever reached from outside this computer.
mkdir -p /run/board/hwmon/hwmon0 /run/board/hwmon/hwmon1 /run/board/power
echo coretemp > /run/board/hwmon/hwmon0/name; echo 'Package id 0' > /run/board/hwmon/hwmon0/temp1_label
echo 51000 > /run/board/hwmon/hwmon0/temp1_input; echo 100000 > /run/board/hwmon/hwmon0/temp1_crit
echo dell_smm > /run/board/hwmon/hwmon1/name; echo 'Processor Fan' > /run/board/hwmon/hwmon1/fan1_label
echo 1180 > /run/board/hwmon/hwmon1/fan1_input
mountpoint -q /sys/class/hwmon || mount --bind /run/board/hwmon /sys/class/hwmon
systemctl is-active -q warmth || systemd-run -q --unit=warmth sh -c 'while :; do echo $((49000 + $(od -An -N1 -tu1 /dev/urandom) * 16)) > /run/board/hwmon/hwmon0/temp1_input; echo $((1150 + $(od -An -N1 -tu1 /dev/urandom) / 4)) > /run/board/hwmon/hwmon1/fan1_input; sleep 5; done'
cat > /usr/local/bin/upsc <<'END'
#!/bin/sh
# The battery of the filmed home. /run/mains-cut says since when the mains are gone.
[ "$1" = -l ] && { echo ups; exit; }
charge=100; left=2520; status=OL
if [ -e /run/mains-cut ]; then
  gone=$(($(date +%s) - $(cat /run/mains-cut))); charge=$((99 - gone / 6)); left=$((2460 - gone * 12)); status='OB DISCHRG'
  [ $charge -ge 20 ] || charge=20; [ $left -ge 300 ] || left=300
fi
printf 'battery.charge: %s\nbattery.runtime: %s\ndevice.model: Back-UPS ES 850\nups.load: 18\nups.status: %s\n' $charge $left "$status"
END
chmod 755 /usr/local/bin/upsc; rm -f /run/mains-cut
# Its network card starts it when it is called.
echo enabled > /run/board/power/wakeup
power=$(readlink -f /sys/class/net/eth0/device)/power
mountpoint -q $power || mount --bind /run/board/power $power

# Its private network and its tunnel: an interface and two programs that answer what the real ones do, and call nobody.
ip link show tailscale0 >/dev/null 2>&1 || { ip link add tailscale0 type dummy; ip addr add 100.101.24.8/32 dev tailscale0; ip link set tailscale0 up; }
cat > /usr/local/bin/tailscale <<'END'
#!/bin/sh
case "$1" in
  status) printf '{\n  "BackendState": "Running",\n  "Self": {\n    "DNSName": "home.tail4c21.ts.net.",\n    "TailscaleIPs": [\n      "100.101.24.8"\n    ]\n  }\n}\n' ;;
  serve) echo '{"TCP":{"443":{"HTTPS":true}},"Web":{"home.tail4c21.ts.net:443":{"Handlers":{"/":{"Proxy":"http://127.0.0.1:8123"}}}}}' ;;
esac
END
chmod 755 /usr/local/bin/tailscale
mkdir -p /etc/cloudflared /opt/home
cat > /etc/cloudflared/config.yml <<'END'
tunnel: 6ff42ae2-765d-4adf-8112-31c55c1551ef
credentials-file: /etc/cloudflared/home.json
ingress:
  - hostname: films.example.com
    service: http://localhost:8096
  - hostname: photos.example.com
    service: http://localhost:2283
  - service: http_status:404
END
cat > /opt/home/tunnel.py <<'END'
import http.server
class Ready(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        said = b'{"status":200,"readyConnections":4}'
        self.send_response(200); self.send_header('Content-Length', str(len(said))); self.end_headers(); self.wfile.write(said)
    def log_message(self, *said): pass
http.server.HTTPServer(('127.0.0.1', 20241), Ready).serve_forever()
END
if ! systemctl is-active -q cloudflared; then
  cp -f "$(readlink -f /usr/bin/python3)" /opt/home/cloudflared
  systemd-run -q --unit=cloudflared -E PYTHONHOME=/usr --description='cloudflared' /opt/home/cloudflared /opt/home/tunnel.py --config /etc/cloudflared/config.yml --metrics 127.0.0.1:20241 tunnel run
fi

# Its virtual machines: they take the processor to start, so they wait for their own film.
export LIBVIRT_DEFAULT_URI=qemu:///system
until virsh list >/dev/null 2>&1; do sleep 0.5; done
virsh net-autostart default --disable >/dev/null 2>&1 || true
guest() {
  virsh dominfo "$1" >/dev/null 2>&1 && return
  qemu-img create -q -f qcow2 -b base.img -F qcow2 "/var/lib/libvirt/images/$1.qcow2" "$4"
  cat > /tmp/guest.xml <<END
<domain type='qemu'>
  <name>$1</name><memory unit='MiB'>$2</memory><vcpu>$3</vcpu>
  <os><type arch='x86_64'>hvm</type></os><features><acpi/></features>
  <devices>
    <disk type='file' device='disk'><driver name='qemu' type='qcow2'/><source file='/var/lib/libvirt/images/$1.qcow2'/><target dev='vda' bus='virtio'/></disk>
    <interface type='network'><source network='default'/><model type='virtio'/></interface>
    <serial type='pty'/><memballoon model='virtio'><stats period='5'/></memballoon>
  </devices>
</domain>
END
  virsh define /tmp/guest.xml >/dev/null
}
guest pihole 256 1 8G; guest gitea 512 2 32G; guest debian-13 768 2 20G; guest windows-11 1024 2 64G
virsh autostart pihole >/dev/null; virsh autostart gitea >/dev/null
virsh list --name | while read -r one; do
  case "$film:$one" in *:|guests:pihole|guests:gitea) ;; *) virsh destroy "$one" >/dev/null ;; esac
done
if [ "$film" != guests ]; then
  virsh net-destroy default >/dev/null 2>&1 || true
else
  virsh net-start default >/dev/null 2>&1 || true
  for one in pihole gitea; do virsh start $one >/dev/null 2>&1 || true; done
  virsh snapshot-list gitea --name | while read -r kept; do [ -z "$kept" ] || virsh snapshot-delete gitea "$kept" >/dev/null; done
  for i in $(seq 1 90); do [ "$(virsh net-dhcp-leases default | grep -c ipv4)" -ge 2 ] && break; sleep 2; done
fi
docker ps --format '{{.Names}}  {{.Status}}'; lsblk -o NAME,SIZE,VENDOR,MODEL,MOUNTPOINT; df -h | grep srv; du -sh /var/lab
