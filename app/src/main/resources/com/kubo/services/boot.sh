# What the last start of the server waited for: the services one after another, each as long as it took. Nothing is changed.
export LC_ALL=C
echo '@@chain'
systemd-analyze critical-chain --no-pager 2>/dev/null
echo "@@code $?"
echo '@@end'
