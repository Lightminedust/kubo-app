package com.kubo.hardware;

import com.kubo.command.JournalFiles;
import com.kubo.files.ShellQuote;
import com.kubo.monitor.parse.Sections;

import java.util.List;
import java.util.regex.Pattern;

/**
 * What is asked of a server about the machine itself: its sensors, its disks and what is made of them. Everything
 * comes from the kernel's own files and from tools already there; one that is missing prints nothing.
 */
public final class HardwareCommands {

    /** A block device as the kernel names it, the only thing ever put into a command. */
    private static final Pattern DEVICE = Pattern.compile("[a-zA-Z0-9]{2,32}");

    private HardwareCommands() {
    }

    /** One line of a file into {@code v}, empty when it cannot be read; the shell does it without a process. */
    private static final String READER = "LC_ALL=C; export LC_ALL\n"
            + "r() { v=; { read -r v < \"$1\"; } 2>/dev/null; }";

    private static final String BOARD = String.join("\n",
            "for f in sys_vendor product_name chassis_type; do r /sys/class/dmi/id/$f; echo \"$f|$v\"; done",
            "[ -r /proc/device-tree/model ] && echo \"tree|$(tr -d '\\000' < /proc/device-tree/model)\"",
            "echo \"virt|$(systemd-detect-virt 2>/dev/null)\"",
            "grep -q '^flags.* hypervisor' /proc/cpuinfo 2>/dev/null && echo 'hypervisor|yes'");

    /** chip|disk|what|label|value|max|crit, in the kernel's own units. */
    private static String sensors(boolean disks) {
        return String.join("\n",
                "for h in /sys/class/hwmon/hwmon*; do",
                "  [ -d \"$h\" ] || continue",
                "  r $h/name; n=$v; b=",
                // Reading a disk's heat resets the sleep timer of some disks: only the full reading does it.
                "  case $n in",
                disks ? "    drivetemp) for p in $h/device/block/*; do [ -e \"$p\" ] && b=${p##*/}; done ;;"
                        : "    drivetemp) continue ;;",
                "    nvme) for p in $h/device/nvme*n* $h/device/device/nvme*n*; do "
                        + "[ -e \"$p\" ] && { b=${p##*/}; break; }; done ;;",
                "  esac",
                "  for f in $h/temp*_input $h/fan*_input; do",
                "    [ -e \"$f\" ] || continue",
                "    p=${f%_input}; r $f; i=$v; [ -n \"$i\" ] || continue",
                "    r ${p}_label; l=$v; r ${p}_max; m=$v; r ${p}_crit",
                "    echo \"$n|$b|${p##*/}|$l|$i|$m|$v\"",
                "  done",
                "done",
                "for z in /sys/class/thermal/thermal_zone*; do",
                "  [ -e \"$z/temp\" ] || continue",
                "  r $z/type; n=$v; r $z/temp; [ -n \"$v\" ] && echo \"zone:$n||temp1||$v||\"",
                "done");
    }

    /** The heat alone, for a reading that has more to ask: the disks' own is left alone, so they can sleep. */
    public static final String HEAT = READER + "\n" + sensors(false);

    /** Every array and pool, and whether its disks are all there: one line each for ZFS, the kernel's own for md. */
    public static final String ARRAYS = "cat /proc/mdstat 2>/dev/null; command -v zpool >/dev/null 2>&1 "
            + "&& zpool list -H -o name,health 2>/dev/null | sed 's/^/zfs /'";

    /** A Raspberry Pi says when its power supply is too weak, and when it slowed itself down. */
    private static final String SUPPLY = String.join("\n",
            "command -v vcgencmd >/dev/null 2>&1 && vcgencmd get_throttled 2>/dev/null",
            "for h in /sys/class/hwmon/hwmon*; do r $h/name; [ \"$v\" = rpi_volt ] || continue; "
                    + "r $h/in0_lcrit_alarm; echo \"volt|$v\"; done");

    private static final String POWER = String.join("\n",
            "if command -v upsc >/dev/null 2>&1; then for u in $(timeout 3 upsc -l 2>/dev/null); do "
                    + "echo \"ups|$u\"; timeout 3 upsc \"$u\" 2>/dev/null; done; fi",
            "command -v apcaccess >/dev/null 2>&1 && timeout 3 apcaccess 2>/dev/null | grep -q '^STATUS' "
                    + "&& { echo 'ups|apc'; timeout 3 apcaccess 2>/dev/null; }",
            "for b in /sys/class/power_supply/BAT*; do [ -e \"$b/capacity\" ] || continue",
            "  echo \"battery|${b##*/}\"; r $b/capacity; echo \"capacity: $v\"; r $b/status; echo \"status: $v\"",
            "  for f in energy_full energy_full_design charge_full charge_full_design; do r $b/$f; "
                    + "[ -n \"$v\" ] && echo \"$f: $v\"; done",
            "done");

    private static final String BLOCKS = "lsblk -J -b -e 1,2,11 -o NAME,KNAME,TYPE,SIZE,ROTA,RM,TRAN,VENDOR,MODEL,SERIAL,"
            + "FSTYPE,LABEL,UUID,MOUNTPOINT 2>/dev/null";

    private static final String USAGE = "df -P -B1 -l -T -x tmpfs -x devtmpfs -x overlay -x squashfs -x efivarfs "
            + "2>/dev/null";

    private static final String BTRFS = String.join("\n",
            "for d in /sys/fs/btrfs/*-*-*; do [ -d \"$d/devices\" ] || continue",
            "  k=; for a in $d/allocation/data/*/; do a=${a%/}; k=\"$k ${a##*/}\"; done",
            "  echo \"fs|${d##*/}|$(ls $d/devices 2>/dev/null | tr '\\n' ' ')|$k\"",
            "  for e in $d/devinfo/*; do [ -d \"$e\" ] || continue; r $e/missing; "
                    + "echo \"dev|${d##*/}|${e##*/}|$v|$(tr '\\n' ' ' < $e/error_stats 2>/dev/null)\"; done",
            "done");

    /** mergerfs joins folders, which the mount itself does not say: fstab does. */
    private static final String MERGED = String.join("\n",
            "grep -E '^[^#].*[[:space:]](fuse\\.)?mergerfs[[:space:]]' /etc/fstab 2>/dev/null "
                    + "| while read -r from to rest; do",
            "  grep -q \" $to fuse.mergerfs \" /proc/self/mounts || continue",
            "  old=$IFS; IFS=:; set -- $from; IFS=$old",
            "  echo \"$to|$(df -P -B1 \"$to\" 2>/dev/null | tail -n1 | tr -s ' ' | cut -d' ' -f2-4)|$(printf '%s;' \"$@\")\"",
            "done");

    /** A share that no longer answers would hold df forever: it is named, never measured. */
    private static final String SHARES = "awk '$3 ~ /^(nfs|nfs4|cifs|smb3|fuse\\.sshfs|fuse\\.rclone)$/ "
            + "{ print $1 \"|\" $2 \"|\" $3 }' /proc/self/mounts";

    /** How the journal names the full reading. */
    public static final String MARK = "sh -s  # kubo hardware";

    /** The whole machine, as the account: nothing here needs root. */
    public static final String SCRIPT = READER + "\n" + Sections.script(
            "board", BOARD,
            "sensors", sensors(true),
            "supply", SUPPLY,
            "power", POWER,
            "blocks", BLOCKS,
            "usage", USAGE,
            "md", "cat /proc/mdstat 2>/dev/null",
            "zfs", "command -v zpool >/dev/null 2>&1 && zpool list -Hp -o name,size,alloc,free,health 2>/dev/null",
            "zpool", "command -v zpool >/dev/null 2>&1 && zpool status -LP 2>/dev/null",
            "btrfs", BTRFS,
            "merged", MERGED,
            "shares", SHARES,
            "clock", "cat /proc/uptime",
            "io", "cat /proc/diskstats 2>/dev/null",
            "end", "true") + "\n";

    /** How the journal names the light reading. */
    public static final String LIVE_MARK = "sh -s  # kubo hardware, live";

    /** What moves: the heat, the mains, what the disks carry. The disks' own heat is left alone, so they can sleep. */
    public static final String LIVE = READER + "\n" + Sections.script(
            "sensors", sensors(false),
            "power", POWER,
            "clock", "cat /proc/uptime",
            "io", "cat /proc/diskstats 2>/dev/null",
            "md", "cat /proc/mdstat 2>/dev/null",
            "end", "true") + "\n";

    /** How the journal names the reading of who writes where. */
    public static final String USES_MARK = "sh -s  # kubo hardware, who uses the disks";

    /**
     * Who writes where: the folders given to the containers, and the files programs hold open for writing. As root
     * every program is seen; as another account only its own, so the caller says which it was.
     */
    public static final String USES = READER + "\n" + Sections.script(
            "root", "id -u",
            "docker", "command -v docker >/dev/null 2>&1 && { docker info -f '{{.DockerRootDir}}' 2>/dev/null || "
                    + "echo '!'; }",
            "containers", "command -v docker >/dev/null 2>&1 && for c in $(docker ps -q 2>/dev/null); do "
                    + "docker inspect -f '{{.Name}}|{{index .Config.Labels \"com.docker.compose.project\"}}|"
                    + "{{index .Config.Labels \"com.docker.compose.service\"}} {{json .Mounts}}' $c 2>/dev/null; done",
            "files", String.join("\n",
                    "ls -l /proc/[0-9]*/fd 2>/dev/null | awk '",
                    "BEGIN { while ((getline line < \"/proc/self/mounts\") > 0) { split(line, f, \" \"); m = f[2]",
                    "  gsub(/\\\\040/, \" \", m)",
                    "  if (f[1] ~ /^\\// || f[3] ~ /^(zfs|btrfs|fuse|nfs|cifs)/) mounts[++n] = m } }",
                    "/^\\/proc\\// { split($0, p, \"/\"); pid = p[3]; next }",
                    "substr($1, 3, 1) == \"w\" { i = index($0, \" -> \"); if (!i) next; path = substr($0, i + 4)",
                    "  if (path !~ /^\\// || path ~ /^\\/(dev|proc|sys|run)\\// || path ~ /^\\/memfd:/) next",
                    "  best = \"\"; for (k = 1; k <= n; k++) { m = mounts[k]",
                    "    if ((m == \"/\" || path == m || index(path, m \"/\") == 1) && length(m) > length(best)) best = m }",
                    "  if (best != \"\" && !((pid, best) in seen)) { seen[pid, best] = 1; print pid \"|\" best } }'"
                            + " | while IFS='|' read -r pid mount; do",
                    "  r /proc/$pid/comm; c=$v; g=$(tail -n1 /proc/$pid/cgroup 2>/dev/null); echo \"$c|$g|$mount\"",
                    "done | sort -u"),
            "end", "true") + "\n";

    /** How the journal names the reading of the disks' health. */
    public static final String HEALTH_MARK = "sh -s  # kubo hardware, health of the disks";

    /**
     * What each disk says of itself, as root. A disk that sleeps is left asleep, and says so. {@code -d sat} is
     * the second try for a disk behind a USB adapter smartctl does not know. Before its version 7.0 smartctl refuses
     * to speak JSON: it is then asked for its words.
     */
    public static String health(List<String> disks) {
        StringBuilder script = new StringBuilder(READER).append('\n')
                .append("if command -v smartctl >/dev/null 2>&1; then echo @@tool; echo yes\nfor d in");
        for (String disk : disks) {
            script.append(' ').append(checked(disk));
        }
        return script.append("; do echo \"@@disk $d\"\n")
                .append("  for t in '' '-d sat'; do for j in -j ''; do\n")
                .append("    o=$(LC_ALL=C smartctl $j -n standby $t -i -H -A -c -l selftest /dev/$d 2>/dev/null)\n")
                .append("    case $o in '{'*) break ;; esac\n  done\n")
                .append("  case $o in *'Unknown USB bridge'*|*'specify device type'*) ;; *) break ;; esac; done\n")
                .append("  case $t$o in '-d satsmartctl '*) echo 'type sat' ;; esac\n")
                .append("  printf '%s\\n' \"$o\"\ndone\nfi\n")
                .append("echo @@errors\n").append(ERRORS).append("echo @@end\n").toString();
    }

    /**
     * The reads and writes the kernel saw fail, by disk. Its own memory has them all as long as it still begins at the
     * start, and costs the disks nothing. The journal is read otherwise, from its newest files, and it says since when
     * where that is not since the start.
     */
    private static final String ERRORS = """
            seen() { grep -oE 'I/O error, dev [a-z0-9]+' | sort | uniq -c; }
            k=$(dmesg 2>/dev/null | sed -n '1s/^\\[ *\\([0-9]*\\)[.].*/\\1/p')
            if [ "$k" = 0 ]; then
              dmesg | seen
            else
              FILES
              o=$({ timeout 8 journalctl $j -k -q --no-pager -r -n 50000 -o short-unix 2>/dev/null; echo "code $?"; } | awk -v left="$left" '
                /^code [0-9]+$/ { code = $2; next }
                { lines++; since = $1 }
                match($0, /I\\/O error, dev [a-z0-9]+/) { found[substr($0, RSTART, RLENGTH)]++ }
                END {
                  if (!lines) { print "none"; exit }
                  for (one in found) print found[one], one
                  if (code || left != "" || lines >= 50000) printf "since %d\\n", since
                }')
              if [ "$o" != none ]; then
                printf '%s\\n' "$o"
              elif [ -n "$k" ]; then
                dmesg | seen
                echo "since $(($(date +%s) - $(cut -d. -f1 /proc/uptime) + k))"
              fi
            fi
            """.replace("FILES", JournalFiles.sinceStart(8));

    /** A test a disk runs on itself, while it goes on working. */
    public static String test(String disk, String type, boolean whole) {
        return "smartctl" + type(type) + " -t " + (whole ? "long" : "short") + " /dev/" + checked(disk);
    }

    public static String stopTest(String disk, String type) {
        return "smartctl" + type(type) + " -X /dev/" + checked(disk);
    }

    /** Only the adapters' type has to be said again: the others are found by smartctl itself. */
    private static String type(String type) {
        return "sat".equals(type) ? " -d sat" : "";
    }

    /** Reads a whole array over to compare its copies. */
    public static String scrub(Hardware.Pool pool) {
        return switch (pool.kind()) {
            case MD -> "echo check > /sys/block/" + checked(pool.name()) + "/md/sync_action";
            case ZFS -> "zpool scrub " + ShellQuote.quote(pool.name());
            case BTRFS -> "btrfs scrub start " + ShellQuote.quote(pool.mount());
            default -> throw new IllegalArgumentException("nothing to compare in " + pool.kind());
        };
    }

    private static String checked(String device) {
        if (device == null || !DEVICE.matcher(device).matches()) {
            throw new IllegalArgumentException("not a disk: " + device);
        }
        return device;
    }
}
