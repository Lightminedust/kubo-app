# Every package of this server in one go: what is there and since when, what waits, what nothing needs any more, where it all
# comes from and what apt did. Nothing is changed and no lock is taken.
export LC_ALL=C
if ! command -v apt-get >/dev/null 2>&1 || ! command -v dpkg-query >/dev/null 2>&1; then
  echo '@@manager'
  for m in dnf yum pacman zypper apk; do command -v $m >/dev/null 2>&1 && echo $m; done
  echo '@@end'; exit
fi
echo '@@now'
date '+%s %z'
echo "apt $(dpkg-query -W -f='${Version}' apt 2>/dev/null)"
echo "arch $(dpkg --print-architecture 2>/dev/null)"
echo "kernel $(uname -r)"
awk '{ printf "up %.0f\n", $1 }' /proc/uptime 2>/dev/null
stat -c 'born %Y' /etc/ssh/ssh_host_*_key.pub 2>/dev/null | sort | head -n 1
[ -d /run/systemd/system ] && echo 'systemd yes'
[ -d /run/kubo-apt ] && echo 'kubo working'
os() { sed -n "s/^$1=//p" /etc/os-release 2>/dev/null | tr -d "\"'"; }
echo "os $(os PRETTY_NAME)"
echo "id $(os ID)"
echo "code $(os VERSION_CODENAME)"
echo '@@support'
f=/usr/share/distro-info/$(os ID).csv
[ -r "$f" ] && { head -n 1 "$f"; awk -F, -v c="$(os VERSION_CODENAME)" '$3 == c' "$f"; }

echo '@@room'
for d in / /usr /boot /var /var/cache/apt/archives; do df -Pk "$d" 2>/dev/null | awk -v d="$d" 'NR == 2 { print $1, $2, $4, d }'; done
echo '@@downloads'
find /var/cache/apt/archives -maxdepth 1 -name '*.deb' -printf '%s %f\n' 2>/dev/null

echo '@@packages'
dpkg-query -W -f='${binary:Package}\t${Architecture}\t${Version}\t${Installed-Size}\t${Section}\t${Priority}\t${Essential}\t${db:Status-Abbrev}\t${source:Package}\t${Pre-Depends}\t${Depends}\t${Recommends}\t${Provides}\t${binary:Summary}\n' 2>/dev/null |
  awk 'BEGIN { FS = OFS = "\t" } { for (i = 10; i <= 13; i++) gsub(/ *[(][^)]*[)]/, "", $i); print }'
echo '@@written'
find /var/lib/dpkg/info -maxdepth 1 -name '*.list' -printf '%T@ %f\n' 2>/dev/null | sed 's/[.][0-9]* / /; s/[.]list$//'
echo '@@automatic'
awk '/^Package:/ { p = $2 } /^Architecture:/ { a = $2 } /^Auto-Installed: 1/ { print p, a }' /var/lib/apt/extended_states 2>/dev/null

# What apt offers, and what it would do with it: also what came with something else and is needed by nothing now.
echo '@@apt'
{ apt list --installed --all-versions 2>/dev/null | sed -u 's/^/L /' &
  apt-get -o APT::Get::HideAutoRemove=false -y --print-uris upgrade --with-new-pkgs 2>&1 | sed -u 's/^/P /' & wait; }

# The services each package brings, those that run, and whether installing a new version starts them again.
echo '@@units'
cd /var/lib/dpkg/info 2>/dev/null
own=$(grep -HE '/systemd/system/[^/]+[.]service$' -- *.list 2>/dev/null | sed 's|[.]list:.*/| |' | sort -u)
printf '%s\n' "$own"
echo '@@active'
systemctl list-units --type=service --state=running --plain --no-legend --no-pager 2>/dev/null | awk '{ print $1 }'
echo '@@scripts'
# With this file, the server itself decides that nothing is started again.
[ -x /usr/sbin/policy-rc.d ] || grep -sHE '_dh_action=|deb-systemd-invoke|invoke-rc[.]d|systemctl +[a-z-]*(restart|reload)|service +[a-z0-9@._-]+ +restart|"[$]1" = "?remove' $(printf '%s\n' "$own" | awk 'NF && !seen[$1]++ { print $1 ".postinst", $1 ".prerm" }') /dev/null | sed 's/:[[:space:]]*/ /'
cd /
echo '@@containers'
{ ls -d /sys/fs/cgroup/system.slice/docker-*.scope /sys/fs/cgroup/systemd/system.slice/docker-*.scope 2>/dev/null; } | wc -l
grep -sq '"live-restore"[[:space:]]*:[[:space:]]*true' /etc/docker/daemon.json && echo 'kept'
echo '@@ports'
ports=$(ss -H -tulnpe 2>/dev/null)
printf '%s\n' "$ports"
echo '@@groups'
case $ports in *cgroup:/*) ;; *)
  for p in $(printf '%s\n' "$ports" | grep -o 'pid=[0-9]*' | cut -d= -f2 | sort -u); do
    g=$(sed -n 's/^\(0::\|1:name=systemd:\)//p' "/proc/$p/cgroup" 2>/dev/null | head -n 1); [ -n "$g" ] && echo "$p $g"
  done ;;
esac

echo '@@restart'
[ -e /run/reboot-required ] && { echo asked; cat /run/reboot-required.pkgs 2>/dev/null; }
echo '@@aside'
find /etc -xdev \( -name '*.dpkg-dist' -o -name '*.dpkg-new' -o -name '*.ucf-dist' \) -type f -printf '%C@ %p\n' 2>/dev/null | sed 's/[.][0-9]* / /'
echo '@@busy'
all=$(held)
for p in $all; do
  read -r c 2>/dev/null < "/proc/$p/comm" || continue
  # What apt has dpkg do is the work of apt.
  [ "$c" = dpkg ] && [ "$all" != "$p" ] && continue
  line=$(tr '\0' ' ' 2>/dev/null < "/proc/$p/cmdline")
  [ -n "$line" ] && echo "$(stat -c %U "/proc/$p" 2>/dev/null) $line"
done
echo '@@index'
stat -c '%Y %n' /var/lib/apt/periodic/update-success-stamp /var/lib/apt/lists/partial 2>/dev/null
echo '@@habits'
apt-config dump 2>/dev/null | grep -E '^(APT::Periodic|Unattended-Upgrade)::'
command -v unattended-upgrade >/dev/null 2>&1 && echo 'tool yes'
# Named here: some versions of systemd give the name of a unit after what they say of it.
echo 'Id=apt-daily-upgrade.timer'
TZ=UTC systemctl show apt-daily-upgrade.timer --no-pager -p ActiveState,LastTriggerUSec,NextElapseUSecRealtime 2>/dev/null
echo '@@sources'
for f in /etc/apt/sources.list /etc/apt/sources.list.d/*.list /etc/apt/sources.list.d/*.sources; do
  [ -r "$f" ] && { echo "@@file $f"; cat -- "$f"; echo; }
done
echo '@@history'
for f in $(ls -tr /var/log/apt/history.log* 2>/dev/null); do zcat -f -- "$f" 2>/dev/null; done | tail -c 300000
echo '@@end'
