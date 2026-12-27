# Adds a place apt fetches packages from, with the key it signs them with, and asks it what it has: one that does not answer as
# it should leaves nothing behind. With a source that is there in $file, only its key in $ring is replaced by the one at $key, or
# what it follows, $from, by $to.
export LC_ALL=C
umask 022
new=; list=; was=; box=$(mktemp -d) || exit 1
clean() { rm -rf "$box"; }
undo() {
  [ -n "$list" ] && rm -f "$list"
  [ -n "$new" ] && rm -f "$new"
  [ -n "$was" ] && { if [ -n "$from" ]; then cat "$was" > "$file"; else cat "$was" > "$ring"; fi; }
  clean
}
# Another file by that name, or a line that was cut: nothing is left half way.
there() { echo "@@there $1"; undo; exit 17; }
wrong() { echo "@@wrong $1"; [ -n "$2" ] && printf '%s\n' "$2"; undo; exit 1; }
trap 'undo; exit 1' HUP INT TERM

# Without them no https address can be checked, and the words of apt do not say what is missing.
case "$key $uri" in *https:*) [ -e /etc/ssl/certs/ca-certificates.crt ] || wrong certificates ;; esac

if [ -n "$key" ]; then
  # Some places have nothing to say to apt where a person is expected.
  said=$(/usr/lib/apt/apt-helper -o Acquire::Retries=0 -o Acquire::http::Timeout=20 -o Acquire::https::Timeout=20 download-file "$key" "$box/key" 2>&1) ||
    curl -fsSL --max-time 30 -o "$box/key" -- "$key" 2>/dev/null || wget -qT 20 -t 1 -O "$box/key" -- "$key" 2>/dev/null ||
    wrong fetch "$(printf '%s\n' "$said" | sed -n 's/^E: //p' | grep -v '^Download Failed' | head -n 3)"
  case $(head -c 2000 "$box/key" | tr -d '\0'; od -An -tx1 -N1 "$box/key") in
    *'BEGIN PGP PUBLIC KEY BLOCK'*) kind=asc ;;
    *' 98'|*' 99'|*' 9a'|*' c6') kind=gpg ;;
    *) wrong key ;;
  esac
fi

if [ -n "$from" ]; then
  # Only its own line, or its own paragraph: "noble-updates" follows as "noble" does.
  cp -p "$file" "$box/was" && was=$box/was || wrong write
  awk -v first="$line" -v a="$from" -v b="$to" -v kind="${file##*.}" '
    function follows(  n, w, i, s) {
      n = split($0, w, " ")
      for (i = 1; i <= n; i++) {
        if (w[i] == a || index(w[i], a "-") == 1 || index(w[i], a "/") == 1) w[i] = b substr(w[i], length(a) + 1)
        s = s (i > 1 ? " " : "") w[i]
      }
      return s
    }
    NR == first { own = 1 }
    own && kind == "sources" && /^[[:space:]]*$/ { own = 0 }
    own && (kind == "list" || tolower($0) ~ /^suites[[:space:]]*:/) { $0 = follows() }
    { print }
    kind == "list" { own = 0 }' "$box/was" > "$box/now" && cat "$box/now" > "$file" || wrong write
elif [ -n "$file" ]; then
  # Apt believes the name of the file: a key in another form than it says is not read.
  case $ring in
    *.asc) [ $kind = asc ] || wrong form ;;
    *) [ $kind = gpg ] || { gpg --homedir "$box" --dearmor < "$box/key" > "$box/bare" 2>/dev/null && mv "$box/bare" "$box/key"; } || wrong form ;;
  esac
  cp -p "$ring" "$box/was" && was=$box/was || wrong write
  cat "$box/key" > "$ring" || wrong write
else
  for f in "/etc/apt/sources.list.d/$name.list" "/etc/apt/sources.list.d/$name.sources"; do [ -e "$f" ] && there "$f"; done
  file=/etc/apt/sources.list.d/$name.list
  if [ -n "$key" ]; then
    ring=/etc/apt/keyrings/$name.$kind
    mkdir -p /etc/apt/keyrings
    if [ ! -e "$ring" ]; then new=$ring; cat "$box/key" > "$ring" || wrong write
    elif ! cmp -s "$ring" "$box/key"; then there "$ring"; fi
  fi
  about="${arch:+arch=$arch}${arch:+${ring:+ }}${ring:+signed-by=$ring}"
  list=$file
  echo "deb ${about:+[$about] }$uri $suite${parts:+ $parts}" > "$file" || wrong write
fi

# Only this one is asked, and what the others said stays.
mkdir "$box/only" && ln -s "$file" "$box/only/" || wrong write
said=$(apt-get update -o Dir::Etc::sourcelist=/dev/null -o Dir::Etc::sourceparts="$box/only" -o APT::Get::List-Cleanup=0 \
  -o Acquire::Retries=0 -o Acquire::http::Timeout=20 -o Acquire::https::Timeout=20 2>&1)
code=$?
bad=$(printf '%s\n' "$said" | grep -E '^(E|W): ' | grep -v 'performed unsandboxed\|configured multiple times')
[ $code -eq 0 ] && [ -z "$bad" ] || wrong answer "$(printf '%s\n' "$bad" | head -n 4)"
echo "@@added $file"
[ -n "$key" ] && command -v gpg >/dev/null 2>&1 && { echo "@@keyring $ring"; gpg --homedir "$box" --show-keys --with-colons "$ring" 2>/dev/null; }
clean
echo '@@end'
