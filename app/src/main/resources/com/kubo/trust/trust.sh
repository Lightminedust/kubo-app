# Who can enter where, as this server sees it: the private keys each account holds, and the doors each account
# keeps open in its authorized_keys files.
#
# A private key is never printed nor copied. Its fingerprint comes from the .pub file beside it, or from
# ssh-keygen -l, which reads only the public part a key file carries. Whether it has a passphrase is read from its
# header. Root reads every account; an ordinary account reads itself and what the others leave open, and says the
# rest closed.
#
# Every record is a line of tab separated fields.

kubo_tab() {
  printf '%s' "$1"
  shift
  for kubo_field in "$@"; do
    printf '\t%s' "$(printf '%s' "$kubo_field" | tr '\t\n' '  ')"
  done
  printf '\n'
}

kubo_trust() {
  kubo_uid=$(id -u)
  kubo_me=$(id -un)
  kubo_tab ME "$kubo_me" "$(hostname -s 2>/dev/null || hostname)" "$kubo_uid"
  # What sshd lets in once every file is read. sshd -T needs the host keys: root only.
  kubo_files=""
  if [ "$kubo_uid" = 0 ]; then
    kubo_sshd=$(sshd -T 2>/dev/null)
    if [ -n "$kubo_sshd" ]; then
      kubo_tab SSHDREAD
      printf '%s\n' "$kubo_sshd" | grep -iE '^(permitrootlogin|pubkeyauthentication|authorizedkeysfile|authorizedkeyscommand|allowusers|denyusers|allowgroups|denygroups) ' |
        while IFS= read -r kubo_line; do kubo_tab SSHD "$kubo_line"; done
      kubo_files=$(printf '%s\n' "$kubo_sshd" | awk 'tolower($1) == "authorizedkeysfile" { $1 = ""; print }')
    fi
  elif command -v sudo >/dev/null 2>&1 && sudo -n true </dev/null >/dev/null 2>&1; then
    kubo_tab FREE "$kubo_me"
  fi
  [ -n "$kubo_files" ] || kubo_files=".ssh/authorized_keys .ssh/authorized_keys2"
  command -v ssh-keygen >/dev/null 2>&1 || kubo_tab NOKEYGEN

  getent passwd 2>/dev/null | while IFS=: read -r kubo_u kubo_x kubo_id kubo_gid kubo_g kubo_home kubo_shell; do
    case "$kubo_home" in /*) ;; *) continue ;; esac
    [ -d "$kubo_home" ] || continue
    if [ "$kubo_uid" != 0 ] && [ "$kubo_u" != "$kubo_me" ]; then
      # Another account, read as an ordinary one: what its folders let through, nothing more.
      if [ ! -x "$kubo_home" ] || { [ -e "$kubo_home/.ssh" ] && { [ ! -r "$kubo_home/.ssh" ] || [ ! -x "$kubo_home/.ssh" ]; }; }; then
        kubo_tab SHUT "$kubo_u"
        continue
      fi
    fi
    kubo_tab ACCOUNT "$kubo_u" "$kubo_id" "$kubo_home" "$kubo_shell"
    kubo_count=0

    # The private keys it holds, Kubo's link keys among them.
    for kubo_f in "$kubo_home"/.ssh/* "$kubo_home"/.kubo/links/*/key; do
      [ -f "$kubo_f" ] || continue
      case "${kubo_f##*/}" in *.pub|known_hosts*|authorized_keys*|config|environment|rc) continue ;; esac
      if [ ! -r "$kubo_f" ]; then
        kubo_tab HELDSHUT "$kubo_u" "$kubo_f"
        continue
      fi
      head -n 1 "$kubo_f" 2>/dev/null | grep -q 'PRIVATE KEY-----' || continue
      kubo_lock=bare
      if head -n 1 "$kubo_f" | grep -q OPENSSH; then
        sed -n 2p "$kubo_f" | cut -c1-44 | base64 -d 2>/dev/null | grep -qa none || kubo_lock=sealed
      elif head -n 3 "$kubo_f" | grep -q ENCRYPTED; then
        kubo_lock=sealed
      fi
      kubo_mode=$(stat -c %a "$kubo_f" 2>/dev/null)
      kubo_pub=""
      kubo_print=""
      if [ -r "$kubo_f.pub" ]; then
        kubo_pub=$(head -n 1 "$kubo_f.pub")
      else
        kubo_print=$(ssh-keygen -l -E sha256 -f "$kubo_f" </dev/null 2>/dev/null | head -n 1)
      fi
      kubo_tab HELD "$kubo_u" "$kubo_f" "$kubo_mode" "$kubo_lock" "$kubo_pub" "$kubo_print"
      kubo_count=$((kubo_count + 1))
    done

    # The doors it keeps open: every line of its authorized_keys files, with the line's index.
    for kubo_p in $kubo_files; do
      [ "$kubo_p" = none ] && continue
      kubo_f=$(printf '%s' "$kubo_p" | sed -e "s|%h|$kubo_home|g" -e "s|%u|$kubo_u|g" -e "s|%U|$kubo_id|g" -e 's|%%|%|g')
      case "$kubo_f" in /*) ;; *) kubo_f="$kubo_home/$kubo_f" ;; esac
      if [ -f "$kubo_f" ] && [ -r "$kubo_f" ]; then
        kubo_n=0
        while IFS= read -r kubo_line || [ -n "$kubo_line" ]; do
          case "$kubo_line" in
            ''|'#'*) ;;
            *) kubo_tab DOOR "$kubo_u" "$kubo_f" "$kubo_n" "$kubo_line"; kubo_count=$((kubo_count + 1)) ;;
          esac
          kubo_n=$((kubo_n + 1))
        done < "$kubo_f"
      elif [ -e "$kubo_f" ]; then
        kubo_tab DOORSHUT "$kubo_u" "$kubo_f"
      fi
    done

    # How far the account reaches once in: its groups, and as root what sudo lets it run.
    if [ "$kubo_count" -gt 0 ]; then
      kubo_tab GROUPS "$kubo_u" "$(id -nG "$kubo_u" 2>/dev/null)"
      if [ "$kubo_uid" = 0 ] && [ "$kubo_id" != 0 ] && command -v sudo >/dev/null 2>&1; then
        LC_ALL=C sudo -n -l -U "$kubo_u" </dev/null 2>/dev/null | sed -n '/may run the following/,$p' |
          grep -E '^[[:space:]]+\(' | while IFS= read -r kubo_rule; do kubo_tab SUDO "$kubo_u" "$kubo_rule"; done
      fi
    fi
  done
  kubo_tab END
}
