# Repositories in every state. What stands for github.com is a folder: git itself sends the addresses of GitHub there.
set -e
export GIT_CONFIG_GLOBAL=/tmp/setup.gitconfig
git config --global user.name setup
git config --global user.email setup@example.com
git config --global init.defaultBranch main
git config --global --add safe.directory '*'
mkdir -p /srv/hub/acme /root/away
git config --system url.file:///srv/hub/.insteadOf https://github.com/
git config --system --add url.file:///srv/hub/.insteadOf git@github.com:

# name, origin
make() {
    git init -q --bare "/srv/hub/acme/$1.git"
    git clone -q "https://github.com/acme/$1.git" "/root/away/$1" 2>/dev/null
    cd "/root/away/$1"
    git checkout -q -B main
    mkdir -p src docs
    echo "# $1" > README.md
    echo "listen(3000)" > src/server.js
    echo "how to start" > docs/start.md
    git add -A
    git commit -q -m "First version of $1"
    git push -q -u origin main 2>/dev/null
    git clone -q "$2acme/$1.git" "/srv/$1" 2>/dev/null
}
# One more commit on github, made elsewhere.
elsewhere() {
    cd "/root/away/$1"
    echo "$2" >> docs/start.md
    git commit -q -am "$2"
    git push -q origin main 2>/dev/null
}

make shop-api https://github.com/
cd /srv/shop-api
echo "listen(3000, '127.0.0.1')" > src/server.js
git mv docs/start.md docs/install.md
echo "to do" > "notes on *.txt"
echo "nothing" > other.txt

make shop-web https://github.com/
elsewhere shop-web "New checkout page"
elsewhere shop-web "Saved cards"
git -C /srv/shop-web fetch -q

make billing git@github.com:
cd /srv/billing
echo "totals" > src/totals.js
git add -A
git commit -q -m "Hotfix the invoice totals"
elsewhere billing "Invoices in two currencies"

make status https://github.com/

make site https://github.com/
echo "opening hours" >> /srv/site/README.md

mkdir /srv/notes
cd /srv/notes
git init -q
echo "notes" > a.md
git add -A
git commit -q -m "Notes"

chown -R deploy:deploy /srv/shop-api /srv/shop-web /srv/billing /srv/status /srv/notes /srv/hub
chown -R www-data:www-data /srv/site
chmod -R a+rwX /srv/hub
git config --system --add safe.directory '/srv/hub/*'

# What stands for gh: a code, then it waits for somebody to type it, which the test does by making a file.
cat > /usr/local/bin/gh <<'GH'
#!/bin/bash
kept="$HOME/.config/gh/hosts.yml"
case "$1 $2" in
    "auth login")
        case " $* " in *" --help "*) echo "      --git-protocol string   The protocol to use"; exit 0 ;; esac
        echo "! First copy your one-time code: 1A2B-3C4D"
        echo "Open this URL to continue in your web browser: https://github.com/login/device"
        until [ -e /tmp/typed ]; do sleep 0.2; done
        mkdir -p "$(dirname "$kept")"
        echo "nadia-acme" > "$kept"
        echo "✓ Authentication complete."
        echo "✓ Logged in as nadia-acme" ;;
    "auth setup-git")
        git config --global --replace-all credential.https://github.com.helper '!/usr/local/bin/gh auth git-credential' ;;
    "auth status")
        if [ ! -e "$kept" ]; then
            echo "You are not logged into any GitHub hosts. To log in, run: gh auth login"
            exit 1
        fi
        echo "github.com"
        if [ -e /tmp/expired ]; then
            echo "  X Failed to log in to github.com account $(cat "$kept") ($kept)"
            echo "  - Active account: true"
            echo "  - The token in $kept is invalid."
            exit 1
        fi
        echo "  ✓ Logged in to github.com account $(cat "$kept") ($kept)"
        echo "  - Active account: true" ;;
    "auth logout") rm -f "$kept" ;;
    *) exit 1 ;;
esac
GH
chmod 755 /usr/local/bin/gh
echo "ready: $(ls -d /srv/*/.git | wc -l) repositories"
