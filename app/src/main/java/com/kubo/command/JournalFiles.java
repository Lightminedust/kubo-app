package com.kubo.command;

/**
 * Shell that says which files of a journal to read. journalctl goes through every file there is, and on a small server
 * with a year of logs that keeps the disk busy for a minute or more. What Kubo asks for is in a few of them, known by
 * when they were last written. A damaged one, as a power cut leaves behind, is left out: journalctl refuses them all for one.
 */
public final class JournalFiles {

    private static final String MACHINE = "m=$(cat /etc/machine-id 2>/dev/null); [ -n \"$m\" ] && { [ -d \"/var/log/journal/$m\" ]"
            + " || [ -d \"/run/log/journal/$m\" ]; } || m='*'; ";
    private static final String HERE = MACHINE + "for g in 'system*' 'user-*'; do"
            + " stat -c '%Y %n' /var/log/journal/$m/$g.journal* /run/log/journal/$m/$g.journal* 2>/dev/null";
    private static final String GIVEN = " | cut -d' ' -f2- | while read -r f; do [ -r \"$f\" ] && printf ' --file=%s' \"$f\"; done; done";
    private static final String SOUND = "; [ -z \"$j\" ] || journalctl -q -n 0 $j >/dev/null 2>&1 || j=$(for f in $j; do"
            + " journalctl -q -n 0 \"$f\" >/dev/null 2>&1 && printf ' %s' \"$f\"; done)";

    /**
     * Puts the newest files in {@code $j}, as journalctl takes them: {@code journalctl $j}. Empty when none can be read:
     * journalctl then looks by itself.
     *
     * @param days how far back they go
     * @param most how many at most, of the system's and of the accounts'
     */
    public static String newest(int days, int most) {
        return "j=$(s=$(($(date +%s) - " + days * 86_400L + ")); " + HERE + " | sort -rn | awk -v s=\"$s\" -v n=" + most
                + " '$1 < s || NR > n { exit } { print }'" + GIVEN + ")" + SOUND;
    }

    /**
     * Puts in {@code $j} the files that were written between two moments, the last ones of them.
     *
     * @param to 0 for now
     */
    public static String between(long from, long to) {
        return "j=$(" + HERE + " | sort -n | awk -v s=" + Math.max(0, from - 120) + " -v e=" + (to <= 0 ? 9_999_999_999L : to + 120)
                + " '$1 < s { next } { print } $1 >= e { exit }' | tail -n 4" + GIVEN + ")" + SOUND;
    }

    /**
     * Puts in {@code $j} the newest files the system itself has written since it started, and in {@code $left} something
     * when it wrote more of them than that.
     */
    public static String sinceStart(int most) {
        return MACHINE + "s=$(($(date +%s) - $(cut -d. -f1 /proc/uptime))); f=$(stat -c '%Y %n' /var/log/journal/$m/system*.journal*"
                + " /run/log/journal/$m/system*.journal* 2>/dev/null | sort -rn | awk -v s=\"$s\" '$1 < s { exit } { print $2 }');"
                + " left=$(printf '%s\\n' \"$f\" | sed -n " + (most + 1) + "p); j=$(printf '%s\\n' \"$f\" | head -n " + most
                + " | while read -r f; do [ -r \"$f\" ] && printf ' --file=%s' \"$f\"; done)" + SOUND;
    }

    private JournalFiles() {
    }
}
