# One package: where it comes from and which versions there are, what it is, and what it put on the server. $1 is its name, those
# that follow are the other packages of the same program: its settings are often in one of them.
export LC_ALL=C
echo '@@policy'
apt-cache policy -- "$1" 2>/dev/null
echo '@@show'
apt-cache show --no-all-versions -- "$1" 2>/dev/null | awk 'NF == 0 { exit } { print }'
echo '@@files'
cd /var/lib/dpkg/info 2>/dev/null || { echo '@@end'; exit; }
own=$(for p in "$@"; do ls "$p.list" "$p:"*.list 2>/dev/null | head -n 1; done)
puts=$(printf '%s\n' "$own" | while read -r list; do [ -n "$list" ] && cat -- "$list"; done |
  grep -E '^(/usr)?(/local)?/s?bin/.|^/usr/games/.|^/etc/.|/systemd/system/[^/]+[.](service|timer|socket)$' | sort -u | head -n 600)
folders=$(printf '%s\n' "$puts" | while read -r f; do [ -n "$f" ] && [ -d "$f" ] && echo "$f"; done)
# A folder that others put something in too is not its own: /etc/logrotate.d belongs to everybody.
shared=
[ -n "$folders" ] && shared=$(ls | grep '[.]list$' | grep -vxF -- "$own" | xargs -r grep -hxF -- "$folders" 2>/dev/null | sort -u)
printf '%s\n' "$puts" | while read -r f; do
  if [ -z "$f" ]; then :
  elif [ -d "$f" ]; then case "
$shared
" in *"
$f
"*) ;; *) echo "d $f" ;; esac
  elif [ -e "$f" ]; then echo "f $f"; fi
done

# What it keeps besides its settings, and what its own script deletes when they are deleted with it: often more than it brought.
echo '@@kept'
scripts=$(for p in "$@"; do ls "$p.postinst" "$p.postrm" "$p.list" "$p:"*.postinst "$p:"*.postrm "$p:"*.list 2>/dev/null; done)
gone=$(printf '%s\n' "$scripts" | grep 'postrm$' | xargs -r grep -hE '(^|[^a-z_-])rm( +-[A-Za-z-]+)* ' 2>/dev/null |
  grep -oE '/(var|etc|srv|opt|home|root|usr/local)/[^][:space:];|&"'"'"'(){}<>*?$]+([[:space:];|&"'"'"')]|$)' | sed 's|[^A-Za-z0-9._+-]*$||' | sort -u)
its=$(printf '%s\n' "$scripts" | xargs -r grep -ohE '/(var/(lib|www)|srv)/[A-Za-z0-9._+-]+' 2>/dev/null | sort -u |
  grep -vxE '/var/lib/(dpkg|apt|systemd|ucf|update-rc.d|dbus|polkit-1|private|python|sgml-base|man-db)')
others=
[ -n "$its" ] && others=$(ls | grep '[.]list$' | grep -vxF -- "$own" | xargs -r grep -hxF -- "$its" 2>/dev/null | sort -u)
printf '%s\n' "$gone" "$its" | awk 'NF && !seen[$0]++' | head -n 12 | while read -r d; do
  [ -e "$d" ] || continue
  how=stays
  case "
$gone
" in *"
$d
"*) how=goes ;; *) case "
$others
" in *"
$d
"*) continue ;; esac ;; esac
  # A big one is not counted to its end: how much it is stays unknown then.
  echo "$how $(timeout 3 du -sk -- "$d" 2>/dev/null | cut -f1) $d"
done
echo '@@end'
