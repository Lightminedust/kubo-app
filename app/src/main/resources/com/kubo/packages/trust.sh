# Whom the packages of this server come from: the keys apt checks its sources with, when each source last published something,
# and which packages each of them offers.
export LC_ALL=C
echo '@@keys'
command -v gpg >/dev/null 2>&1 || echo '@@nogpg'
named=$(cat /etc/apt/sources.list /etc/apt/sources.list.d/*.list /etc/apt/sources.list.d/*.sources 2>/dev/null | grep -v '^[[:space:]]*#' |
  grep -oiE 'signed-by[=:][[:space:]]*/[^],[:space:]]+' | sed 's/^[^/]*//' | sort -u)
for k in $named; do [ -e "$k" ] || echo "@@missing $k"; done
# Read without the keyrings of the account, and without making any for it.
home=$(mktemp -d) || exit 1
for k in $(printf '%s\n' "$named" /etc/apt/trusted.gpg /etc/apt/trusted.gpg.d/* /etc/apt/keyrings/* /usr/share/keyrings/* | sort -u); do
  [ -f "$k" ] && [ -r "$k" ] && { echo "@@keyring $k"; gpg --homedir "$home" --show-keys --with-colons "$k" 2>/dev/null; }
done
rm -rf "$home"
echo '@@published'
for f in /var/lib/apt/lists/*Release; do
  [ -r "$f" ] && echo "${f##*/} $(sed -n '/^Date:/{s/^Date: *//p;q}' "$f")"
done
echo '@@origins'
# The version that is here may have left its source once a newer one came: what offers the newest is where it is from.
dpkg-query -W -f='${db:Status-Abbrev} ${binary:Package}\n' 2>/dev/null | awk '$1 ~ /^.i/ { print $2 }' | xargs -r apt-cache policy 2>/dev/null | awk '
  function tell(  i, n, all) {
    n = split(here != "" ? here : newest, all, "\n")
    for (i = 1; i < n; i++) its[all[i]] = its[all[i]] " " name
  }
  /^[^ ]/ { tell(); name = $1; sub(/:$/, "", name); here = newest = ""; own = 0; next }
  /^ [*][*][*] / { own = 1; first = newest == ""; next }
  /^     [^ ]/ { own = 0; first = newest == ""; next }
  $2 ~ /:\// { if (own) here = here $2 " " $3 "\n"; if (first) newest = newest $2 " " $3 "\n" }
  END { tell(); for (one in its) print one its[one] }'
echo '@@end'
