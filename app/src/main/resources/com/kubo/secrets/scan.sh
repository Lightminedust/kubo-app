# Where keys, tokens and certificates live on this server. One record a line, fields split by tabs.
# No secret is ever printed: a token is reduced to its kind (its prefix decides it), a key to its type and fingerprint.
T=$(printf '\t')
# Its rights, who has it, their group, and when it was last written.
mode() { stat -L -c '%a:%U:%G:%Y' -- "$1" 2>/dev/null; }
kind() {
  case "$1" in
    ghp_*) echo ghp ;; github_pat_*) echo github_pat ;; gho_*) echo gho ;; ghu_*) echo ghu ;; ghs_*) echo ghs ;;
    glpat-*) echo glpat ;; xox[bpa]-*) echo slack ;; sk_live_*) echo stripe ;; AKIA*) echo aws ;;
    '') echo empty ;; *) echo "other:${#1}" ;;
  esac
}
# A token may stand where the name goes: it is never printed as one.
token() { case "$1" in ghp_*|github_pat_*|gho_*|ghu_*|ghs_*|glpat-*|xox[bpa]-*|sk_live_*) return 0 ;; esac; return 1; }
line() { printf '%s' "$1"; shift; for f in "$@"; do printf '\t%s' "$f"; done; printf '\n'; }

if [ "$(id -u)" = 0 ]; then line ME root; else line ME "$(id -un)"; fi

# Who is in each group: one that holds nobody else shares nothing.
{ { getent passwd 2>/dev/null || cat /etc/passwd; } | sed 's/^/P:/'; { getent group 2>/dev/null || cat /etc/group; } | sed 's/^/G:/'; } |
  awk -F: 'BEGIN{OFS="\t"} $1=="P"{first[$5]=first[$5] " " $2; next}
    {all=$5; gsub(/,/," ",all); all=all first[$4]; sub(/^ +/,"",all); if (all!="") print "GROUP",$2,all}'

# Accounts with a home: root and people.
# A list of user:home lines may be given instead, for the tests.
{ if [ -n "${1:-}" ]; then cat "$1"; else
  (getent passwd 2>/dev/null || cat /etc/passwd) | awk -F: '($3==0 || $3>=1000) && $3<60000 && $6!="" && $6!="/" {print $1":"$6}'
fi; } | sort -u |
while IFS=: read -r u h; do
  [ -d "$h" ] || continue
  if [ ! -r "$h" ] || [ ! -x "$h" ]; then line HOME "$u" "$h" closed; continue; fi
  line HOME "$u" "$h" open

  if [ -d "$h/.ssh" ]; then
    if [ ! -r "$h/.ssh" ] || [ ! -x "$h/.ssh" ]; then
      line CLOSED "$u" "$h/.ssh"
    else
      for f in "$h"/.ssh/*; do
        [ -f "$f" ] || continue
        case "$f" in *.pub|*/known_hosts*|*/authorized_keys*|*/config|*/environment) continue ;; esac
        [ -r "$f" ] || { line CLOSED "$u" "$f"; continue; }
        head -c 80 "$f" 2>/dev/null | grep -q 'PRIVATE KEY' || continue
        k=$(head -n 1 "$f" | sed 's/-----BEGIN //; s/-----//')
        pass='?'; fp=''
        if command -v ssh-keygen >/dev/null 2>&1; then
          said=$(ssh-keygen -y -P '' -f "$f" 2>&1 >/dev/null)
          if [ $? = 0 ]; then pass=none
          elif printf '%s' "$said" | grep -qi 'permissions\|unprotected'; then pass='?'
          else pass=yes; fi
          fp=$(ssh-keygen -l -f "$f" 2>/dev/null | awk '{print $1" "$2" "$NF}')
        fi
        line SSHKEY "$u" "$f" "$(mode "$f")" "$k" "$pass" "$fp"
      done
      a="$h/.ssh/authorized_keys"
      if [ -f "$a" ]; then
        if [ -r "$a" ]; then
          line AUTHORIZED "$u" "$a" "$(mode "$a")" "$(grep -c '^[^#]' "$a" 2>/dev/null)"
          command -v ssh-keygen >/dev/null 2>&1 && ssh-keygen -l -f "$a" 2>/dev/null |
            awk -v u="$u" 'BEGIN{OFS="\t"} NF>=3 {kind=$NF; gsub(/[()]/,"",kind); name=""; for (i=3;i<NF;i++) name=name (i>3?" ":"") $i; print "LETIN",u,$2,kind,name}'
        else line CLOSED "$u" "$a"; fi
      fi
      c="$h/.ssh/config"
      if [ -r "$c" ]; then
        awk -v u="$u" -v c="$c" 'BEGIN{OFS="\t"} tolower($1)=="host"{host=$2} tolower($1)=="hostname"{name[host]=$2}
          tolower($1)=="identityfile"{print "SSHROUTE",u,c,host,$2,(host in name ? name[host] : host)}' "$c"
      fi
    fi
  fi

  for g in "$h/.gitconfig" "$h/.config/git/config"; do
    [ -r "$g" ] || continue
    for key in user.name user.email user.signingkey gpg.format commit.gpgsign tag.gpgsign credential.helper core.sshcommand; do
      v=$(git config -f "$g" --get "$key" 2>/dev/null) && line GITCONF "$u" "$g" "$key" "$v"
    done
  done

  for f in "$h/.git-credentials" "$h/.config/git/credentials"; do
    [ -f "$f" ] || continue
    [ -r "$f" ] || { line CLOSED "$u" "$f"; continue; }
    m=$(mode "$f")
    sed -n 's#^\([a-z]*\)://\([^:@/]*\):\([^@]*\)@\([^/]*\).*#\2\t\3\t\4#p' "$f" |
    while IFS="$T" read -r who secret host; do
      if token "$who"; then secret=$who; who=token; fi
      line CREDENTIAL "$u" "$f" "$m" "$host" "$who" "$(kind "$secret")"
    done
  done

  y="$h/.config/gh/hosts.yml"
  if [ -f "$y" ]; then
    if [ -r "$y" ]; then
      m=$(mode "$y")
      awk -v u="$u" -v f="$y" -v m="$m" 'BEGIN{OFS="\t"}
        function kind(t){ if (t=="") return "keyring"; if (index(t,"gho_")==1) return "gho"; if (index(t,"ghp_")==1) return "ghp";
          if (index(t,"github_pat_")==1) return "github_pat"; return "other:" length(t) }
        function flush(){ if (host!="") print "GHLOGIN",u,f,m,host,user,kind(token),proto; user=""; token=""; proto="" }
        /^[^ \t#][^:]*:[ \t]*$/ { flush(); host=$1; sub(/:$/,"",host); next }
        /^[ \t]+user:/ && user=="" { user=$2 }
        /^[ \t]+oauth_token:/ { token=$2 }
        /^[ \t]+git_protocol:/ { proto=$2 }
        END { flush() }' "$y"
    else line CLOSED "$u" "$y"; fi
  fi

  for f in "$h/.bashrc" "$h/.profile" "$h/.bash_profile" "$h/.zshrc" "$h/.bash_aliases" "$h/.zprofile"; do
    [ -r "$f" ] || continue
    grep -nE '^[[:space:]]*(export[[:space:]]+)?[A-Za-z0-9_]*(TOKEN|SECRET|API_KEY|APIKEY|PASSWORD|PASSWD|ACCESS_KEY|PRIVATE_KEY)[A-Za-z0-9_]*=[^[:space:]]' "$f" 2>/dev/null |
      sed 's/=.*//; s/[[:space:]]*export[[:space:]]*//; s/:[[:space:]]*/:/' |
      while IFS=: read -r n name; do line SHELLVAR "$u" "$f" "$(mode "$f")" "$n" "$name"; done
  done

  f="$h/.docker/config.json"
  [ -r "$f" ] && line DOCKER "$u" "$f" "$(mode "$f")" "$(grep -c '"auth"[[:space:]]*:' "$f")" \
    "$(sed -n 's/.*"credsStore"[[:space:]]*:[[:space:]]*"\([^"]*\)".*/\1/p' "$f" | head -n 1)"
  f="$h/.npmrc"
  [ -r "$f" ] && line NPM "$u" "$f" "$(mode "$f")" "$(grep -c '_authToken\|_auth[[:space:]]*=' "$f")"
  f="$h/.pypirc"
  [ -r "$f" ] && line PYPI "$u" "$f" "$(mode "$f")" "$(grep -c '^[[:space:]]*password' "$f")"
  f="$h/.aws/credentials"
  [ -r "$f" ] && line AWS "$u" "$f" "$(mode "$f")" "$(grep -c 'aws_secret_access_key' "$f")"
  f="$h/.kube/config"
  [ -r "$f" ] && line KUBE "$u" "$f" "$(mode "$f")" "$(grep -cE '^[[:space:]]*(token|client-key-data|password):' "$f")"
  f="$h/.netrc"
  [ -r "$f" ] && line NETRC "$u" "$f" "$(mode "$f")" "$(grep -o 'password' "$f" | wc -l)"
  d="$h/.gnupg/private-keys-v1.d"
  [ -d "$d" ] && [ -r "$d" ] && line GPG "$u" "$d" "$(mode "$d")" "$(ls -1 "$d" 2>/dev/null | grep -c '\.key$')"
done

g=/etc/gitconfig
if [ -r "$g" ]; then
  for key in user.signingkey commit.gpgsign credential.helper; do
    v=$(git config -f "$g" --get "$key" 2>/dev/null) && line GITCONF '*' "$g" "$key" "$v"
  done
fi

for f in /etc/ssh/ssh_host_*_key; do
  [ -f "$f" ] || continue
  info=''
  [ -r "$f.pub" ] && command -v ssh-keygen >/dev/null 2>&1 && info=$(ssh-keygen -l -f "$f.pub" 2>/dev/null | awk '{print $1" "$2" "$NF}')
  line HOSTKEY root "$f" "$(mode "$f")" "$info"
done

if [ -d /etc/letsencrypt/live ]; then
  if [ -r /etc/letsencrypt/live ] && [ -x /etc/letsencrypt/live ]; then
    for d in /etc/letsencrypt/live/*/; do
      [ -f "$d/cert.pem" ] || continue
      n=$(basename "$d")
      end=''; names=''
      if command -v openssl >/dev/null 2>&1; then
        end=$(openssl x509 -in "$d/cert.pem" -noout -enddate 2>/dev/null | sed 's/notAfter=//')
        names=$(openssl x509 -in "$d/cert.pem" -noout -ext subjectAltName 2>/dev/null | grep -o 'DNS:[^,]*' | sed 's/DNS://' | tr '\n' ' ')
      fi
      line TLS root "$d" "$n" "$end" "$names" "$(mode "$d/privkey.pem")"
    done
  else line CLOSED root /etc/letsencrypt/live; fi
fi
for f in /etc/ssl/private/*; do
  [ -f "$f" ] || continue
  case "$f" in *snakeoil*) continue ;; esac
  line TLSKEY root "$f" "$(mode "$f")"
done

# Repositories whose address carries a password or token, and .env files with secrets in them.
for root in /srv /var/www /opt /home /root; do
  [ -d "$root" ] || continue
  find "$root" -maxdepth 6 \( -name node_modules -o -name vendor -o -name .cache \) -prune -o \
    -path '*/.git/config' -type f -print 2>/dev/null | head -n 400 |
  while IFS= read -r f; do
    sed -n 's#^[[:space:]]*url[[:space:]]*=[[:space:]]*\([a-z]*\)://\([^:@/]*\):\([^@]*\)@\([^/]*\).*#\2\t\3\t\4#p' "$f" 2>/dev/null |
    while IFS="$T" read -r who secret host; do
      if token "$who"; then secret=$who; who=token; fi
      line REMOTE "$(stat -c %U -- "$f" 2>/dev/null)" "${f%/.git/config}" "$(mode "$f")" "$host" "$who" "$(kind "$secret")"
    done
    # The token alone, where the name goes.
    sed -n 's#^[[:space:]]*url[[:space:]]*=[[:space:]]*[a-z]*://\([^:@/]*\)@\([^/]*\).*#\1\t\2#p' "$f" 2>/dev/null |
    while IFS="$T" read -r secret host; do
      token "$secret" && line REMOTE "$(stat -c %U -- "$f" 2>/dev/null)" "${f%/.git/config}" "$(mode "$f")" "$host" token "$(kind "$secret")"
    done
  done
  find "$root" -maxdepth 6 \( -name node_modules -o -name vendor -o -name .cache -o -name .git \) -prune -o \
    -type f \( -name '.env' -o -name '.env.*' \) ! -name '*.example' ! -name '*.sample' ! -name '*.dist' -print 2>/dev/null | head -n 300 |
  while IFS= read -r f; do
    if [ -r "$f" ]; then
      n=$(grep -cE '^[[:space:]]*(export[[:space:]]+)?[A-Za-z0-9_]*(PASS|SECRET|TOKEN|KEY|DSN|CREDENTIAL|AUTH)[A-Za-z0-9_]*[[:space:]]*=[[:space:]]*[^[:space:]#]' "$f" 2>/dev/null)
      line DOTENV "$(stat -c %U -- "$f" 2>/dev/null)" "$f" "$(mode "$f")" "$n"
    else line CLOSED "$(stat -c %U -- "$f" 2>/dev/null)" "$f"; fi
  done
done
true
