package com.kubo.users;

import com.kubo.files.ShellQuote;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;

/**
 * Where Kubo writes the settings of an SSH server it changes: in {@code sshd_config.d}, a file for each, that says in its name which
 * one it holds. Of a setting said twice sshd keeps the first it reads, and it reads these files by their names: they start with 00 to
 * come before those of the system, such as {@code 50-cloud-init.conf}. Named 99, they would change nothing.
 */
public final class SshdFiles {

    public static final String FOLDER = "/etc/ssh/sshd_config.d/";
    /** The one file that held them all, up to Kubo 2.0.0. */
    static final String ALL_IN_ONE = "00-kubo.conf";
    private static final List<String> SETTINGS = List.of("PasswordAuthentication", "KbdInteractiveAuthentication", "PermitRootLogin");
    private static final String MARK = "@file ";
    private static final String HEAD = "# Written by Kubo. Read before the other files, so its value wins.";

    /** Prints them all, each after its name. */
    static final String READ = "awk 'FNR == 1 { print \"" + MARK + "\" FILENAME } { print }' " + FOLDER + "00-kubo*.conf 2>/dev/null";

    private SshdFiles() {
    }

    /** The name of the file that holds a setting. */
    public static String name(String setting) {
        return "00-kubo-" + setting + ".conf";
    }

    /** The files as {@link #READ} printed them, by their names. */
    static Map<String, String> read(String printed) {
        Map<String, String> files = new LinkedHashMap<>();
        String name = null;
        for (String line : (printed == null ? "" : printed).split("\\R")) {
            if (line.startsWith(MARK)) {
                name = line.substring(line.lastIndexOf('/') + 1).strip();
                files.put(name, "");
            } else if (name != null) {
                files.merge(name, line + "\n", String::concat);
            }
        }
        return files;
    }

    /**
     * The files once these settings are said. What the single file of before held goes to files of their own, and that file with it, unless
     * somebody wrote something else in it.
     */
    static Map<String, String> with(Map<String, String> before, Map<String, String> settings) {
        Map<String, String> after = new LinkedHashMap<>(before);
        String old = after.remove(ALL_IN_ONE);
        if (old != null) {
            List<String> left = new ArrayList<>();
            boolean everywhere = true;
            for (String line : old.split("\\R")) {
                String[] words = line.strip().split("\\s+", 2);
                // Past a Match, a setting is for some and not for all: it stays where it is.
                everywhere &= !words[0].equalsIgnoreCase("Match");
                String setting = everywhere && words.length == 2 ? SETTINGS.stream().filter(words[0]::equalsIgnoreCase).findFirst().orElse(null)
                        : null;
                if (setting == null) {
                    left.add(line);
                } else {
                    // Said twice, the first counts, as for sshd.
                    after.putIfAbsent(name(setting), UserCommands.withSetting("", HEAD, setting, words[1]));
                }
            }
            if (left.stream().anyMatch(line -> !line.isBlank() && !line.strip().startsWith("#"))) {
                after.put(ALL_IN_ONE, String.join("\n", left) + "\n");
            }
        }
        settings.forEach((setting, value) -> after.put(name(setting), UserCommands.withSetting(after.get(name(setting)), HEAD, setting, value)));
        return after;
    }

    /** The names of the files that change from one to the other, in order. */
    static List<String> changed(Map<String, String> before, Map<String, String> after) {
        TreeSet<String> all = new TreeSet<>(before.keySet());
        all.addAll(after.keySet());
        return all.stream().filter(name -> !Objects.equals(before.get(name), after.get(name))).toList();
    }

    /** Writes the files that change, readable by all as sshd's own are, and removes those that are no more; the others are not touched. */
    static String write(Map<String, String> before, Map<String, String> after) {
        StringBuilder out = new StringBuilder("mkdir -p " + FOLDER + " && cd " + FOLDER);
        for (String name : changed(before, after)) {
            String file = ShellQuote.quote(name);
            String text = after.get(name);
            if (text == null) {
                out.append(" && rm -f ").append(file);
                continue;
            }
            out.append(" && printf '%s\\n'");
            for (String line : text.stripTrailing().split("\\n")) {
                out.append(' ').append(ShellQuote.quote(line));
            }
            out.append(" > ").append(file).append(" && chmod 644 ").append(file);
        }
        return out.toString();
    }

    /** What a change of these settings writes, told before it is made. */
    public static List<String> places(List<String> settings) {
        return settings.stream().map(SshdFiles::name).sorted(java.util.Comparator.comparing(name -> name.toLowerCase(Locale.ROOT))).toList();
    }
}
