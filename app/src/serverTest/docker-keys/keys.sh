# Keys and tokens kept in every way. The token is made here, at random: nothing of it is known anywhere else.
set -e
export GIT_CONFIG_GLOBAL=/tmp/setup.gitconfig
git config --global user.name setup
git config --global user.email setup@example.com
git config --global init.defaultBranch main
git config --global --add safe.directory '*'
K="ghp_$(head -c 60 /dev/urandom | base64 | tr -dc A-Za-z0-9 | head -c 30)"
umask 077
printf '%s' "$K" > /root/token
umask 022

# What stands for the place the repositories come from: it answers to that token only.
mkdir -p /srv/hub
cat > /root/hub.pl <<'P'
# Serves the files of /srv/hub to who gives the token, whatever the name.
use strict; use IO::Socket::INET; use MIME::Base64;
my $token = $ENV{TOKEN};
my $hub = IO::Socket::INET->new(LocalAddr => '127.0.0.1', LocalPort => 8080, Listen => 20, ReuseAddr => 1) or die;
$SIG{CHLD} = 'IGNORE';
while (my $who = $hub->accept) {
    if (fork) { close $who; next; }
    my ($path, $said) = ('', '');
    while (my $line = <$who>) {
        $line =~ s/\r?\n$//;
        last if $line eq '';
        $path = $1 if $line =~ m{^GET /([^ ?]*)};
        $said = decode_base64($1) if $line =~ /^Authorization: Basic (\S+)/i;
    }
    $said =~ s/^[^:]*://;
    my $file = "/srv/hub/$path";
    if ($said ne $token) {
        print $who "HTTP/1.0 401 Unauthorized\r\nWWW-Authenticate: Basic realm=\"hub\"\r\nContent-Length: 0\r\n\r\n";
    } elsif ($path =~ /\.\./ || !-f $file) {
        print $who "HTTP/1.0 404 Not Found\r\nContent-Length: 0\r\n\r\n";
    } else {
        open my $in, '<:raw', $file; local $/; my $all = <$in>;
        print $who "HTTP/1.0 200 OK\r\nContent-Length: " . length($all) . "\r\n\r\n" . $all;
    }
    exit 0;
}
P
for r in shop-api shop-web blog; do
    git init -q "/tmp/$r"
    cd "/tmp/$r"
    echo "$r" > README.md
    git add -A
    git commit -q -m "First version of $r"
    git clone -q --bare "/tmp/$r" "/srv/hub/$r.git"
    git -C "/srv/hub/$r.git" update-server-info
    git clone -q "/tmp/$r" "/srv/$r"
done
TOKEN="$K" setsid perl /root/hub.pl >/dev/null 2>&1 </dev/null &
git -C /srv/shop-api remote set-url origin "http://acme:$K@127.0.0.1:8080/shop-api.git"
git -C /srv/shop-web remote set-url origin "http://$K@127.0.0.1:8080/shop-web.git"
git -C /srv/blog remote set-url origin "http://acme:$K@127.0.0.1:8080/blog.git"
# This one asks nobody for its passwords, whatever the account is set to.
git -C /srv/blog config --local credential.helper ''
chown -R deploy:deploy /srv/shop-api /srv/shop-web /srv/blog

groupadd web
usermod -aG web deploy
printf 'DB_PASSWORD=x\nAPP_KEY=y\n' > /srv/shop-api/.env
chown www-data:web /srv/shop-api/.env
chmod 640 /srv/shop-api/.env
printf 'DB_PASSWORD=x\n' > /srv/blog/.env
chown deploy:deploy /srv/blog/.env
chmod 640 /srv/blog/.env

cat > /tmp/deploy.sh <<'D'
set -e
umask 077
mkdir -p ~/.ssh
ssh-keygen -q -t ed25519 -N '' -C deploy@shop -f ~/.ssh/id_ed25519
ssh-keygen -q -t ed25519 -N '' -C backup@shop -f ~/.ssh/backup_ed25519
ssh-keygen -q -t ed25519 -N 'a phrase' -C locked@shop -f ~/.ssh/locked_ed25519
chmod 644 ~/.ssh/id_ed25519
printf 'Host backup\n    HostName 127.0.0.1\n    User lea\n    IdentityFile ~/.ssh/backup_ed25519\n' > ~/.ssh/config
ssh-keyscan -t ed25519 127.0.0.1 > ~/.ssh/known_hosts 2>/dev/null
git config --file ~/.gitconfig user.name 'Deploy Bot'
git config --file ~/.gitconfig user.email deploy@example.com
D
chmod 755 /tmp/deploy.sh
su - deploy -c 'sh /tmp/deploy.sh'
printf 'export GITHUB_TOKEN=%s\n' "$K" >> /home/deploy/.bashrc
chmod 644 /home/deploy/.bashrc

mkdir -p /home/lea/.ssh
cp /home/deploy/.ssh/backup_ed25519.pub /home/lea/.ssh/authorized_keys
ssh-keygen -q -t ed25519 -N '' -C lea@laptop -f /home/lea/.ssh/id_ed25519
chmod 700 /home/lea/.ssh
chmod 600 /home/lea/.ssh/authorized_keys
chown -R lea:lea /home/lea/.ssh
rm -f /tmp/deploy.sh /tmp/setup.gitconfig
echo ready
