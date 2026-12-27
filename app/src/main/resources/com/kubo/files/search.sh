# The files under a folder that hold a text, weigh the most or changed last, never further than its own disk.
# Arguments: what is asked, the folder, how many to give, the text, "-i" when capitals do not matter.
export LC_ALL=C
ask=$1; P=$2; most=$3; text=$4; case=$5
[ -d "$P" ] || { echo 'No such folder' >&2; exit 2; }
renice -n 15 -p $$ >/dev/null 2>&1; ionice -c 3 -p $$ >/dev/null 2>&1
limited() { if timeout --foreground 9 true 2>/dev/null; then timeout --foreground -k 2 50 "$@"; else "$@"; fi; }
case "$ask" in
  text)
    # What others wrote and what is not text is not read; a file gives its first lines only.
    limited find "$P" -xdev \( -name node_modules -o -name .git -o -name vendor -o -name __pycache__ \) -prune -o -type f -size -8192k -print0 2>/dev/null |
      limited xargs -0 -r grep -ZHnIF $case -m 3 -e "$text" 2>/dev/null | cut -c1-600 | head -n "$most" ;;
  largest) limited find "$P" -xdev -type f -printf '%s\t%T@\t%p\0' 2>/dev/null | sort -z -rn | head -z -n "$most" ;;
  recent)
    limited find "$P" -xdev \( -name node_modules -o -name .git -o -name __pycache__ \) -prune -o -type f -printf '%T@\t%s\t%p\0' 2>/dev/null |
      sort -z -rn | head -z -n "$most" ;;
esac
