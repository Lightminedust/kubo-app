# A source may name a file that says where to go, as the images of the clouds do: what is in it is where things come from.
echo '@@mirrors'
for f in $(cat /etc/apt/sources.list /etc/apt/sources.list.d/*.list /etc/apt/sources.list.d/*.sources 2>/dev/null |
  grep -oE 'mirror[+]file:/[^][:space:]]+' | sed 's|^mirror[+]file:/*|/|' | sort -u); do
  [ -r "$f" ] && echo "$f $(grep -oE '^[a-z+]+:/[^[:space:]]+' "$f" | head -n 1)"
done
