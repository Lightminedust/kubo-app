# Makes the packages of a small shop, and the folder apt gets them from.
set -e
shop=/opt/shop; mkdir -p "$shop"
# name version needs summary, then a function that fills its folder
make() {
  dir=/opt/build/$1; rm -rf "$dir"; mkdir -p "$dir/DEBIAN"
  printf 'Package: %s\nVersion: %s\nArchitecture: all\nMaintainer: The shop <shop@example.com>\nSection: misc\nPriority: optional\nInstalled-Size: %s\nDepends: %s\nDescription: %s\n Made for the tests of Kubo.\n' \
    "$1" "$2" "${5:-20}" "$3" "$4" > "$dir/DEBIAN/control"
}
build() { chmod 755 "$dir"/DEBIAN/p* 2>/dev/null || true; dpkg-deb --root-owner-group --build "$dir" "$1" >/dev/null; }
unit() { mkdir -p "$dir/usr/lib/systemd/system"; printf '[Unit]\nDescription=%s\n[Service]\nExecStart=%s\nRestart=always\n[Install]\nWantedBy=multi-user.target\n' "$2" "$3" > "$dir/usr/lib/systemd/system/$1.service"; }

for version in 1.0 1.1; do
  make shop-api $version python3 'The interface of the shop'
  unit shop-api 'Shop API' '/usr/bin/python3 /usr/share/shop/api.py'
  mkdir -p "$dir/usr/share/shop"
  cat > "$dir/usr/share/shop/api.py" <<'PY'
import http.server, ssl
ssl.create_default_context()
http.server.ThreadingHTTPServer(("0.0.0.0", 8443), http.server.SimpleHTTPRequestHandler).serve_forever()
PY
  build "$shop/shop-api_${version}_all.deb"

  # Its settings change with its version: those of the server were changed too, and stay.
  make shop-agent $version python3 'The agent of the shop'
  unit shop-agent 'Shop agent' '/usr/bin/python3 /usr/share/shop/agent.py'
  mkdir -p "$dir/usr/share/shop" "$dir/etc"
  printf 'import time\nwhile True: time.sleep(60)\n' > "$dir/usr/share/shop/agent.py"
  printf '# The agent of the shop\nversion = %s\n' $version > "$dir/etc/shop-agent.conf"
  echo /etc/shop-agent.conf > "$dir/DEBIAN/conffiles"
  printf '#!/bin/sh\nif [ "$1" = configure ] && [ -d /run/systemd/system ]; then systemctl daemon-reload; deb-systemd-invoke restart shop-agent.service || true; fi\n' > "$dir/DEBIAN/postinst"
  build "$shop/shop-agent_${version}_all.deb"
done

# It takes its time, so that the line can be cut meanwhile.
make shop-slow 1.0 python3 'A long time to set up'
printf '#!/bin/sh\ni=0; while [ $i -lt 12 ]; do echo "step $i"; sleep 1; i=$((i+1)); done\n' > "$dir/DEBIAN/postinst"
build "$shop/shop-slow_1.0_all.deb"

# It fails for as long as a folder is missing.
make shop-broken 1.0 python3 'It cannot be set up'
printf '#!/bin/sh\n[ -d /srv/shop ] || { echo "shop-broken: /srv/shop is missing" >&2; exit 3; }\n' > "$dir/DEBIAN/postinst"
build "$shop/shop-broken_1.0_all.deb"

make shop-loose 0.9 libc6 'Nobody sends its corrections'
build /opt/shop-loose_0.9_all.deb

rm -rf /opt/build
cd "$shop" && { for deb in *.deb; do dpkg-deb -f "$deb"; echo "Filename: ./$deb"; echo "Size: $(stat -c %s "$deb")"; echo "SHA256: $(sha256sum "$deb" | cut -d' ' -f1)"; echo; done; } > Packages
echo 'deb [trusted=yes] file:/opt/shop ./' > /etc/apt/sources.list.d/shop.list
