# Programs of the same names as those Kubo works with, a few lines long, and the folder apt gets them from: what installing them does is
# tried without a network. One cannot be set up, one needs something nobody offers. Then what is found on a server that lacks them.
set -e
tools=/opt/tools; mkdir -p "$tools" /opt/build
# name version needs file
make() {
  dir=/opt/build/$1; mkdir -p "$dir/DEBIAN" "$dir$(dirname "$4")"
  printf 'Package: %s\nVersion: %s\nArchitecture: all\nMaintainer: The shop <shop@example.com>\nPriority: optional\nInstalled-Size: 1200\n%sDescription: %s\n' \
    "$1" "$2" "${3:+Depends: $3
}" "$1 for the tests of Kubo" > "$dir/DEBIAN/control"
  printf '#!/bin/sh\necho "%s %s"\n' "$1" "$2" > "$dir$4"; chmod 755 "$dir$4"
  [ -z "$5" ] || { printf '#!/bin/sh\n%s\n' "$5" > "$dir/DEBIAN/postinst"; chmod 755 "$dir/DEBIAN/postinst"; }
  dpkg-deb --root-owner-group --build "$dir" "$tools/$1.deb" >/dev/null
}
make shellcheck 0.10.0-1 '' /usr/bin/shellcheck
make zip 3.0-15 '' /usr/bin/zip
make zstd 1.5.7-1 '' /usr/bin/zstd
make git 1:2.47.3-0+deb13u1 '' /usr/bin/git
make gh 2.46.0-3 '' /usr/bin/gh
make shop-sql 1.0 '' /usr/share/shop-sql
make sqlite3 3.46.1-7 shop-sql /usr/bin/sqlite3
make smartmontools 7.4-3 '' /usr/sbin/smartctl 'i=0; while [ $i -lt 4 ]; do echo "step $i"; sleep 1; i=$((i+1)); done'
make whois 5.6.4 '' /usr/bin/whois 'echo "whois: it cannot be set up" >&2; exit 3'
make mtr-tiny 0.95 'nobody-has-it (>= 2)' /usr/bin/mtr
rm -rf /opt/build
cd "$tools" && { for deb in *.deb; do dpkg-deb -f "$deb"; echo "Filename: ./$deb"; echo "Size: $(stat -c %s "$deb")"; echo "SHA256: $(sha256sum "$deb" | cut -d' ' -f1)"; echo; done; } > Packages
rm -f /etc/apt/sources.list /etc/apt/sources.list.d/*
echo 'deb [trusted=yes] file:/opt/tools ./' > /etc/apt/sources.list.d/tools.list

mkdir -p /srv/shop/.git /srv/backup
printf '[remote "origin"]\n\turl = https://github.com/acme/shop-web.git\n' > /srv/shop/.git/config
echo '{"name":"shop"}' > /srv/shop/package.json
for day in 1 2 3; do echo x > /srv/backup/shop-$day.tar.zst; done
printf 'SQLite format 3\000' > /srv/shop/orders.db
echo 'not one' > /srv/shop/other.db
for one in backup clean report; do printf '#!/bin/sh\necho %s\n' $one > /usr/local/bin/$one.sh; done
i=0; while [ $i -lt 25 ]; do logger -t sshd "Failed password for invalid user admin from 203.0.113.7 port 40$i ssh2"; i=$((i+1)); done
rm -f /opt/make-*.sh
