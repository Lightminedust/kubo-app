# What the folders of this server are for: the sites and where they are served from, the services and the programs that
# run in them, the containers that use them, the tasks that run their scripts, the disks mounted. Nothing is changed.
export LC_ALL=C

# name|folder|port it is handed to|file, for every site of nginx, apache and caddy
echo '@@sites'
for f in /etc/nginx/nginx.conf /etc/nginx/conf.d/*.conf /etc/nginx/sites-enabled/*; do
  [ -f "$f" ] && [ -r "$f" ] || continue
  echo "@@@ $f"
  sed 's/^[[:space:]]*#.*//; s/[[:space:]]#.*//' "$f" | tr '\n\t' '  ' | sed 's/[{};]/&\n/g'
done 2>/dev/null | awk '
  /^@@@ / { file = substr($0, 5); depth = 0; server = 0; next }
  { gsub(/^ +| +$/, ""); mark = substr($0, length($0)); say = substr($0, 1, length($0) - 1); gsub(/"/, "", say); n = split(say, w, " ") }
  mark == "{" { depth++; if (n == 1 && w[1] == "server") { server = depth; name = ""; root = ""; port = "" } next }
  mark == ";" && server { if (w[1] == "server_name" && name == "") name = w[2]
    if (w[1] == "root" && root == "") root = w[2]
    if (w[1] == "proxy_pass" && port == "" && match(w[2], /(127[.]0[.]0[.]1|localhost|\[::1\]):[0-9]+/)) { port = substr(w[2], RSTART, RLENGTH); sub(/^.*:/, "", port) }
    next }
  mark == "}" { if (server == depth) { if (root port != "") print name "|" root "|" port "|" file; server = 0 } depth-- }'
for f in /etc/apache2/sites-enabled/* /etc/httpd/conf.d/*.conf; do
  [ -f "$f" ] && [ -r "$f" ] && awk -v file="$f" '
    { key = tolower($1); gsub(/"/, "", $2) }
    key == "servername" { name = $2 } key == "documentroot" { root = $2 }
    key == "</virtualhost>" { if (root != "") print name "|" root "||" file; name = ""; root = "" }
    END { if (root != "") print name "|" root "||" file }' "$f"
done 2>/dev/null
[ -r /etc/caddy/Caddyfile ] && awk '
  /^[^ \t#({].*[{][ \t]*$/ { name = $1; sub(/,$/, "", name); next }
  $1 == "root" { print name "|" (NF > 2 ? $3 : $2) "||/etc/caddy/Caddyfile" }' /etc/caddy/Caddyfile

echo '@@units'
if [ -d /run/systemd/system ]; then
  u=$(systemctl list-units --type=service --all --no-legend --plain --no-pager 2>/dev/null | awk '$1 ~ /^[A-Za-z0-9@._:\\-]+[.]service$/ { print $1 }')
  [ -n "$u" ] && systemctl show --no-pager -p Id,ActiveState,WorkingDirectory,ExecStart,FragmentPath,MainPID $u 2>/dev/null |
    awk -F= '$1 == "ExecStart" { if (match($0, /argv\[\]=[^;]*/)) print "Exec=" substr($0, RSTART + 7, RLENGTH - 7); next }
      $0 == "" { print "@@@"; next } { print }'
fi

# What runs, its folder and what it belongs to; a program in a container has a folder of its own, not of this server.
echo '@@ports'
ss -Hltnp 2>/dev/null | awk '{ at = $4; sub(/^.*:/, "", at); if (match($0, /pid=[0-9]+/)) print at, substr($0, RSTART + 4, RLENGTH - 4) }' | sort -u
echo '@@groups'
grep -sH '' /proc/[0-9]*/cgroup 2>/dev/null | awk '
  { at = index($0, ":"); split(substr($0, 1, at - 1), way, "/"); pid = way[3]; rest = substr($0, at + 1) }
  rest !~ /^(0::|[0-9]+:name=systemd:)/ || pid in seen { next }
  { seen[pid] = 1; sub(/^[0-9]+:[^:]*:/, "", rest) }
  rest ~ /docker|kubepods|libpod|crio-|cri-containerd|lxc|machine[.]slice|buildkit/ { print pid, "!"; next }
  match(rest, /\/[^\/]+[.]service/) && rest !~ /\/user[.]slice\// { print pid, substr(rest, RSTART + 1, RLENGTH - 1) }'
echo '@@folders'
find /proc -mindepth 2 -maxdepth 2 -path '/proc/[0-9]*/cwd' -printf '%h\t%l\n' 2>/dev/null | awk -F '\t' '$2 != "/" && $2 != "" { sub(/^\/proc\//, "", $1); print $1 "\t" $2 }'
echo '@@programs'
ps -eo pid=,comm= 2>/dev/null

echo '@@containers'
if command -v docker >/dev/null 2>&1; then
  c=$(docker ps -aq --no-trunc 2>/dev/null)
  [ -n "$c" ] && docker inspect -f '{{$n := .Name}}{{$s := .State.Status}}{{$p := index .Config.Labels "com.docker.compose.project"}}{{with index .Config.Labels "com.docker.compose.project.working_dir"}}compose|{{.}}|{{$p}}|{{$s}}
{{end}}{{range .Mounts}}{{.Type}}|{{.Source}}|{{$n}}|{{$s}}
{{end}}' $c 2>/dev/null | grep .
fi

echo '@@cron'
{ crontab -l 2>/dev/null; cat /etc/crontab /etc/cron.d/* /var/spool/cron/crontabs/* /var/spool/cron/* 2>/dev/null; } | grep -v '^[[:space:]]*#' | grep '/'

echo '@@disks'
df -PkT 2>/dev/null | awk 'NR > 1 && $1 ~ /^\// && $7 != "/" { at = $7; for (i = 8; i <= NF; i++) at = at " " $i; print $6 "|" $2 "|" $1 "|" at }'
echo '@@end'
