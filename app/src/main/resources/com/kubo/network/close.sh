exec 9>/run/kubo-close.lock; flock 9; export LC_ALL=C; set -f; i=0
while [ $((i=i+1)) -lt 200 ]; do
r=$(ufw show added | sed -n "s/^ufw \(allow .*\) comment 'kubo until \([0-9]*\)'$/\2 \1/p" | while read -r u r; do [ "$u" -le "$0" ] && { echo "$r"; break; }; done)
[ "$r" ] || exit 0; ufw --force delete $r || sleep 1; done
