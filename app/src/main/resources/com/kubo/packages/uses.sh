# The programs and libraries each service has in memory now, and those of them that were replaced on the disk since: it still runs
# the old ones. Read as root, a process shows what it maps to its owner only. Nothing is changed.
export LC_ALL=C
uses=$({ grep -sH '' /proc/[0-9]*/cgroup
  grep -sHE '^[^ ]+ r-xp [^ ]+ [^ ]+ [0-9]+ +/(usr|lib|lib64|bin|sbin|opt)/' /proc/[0-9]*/maps; } | awk '
  { at = index($0, ":"); split(substr($0, 1, at - 1), way, "/"); pid = way[3]; rest = substr($0, at + 1) }
  way[4] == "cgroup" {
    if (rest !~ /^(0::|[0-9]+:name=systemd:)/ || (rest ~ /^0::/ && pid in who)) next
    sub(/^[0-9]+:[^:]*:/, "", rest)
    # What runs in a container has files of its own, whatever their names.
    if (rest ~ /docker-[0-9a-f]+[.]scope|\/docker\/[0-9a-f]|kubepods|libpod|crio-|cri-containerd|lxc|machine[.]slice|buildkit/) { who[pid] = ""; next }
    if (match(rest, /\/user-[0-9]+[.]slice/)) { who[pid] = "user:" substr(rest, RSTART + 6, RLENGTH - 12); next }
    if (rest ~ /^\/init[.]scope/) { who[pid] = "init.scope"; next }
    if (match(rest, /\/[^\/]+[.]service/)) { who[pid] = substr(rest, RSTART + 1, RLENGTH - 1); next }
    next
  }
  (pid in who) && who[pid] != "" {
    match(rest, /^[^ ]+ [^ ]+ [^ ]+ [^ ]+ [0-9]+ +/); file = substr(rest, RLENGTH + 1); old = sub(/ [(]deleted[)]$/, "", file)
    if (file ~ /^\/usr\/local\//) next
    if (!(file in number)) { number[file] = ++files; print "f", files, file }
    key = who[pid] " " number[file] (old ? "!" : "")
    if (!(key in seen)) { seen[key] = 1; all[who[pid]] = all[who[pid]] " " number[file] (old ? "!" : "") }
  }
  END { for (unit in all) print "u", unit all[unit] }')
echo '@@uses'
printf '%s\n' "$uses"

# A package may know its files under /lib or under /usr/lib: they are the same ones.
echo '@@owners'
owners=$(printf '%s\n' "$uses" | sed -n 's/^f [0-9]* //p' | awk '{ print; if (sub(/^\/usr/, "")) print }' | tr '\n' '\0' | xargs -0 -r dpkg-query -S 2>/dev/null)
printf '%s\n' "$owners"
# The new version of a library can bear another number: the old one is then looked for by the name programs ask for.
gone=$(printf '%s\n' "$uses" | awk '$1 == "f" { file[$2] = $3 } $1 == "u" { for (i = 3; i <= NF; i++) if (sub(/!$/, "", $i)) print file[$i] }' | sort -u |
  while read -r f; do case $owners in *": $f"*|*": ${f#/usr}"*) ;; *) echo "$f" ;; esac; done)
echo '@@renamed'
printf '%s\n' "$gone" | sed -n 's|^.*/\([^/]*[.]so[.][0-9][0-9]*\)[^/]*$|\1|p' | sort -u | while read -r name; do
  dpkg-query -S "*/$name*" 2>/dev/null | head -n 1 | sed "s|:* /.*| $name|"
done
echo '@@users'
printf '%s\n' "$uses" | sed -n 's/^u user:\([0-9]*\) .*/\1/p' | while read -r u; do echo "$u $(id -nu "$u" 2>/dev/null)"; done
echo '@@end'
