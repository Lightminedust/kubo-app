# Every scheduled task of this server, in one go: the crontabs and the cron files with their rights, the folders of
# scripts, the timers and their services, and the state of cron itself. Nothing is changed.
export LC_ALL=C
echo '@@now'; date +%s; cut -d' ' -f1 /proc/uptime 2>/dev/null
echo '@@zone'
readlink /etc/localtime 2>/dev/null
cat /etc/timezone 2>/dev/null
[ -f /etc/localtime ] && [ ! -L /etc/localtime ] && [ ! -s /etc/timezone ] && timedatectl show -p Timezone --value 2>/dev/null
date +%z
echo '@@who'; echo "${SUDO_USER:-$(id -un)}"; id -un
echo '@@homes'; { getent passwd 2>/dev/null || cat /etc/passwd; } | cut -d: -f1,6

# name|rights|owner|written at|1 when its last line has an end
one() {
  [ -f "$1" ] && [ -r "$1" ] || return 0
  e=1; [ -n "$(tail -c 1 "$1")" ] && e=0
  echo "@@@ $2|$(stat -c '%a|%U|%Y' "$1" 2>/dev/null)|$e"; cat "$1"; echo
}
echo '@@crontab'; crontab -l 2>&1; echo
echo '@@spool'; for f in /var/spool/cron/crontabs/* /var/spool/cron/*; do one "$f" "${f##*/}"; done
echo '@@system'; for f in /etc/crontab /etc/cron.d/*; do one "$f" "$f"; done

echo '@@shipped'
if [ -d /var/lib/dpkg/info ]; then
  cat /var/lib/dpkg/info/*.conffiles 2>/dev/null | grep '^/etc/cron'
elif command -v rpm >/dev/null 2>&1; then
  for f in /etc/crontab /etc/cron.d/* /etc/cron.hourly/* /etc/cron.daily/* /etc/cron.weekly/* /etc/cron.monthly/*; do
    [ -f "$f" ] && echo "$f"
  done | tr '\n' '\0' | xargs -0 -r rpm -qf --qf 'package\n' 2>/dev/null | grep '^file ' | sed 's/^file \(.*\) is not owned.*$/! \1/'
  echo rpm
fi

# x for one that may be run; what runs comes again after ">", as run-parts lists it
echo '@@folders'
for d in hourly daily weekly monthly yearly; do
  [ -d "/etc/cron.$d" ] || continue
  echo "@@@ $d"
  for f in "/etc/cron.$d"/*; do [ -f "$f" ] && { [ -x "$f" ] && echo "x ${f##*/}" || echo "- ${f##*/}"; }; done
  command -v run-parts >/dev/null 2>&1 && { echo listed; run-parts --test "/etc/cron.$d" 2>/dev/null | sed 's|^.*/|> |'; }
done

echo '@@cron'
systemctl show --no-pager -p Id,LoadState,ActiveState cron.service crond.service cronie.service 2>/dev/null
echo '@@daemon'
ps -eo comm=,args= 2>/dev/null | grep -E '^(cron|crond) ' | head -n 1
[ -f /etc/debian_version ] && echo debian
command -v crontab >/dev/null 2>&1 && echo crontab
command -v systemd-cat >/dev/null 2>&1 && echo keeps
{ command -v sendmail >/dev/null 2>&1 || [ -x /usr/sbin/sendmail ]; } && echo mails
grep -h '^PATH=' /etc/environment 2>/dev/null | tail -n 1
systemctl show-environment 2>/dev/null | grep '^PATH=' | sed 's/^/manager /'

echo '@@timers'
t=$({ systemctl list-units --type=timer --all --no-legend --plain --no-pager; systemctl list-unit-files --type=timer --no-legend --no-pager; } 2>/dev/null |
  awk '$1 ~ /^[A-Za-z0-9@._:\\-]+[.]timer$/ && $1 !~ /@[.]timer$/ { print $1 }' | sort -u)
if [ -n "$t" ]; then
  TZ=UTC systemctl show --no-pager -p Id,LoadState,Description,Unit,NextElapseUSecRealtime,NextElapseUSecMonotonic,LastTriggerUSec,TimersCalendar,TimersMonotonic,ActiveState,UnitFileState,FragmentPath,Persistent,DropInPaths $t 2>/dev/null
  echo '@@services'
  s=$(systemctl show --no-pager -p Unit --value $t 2>/dev/null | sort -u)
  [ -n "$s" ] && TZ=UTC systemctl show --no-pager -p Id,LoadState,ActiveState,SubState,Result,ExecMainStatus,ExecMainExitTimestamp,InvocationID,ExecStart,FragmentPath,WorkingDirectory,StandardOutput,StandardError,EnvironmentFiles,User $s 2>/dev/null
fi
echo '@@end'
