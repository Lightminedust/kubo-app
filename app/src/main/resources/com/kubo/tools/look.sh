# Which of the programs named after it are here, whose package they are, and what was found on this server that one of those it has
# not would open. One fact a line, its words apart by a tab; what cannot be read is not said.
export LC_ALL=C
has() { command -v "$1" >/dev/null 2>&1; }
say() { printf '%s\t%s\t%s\t%s\n' "$1" "$2" "$3" "$4"; }
paths=
for b in "$@"; do
  p=$(command -v "$b" 2>/dev/null) || continue
  case $p in /*) ;; *) continue ;; esac
  say here "$b" "$p"
  paths="$paths $p"
done
if has docker; then
  if docker compose version >/dev/null 2>&1; then say here 'docker compose' ''; else alone=1; fi
fi
for m in apt-get dnf yum pacman zypper apk; do has "$m" && { say manager "$m"; break; }; done
. /etc/os-release 2>/dev/null
say system "${PRETTY_NAME:-$(uname -sr)}"
free=$(df -Pk /usr 2>/dev/null | awk 'NR == 2 { printf "%.0f", $4 * 1024 }')
[ -n "$free" ] && say free "$free"

# Whose they are: each file as it is called and as it is once its links are followed.
real() { for p in $paths; do r=$(readlink -f "$p" 2>/dev/null); printf '%s\t%s\n' "$p" "${r:-$p}"; done; }
if has dpkg-query; then
  named=$(real)
  asked=$(printf '%s\n' "$named" | tr '\t' '\n' | awk 'NF { print; if (sub("^/usr/", "/")) print; else print "/usr" $0 }' | sort -u)
  # shellcheck disable=SC2086
  owned=$(dpkg-query -S $asked 2>/dev/null | grep -v '^diversion' | sed 's/^\([^,: ]*\)[^/]*: \//\1 \//')
  # shellcheck disable=SC2046
  versions=$(dpkg-query -W -f '${binary:Package} ${Version}\n' $(printf '%s\n' "$owned" | cut -d' ' -f1 | sort -u) 2>/dev/null)
  { printf '%s\n' "$owned" | sed 's/^/o /'; printf '%s\n' "$versions" | sed 's/^/v /'; printf '%s\n' "$named" | sed 's/^/n /'; } | awk '
    $1 == "o" { own[$3] = $2 }
    $1 == "v" { sub(":.*", "", $2); version[$2] = $3 }
    $1 == "n" { split($0, part, "\t"); path = substr(part[1], 3); found = ""
      n = split(path " " part[2], tried, " ")
      for (i = 1; i <= n && found == ""; i++) { other = tried[i]; if (!sub("^/usr/", "/", other)) other = "/usr" other
        found = tried[i] in own ? own[tried[i]] : other in own ? own[other] : "" }
      if (found != "") printf "from\t%s\t%s\t%s\n", path, found, version[found] }'
elif has rpm; then
  for p in $paths; do
    its=$(rpm -qf --qf '%{NAME}\t%{VERSION}\n' "$p" 2>/dev/null) && printf 'from\t%s\t%s\n' "$p" "$its" | head -n 1
  done
elif has apk; then
  for p in $paths; do
    its=$(apk info -W "$p" 2>/dev/null | sed -n 's/.* is owned by \(.*\)-\([0-9][^-]*\)-r[0-9]*$/\1\t\2/p' | head -n 1)
    [ -n "$its" ] && printf 'from\t%s\t%s\n' "$p" "$its"
  done
elif has pacman; then
  for p in $paths; do
    its=$(pacman -Qo "$p" 2>/dev/null | sed -n 's/.* is owned by \([^ ]*\) \(.*\)-[0-9.]*$/\1\t\2/p')
    [ -n "$its" ] && printf 'from\t%s\t%s\n' "$p" "$its"
  done
fi
if has apt-cache; then
  # An older compose is another program: only from its second version on does docker know it.
  for p in docker-compose-plugin docker-compose-v2 docker-compose; do
    v=$(apt-cache policy "$p" 2>/dev/null | sed -n 's/^ *Candidate: //p')
    case $v in ''|'(none)'|1.*|*:1.*) ;; *) say compose "$p"; break ;; esac
  done
  at=$(stat -c %Y /var/lib/apt/periodic/update-success-stamp 2>/dev/null)
  [ -z "$at" ] && at=$(ls -t /var/lib/apt/lists/*Release /var/lib/apt/lists/*Packages* 2>/dev/null | head -n 1 | xargs -r stat -c %Y)
  [ -n "$at" ] && say lists "$at"
fi

[ -n "$alone" ] && say found alone 1

# Ports everybody can reach, when nothing here keeps anybody out. Only root is told the rules.
if ! has ufw && ! has firewall-cmd && [ "$(id -u)" = 0 ]; then
  rules=$({ nft list ruleset 2>/dev/null | grep -E 'hook input.*policy drop|^[[:space:]]+.*(drop|reject)$'
    iptables -S INPUT 2>/dev/null | grep -E -- '^-P INPUT DROP|-j (DROP|REJECT)'; } | head -n 1)
  if [ -z "$rules" ] && { has nft || has iptables || ! grep -q . /proc/net/ip_tables_names 2>/dev/null; }; then
    open=$(ss -Hltn 2>/dev/null | awk '{ print $4 }' | grep -vE '^(127[.]|\[::1\]|\[::ffff:127)' | sed 's/.*://' | sort -un)
    [ -n "$open" ] && say found open "$(printf '%s\n' "$open" | wc -l)" "$(printf '%s\n' "$open" | head -n 6 | paste -sd ' ' -)"
  fi
fi

if ! has fail2ban-client; then
  if has journalctl; then
    tried=$(timeout 6 journalctl -q --no-pager -o cat --since -24h -t sshd -t sshd-session 2>/dev/null |
      grep -cE '^Failed password|^Invalid user')
  fi
  [ "${tried:-0}" -ge 20 ] && say found guesses "$tried"
fi

if ! has smartctl; then
  disks=
  for d in /sys/block/*; do
    [ -e "$d/device/model" ] || continue
    [ "$(cat "$d/removable" 2>/dev/null)" = 1 ] && continue
    case "$(cat "$d/device/vendor" "$d/device/model" 2>/dev/null | tr -s ' \n' '  ')" in
      *QEMU*|*VBOX*|*irtual*|*VMware*|*Elastic*|*Google*|*Msft*|*LIO*|' '|'') continue ;;
    esac
    disks="$disks ${d##*/}"
  done
  # shellcheck disable=SC2086
  set -- $disks
  [ $# -gt 0 ] && say found disks $# "$*"
fi

# What people keep where they keep it, not far down and not for long: what is looked for is what some program would open.
seen=$(timeout 5 find "$HOME" /home /srv /opt /var/www /root /usr/local/bin -xdev -maxdepth 4 \( -name node_modules -o -name .cache \
  -o -name .npm -o -name .local -o -name vendor -o -name snap -o -name site-packages \) -prune -o \( -name .git -type d -o -type f \( \
  -name '*.zip' -o -name '*.xz' -o -name '*.txz' -o -name '*.zst' -o -name '*.bz2' -o -name '*.sqlite' -o -name '*.sqlite3' -o -name '*.db' \
  -o -name 'compose.y*ml' -o -name 'docker-compose*.y*ml' -o -name Dockerfile -o -name package.json -o -name requirements.txt \
  -o -name pyproject.toml -o -name '*.sh' \) \) -print 2>/dev/null | head -n 4000 | awk '!seen[$0]++')
count() { # what it is called, and what it looks like
  its=$(printf '%s\n' "$seen" | grep -E -- "$2")
  [ -n "$its" ] && say found "$1" "$(printf '%s\n' "$its" | wc -l | tr -d ' ')" "$(printf '%s\n' "$its" | head -n 1)"
}
has unzip || count zip '[.]zip$'
has xz || count xz '[.]t?xz$'
has zstd || count zst '[.]zst$'
has bzip2 || count bz2 '[.]bz2$'
has docker || has podman || count containers '/((docker-)?compose[^/]*[.]ya?ml|Dockerfile)$'
has node || count node '/package[.]json$'
has pip3 || count python '/(requirements[.]txt|pyproject[.]toml)$'
# One script is often somebody else's.
has shellcheck || [ "$(printf '%s\n' "$seen" | grep -c '[.]sh$')" -lt 3 ] || count scripts '[.]sh$'
if ! has git; then count clones '/[.]git$'
elif ! has gh; then
  from=$(printf '%s\n' "$seen" | grep '/[.]git$' | while read -r g; do grep -qs 'github[.]com' "$g/config" && echo "$g"; done)
  [ -n "$from" ] && say found github "$(printf '%s\n' "$from" | wc -l | tr -d ' ')" "$(printf '%s\n' "$from" | head -n 1)"
fi
if ! has sqlite3; then
  [ -s /var/lib/fail2ban/fail2ban.sqlite3 ] && say found bans 1 /var/lib/fail2ban/fail2ban.sqlite3
  bases=$(printf '%s\n' "$seen" | grep -E '[.](db|sqlite3?)$' | head -n 40 | while read -r f; do
    [ "$(head -c 15 "$f" 2>/dev/null)" = 'SQLite format 3' ] && echo "$f"; done)
  [ -n "$bases" ] && say found bases "$(printf '%s\n' "$bases" | wc -l | tr -d ' ')" "$(printf '%s\n' "$bases" | head -n 1)"
fi
say end 1
