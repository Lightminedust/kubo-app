# What is at work writes, from the byte it was read up to, until it ends. How far that is comes after each piece: a line that is
# cut goes on from there.
d=/run/kubo-apt
[ -r "$d/out" ] || { echo '@@gone'; exit; }
echo "@@what $(cat "$d/what" 2>/dev/null)"
dead=0
while :; do
  ended=; [ -e "$d/code" ] && ended=yes
  new=$(($(wc -c < "$d/out") - at))
  if [ "$new" -gt 0 ]; then
    # The line that is being written comes with the next look, unless it is the last one.
    [ -n "$ended" ] || new=$(tail -c "+$((at + 1))" "$d/out" | head -c "$new" | head -n "$(tail -c "+$((at + 1))" "$d/out" | head -c "$new" | wc -l)" | wc -c)
    if [ "$new" -gt 0 ]; then
      tail -c "+$((at + 1))" "$d/out" | head -c "$new"
      at=$((at + new))
      [ -n "$ended" ] && echo || echo "@@at $at"
    fi
  fi
  [ -n "$ended" ] && break
  if p=$(cat "$d/pid" 2>/dev/null) && [ -n "$p" ] && kill -0 "$p" 2>/dev/null; then dead=0; else dead=$((dead + 1)); fi
  [ $dead -gt 6 ] && { echo '@@died'; exit; }
  sleep 0.3
done
echo "@@code $(cat "$d/code")"
