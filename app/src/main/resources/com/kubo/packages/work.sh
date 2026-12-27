# Starts what apt has to do apart from this connection: it goes on to its end whatever becomes of the line. Its steps are read from
# the standard input, after a first line that says what it is. What it writes and how it ended stay in the memory of the server
# until they are read.
d=/run/kubo-apt
if [ -d "$d" ]; then
  if [ ! -e "$d/code" ] && p=$(cat "$d/pid" 2>/dev/null) && [ -n "$p" ] && kill -0 "$p" 2>/dev/null; then echo '@@already'; exit 75; fi
  rm -f "$d/run" "$d/out" "$d/what" "$d/pid" "$d/code"
fi
mkdir -p "$d" && chmod 755 "$d" || exit 73
IFS= read -r what
printf '%s\n' "$what" > "$d/what"
(umask 077; : > "$d/out"
{ [ -n "$SUDO_UID" ] && echo "export SUDO_UID='$SUDO_UID'"
cat <<'KUBO_RUN'
d=/run/kubo-apt
exec </dev/null >>"$d/out" 2>&1 3>>"$d/out"
echo $$ > "$d/pid"
export LC_ALL=C DEBIAN_FRONTEND=noninteractive APT_LISTCHANGES_FRONTEND=none NEEDRESTART_SUSPEND=1
export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
ended() { echo "$1" > "$d/code.new"; mv "$d/code.new" "$d/code"; }
trap 'ended 143; exit 143' HUP INT TERM
step() { "$@"; c=$?; [ $c -eq 0 ] || { ended $c; exit $c; }; }
# The settings of the server stay as they are: what a new version brings is put beside them. Another apt is waited for.
apt() { step apt-get -y -o Dpkg::Options::=--force-confdef -o Dpkg::Options::=--force-confold -o Dpkg::Use-Pty=0 -o APT::Status-Fd=3 -o DPkg::Lock::Timeout=900 "$@"; }
again() { for u in "$@"; do
  echo "@again $u"
  if [ "$u" = init.scope ]; then systemctl daemon-reexec; else systemctl restart -- "$u"; fi && echo "@up $u" || echo "@down $u"
done; }
restart() { echo '@server'; ended 0; sleep 6; systemctl reboot || shutdown -r now; exit; }
KUBO_RUN
cat
echo 'ended 0'; } > "$d/run")
if [ -d /run/systemd/system ] && command -v systemd-run >/dev/null 2>&1; then
  systemd-run --quiet --collect --unit=kubo-apt --description='apt, asked from Kubo' /bin/sh "$d/run" || exit 71
else
  setsid sh "$d/run" </dev/null >/dev/null 2>&1 &
fi
i=0
while [ ! -s "$d/pid" ] && [ $i -lt 50 ]; do sleep 0.1; i=$((i + 1)); done
[ -s "$d/pid" ] && echo '@@started'
