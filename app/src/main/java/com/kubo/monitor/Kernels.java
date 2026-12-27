package com.kubo.monitor;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Whether a server waits for a reboot to run its new kernel. Debian and Ubuntu leave a note for it, sometimes; the
 * others say nothing. A newer kernel counts only when it was installed after the server started: one that was there
 * before was passed over on purpose, and a reboot would change nothing.
 */
final class Kernels {

    /** The one that runs, when the server started, the ones installed and when. A container has none of its own. */
    static final String COMMAND = String.join("\n",
            "if ! systemd-detect-virt -cq 2>/dev/null; then echo \"runs $(uname -r)\"",
            "grep '^btime' /proc/stat",
            "stat -c '%Z %n' /boot/vmlinuz-[0-9]* 2>/dev/null",
            // Arch and Alpine take away the modules of the kernel they replace.
            "if [ -n \"$(ls -A /lib/modules 2>/dev/null)\" ] && [ ! -d \"/lib/modules/$(uname -r)\" ]; then "
                    + "echo \"gone $(ls /lib/modules | sort -V 2>/dev/null | tail -n 1)\"; fi",
            "fi");

    private static final Pattern NUMBER = Pattern.compile("\\d+");

    private Kernels() {
    }

    /** The kernel a reboot would bring, or empty when none is known to. */
    static String waiting(List<String> lines) {
        String runs = "";
        long started = 0;
        String newest = "";
        for (String line : lines) {
            String[] words = line.strip().split("\\s+", 2);
            if (words.length < 2) {
                continue;
            }
            if (words[0].equals("runs")) {
                runs = words[1];
            } else if (words[0].equals("btime")) {
                started = Long.parseLong(words[1]);
            } else if (words[0].equals("gone")) {
                return words[1];
            } else if (words[0].matches("\\d{1,18}") && started > 0 && Long.parseLong(words[0]) > started) {
                String one = words[1].replaceFirst("^.*/vmlinuz-", "");
                if (flavour(one).equals(flavour(runs)) && compare(one, newest.isEmpty() ? runs : newest) > 0) {
                    newest = one;
                }
            }
        }
        return newest;
    }

    /** What is left of a version without its numbers: "generic" never replaces "lowlatency". */
    private static String flavour(String version) {
        return NUMBER.matcher(version).replaceAll("#").replaceAll("#(\\.#)*", "#").replace("_#", "");
    }

    private static int compare(String one, String other) {
        List<Long> left = numbers(one);
        List<Long> right = numbers(other);
        for (int i = 0; i < Math.min(left.size(), right.size()); i++) {
            int first = Long.compare(left.get(i), right.get(i));
            if (first != 0) {
                return first;
            }
        }
        return Integer.compare(left.size(), right.size());
    }

    private static List<Long> numbers(String version) {
        List<Long> all = new ArrayList<>();
        Matcher number = NUMBER.matcher(version);
        while (number.find()) {
            all.add(Long.parseLong(number.group().length() > 18 ? "0" : number.group()));
        }
        return all;
    }
}
