# What the server says of its tasks once they are known: whether what their lines need is there, the text of their
# scripts, what they wrote last, what runs now and what the logs have of them. Nothing is changed.
#
# On the input, one question a line, its fields split by the character 037: number, sort, folders, name, home.
#   U a user   D a folder   P a program   F a file run by itself   G a file given to a program   S the text of a script
#   A the last one written of the files of this name
# $1: the names whose runs are kept, $2: the services of the timers; both checked before they are sent, "-" for none;
# $3: from when on the logs are read, in seconds: 0 for all there is, "-" to leave them alone;
# $4: what ran at the last look, "pid:start" of each, "-" for none; $5: the start of the machine it was in.
#
# A journal is a big thing on a small disk. It is read once, its newest files only and never for long; from then on only
# what was written since. Whatever else the server has to do goes first.
export LC_ALL=C
names=$1; units=$2; since=$3; ran=$4; boot=$5
us=$(printf '\037'); cr=$(printf '\r')
std=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin:/snap/bin

# Not there, or behind a folder closed to this account.
gone() {
  d=$1
  while [ "$d" != / ]; do d=${d%/*}; [ -n "$d" ] || d=/; [ -d "$d" ] && break; done
  if [ -x "$d" ]; then echo missing; else echo unknown; fi
}
has() { (PATH=$1; command -v -- "$2" >/dev/null 2>&1); }

echo '@@answers'
while IFS="$us" read -r n k p w h; do
  r=there; v=
  case $k in
    U) getent passwd "$w" >/dev/null 2>&1 || r=missing ;;
    D) [ -d "$w" ] || r=$(gone "$w") ;;
    P)
      if ! has "$p" "$w"; then
        r=missing; x=$std
        for d in "$h"/.local/bin "$h"/bin "$h"/.nvm/versions/node/*/bin "$h"/.cargo/bin "$h"/.bun/bin "$h"/.deno/bin /usr/local/go/bin /opt/*/bin; do
          [ -d "$d" ] && x=$x:$d
        done
        v=$(PATH=$x; command -v -- "$w" 2>/dev/null)
        case $v in /*) ;; *) v= ;; esac
      fi ;;
    F|G)
      if [ -f "$w" ]; then
        l=$(head -c 200 -- "$w" 2>/dev/null | tr -d '\000' | head -n 1)
        case $l in *"$cr")
          case "$k$w$l" in F*|*.sh"$l"|*'#!'*sh"$cr") r=windows ;; esac ;;
        esac
        if [ "$k" = F ] && [ "$r" = there ]; then
          case $l in '#!'*)
            set -f; set -- ${l#'#!'}; set +f
            c=${1-}
            case $c in
              */env)
                shift
                while :; do case ${1-} in -*|*=*) shift ;; *) break ;; esac; done
                c=${1-}; [ -z "$c" ] || has "$p" "$c" || { r=noreader; v=$c; } ;;
              /*) [ -x "$c" ] || { r=noreader; v=$c; } ;;
            esac ;;
          esac
          [ -x "$w" ] || { r=notexec; v=; }
        fi
      elif [ ! -e "$w" ]; then r=$(gone "$w"); fi ;;
    S)
      if [ -f "$w" ] && [ -r "$w" ] && { [ "$(head -c 2 -- "$w" 2>/dev/null | tr -d '\000')" = '#!' ] || grep -Iq . "$w" 2>/dev/null; }; then
        r=text; v=$(head -c 65536 -- "$w" | gzip -c | base64 | tr -d '\n')
      else r=unknown; fi ;;
    A)
      c=0; b=; o=$IFS; IFS=
      for f in $w; do
        [ -e "$f" ] || continue
        c=$((c + 1)); if [ -z "$b" ] || [ "$f" -nt "$b" ]; then b=$f; fi
        [ "$c" -ge 2000 ] && break
      done
      IFS=$o
      if [ -n "$b" ]; then
        [ -d "$b" ] && r=folder || r=file
        v="$(stat -c '%s %Y' -- "$b" 2>/dev/null) $c $b"
      else r=$(gone "$w"); fi ;;
  esac
  printf '%s%s%s%s%s\n' "$n" "$us" "$r" "$us" "$v"
done

if [ "$since" != - ]; then
  echo '@@at'; at=$(date +%s); echo "$at"
  # What cron started and still runs, and what was started by hand under one of the names its runs are kept with.
  echo '@@alive'
  { ps -eo pid=,comm=; echo --; ps -ww -eo pid=,ppid=,pgid=,user:32=,etimes=,args=; } 2>/dev/null | awk '
    $1 == "--" { list = 1; next }
    !list { if ($2 == "cron" || $2 == "crond" || $2 == "CRON") cron[$1] = 1; next }
    # Of what was started by hand, the shell itself and not who started it for somebody else.
    ($2 in cron) && !($1 in cron) || $6 ~ /(^|\/)sh$/ && $7 == "-c" && index($0, "echo start; \"$SHELL\" -c \"$1\"; echo \"exit $?\" cron-") {
      if (!seen[$3]++) print
    }'

  # The end of a run is read with its beginning: back to the start of what has ended since.
  if [ "$since" != 0 ] && [ "$ran" != - ]; then
    for r in $ran; do [ -d "/proc/${r%:*}" ] || { [ "${r#*:}" -lt "$since" ] && since=${r#*:}; }; done
  fi
  echo '@@since'; echo "$since"
  echo '@@boot'; now=$(cat /proc/sys/kernel/random/boot_id 2>/dev/null); echo "$now"

  low=; command -v nice >/dev/null 2>&1 && low='nice -n 10'
  command -v ionice >/dev/null 2>&1 && ionice -c 2 -n 7 true 2>/dev/null && low="$low ionice -c 2 -n 7"
  # The files of this machine that were written since, the last written first; the newest few when all is wanted.
  id=$(cat /etc/machine-id 2>/dev/null)
  [ -n "$id" ] && { [ -d "/var/log/journal/$id" ] || [ -d "/run/log/journal/$id" ]; } || id='*'
  pick() {
    stat -c '%Y %s %n' "$@" 2>/dev/null | sort -rn | awk -v since="$since" -v most="$most" '
      since ? $1 < since - 120 : files >= most || size > 1500000000 { exit }
      { files++; size += $2; sub(/^[0-9]+ [0-9]+ /, ""); print }' | while read -r f; do [ -r "$f" ] && printf ' --file=%s' "$f"; done
  }
  # A damaged one, as a power cut leaves behind, is left out: journalctl refuses them all for one.
  sound() {
    [ $# = 0 ] || journalctl -q -n 0 "$@" >/dev/null 2>&1 && { echo "$@"; return; }
    for f in "$@"; do journalctl -q -n 0 "$f" >/dev/null 2>&1 && printf ' %s' "$f"; done
  }
  most=8;  system=$(sound $(pick /var/log/journal/$id/system*.journal* /run/log/journal/$id/system*.journal*))
  most=4;  users=$(sound $(pick /var/log/journal/$id/user-*.journal* /run/log/journal/$id/user-*.journal*))
  from=; [ "$since" = 0 ] || from="--since=@$since"
  open=
  for f in /var/log/journal/$id/system.journal /run/log/journal/$id/system.journal; do [ -r "$f" ] && open=1; done
  # For so many seconds at most, newest first: what is cut is the oldest.
  logs() { t=$1; shift; $low timeout "$t" journalctl -q --no-pager -r $from "$@" 2>/dev/null; }

  echo '@@log'
  if [ -z "$open" ]; then
    echo closed
  elif [ -n "$system" ]; then
    # Newest first, so it can stop early. "C time end pid user command": the end only when it is surely that run's.
    logs 9 -n 100000 -o short-unix $system -t CRON -t cron -t CROND -t crond -t crontab | $low awk '
      function flush(   i, sure, seen) {
        sure = commands > 0 && commands == opened
        for (i = 1; i <= commands && sure; i++) {
          if (!((pid[i] - 1) in parent) || (pid[i] - 1) in seen) sure = 0
          seen[pid[i] - 1] = 1
        }
        for (i = 1; i <= commands; i++) say(at[i], sure ? closed[pid[i] - 1] : "", pid[i], who[i], what[i])
        for (i in parent) { delete closed[i]; delete parent[i] }
        commands = 0; opened = 0
      }
      function say(time, end, id, user, command,   key) {
        key = user SUBSEP command
        if (count[key]++ < 60) printf "C\t%d\t%s\t%d\t%s\t%s\n", time, end == "" ? "" : int(end), id, user, command
      }
      {
        p = index($0, "]: "); if (!p) next
        head = substr($0, 1, p - 1); text = substr($0, p + 3); time = $1 + 0; oldest = time
        q = length(head); while (q > 0 && substr(head, q, 1) != "[") q--
        id = substr(head, q + 1) + 0
        if (time < cluster - 1.5) { flush(); cluster = time } else if (!cluster) cluster = time
        if (text ~ /session closed for user/) { closed[id] = time; next }
        if (text ~ /session opened for user/) { parent[id] = 1; opened++; next }
        if (substr(text, 1, 1) != "(") next
        q = index(text, ") "); user = substr(text, 2, q - 2); rest = substr(text, q + 2)
        if (substr(rest, 1, 8) == "CMDEND (") {
          key = user SUBSEP substr(rest, 9, length(rest) - 9); ends[key]++; ended[key] = time; next
        }
        if (substr(rest, 1, 5) == "CMD (") {
          command = substr(rest, 6, length(rest) - 6); key = user SUBSEP command
          if (key in ends) { say(time, ends[key] == 1 ? ended[key] : "", id, user, command); delete ends[key]; cronie = 1; next }
          if (cronie) { say(time, "", id, user, command); next }
          commands++; at[commands] = time; pid[commands] = id; who[commands] = user; what[commands] = command
          next
        }
        if (substr(rest, 1, 9) == "REPLACE (") {
          user = substr(rest, 10, length(rest) - 10); if (!(user in replaced)) { replaced[user] = 1; printf "R\t%d\t%s\n", time, user }
        }
      }
      END { flush(); if (oldest) printf "F\t%d\n", oldest }'
  fi
  echo '@@syslog'
  if [ -z "$open" ] || ! command -v journalctl >/dev/null 2>&1; then
    [ "$since" = 0 ] && most=16000000 || most=2000000
    for f in /var/log/cron /var/log/syslog; do [ -r "$f" ] && tail -c "$most" "$f" | grep -a ') CMD ('; done 2>/dev/null | tail -n 4000
  fi

  # "L name words": the last thing the last run of each of these wrote. "-c1-300" is as much as a line of it can be.
  words() {
    n=0; begun=$(date +%s)
    while read -r f; do
      n=$((n + 1)); [ "$n" -gt 24 ] || [ $(($(date +%s) - begun)) -gt 5 ] && break
      printf 'L\t%s\t%s\n' "$f" "$(last "$f" | cut -c1-300)"
    done
  }
  field='function field(name) {
        if (!match($0, "\"" name "\" ?: ?\"[^\"]*\"")) return ""
        s = substr($0, RSTART, RLENGTH); sub(/^"[^"]*" ?: ?"/, "", s); sub(/"$/, "", s); return s
      }'

  echo '@@own'
  if [ "$names" != - ] && [ -n "$system$users" ]; then
    set -f; a=; for f in $names; do a="$a -t $f"; done; set +f
    # "K name time stream start" and "K name time stream exit code", newest first.
    k=$(logs 5 -n 60000 -o json --output-fields=MESSAGE,_STREAM_ID,SYSLOG_IDENTIFIER -g '^(start|exit [0-9]+)$' $system $users $a | $low awk "$field"'
      { name = field("SYSLOG_IDENTIFIER"); if (count[name]++ < 120) printf "K\t%s\t%s\t%s\t%s\n", name, field("__REALTIME_TIMESTAMP"), field("_STREAM_ID"), field("MESSAGE") }')
    printf '%s\n' "$k"
    last() {
      logs 3 -n 40 -o cat $system $users -t "$1" | awk 'NR > 1 && $0 != "" && $0 != "start" { print; exit } $0 == "start" { exit }'
    }
    printf '%s\n' "$k" | awk -F '\t' '$1 == "K" && !seen[$2]++ && $5 ~ /^exit [1-9]/ { print $2 }' | words
  fi

  echo '@@units'
  if [ "$units" != - ] && [ -n "$open" ] && [ -n "$system" ]; then
    set -f; a=; for f in $units; do a="$a UNIT=$f"; done; set +f
    # "T unit time run message code status result", newest first.
    k=$(logs 5 -n 40000 -o json --output-fields=UNIT,INVOCATION_ID,MESSAGE_ID,EXIT_CODE,EXIT_STATUS,UNIT_RESULT $system $a | $low awk "$field"'
      {
        unit = field("UNIT"); run = field("INVOCATION_ID"); if (run == "") next
        if (!((unit, run) in met)) { if (runs[unit] >= 60) next; met[unit, run] = 1; runs[unit]++ }
        printf "T\t%s\t%s\t%s\t%s\t%s\t%s\t%s\n", unit, field("__REALTIME_TIMESTAMP"), run, field("MESSAGE_ID"), field("EXIT_CODE"), field("EXIT_STATUS"), field("UNIT_RESULT")
      }')
    printf '%s\n' "$k"
    last() { logs 3 -n 1 -o cat $system $users "_SYSTEMD_UNIT=$1"; }
    printf '%s\n' "$k" | awk -F '\t' '
      $1 != "T" { next } !($2 in run) { run[$2] = $4 }
      run[$2] == $4 && $5 == "d9b373ed55a64feb8242e02dbe79a49c" && !seen[$2]++ { print $2 }' | words
  fi

  # When the machine was on, once: it only changes when it starts again, and it is the longest of all to say.
  echo '@@boots'
  if [ -n "$system" ] && [ "$now" != "$boot" ]; then
    TZ=UTC $low timeout 6 journalctl -q --no-pager -o json $system --list-boots 2>/dev/null | tail -n 100 | tail -c 16000; echo
  fi
fi
echo '@@end'
