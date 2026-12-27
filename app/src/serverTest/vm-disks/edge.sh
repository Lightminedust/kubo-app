#!/bin/bash
# Prepares a throwaway machine for edgeTest: a real WireGuard interface, and two programs named cloudflared that never
# call anybody. The first is a service with its names in a file, the second a container that logs them as cloudflared
# does when they are kept by Cloudflare. Run as root.
command -v docker >/dev/null && docker compose version >/dev/null 2>&1 || { apt-get -o DPkg::Lock::Timeout=180 update -q; DEBIAN_FRONTEND=noninteractive apt-get -o DPkg::Lock::Timeout=180 install -y -q \
    --no-install-recommends docker.io docker-compose-v2 docker-buildx; } >/dev/null 2>&1
if ! ip link show wg-lab >/dev/null 2>&1; then
  ip link add wg-lab type wireguard && ip addr add 10.77.0.1/24 dev wg-lab && ip link set wg-lab up
fi
mkdir -p /etc/cloudflared /opt/lab
cat > /etc/cloudflared/config.yml <<'END'
tunnel: 6ff42ae2-765d-4adf-8112-31c55c1551ef
credentials-file: /etc/cloudflared/c2VjcmV0.json
ingress:
  - hostname: films.example.com
    service: http://localhost:8096
  - service: http_status:404
END
cat > /opt/lab/run.sh <<'END'
#!/bin/sh
printf '%s\n' '2026-12-22T10:00:00Z INF Updated to new configuration config="{\"ingress\":[{\"hostname\":\"photos.example.com\",\"originRequest\":{},\"service\":\"http://immich:2283\"},{\"service\":\"http_status:404\"}],\"warp-routing\":{\"enabled\":false}}" version=3'
exec /lab/cloudflared 1000000
END
chmod 755 /opt/lab/run.sh
# busybox answers to the name it is called by, so a copy under another name would refuse: a program of its own.
if [ ! -x /opt/lab/pause ]; then
  command -v gcc >/dev/null || DEBIAN_FRONTEND=noninteractive apt-get -o DPkg::Lock::Timeout=180 install -y -q --no-install-recommends gcc libc6-dev >/dev/null 2>&1
  printf '#include <unistd.h>\nint main(void){for(;;)pause();}\n' > /opt/lab/pause.c
  gcc -static -o /opt/lab/pause /opt/lab/pause.c
fi
systemctl stop cloudflared-lab 2>/dev/null; docker rm -f tunnel >/dev/null 2>&1
cp -f /opt/lab/pause /opt/lab/cloudflared
systemd-run -q --unit=cloudflared-lab /opt/lab/cloudflared tunnel run --token c2VjcmV0LWtlcHQ
docker run -d --name tunnel -v /opt/lab:/lab:ro busybox /lab/run.sh >/dev/null
sleep 1; pgrep -ax cloudflared | sed 's/--token.*/--token …/'; ip -br addr show wg-lab
