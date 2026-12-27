# What was written since each service started, among the files it runs on. Nothing is changed.
# Each line given: the service, when it started, what the path is to it, and the path.
export LC_ALL=C
now=$(date +%s)
while IFS='	' read -r unit since kind path; do
  case $kind in
    workers)
      # The youngest of its processes: it reads its settings again by replacing them.
      young=$(ps -o etimes= -p "$(cat "/sys/fs/cgroup$path/cgroup.procs" "/sys/fs/cgroup/systemd$path/cgroup.procs" 2>/dev/null | tr '\n' ',' | sed 's/,$//')" 2>/dev/null | sort -n | head -n 1)
      [ -n "$young" ] && again=$((now - young)) && held=$unit ;;
    program)
      # A package keeps the date the program was made: when it was put there is what counts.
      [ -f "$path" ] && stat -L -c "$unit	$since	$kind	%Z	$path" -- "$path" 2>/dev/null ;;
    unit)
      # Most of what a unit file says is read at once by systemd; the rest only when the service starts.
      [ -f "$path" ] && grep -qvE '^[[:space:]]*($|[#;[]|(Description|Documentation|After|Before|Wants|WantedBy|RequiredBy|Alias|Restart[A-Za-z]*|StartLimit[A-Za-z]*|Timeout[A-Za-z]*|Memory[A-Za-z]*|CPU[A-Za-z]*|Tasks[A-Za-z]*|IO[A-Za-z]*|OOMPolicy|ExecReload|ExecStop|ExecStopPost|Kill[A-Za-z]*)[[:space:]]*=)' "$path" 2>/dev/null &&
        stat -L -c "$unit	$since	$kind	%Y	$path" -- "$path" 2>/dev/null ;;
    *)
      from=$since; [ "$held" = "$unit" ] && [ "$again" -gt "$from" ] && from=$again
      if [ -d "$path" ]; then
        find -L "$path" -maxdepth 4 -type f -newermt "@$from" ! -name '*~' ! -name '.*' ! -name '*.bak' ! -name '*.dpkg-*' ! -name '*.swp' ! -name '*.db' ! -name '*.lock' \
          -printf "%T@	%p\n" 2>/dev/null | sort -rn | head -n 1 | sed "s/^\([0-9]*\)[.0-9]*	/$unit	$from	$kind	\1	/"
      elif [ -f "$path" ]; then
        stat -L -c "$unit	$from	$kind	%Y	$path" -- "$path" 2>/dev/null
      fi ;;
  esac
done | awk -F '\t' '$4 > $2 { print $1 "\t" $3 "\t" $4 "\t" $5 }'
echo '@@end'
