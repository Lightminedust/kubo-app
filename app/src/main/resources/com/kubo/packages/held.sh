# Who holds a lock of apt or of dpkg now, by the number of its process. What only reads takes none, so a list somebody asks for,
# or what Kubo asks apt it would do, is nobody at work. Any account may see them.
held() {
  awk -v its="$(stat -c %i /var/lib/dpkg/lock-frontend /var/lib/dpkg/lock /var/lib/apt/lists/lock /var/cache/apt/archives/lock 2>/dev/null)" \
    'BEGIN { split(its, all); for (i in all) is[all[i]] }
    $2 == "POSIX" && $4 == "WRITE" { split($6, at, ":"); if (at[3] in is) print $5 }' /proc/locks 2>/dev/null | sort -un
}
