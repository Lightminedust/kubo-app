# Every service of this server as systemd has it now, in one go: how it stands, what it takes, what it is tied to, what
# starts it and the ports it answers on. Nothing is changed.
export LC_ALL=C
[ -d /run/systemd/system ] || { echo '@@absent'; echo '@@end'; exit; }
echo '@@now'
date '+%s %z'
cat /proc/sys/kernel/random/boot_id 2>/dev/null
echo "cores $(getconf _NPROCESSORS_ONLN 2>/dev/null)"
sed -n 's/^\(MemTotal\|MemAvailable\): *\([0-9]*\) kB$/\1 \2/p' /proc/meminfo 2>/dev/null
awk '{ printf "up %.0f\n", $1 * 1000 }' /proc/uptime 2>/dev/null
awk '/^cpu / { for (i = 2; i <= 9; i++) all += $i; printf "busy %.0f\nall %.0f\n", all - $5 - $6, all; exit }' /proc/stat 2>/dev/null
export TZ=UTC
echo '@@boot'
systemctl show --no-pager -p Version,FirmwareTimestampMonotonic,LoaderTimestampMonotonic,InitRDTimestampMonotonic,UserspaceTimestampMonotonic,FinishTimestampMonotonic 2>/dev/null
systemd-detect-virt --container >/dev/null 2>&1 && echo container=yes

# systemd forgets one that is stopped and that nothing asks for: those are only known by their files. A name that stands for
# another service, or for as many as one likes, is not one.
asleep=$({ systemctl list-units --type=service --all --plain --no-legend --no-pager; echo @@; systemctl list-unit-files --type=service --no-legend --no-pager; } 2>/dev/null |
  awk '$1 == "@@" { files = 1; next } !files { up[$1]; next } $2 != "alias" && $1 ~ /[.]service$/ && $1 !~ /@[.]service$/ && !($1 in up) { print $1 }')

# What is not set or as usual is left out, and of a service at rest all but what says why it is.
echo '@@services'
set -f
systemctl show --all '*.service' $asleep --no-pager -p Id,Description,LoadState,ActiveState,SubState,UnitFileState,Type,FragmentPath,DropInPaths,NeedDaemonReload,CanReload,TriggeredBy,Requires,BindsTo,Requisite,RequiredBy,RequisiteOf,BoundBy,ConsistsOf,PropagatesStopTo,MemoryCurrent,MemoryMax,CPUUsageNSec,CPUQuotaPerSecUSec,TasksCurrent,Result,ExecMainCode,ExecMainStatus,NRestarts,ConditionResult,ConditionTimestamp,Restart,RestartUSec,TimeoutStartUSec,StatusText,ActiveEnterTimestamp,InactiveEnterTimestamp,StateChangeTimestamp,InactiveExitTimestampMonotonic,ActiveEnterTimestampMonotonic,MainPID,ControlGroup,ExecStart,EnvironmentFiles,WorkingDirectory,User,Group,DynamicUser 2>/dev/null |
  awk 'BEGIN { RS = ""; FS = "\n" }
    { rest = $0 ~ /(^|\n)ActiveState=inactive(\n|$)/
      for (i = 1; i <= NF; i++) {
        at = index($i, "="); key = substr($i, 1, at - 1); value = substr($i, at + 1)
        if (value ~ /^(\[not set\]|18446744073709551615|infinity|n\/a|)$/) continue
        if (value ~ /^(no|0|success|loaded)$/ && key != "Restart") continue
        if (key == "TimeoutStartUSec" && value == "1min 30s") continue
        if (rest && key ~ /^(ExecStart|ControlGroup|RestartUSec|StateChangeTimestamp|WorkingDirectory|EnvironmentFiles|InactiveExitTimestampMonotonic|ActiveEnterTimestampMonotonic|CPU|Memory)/) continue
        if (key ~ /^(Requires|BindsTo|Requisite|RequiredBy|RequisiteOf|BoundBy|ConsistsOf|PropagatesStopTo)$/) {
          many = split(value, all, " "); value = ""
          for (j = 1; j <= many; j++) if (all[j] ~ /[.]service$/) value = value (value == "" ? "" : " ") all[j]
          if (value == "") continue
        }
        if (key == "ExecStart") sub(/ ; ignore_errors=.*$/, "", value)
        print key "=" value
      }
      print "" }'
echo "@@code $?"
set +f

# Turned on for this start only: these links go when the server does.
echo '@@forgotten'
for f in /run/systemd/system/*.wants/*.service /run/systemd/system/*.requires/*.service; do [ -L "$f" ] && echo "${f##*/}"; done

echo '@@starters'
systemctl show --all '*.timer' '*.socket' '*.path' --no-pager -p Id,ActiveState,UnitFileState,Triggers,NextElapseUSecRealtime,LastTriggerUSec,Listen 2>/dev/null |
  awk 'BEGIN { RS = ""; FS = "\n" } /\nTriggers=./ { for (i = 1; i <= NF; i++) if ($i !~ /=$/) print $i; print "" }'

# Newer versions of ss say which service holds a port to anybody; the others only name processes, to those who may see them.
echo '@@ports'
ports=$(ss -H -tulnpe 2>/dev/null)
printf '%s\n' "$ports"
echo '@@groups'
case $ports in *cgroup:/*) ;; *)
  for p in $(printf '%s\n' "$ports" | grep -o 'pid=[0-9]*' | cut -d= -f2 | sort -u); do
    g=$(sed -n 's/^\(0::\|1:name=systemd:\)//p' "/proc/$p/cgroup" 2>/dev/null | head -n 1); [ -n "$g" ] && echo "$p $g"
  done ;;
esac
echo '@@end'
