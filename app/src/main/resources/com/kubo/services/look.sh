# One service: what systemd wrote of its life in the journal, the settings Kubo gave it, and its files as they are read.
# Arguments: the service; then, for one that failed, the files and folders it needs, to know why.
export LC_ALL=C
u=$1
echo '@@life'
low=; command -v nice >/dev/null 2>&1 && low='nice -n 10'
# starting, started, could not start, stopping, stopped, reloading, reloaded, its process ended, it failed, it is to be
# started again, it ended well, the kernel killed a process of it for its memory
is=$(for m in 7d4958e842da4a758f6c1cdc7b36dcc5 39f53479d3a045ac8e11786248231fbf be02cf6855d2428ba40df7e9d022f03d \
  de5b426a63be47a7b6ac3eaac82e2f6f 9d1aaa27d60140bd96365438aad20286 d34d037fff1847e6ae669a370e694725 \
  7b05ebc668384222baa8881179cfda54 98e322203f7a4ed290d09fe03c09fe15 d9b373ed55a64feb8242e02dbe79a49c \
  5eb03494b6584870a536b337290809b3 7ad2d189f7e94e70a38c781354912448 fe6faa94e7774663a0da52717891d8ef; do echo "MESSAGE_ID=$m"; done)
{ $low timeout 8 journalctl -q -r -n 400 --no-pager --output=json \
    --output-fields=MESSAGE_ID,EXIT_CODE,EXIT_STATUS,UNIT_RESULT,N_RESTARTS --unit "$u" $is 2>/dev/null; echo "code $?"; } |
  awk 'function of(key) { return match($0, "\"" key "\" *: *\"[^\"]*\"") ? substr($0, RSTART, RLENGTH) : "" }
    function said(key,  v) { v = of(key); if (v == "") return "-"; sub(/^"[^"]*" *: *"/, "", v); sub(/"$/, "", v); return v == "" ? "-" : v }
    /^code / { print "@@" $0; next }
    { print said("__REALTIME_TIMESTAMP"), said("__MONOTONIC_TIMESTAMP"), said("MESSAGE_ID"), said("_BOOT_ID"), said("EXIT_CODE"), said("EXIT_STATUS"), said("UNIT_RESULT"), said("N_RESTARTS") }'
id=$(cat /etc/machine-id 2>/dev/null)
open=; for f in "/var/log/journal/$id/system.journal" "/run/log/journal/$id/system.journal"; do [ -r "$f" ] && open=1; done
[ -n "$open" ] || echo '@@closed'
echo '@@settings'; cat "/etc/systemd/system/$u.d/kubo.conf" 2>/dev/null; echo
echo '@@file'; systemctl cat "$u" --no-pager 2>&1

if [ $# -gt 1 ]; then
shift
# What systemd was doing when it could not even run its program, and what it was answered.
echo '@@step'
$low timeout 4 journalctl -q -r -n 1 --no-pager --output=cat --unit "$u" MESSAGE_ID=641257651c1b4ec9a8624d7a40a9e1e7 2>/dev/null
# What is run before its program or after it, and failed.
echo '@@around'
systemctl show "$u" --no-pager -p ExecCondition,ExecStartPre,ExecStartPost 2>/dev/null | grep ' code=[a-z]* ; status=[1-9]' | grep 'ignore_errors=no'
# What those files are like now, with the program a script is started with.
echo '@@needed'
of() { s=$(stat -L -c '%A' -- "$1" 2>&1); case $s in *'No such file'*|*'Not a directory'*) echo missing ;; *denied*) echo closed ;; *) echo "$s" ;; esac; }
for p in "$@"; do
  runs=; [ -f "$p" ] && [ -r "$p" ] && runs=$(head -c 200 -- "$p" 2>/dev/null | tr -d '\000' | head -n 1 | sed -n 's/\r/\\r/g; s/^#![[:space:]]*//p')
  printf '%s\t%s\t%s\t%s\n' "$p" "$(of "$p")" "${runs%% *}" "${runs:+$(of "${runs%% *}")}"
done
fi
