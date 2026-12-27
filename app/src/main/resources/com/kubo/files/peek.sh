# The first lines of a file, or its last ones for a log, to show beside the tree.
# Arguments: the file, "end" for its last lines.
export LC_ALL=C
P=$1
if [ ! -f "$P" ] || [ ! -r "$P" ]; then echo '@@closed'; exit; fi
soft() { if timeout --foreground 9 true 2>/dev/null; then timeout --foreground -k 1 6 "$@"; else "$@"; fi; }
all=$(soft head -c 4096 -- "$P" | wc -c); text=$(soft head -c 4096 -- "$P" | tr -d '\000' | wc -c)
if [ "$all" != "$text" ]; then echo '@@binary'; command -v file >/dev/null 2>&1 && file -bL -- "$P" 2>/dev/null | head -n 1; exit; fi
if [ "$2" = end ]; then echo '@@last'; soft tail -n 60 -- "$P" | tail -c 9000; else echo '@@first'; soft head -c 9000 -- "$P" | head -n 90; fi
