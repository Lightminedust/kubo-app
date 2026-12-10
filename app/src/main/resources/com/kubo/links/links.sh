# Kubo's links between servers.
#
# A link goes from an account of server A to a dedicated account on server B. On A it is a folder,
# ~/.kubo/links/<name>/, holding the key made for it, B's host keys and a description; ~/.kubo/links/config
# gives each link an ssh name. On B it is an account whose description says where it comes from, with the
# rights it was given: read (and the logs), write (in chosen folders), or root.
#
# Every action prints tab separated records. Nothing here prints a private key, except kubo_key, which
# prints the one key Kubo signs in with and is never recorded.
#
# The values come before this script as K_* variables, quoted by Kubo.

kubo_tab() {
  printf '%s' "$1"
  shift
  for kubo_field in "$@"; do
    printf '\t%s' "$(printf '%s' "$kubo_field" | tr '\t\n' '  ')"
  done
  printf '\n'
}

kubo_passwd() {
  getent passwd 2>/dev/null || cat /etc/passwd
}

kubo_account_line() {
  kubo_passwd | awk -F: -v a="$1" '$1 == a { print; exit }'
}

kubo_install() {
  if command -v apt-get >/dev/null 2>&1; then DEBIAN_FRONTEND=noninteractive apt-get install -y -q "$1" >/dev/null 2>&1
  elif command -v dnf >/dev/null 2>&1; then dnf install -y -q "$1" >/dev/null 2>&1
  elif command -v yum >/dev/null 2>&1; then yum install -y -q "$1" >/dev/null 2>&1
  elif command -v zypper >/dev/null 2>&1; then zypper -q -n install "$1" >/dev/null 2>&1
  elif command -v apk >/dev/null 2>&1; then apk add -q "$1" >/dev/null 2>&1
  elif command -v pacman >/dev/null 2>&1; then pacman -S --noconfirm "$1" >/dev/null 2>&1
  else return 1
  fi
}

# What this server knows of links: the ones its accounts made (going out), and the accounts Kubo made here for
# other servers (coming in). As an ordinary account, only its own links and the names of the incoming accounts
# can be read; the rest is said closed.
kubo_read() {
  kubo_tab ME "$(id -un)" "$(hostname -s 2>/dev/null || hostname)" "$(id -u)"
  if [ "$(id -u)" = 0 ]; then
    kubo_homes=$(kubo_passwd | awk -F: '$6 != "" { print $6 }' | sort -u)
  else
    kubo_homes=$HOME
  fi
  for kubo_home in $kubo_homes; do
    kubo_dir="$kubo_home/.kubo/links"
    [ -d "$kubo_dir" ] || continue
    if [ ! -r "$kubo_dir" ] || [ ! -x "$kubo_dir" ]; then
      kubo_tab CLOSED "$kubo_dir"
      continue
    fi
    kubo_owner=$(stat -c %U "$kubo_dir" 2>/dev/null)
    for kubo_file in "$kubo_dir"/*/link; do
      [ -f "$kubo_file" ] || continue
      kubo_link=${kubo_file%/link}
      kubo_tab LINK "$kubo_link" "$kubo_owner"
      while IFS= read -r kubo_line || [ -n "$kubo_line" ]; do
        [ -n "$kubo_line" ] && kubo_tab FIELD "$kubo_link" "$kubo_line"
      done < "$kubo_file"
      if [ -f "$kubo_link/key.pub" ]; then
        kubo_tab KEY "$kubo_link" "$(stat -c %a "$kubo_link/key" 2>/dev/null)" \
          "$(ssh-keygen -lf "$kubo_link/key.pub" 2>/dev/null | awk '{ print $2 }')"
      fi
      if [ -f "$kubo_link/known_hosts" ]; then
        while IFS= read -r kubo_line || [ -n "$kubo_line" ]; do
          [ -n "$kubo_line" ] && kubo_tab HOSTKEY "$kubo_link" "$kubo_line"
        done < "$kubo_link/known_hosts"
      fi
    done
    if grep -qs '^[[:space:]]*Include[[:space:]].*\.kubo/links/config' "$kubo_home/.ssh/config"; then
      kubo_tab NAMED "$kubo_owner"
    fi
  done
  kubo_passwd | awk -F: '$5 ~ /^kubo link from / { print $1 }' | while IFS= read -r kubo_account; do
    kubo_line=$(kubo_account_line "$kubo_account")
    kubo_from=$(printf '%s' "$kubo_line" | cut -d: -f5)
    kubo_running=$(ps -u "$kubo_account" -o pid= 2>/dev/null | wc -l | tr -d ' ')
    kubo_tab PEER "$kubo_account" "${kubo_from#kubo link from }" "$kubo_running"
    if [ -r "/etc/kubo/peers/$kubo_account" ]; then
      while IFS= read -r kubo_field || [ -n "$kubo_field" ]; do
        [ -n "$kubo_field" ] && kubo_tab PEERFIELD "$kubo_account" "$kubo_field"
      done < "/etc/kubo/peers/$kubo_account"
    else
      kubo_tab PEERCLOSED "$kubo_account"
    fi
  done
}

# The private key of one link, for Kubo to sign in to B with. Never recorded.
kubo_key() {
  cat -- "$K_DIR/key"
}

# On A, as the account the link belongs to: a folder and a key made for this link only.
kubo_prepare() {
  umask 077
  kubo_dir="$HOME/.kubo/links/$K_NAME"
  if [ -e "$kubo_dir/link" ]; then
    echo "a link of this name is already here" >&2
    exit 17
  fi
  command -v ssh-keygen >/dev/null 2>&1 || { echo "ssh-keygen is not installed" >&2; exit 3; }
  mkdir -p "$kubo_dir" && chmod 700 "$HOME/.kubo" "$HOME/.kubo/links" "$kubo_dir" || exit 1
  if [ ! -f "$kubo_dir/key" ]; then
    ssh-keygen -q -t ed25519 -N '' -C "$K_COMMENT" -f "$kubo_dir/key" < /dev/null > /dev/null || exit 1
  fi
  kubo_tab DIR "$kubo_dir"
  kubo_tab PUB "$(cat "$kubo_dir/key.pub")"
}

# On B, as root: what B sees of A's address, B's host keys, and whether the account name is free.
kubo_look() {
  kubo_tab HOST "$(hostname -s 2>/dev/null || hostname)"
  kubo_tab SEEN "${SSH_CLIENT%% *}"
  kubo_tab ROOT "$(id -u)"
  for kubo_file in /etc/ssh/ssh_host_*_key.pub; do
    [ -f "$kubo_file" ] && kubo_tab HOSTKEY "$(cut -d' ' -f1,2 "$kubo_file")"
  done
  if [ -n "$K_ACCOUNT" ]; then
    kubo_line=$(kubo_account_line "$K_ACCOUNT")
    if [ -z "$kubo_line" ]; then
      kubo_tab ACCOUNT free
    else
      case "$(printf '%s' "$kubo_line" | cut -d: -f5)" in
        "kubo link from "*) kubo_tab ACCOUNT kubo ;;
        *) kubo_tab ACCOUNT taken ;;
      esac
    fi
  fi
  command -v setfacl >/dev/null 2>&1 && kubo_tab HAS setfacl
  command -v sudo >/dev/null 2>&1 && kubo_tab HAS sudo
}

# On B, as root: the account, its key, and its rights.
kubo_grant() {
  [ "$(id -u)" = 0 ] || { echo "needs root" >&2; exit 13; }
  kubo_account="$K_ACCOUNT"
  kubo_line=$(kubo_account_line "$kubo_account")
  if [ -z "$kubo_line" ]; then
    if command -v useradd >/dev/null 2>&1; then
      kubo_shell=/bin/sh
      [ -x /bin/bash ] && kubo_shell=/bin/bash
      useradd -m -s "$kubo_shell" -c "kubo link from $K_FROM" "$kubo_account" || exit 1
    else
      adduser -D -s /bin/sh -g "kubo link from $K_FROM" "$kubo_account" || exit 1
    fi
    kubo_tab MADE "$kubo_account"
  else
    # An account Kubo did not make is never taken over.
    case "$(printf '%s' "$kubo_line" | cut -d: -f5)" in
      "kubo link from "*) ;;
      *) echo "an account named $kubo_account is already here" >&2; exit 17 ;;
    esac
  fi
  # No password at all: the key is the only way in. "*" rather than "!", which sshd may read as locked.
  usermod -p '*' "$kubo_account" 2>/dev/null \
    || sed -i "s/^$kubo_account:[^:]*:/$kubo_account:*:/" /etc/shadow
  kubo_home=$(kubo_account_line "$kubo_account" | cut -d: -f6)
  kubo_group=$(id -gn "$kubo_account")
  mkdir -p "$kubo_home/.ssh" || exit 1
  printf '%s\n' "$K_KEYLINE" > "$kubo_home/.ssh/authorized_keys" || exit 1
  chown -R "$kubo_account:$kubo_group" "$kubo_home/.ssh"
  chmod 700 "$kubo_home" "$kubo_home/.ssh"
  chmod 600 "$kubo_home/.ssh/authorized_keys"
  kubo_rights
}

# On B, as root: rights for the account, the ones taken back first. Also used to change them.
kubo_rights() {
  kubo_account="$K_ACCOUNT"
  for kubo_group in adm systemd-journal; do
    if grep -q "^$kubo_group:" /etc/group; then
      usermod -aG "$kubo_group" "$kubo_account" 2>/dev/null || addgroup "$kubo_account" "$kubo_group" 2>/dev/null
    fi
  done
  if [ -r "/etc/kubo/peers/$kubo_account" ] && command -v setfacl >/dev/null 2>&1; then
    sed -n 's/^path=//p; s/^pass=//p' "/etc/kubo/peers/$kubo_account" | while IFS= read -r kubo_path; do
      [ -e "$kubo_path" ] || continue
      setfacl -R -x "u:$kubo_account" "$kubo_path" 2>/dev/null
      find "$kubo_path" -type d -exec setfacl -d -x "u:$kubo_account" {} + 2>/dev/null
    done
  fi
  kubo_passes=""
  if [ "$K_ACCESS" = write ]; then
    if ! command -v setfacl >/dev/null 2>&1; then
      kubo_install acl && kubo_tab INSTALLED acl
    fi
    command -v setfacl >/dev/null 2>&1 || { echo "setfacl is not installed and could not be" >&2; exit 4; }
    kubo_paths=$(printf '%s\n' "$K_PATHS" | sed '/^$/d')
    kubo_old_ifs=$IFS
    IFS='
'
    set -f
    for kubo_path in $kubo_paths; do
      mkdir -p -- "$kubo_path" || continue
      setfacl -R -m "u:$kubo_account:rwX" "$kubo_path" \
        && find "$kubo_path" -type d -exec setfacl -d -m "u:$kubo_account:rwX" {} + \
        && kubo_tab GRANTED "$kubo_path"
      # Each folder above it gets the one right of passing through, when others lack it.
      kubo_up=$(dirname -- "$kubo_path")
      while [ "$kubo_up" != / ] && [ -n "$kubo_up" ]; do
        case "$(stat -c %A "$kubo_up")" in
          *x) ;;
          *t) ;;
          *) setfacl -m "u:$kubo_account:x" "$kubo_up" && kubo_passes="$kubo_passes
$kubo_up" ;;
        esac
        kubo_up=$(dirname -- "$kubo_up")
      done
    done
    set +f
    IFS=$kubo_old_ifs
  fi
  kubo_rule="/etc/sudoers.d/$kubo_account"
  if [ "$K_ACCESS" = root ]; then
    if ! command -v sudo >/dev/null 2>&1; then
      kubo_install sudo && kubo_tab INSTALLED sudo
    fi
    command -v sudo >/dev/null 2>&1 || { echo "sudo is not installed and could not be" >&2; exit 4; }
    grep -qsE '^[@#]includedir[[:space:]]+/etc/sudoers.d' /etc/sudoers \
      || { echo "sudo does not read /etc/sudoers.d here" >&2; exit 5; }
    mkdir -p /etc/sudoers.d
    kubo_temp=$(mktemp /etc/sudoers.d/.kubo.XXXXXX) || exit 1
    printf '%s ALL=(ALL) NOPASSWD:ALL\n' "$kubo_account" > "$kubo_temp"
    chmod 440 "$kubo_temp"
    if command -v visudo >/dev/null 2>&1 && ! visudo -cf "$kubo_temp" > /dev/null 2>&1; then
      rm -f "$kubo_temp"
      echo "sudo refused the rule" >&2
      exit 5
    fi
    mv -f "$kubo_temp" "$kubo_rule" && kubo_tab GRANTED root
  else
    rm -f "$kubo_rule"
  fi
  umask 077
  mkdir -p /etc/kubo/peers && chmod 700 /etc/kubo /etc/kubo/peers
  {
    printf 'account=%s\nfrom=%s\naddress=%s\naccess=%s\nkey=%s\nmade=%s\n' \
      "$kubo_account" "$K_FROM" "$K_ADDRESS" "$K_ACCESS" "$K_FINGERPRINT" "$K_MADE"
    printf '%s\n' "$K_PATHS" | sed '/^$/d; s/^/path=/'
    printf '%s\n' "$kubo_passes" | sed '/^$/d; s/^/pass=/'
  } > "/etc/kubo/peers/$kubo_account"
  kubo_tab RIGHTS "$K_ACCESS"
}

# On B, as root: the account and everything it was given, gone. Through its own account, the account is only
# removed once that session is over.
kubo_revoke() {
  [ "$(id -u)" = 0 ] || { echo "needs root" >&2; exit 13; }
  kubo_account="$K_ACCOUNT"
  case "$(kubo_account_line "$kubo_account" | cut -d: -f5)" in
    "kubo link from "*) ;;
    "") kubo_tab GONE "$kubo_account"; return 0 ;;
    *) echo "$kubo_account was not made by kubo" >&2; exit 17 ;;
  esac
  rm -f "/etc/sudoers.d/$kubo_account"
  if [ -r "/etc/kubo/peers/$kubo_account" ] && command -v setfacl >/dev/null 2>&1; then
    sed -n 's/^path=//p; s/^pass=//p' "/etc/kubo/peers/$kubo_account" | while IFS= read -r kubo_path; do
      [ -e "$kubo_path" ] || continue
      setfacl -R -x "u:$kubo_account" "$kubo_path" 2>/dev/null
      find "$kubo_path" -type d -exec setfacl -d -x "u:$kubo_account" {} + 2>/dev/null
    done
  fi
  rm -f "/etc/kubo/peers/$kubo_account"
  kubo_remove="pkill -KILL -u '$kubo_account'; sleep 1; userdel -r '$kubo_account' 2>/dev/null || deluser --remove-home '$kubo_account' 2>/dev/null"
  if [ "${SUDO_USER:-}" = "$kubo_account" ]; then
    setsid nohup sh -c "sleep 3; $kubo_remove" > /dev/null 2>&1 < /dev/null &
    kubo_tab LATER "$kubo_account"
  else
    sh -c "$kubo_remove"
    kubo_tab GONE "$kubo_account"
  fi
}

# On A, as the account: the description, B's host keys, an ssh name, then one try the way A's own scripts would.
kubo_finish() {
  umask 077
  kubo_dir="$HOME/.kubo/links/$K_NAME"
  [ -d "$kubo_dir" ] || { echo "the link's folder is gone" >&2; exit 1; }
  printf '%s\n' "$K_HOSTKEYS" | sed '/^$/d' > "$kubo_dir/known_hosts"
  {
    printf 'name=%s\nhost=%s\nport=%s\naccount=%s\naccess=%s\nmade=%s\nseen=%s\n' \
      "$K_NAME" "$K_HOST" "$K_PORT" "$K_ACCOUNT" "$K_ACCESS" "$K_MADE" "$K_ADDRESS"
    printf '%s\n' "$K_PATHS" | sed '/^$/d; s/^/path=/'
  } > "$kubo_dir/link"
  kubo_config="$HOME/.kubo/links/config"
  kubo_unblock "$kubo_config" "$K_NAME"
  {
    printf 'Host %s\n' "$K_NAME"
    printf '    HostName %s\n    Port %s\n    User %s\n' "$K_HOST" "$K_PORT" "$K_ACCOUNT"
    printf '    IdentityFile %s/key\n    IdentitiesOnly yes\n' "$kubo_dir"
    printf '    UserKnownHostsFile %s/known_hosts\n    StrictHostKeyChecking yes\n\n' "$kubo_dir"
  } >> "$kubo_config"
  chmod 600 "$kubo_config"
  if [ "$K_NAMED" = yes ] && ! grep -qs '^[[:space:]]*Include[[:space:]].*\.kubo/links/config' "$HOME/.ssh/config"; then
    mkdir -p "$HOME/.ssh" && chmod 700 "$HOME/.ssh"
    kubo_temp=$(mktemp "$HOME/.ssh/.config.XXXXXX") || exit 1
    { printf 'Include %s\n\n' "$kubo_config"; cat "$HOME/.ssh/config" 2>/dev/null; } > "$kubo_temp"
    chmod 600 "$kubo_temp" && mv -f "$kubo_temp" "$HOME/.ssh/config" && kubo_tab NAMED yes
  fi
  kubo_try
}

# On A: whether A reaches B through the link, and as whom B sees it.
kubo_try() {
  command -v ssh >/dev/null 2>&1 || { kubo_tab TRY "$K_NAME" "no ssh"; return 0; }
  kubo_said=$(ssh -F "$HOME/.kubo/links/config" -o BatchMode=yes -o ConnectTimeout=8 "$K_NAME" \
    'echo "@@REACHED $(id -un)"' 2>&1 < /dev/null)
  case "$kubo_said" in
    *@@REACHED*) kubo_tab TRY "$K_NAME" ok "$(printf '%s' "$kubo_said" | sed -n 's/.*@@REACHED //p' | head -n 1)" ;;
    *) kubo_tab TRY "$K_NAME" failed "$(printf '%s' "$kubo_said" | tail -n 1)" ;;
  esac
}

# On A: every link of the account tried at once.
kubo_try_all() {
  for kubo_file in "$HOME"/.kubo/links/*/link; do
    [ -f "$kubo_file" ] || continue
    K_NAME=$(sed -n 's/^name=//p' "$kubo_file" | head -n 1)
    [ -n "$K_NAME" ] && kubo_try
  done
}

# On A: a change of rights written into the description.
kubo_describe() {
  kubo_file="$HOME/.kubo/links/$K_NAME/link"
  [ -f "$kubo_file" ] || { echo "no such link" >&2; exit 1; }
  kubo_temp=$(mktemp "$kubo_file.XXXXXX") || exit 1
  {
    grep -v '^access=\|^path=' "$kubo_file"
    printf 'access=%s\n' "$K_ACCESS"
    printf '%s\n' "$K_PATHS" | sed '/^$/d; s/^/path=/'
  } > "$kubo_temp" && chmod 600 "$kubo_temp" && mv -f "$kubo_temp" "$kubo_file"
  kubo_tab RIGHTS "$K_ACCESS"
}

# On A: the link's folder and its ssh name, gone.
kubo_forget() {
  kubo_dir="$HOME/.kubo/links/$K_NAME"
  case "$K_NAME" in ""|*/*|.|..) echo "no such link" >&2; exit 1 ;; esac
  rm -rf -- "$kubo_dir"
  kubo_unblock "$HOME/.kubo/links/config" "$K_NAME"
  kubo_tab FORGOT "$K_NAME"
}

# Takes one Host block out of an ssh config file.
kubo_unblock() {
  [ -f "$1" ] || return 0
  kubo_temp=$(mktemp "$1.XXXXXX") || return 1
  awk -v name="$2" '
    /^Host[ \t]/ { skip = ($2 == name) }
    !skip { print }
  ' "$1" > "$kubo_temp" && chmod 600 "$kubo_temp" && mv -f "$kubo_temp" "$1"
}
