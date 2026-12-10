# Kubo's WireGuard bridges, driven over SSH: no agent stays on the server.
# Every interface Kubo makes is named wg-kuboN. Its conf starts with "# kubo key=value" lines, its private key sits
# beside it in wg-kuboN.key and never leaves the server, and its firewall is the nftables table kubo_wg_kuboN,
# written in the conf's PostUp line.
# Each function prints tab-separated records, one per line, ending with END. Private keys are never printed.

kubo_tab() {
    printf '%s' "$1"
    shift
    for field in "$@"; do
        printf '\t%s' "$(printf '%s' "$field" | tr '\t\n' '  ')"
    done
    printf '\n'
}

kubo_ufw() {
    if ! command -v ufw >/dev/null 2>&1; then
        echo none
    elif ufw status 2>/dev/null | head -1 | grep -q 'Status: active'; then
        echo active
    else
        echo inactive
    fi
}

# What a server has: its system, tools, firewall, addresses, ports in use, the connections open now, and the bridges
# Kubo made there. Read as the account it says ROOT no: the firewall and /etc/wireguard stay closed and are said to.
kubo_wg_read() {
    kubo_tab NOW "$(date +%s)"
    kubo_tab ME "$(hostname)"
    if [ "$(id -u)" = 0 ]; then kubo_root=1; kubo_tab ROOT yes; else kubo_root=; kubo_tab ROOT no; fi
    if [ -r /etc/os-release ]; then kubo_tab OS "$(. /etc/os-release; printf '%s' "${PRETTY_NAME:-$NAME}")"; fi
    kubo_tab KERNEL "$(uname -r)"
    kubo_tab UPTIME "$(cut -d. -f1 /proc/uptime 2>/dev/null)"
    ip -4 route show default 2>/dev/null | head -1 | sed -n 's/^default via \([^ ]*\) dev \([^ ]*\).*/\1 \2/p' | while read -r gw dev; do kubo_tab ROUTE "$gw" "$dev"; done
    if command -v wg >/dev/null 2>&1 && command -v wg-quick >/dev/null 2>&1; then kubo_tab WG yes; else kubo_tab WG no; fi
    if command -v nft >/dev/null 2>&1; then kubo_tab NFT yes; else kubo_tab NFT no; fi
    if [ -d /sys/module/wireguard ] || modinfo wireguard >/dev/null 2>&1; then kubo_tab MODULE yes; else kubo_tab MODULE no; fi
    if [ -n "$kubo_root" ]; then kubo_tab UFW "$(kubo_ufw)"
    elif command -v ufw >/dev/null 2>&1; then kubo_tab UFW unknown
    else kubo_tab UFW none; fi
    for tool in apt-get dnf yum apk pacman zypper; do
        if command -v "$tool" >/dev/null 2>&1; then kubo_tab PKG "$tool"; break; fi
    done
    ip -4 -o addr show 2>/dev/null | while read -r _ dev _ cidr _; do kubo_tab ADDR4 "$dev" "$cidr"; done
    for dev in /sys/class/net/*; do kubo_tab NET "$(basename "$dev")"; done
    if [ -n "$kubo_root" ]; then
        for conf in /etc/wireguard/*.conf; do [ -f "$conf" ] && kubo_tab CONF "$(basename "$conf" .conf)"; done
    fi
    ss -lunH 2>/dev/null | while read -r _ _ _ local _; do kubo_tab UDP "${local##*:}"; done
    ss -ltnpH 2>/dev/null | while read -r _ _ _ local _ process; do
        name=$(printf '%s' "$process" | sed -n 's/^users:(("\([^"]*\)".*/\1/p')
        kubo_tab TCP "${local##*:}" "${local%:*}" "$name"
    done
    ss -tnH state established 2>/dev/null | head -400 | while read -r _ _ local peer _; do
        kubo_tab EST "${local%:*}" "${local##*:}" "${peer%:*}" "${peer##*:}"
    done
    if [ -z "$kubo_root" ]; then kubo_tab CLOSED wireguard; kubo_tab END; return; fi
    for conf in /etc/wireguard/wg-kubo*.conf; do
        [ -f "$conf" ] || continue
        i=$(basename "$conf" .conf)
        kubo_tab BRIDGE "$i"
        sed -n 's/^# kubo \([a-z-]*\)=\(.*\)$/\1 \2/p' "$conf" | while read -r key value; do
            kubo_tab META "$i" "$key" "$value"
        done
        kubo_tab ADDR "$i" "$(sed -n 's/^Address *= *//p' "$conf" | head -1)"
        kubo_tab LISTEN "$i" "$(sed -n 's/^ListenPort *= *//p' "$conf" | head -1)"
        kubo_tab ENDPOINT "$i" "$(sed -n 's/^Endpoint *= *//p' "$conf" | head -1)"
        kubo_tab PEERKEY "$i" "$(sed -n 's/^PublicKey *= *//p' "$conf" | head -1)"
        kubo_tab ENABLED "$i" "$(systemctl is-enabled "wg-quick@$i" 2>/dev/null || true)"
        kubo_tab ACTIVE "$i" "$(systemctl is-active "wg-quick@$i" 2>/dev/null || true)"
        if [ -d "/sys/class/net/$i" ] && command -v wg >/dev/null 2>&1; then
            kubo_tab UP "$i"
            kubo_tab PUBLIC "$i" "$(wg show "$i" public-key 2>/dev/null)"
            wg show "$i" latest-handshakes 2>/dev/null | while read -r peer at; do kubo_tab HANDSHAKE "$i" "$peer" "$at"; done
            wg show "$i" transfer 2>/dev/null | while read -r peer rx tx; do kubo_tab TRANSFER "$i" "$peer" "$rx" "$tx"; done
            wg show "$i" endpoints 2>/dev/null | while read -r peer seen; do kubo_tab SEEN "$i" "$peer" "$seen"; done
        fi
        if grep -q "^PostUp = nft 'table inet kubo_" "$conf"; then kubo_tab GUARD "$i"; fi
        if [ "$(kubo_ufw)" = active ]; then
            ufw status 2>/dev/null | grep -F "# kubo $i" | while read -r rule; do kubo_tab UFWRULE "$i" "$rule"; done
        fi
    done
    kubo_tab END
}

# The distribution's own wireguard-tools, and nftables when it is missing: nothing else.
kubo_wg_install() {
    wanted=wireguard-tools
    command -v nft >/dev/null 2>&1 || wanted="$wanted nftables"
    if command -v apt-get >/dev/null 2>&1; then
        DEBIAN_FRONTEND=noninteractive apt-get install -y -q --no-install-recommends $wanted >/dev/null 2>&1 \
            || { apt-get update -q >/dev/null 2>&1; DEBIAN_FRONTEND=noninteractive apt-get install -y -q --no-install-recommends $wanted >/dev/null; }
    elif command -v dnf >/dev/null 2>&1; then dnf install -y -q $wanted >/dev/null
    elif command -v yum >/dev/null 2>&1; then yum install -y -q $wanted >/dev/null
    elif command -v apk >/dev/null 2>&1; then apk add -q $wanted >/dev/null
    elif command -v pacman >/dev/null 2>&1; then pacman -S --noconfirm --needed $wanted >/dev/null
    elif command -v zypper >/dev/null 2>&1; then zypper -n -q install $wanted >/dev/null
    fi
    if command -v wg >/dev/null 2>&1 && command -v wg-quick >/dev/null 2>&1; then kubo_tab WG yes; else kubo_tab WG no; fi
    if command -v nft >/dev/null 2>&1; then kubo_tab NFT yes; else kubo_tab NFT no; fi
    kubo_tab END
}

# The interface's key pair: made here once, the private half kept in a file only root reads.
kubo_wg_key() {
    umask 077
    mkdir -p /etc/wireguard && chmod 700 /etc/wireguard
    key="/etc/wireguard/$1.key"
    [ -s "$key" ] || wg genkey > "$key"
    chmod 600 "$key"
    kubo_tab PUBLIC "$1" "$(wg pubkey < "$key")"
    kubo_tab END
}

# Brings the interface up for good: the firewall lets the peer's address in on the UDP port, and the peer's tunnel
# address in on the offered ports; wg-quick starts it now and at every boot.
kubo_wg_up() {
    i=$1 peer=$2 listen=$3 offers=$4 inside=$5
    if [ "$(kubo_ufw)" = active ]; then
        ufw allow from "$peer" to any port "$listen" proto udp comment "kubo $i" >/dev/null
        for port in $(printf '%s' "$offers" | tr ',' ' '); do
            ufw allow in on "$i" from "$inside" to any port "$port" proto tcp comment "kubo $i" >/dev/null
        done
    fi
    systemctl enable --now "wg-quick@$i" >/dev/null 2>&1 || systemctl restart "wg-quick@$i"
    if [ -d "/sys/class/net/$i" ]; then kubo_tab UP "$i"; else kubo_tab DOWN "$i"; fi
    kubo_tab END
}

# Tries the bridge from this side: the peer answers through it, the offered ports open, the others stay shut.
kubo_wg_check() {
    i=$1 there=$2 open=$3 shut=$4
    best=$(ping -c 3 -i 0.3 -W 2 "$there" 2>/dev/null | sed -n 's/.* = \([0-9.]*\)\/.*/\1/p')
    if [ -n "$best" ]; then kubo_tab PING "$best"; else kubo_tab PING none; fi
    for port in $(printf '%s' "$open" | tr ',' ' '); do
        if timeout 4 bash -c "</dev/tcp/$there/$port" 2>/dev/null; then kubo_tab PORT "$port" open; else kubo_tab PORT "$port" shut; fi
    done
    for port in $(printf '%s' "$shut" | tr ',' ' '); do
        if timeout 3 bash -c "</dev/tcp/$there/$port" 2>/dev/null; then kubo_tab GUARDED "$port" open; else kubo_tab GUARDED "$port" shut; fi
    done
    wg show "$i" latest-handshakes 2>/dev/null | while read -r peer at; do kubo_tab HANDSHAKE "$i" "$peer" "$at"; done
    kubo_tab NOW "$(date +%s)"
    kubo_tab END
}

# Takes the bridge away from this side: the unit, the conf, the key, the firewall rules. Nothing of it is left.
kubo_wg_remove() {
    i=$1
    case "$i" in wg-kubo[0-9]*) ;; *) kubo_tab REFUSED "$i"; kubo_tab END; return ;; esac
    systemctl disable --now "wg-quick@$i" >/dev/null 2>&1
    if [ "$(kubo_ufw)" = active ]; then
        while number=$(ufw status numbered 2>/dev/null | grep -F "# kubo $i" | head -1 | sed -n 's/^\[ *\([0-9]*\)\].*/\1/p'); [ -n "$number" ]; do
            ufw --force delete "$number" >/dev/null || break
        done
    fi
    nft delete table inet "kubo_$(printf '%s' "$i" | tr '-' '_')" 2>/dev/null
    [ -d "/sys/class/net/$i" ] && ip link delete "$i" 2>/dev/null
    rm -f "/etc/wireguard/$i.conf" "/etc/wireguard/$i.key"
    if [ -e "/etc/wireguard/$i.conf" ] || [ -d "/sys/class/net/$i" ]; then kubo_tab LEFT "$i"; else kubo_tab GONE "$i"; fi
    kubo_tab END
}
