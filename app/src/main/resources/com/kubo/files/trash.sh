# The trash of the account, where every other program looks for it: .local/share/Trash in its home for what is on that
# disk, .Trash-<number of the account> at the top of any other disk. Moved there, a file stays on its disk, so nothing
# is copied and no room is freed until the trash is emptied.
export LC_ALL=C
umask 077
op=$1; shift
u=$(id -u)
home=$(getent passwd "$u" 2>/dev/null | cut -d: -f6); [ -n "$home" ] || home=$HOME
own="$home/.local/share/Trash"
tops() { awk '{ print $5 }' /proc/self/mountinfo 2>/dev/null | sort -u | while read -r m; do printf "$(printf '%s' "$m" | sed 's/%/%%/g')"; echo; done; }

# The trash on the same disk as a path, made when there is none yet.
trash_for() {
  disk=$(stat -c %d -- "$1" 2>/dev/null) || return 1
  near=$own; [ -d "$near" ] || near=$home
  if [ "$disk" = "$(stat -c %d -- "$near" 2>/dev/null)" ]; then t=$own
  else
    top=$(df -P -- "$1" 2>/dev/null | sed -n '2s/^.*% *//p')
    [ -n "$top" ] || return 1
    t="${top%/}/.Trash-$u"
  fi
  mkdir -p -- "$t/files" "$t/info" 2>/dev/null
  [ -w "$t/files" ] && [ -w "$t/info" ] && printf '%s' "$t"
}

case "$op" in
  put)
    # Pairs: the path, the same as the trash writes it.
    now=$(date +%Y-%m-%dT%H:%M:%S)
    nl='
'
    mounts="$nl$(tops)$nl"; t=; of=
    while [ $# -ge 2 ]; do
      p=$1; written=$2; shift 2
      if [ ! -e "$p" ] && [ ! -L "$p" ]; then echo "gone|$written|"; continue; fi
      case "$mounts" in *"$nl$p$nl"* | *"$nl$p/"*) echo "mounted|$written|"; continue ;; esac
      # The files of one folder are on one disk: asked once for hundreds of them.
      if [ -z "$t" ] || [ "${p%/*}" != "$of" ] || { [ -d "$p" ] && [ ! -L "$p" ]; }; then t=$(trash_for "$p"); of=${p%/*}; fi
      if [ -z "$t" ]; then echo "none|$written|"; continue; fi
      base=${p##*/}
      # A name on two lines is one line there, as every answer is.
      case "$base" in *"$nl"*) base=$(printf '%s' "$base" | tr '\n' ' ') ;; esac
      name=$base; i=2
      while ! ( set -C; printf '[Trash Info]\nPath=%s\nDeletionDate=%s\n' "$written" "$now" > "$t/info/$name.trashinfo" ) 2>/dev/null; do
        [ -e "$t/info/$name.trashinfo" ] && [ $i -lt 1000 ] || { name=; break; }
        name="$base.$i"; i=$((i + 1))
      done
      if [ -z "$name" ]; then echo "none|$written|"; continue; fi
      if why=$(mv -T -- "$p" "$t/files/$name" 2>&1); then echo "put|$written|$t|$name"
      else rm -f -- "$t/info/$name.trashinfo"; echo "failed|$written|$(printf '%s' "$why" | head -n 1)"; fi
    done ;;
  list)
    { echo "$own"; tops | sed "s|/*\$|/.Trash-$u|"; } | sort -u | while IFS= read -r t; do
      [ -d "$t/files" ] && [ -r "$t/files" ] || continue
      echo "@@@ $t"
      ls -d "$t"/info/*.trashinfo >/dev/null 2>&1 && awk '
        FNR == 1 { path = ""; at = "" }
        /^Path=/ && path == "" { path = substr($0, 6) } /^DeletionDate=/ && at == "" { at = substr($0, 14) }
        path != "" && at != "" { name = FILENAME; sub(/^.*\/info\//, "", name); sub(/[.]trashinfo$/, "", name); print "i|" at "|" path "|" name; path = ""; at = "" }' "$t"/info/*.trashinfo 2>/dev/null
      find "$t/files" -mindepth 1 -maxdepth 1 -printf 'f|%y|%s|%f\n' 2>/dev/null
      if timeout --foreground 9 true 2>/dev/null; then soft='timeout --foreground 8'; else soft=; fi
      $soft du -xb --max-depth=1 -- "$t/files" 2>/dev/null | awk -v at="$t/files/" '{ tab = index($0, "\t"); name = substr($0, tab + 1); if (index(name, at) == 1) print "d|" substr($0, 1, tab - 1) "|" substr(name, length(at) + 1) }'
    done
    echo '@@end' ;;
  back)
    # Threes: the trash, the name there, where it was. All that can be is put back; the first that cannot says why.
    umask 022
    bad=0
    cannot() { [ $bad != 0 ] || { [ -z "$2" ] || echo "$2" >&2; bad=$1; }; }
    while [ $# -ge 3 ]; do
      t=$1; name=$2; p=$3; shift 3; up=${p%/*}
      if [ ! -e "$t/files/$name" ] && [ ! -L "$t/files/$name" ]; then cannot 2 'Not in the trash any more'
      elif [ -e "$p" ] || [ -L "$p" ]; then cannot 17 'Something with this name is already there'
      elif { [ -d "${up:-/}" ] || mkdir -p -- "$up"; } && mv -T -- "$t/files/$name" "$p"; then rm -f -- "$t/info/$name.trashinfo"
      else cannot 1 ''; fi
    done
    exit $bad ;;
  empty)
    # Pairs: the trash, the name there.
    bad=0
    while [ $# -ge 2 ]; do
      if rm -rf --one-file-system -- "$1/files/$2"; then rm -f -- "$1/info/$2.trashinfo"; else bad=1; fi
      shift 2
    done
    exit $bad ;;
esac
