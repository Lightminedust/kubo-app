# The lines one service wrote, the last ones first, going back through the files of the journal only as far as it takes.
# Arguments: the service, how many lines, since and until when (seconds, 0 for all of it), how many seconds it may take.
export LC_ALL=C
echo "@@at $(date '+%s %z')"
unit=$1; wanted=$2; since=$3; until=$4; most=$5
clock() { read -r up idle < /proc/uptime; echo "${up%.*}${up#*.}"; }
begun=$(clock)

id=$(cat /etc/machine-id 2>/dev/null)
[ -n "$id" ] && { [ -d "/var/log/journal/$id" ] || [ -d "/run/log/journal/$id" ]; } || id='*'
open=
for f in /var/log/journal/$id/system.journal /run/log/journal/$id/system.journal; do [ -r "$f" ] && open=1; done
if [ -z "$open" ]; then
  # Closed to this account, or not kept: journalctl shows what it can, and says what it cannot.
  echo '@@plain'
  timeout 20 journalctl --unit "$unit" --lines "$wanted" --no-pager --output=short-iso 2>&1
  echo "@@code $?"
  echo '@@end'
  exit
fi

low=; command -v nice >/dev/null 2>&1 && low='nice -n 10'
command -v ionice >/dev/null 2>&1 && ionice -c 2 -n 7 true 2>/dev/null && low="$low ionice -c 2 -n 7"
# "written name", the last written first; only those written since, when it is asked since when.
files=$(stat -c '%Y %n' /var/log/journal/$id/system*.journal* /var/log/journal/$id/user-*.journal* \
  /run/log/journal/$id/system*.journal* /run/log/journal/$id/user-*.journal* 2>/dev/null | sort -rn |
  while read -r t f; do [ "$since" -gt 0 ] && [ "$t" -lt $((since - 2)) ] && break; [ -r "$f" ] && echo "$t $f"; done)
line() { printf '%s\n' "$files" | sed -n "$1"; }
total=$(line p | grep -c .)

# Those that were read before have nothing older to say alone: it goes on from the first one that was left out.
first=0; [ "$until" = 0 ] || first=$(line p | awk -v until="$until" '$1 >= until { n++ } END { print n + 0 }')
got=0; back=$until; seen=$first; more=4; left=20
while [ "$total" -gt 0 ]; do
  upto=$((seen + more)); [ "$upto" -lt "$total" ] || upto=$total
  # All that was written after the first file left out was last touched is in the ones before it.
  from=$(line "$((upto + 1))s/ .*//p"); from=$((${from:--1} + 1))
  [ "$from" -gt "$since" ] || from=$since
  given=$(line "1,${upto}s/^[0-9]* /--file=/p")
  while :; do
    said=$($low timeout "$left" journalctl -r --no-pager --output=short-iso --unit "$unit" --lines $((wanted - got)) $given \
      $([ "$from" = 0 ] || echo "--since=@$from") $([ "$back" = 0 ] || echo "--until=@$back") 2>/dev/null; echo "@@code $?")
    code=${said##*@@code }
    [ "$code" != 1 ] && break
    # One damaged file has all of them refused.
    sound=$(for f in $given; do journalctl -q -n 0 "$f" >/dev/null 2>&1 && echo "$f"; done)
    [ -n "$sound" ] && [ "$sound" != "$given" ] || break
    given=$sound
  done
  echo '@@part'
  printf '%s\n' "$said"
  case $code in 0) ;; 124|137) break ;; *) journalctl -n 0 $given 2>&1 | sed -n '1s/^/@@why /p'; break ;; esac
  got=$((got + $(printf '%s\n' "$said" | grep -c '^[0-9]\{4\}-[0-9][0-9]-[0-9][0-9]T')))
  seen=$upto; back=$from
  [ "$got" -lt "$wanted" ] && [ "$from" -gt "$since" ] || { back=0; break; }
  # As many files again as the time left allows, at the pace of those already read.
  spent=$(($(clock) - begun)); left=$((most - spent / 100))
  more=$(((most * 100 - spent) * (seen - first) / (spent + 1))); [ "$more" -le $((seen * 2)) ] || more=$((seen * 2))
  [ "$left" -gt 0 ] && [ "$more" -gt 0 ] || break
done
[ "$back" = 0 ] || echo "@@from $back"
echo '@@end'
