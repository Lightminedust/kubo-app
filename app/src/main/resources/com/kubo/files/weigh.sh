# What a folder weighs on the disk it is on, down to its depths, read after everybody else.
# Arguments: the folder, how many seconds it may take, "all" for what is in it as well, "each" for every entry of it.
export LC_ALL=C
P=$1; most=$2; all=$3
renice -n 19 -p $$ >/dev/null 2>&1; ionice -c 3 -p $$ >/dev/null 2>&1

# A whole disk knows what it holds without being read through, and what is not on a disk has no size to read.
mounts=$(P="$P" awk '{ at = $5; gsub(/\\040/, " ", at); gsub(/\\011/, "\t", at); gsub(/\\134/, "\\", at) }
  at == ENVIRON["P"] { whole = ($4 == "/") }
  at != ENVIRON["P"] && index(at, (ENVIRON["P"] == "/" ? "" : ENVIRON["P"]) "/") == 1 { inside++ }
  END { print whole + 0, inside + 0 }' /proc/self/mountinfo 2>/dev/null)
echo "@@mounts ${mounts:-0 0}"
disk=$(df -Pk -- "$P" 2>/dev/null | awk 'match($0, / +[0-9]+ +[0-9]+ +-?[0-9]+ +[0-9-]+%? +\//) {
  split(substr($0, RSTART, RLENGTH), n, " "); print n[1], n[2] }')
echo "@@df $disk"
case "$disk" in "0 "*) echo '@@end'; exit ;; esac
case "$mounts$all" in 1*[0-9]) echo '@@end'; exit ;; esac

limited() {
  if timeout --foreground 9 true 2>/dev/null; then timeout --foreground -k 2 "$most" "$@"; else "$@"; fi
}
{ limited du -xab --max-depth=1 -- "$P" 2>&1; echo "@@code $?"; } | P="$P" E="$all" awk '
  BEGIN { if (ENVIRON["E"] == "each") print "@@each" }
  /^@@code / { code = $2; next }
  /^[0-9]+\t/ {
    tab = index($0, "\t"); bytes = substr($0, 1, tab - 1) + 0; name = substr($0, tab + 1)
    if (name == ENVIRON["P"]) { total = $1; next }
    if (ENVIRON["E"] == "each") { print; next }
    if (kept < 6 || bytes > size[6]) {
      for (i = kept < 6 ? ++kept : 6; i > 1 && size[i - 1] < bytes; i--) { size[i] = size[i - 1]; what[i] = what[i - 1] }
      size[i] = bytes; what[i] = name
    }
    next
  }
  /ermission denied$/ { closed++ }
  END {
    if (code == 124 || code == 137) print "@@late"
    print "@@size " total; print "@@closed " closed + 0; print "@@largest"
    for (i = 1; i <= kept; i++) printf "%.0f\t%s\n", size[i], what[i]
  }'
if [ "$all" = all ]; then
  echo "@@disk $(limited du -sxB1 -- "$P" 2>/dev/null | cut -f1)"
  limited find "$P" -xdev -mindepth 1 -printf '%y\t%s\t%f\n' 2>/dev/null | awk -F '\t' '
    $1 == "d" { folders++ }
    $1 == "f" {
      # The version at the end of libc.so.6 and the turn of syslog.1 are no kinds of file.
      files++; n = split($3, part, "."); while (n > 1 && part[n] ~ /^[0-9]+$/) n--
      kind = n > 1 && part[1] != "" ? tolower(part[n]) : "-"
      # Names that all end differently are no kinds: they are not kept, nor is the memory they would take.
      if (!(kind in bytes) && ++kinds > 4000) next
      bytes[kind] += $2; count[kind]++
    }
    END {
      printf "@@files %.0f\n@@folders %.0f\n@@types\n", files, folders
      for (i = 0; i < 6; i++) {
        best = ""; for (kind in bytes) if (best == "" || bytes[kind] > bytes[best]) best = kind
        if (best == "") break
        printf "%.0f\t%.0f\t%s\n", bytes[best], count[best], best; delete bytes[best]
      }
    }'
fi
echo '@@end'
