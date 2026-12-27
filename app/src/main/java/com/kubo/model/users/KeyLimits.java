package com.kubo.model.users;

import static com.kubo.i18n.Words.t;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * What a key is held to: what it opens, from where and until when. It is written before the key in authorized_keys, where
 * sshd reads it each time somebody comes with it.
 *
 * @param command the only one it runs, for {@link Opens#COMMAND}
 * @param target  the only places it opens a tunnel to, as localhost:5432, for {@link Opens#PORT}
 * @param from    the only addresses it works from, as sshd writes them; empty for anywhere
 * @param until   when it stops working, by the clock of the server; null for never
 * @param others  what else is written there and has nothing to do with these, kept as it is
 */
public record KeyLimits(Opens opens, String command, String target, String from, LocalDateTime until, List<String> others) {

    public enum Opens {
        /** A session, and all the account may do. */
        ALL,
        /** The files of the account, and no session. */
        FILES,
        /** One command, whatever is asked. */
        COMMAND,
        /** A tunnel to a port or a few, and no session. */
        PORT
    }

    public static final KeyLimits NONE = new KeyLimits(Opens.ALL, "", "", "", null, List.of());

    private static final String SFTP = "internal-sftp";
    /** What answers somebody who asks for a session with a key that only opens a tunnel. */
    private static final String CLOSED = "/bin/false";
    private static final List<DateTimeFormatter> ENDS = List.of(DateTimeFormatter.ofPattern("uuuuMMddHHmmss"),
            DateTimeFormatter.ofPattern("uuuuMMddHHmm"));
    /** What {@code restrict} takes away besides. */
    private static final List<String> OPEN = List.of("pty", "port-forwarding", "agent-forwarding", "X11-forwarding", "user-rc");
    private static final Pattern TARGET = Pattern.compile("^[A-Za-z0-9.-]{1,120}:\\d{1,5}(,[A-Za-z0-9.-]{1,120}:\\d{1,5}){0,7}$");
    private static final Pattern FROM = Pattern.compile("^!?[0-9A-Za-z.:*?/-]{1,80}(,!?[0-9A-Za-z.:*?/-]{1,80}){0,15}$");

    public KeyLimits {
        opens = opens == null ? Opens.ALL : opens;
        command = command == null ? "" : command;
        target = target == null ? "" : target;
        from = from == null ? "" : from;
        others = others == null ? List.of() : List.copyOf(others);
    }

    public static KeyLimits of(AuthorizedKey key) {
        String command = "";
        Set<String> targets = new LinkedHashSet<>();
        String from = "";
        LocalDateTime until = null;
        List<String> others = new ArrayList<>();
        List<String> tunnels = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (String written : key.written()) {
            String name = (written.contains("=") ? written.substring(0, written.indexOf('=')) : written).strip()
                    .toLowerCase(Locale.ROOT);
            String value = AuthorizedKey.value(written);
            names.add(name);
            switch (name) {
                case "command" -> command = value;
                case "permitopen" -> {
                    targets.add(value.replaceFirst("^(127\\.0\\.0\\.1|\\[::1]):", "localhost:"));
                    tunnels.add(written);
                }
                case "port-forwarding" -> tunnels.add(written);
                case "from" -> from = from.isEmpty() ? value : from + "," + value;
                case "expiry-time" -> {
                    until = end(value);
                    if (until == null) {
                        others.add(written);
                    }
                }
                default -> others.add(written);
            }
        }
        boolean files = command.equals(SFTP) || command.startsWith(SFTP + " ") || command.endsWith("/sftp-server");
        boolean port = !targets.isEmpty() && command.matches("\\S*/(false|nologin|true)");
        if (port) {
            others.remove("restrict");
            return new KeyLimits(Opens.PORT, "", String.join(",", targets), from, until, others);
        }
        others.addAll(tunnels);
        if (command.isEmpty()) {
            return new KeyLimits(Opens.ALL, "", "", from, until, others);
        }
        if (!others.remove("restrict")) {
            // Written without it: what it left open stays open once it is.
            OPEN.stream().filter(one -> !names.contains("no-" + one.toLowerCase(Locale.ROOT)) && !others.contains(one))
                    .forEach(others::add);
        }
        return new KeyLimits(files ? Opens.FILES : Opens.COMMAND, files ? "" : command, "", from, until, others);
    }

    private static LocalDateTime end(String text) {
        String digits = text.endsWith("Z") ? text.substring(0, text.length() - 1) : text;
        String whole = digits.length() == 8 ? digits + "000000" : digits;
        for (DateTimeFormatter form : ENDS) {
            try {
                return LocalDateTime.parse(whole, form);
            } catch (DateTimeParseException other) {
                // The next form.
            }
        }
        return null;
    }

    public boolean any() {
        return opens != Opens.ALL || !from.isEmpty() || until != null;
    }

    /** Whether it no longer works, at this time of the server. */
    public boolean over(LocalDateTime now) {
        return until != null && !until.isAfter(now);
    }

    /** What is to be written before the key; empty when nothing holds it. */
    public String options() {
        List<String> all = new ArrayList<>();
        switch (opens) {
            case ALL -> {
            }
            case FILES -> {
                all.add("restrict");
                all.add("command=" + quoted(SFTP));
            }
            case COMMAND -> {
                all.add("restrict");
                all.add("command=" + quoted(command));
            }
            case PORT -> {
                all.add("restrict");
                all.add("port-forwarding");
                for (String one : target.split(",")) {
                    all.add("permitopen=" + quoted(one));
                    // The same place under its two names: sshd compares the words.
                    if (one.startsWith("localhost:")) {
                        all.add("permitopen=" + quoted("127.0.0.1" + one.substring(9)));
                    }
                }
                all.add("command=" + quoted(CLOSED));
            }
        }
        if (!from.isEmpty()) {
            all.add("from=" + quoted(from));
        }
        if (until != null) {
            all.add("expiry-time=" + quoted(ENDS.get(1).format(until)));
        }
        for (String other : others) {
            if (!all.contains(other)) {
                all.add(other);
            }
        }
        return String.join(",", all);
    }

    private static String quoted(String value) {
        return '"' + value.replace("\"", "\\\"") + '"';
    }

    /** What is wrong with it, or null: a line sshd cannot read would shut the key out whole. */
    public String problem() {
        if (opens == Opens.COMMAND && (command.isBlank() || command.length() > 400 || command.chars().anyMatch(c -> c < ' '))) {
            return t("one command, on one line");
        }
        if (opens == Opens.PORT && (!TARGET.matcher(target).matches() || Arrays.stream(target.split(",")).mapToInt(KeyLimits::port)
                .anyMatch(port -> port < 1 || port > 65_535))) {
            return t("a place and its port, as localhost:5432");
        }
        return from.isEmpty() || FROM.matcher(from).matches() ? null : t("an address, as 203.0.113.7");
    }

    private static int port(String target) {
        return Integer.parseInt(target.substring(target.lastIndexOf(':') + 1));
    }
}
