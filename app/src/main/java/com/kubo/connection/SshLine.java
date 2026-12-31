package com.kubo.connection;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * An ssh command as it is copied from a host's page or a terminal, taken apart: whom it reaches, with which key, through whom.
 *
 * @param target "user@host:port", without what the command does not say
 * @param key    the private key it names, or empty
 * @param jump   the servers it goes through, the nearest first, or empty
 * @param jumpKey the key file that signs in to the last of those, or empty
 */
public record SshLine(String target, String key, String jump, String jumpKey) {

    SshLine(String target, String key, String jump) {
        this(target, key, jump, "");
    }

    /** The options of ssh and sftp that are followed by something. */
    private static final String FOLLOWED = "BbcDEeFIiJLlmOoPpQRSWw";

    /** @return null when this is no ssh command, such as an address typed by hand */
    public static SshLine read(String text) {
        String said = text == null ? "" : text.strip();
        if (said.toLowerCase(Locale.ROOT).startsWith("ssh://")) {
            String rest = said.substring(6);
            int end = rest.indexOf('/');
            return new SshLine(end < 0 ? rest : rest.substring(0, end), "", "");
        }
        List<String> words = words(said);
        if (!words.isEmpty() && words.get(0).matches("[$>#]")) {
            words.remove(0);
        }
        if (words.size() < 2 || !words.get(0).toLowerCase(Locale.ROOT).matches("(?:.*[/\\\\])?s(?:sh|ftp)(?:\\.exe)?")) {
            return null;
        }
        String host = "";
        String user = "";
        String port = "";
        String key = "";
        String jump = "";
        SshLine proxy = null;
        for (int i = 1; i < words.size(); i++) {
            String word = words.get(i);
            if (!word.startsWith("-") || word.length() < 2) {
                host = word;
                // What comes after is what it runs there.
                break;
            }
            // Several options without an argument may stand in one word, such as -tA.
            int at = 1;
            while (at < word.length() - 1 && FOLLOWED.indexOf(word.charAt(at)) < 0) {
                at++;
            }
            char option = word.charAt(at);
            if (FOLLOWED.indexOf(option) < 0) {
                continue;
            }
            String its = at < word.length() - 1 ? word.substring(at + 1) : i + 1 < words.size() ? words.get(++i) : "";
            switch (option) {
                case 'p', 'P' -> port = its;
                case 'i' -> key = its;
                case 'l' -> user = its;
                case 'J' -> jump = its;
                case 'o' -> {
                    String[] both = its.split("[=\\s]+", 2);
                    String value = both.length < 2 ? "" : both[1].strip();
                    switch (both[0].toLowerCase(Locale.ROOT)) {
                        case "port" -> port = value;
                        case "user" -> user = value;
                        case "identityfile" -> key = value;
                        case "proxyjump" -> jump = value;
                        case "proxycommand" -> proxy = proxy(value);
                        default -> { }
                    }
                }
                default -> { }
            }
        }
        if (host.isEmpty()) {
            return null;
        }
        if (host.toLowerCase(Locale.ROOT).startsWith("ssh://")) {
            host = host.substring(6).replaceAll("/.*", "");
        }
        String target = !user.isEmpty() && !host.contains("@") ? user + "@" + host : host;
        if (port.matches("\\d{1,5}") && !port.equals("22")) {
            String machine = target.substring(target.indexOf('@') + 1);
            boolean six = machine.indexOf(':') != machine.lastIndexOf(':') && !machine.startsWith("[");
            target = target.substring(0, target.length() - machine.length()) + (six ? "[" + machine + "]" : machine) + ":" + port;
        }
        if (jump.isEmpty() && proxy != null) {
            return new SshLine(target, home(key), proxy.hop(), proxy.key());
        }
        return new SshLine(target, home(key), jump.equalsIgnoreCase("none") ? "" : jump);
    }

    /**
     * The server in between that a ProxyCommand stands for: an ssh that hands over what it receives, by -W or by nc on it.
     *
     * @return null when the command is anything else
     */
    static SshLine proxy(String command) {
        String said = command.strip().replaceFirst("^exec\\s+", "");
        List<String> words = words(said);
        boolean handed = words.stream().anyMatch(one -> one.matches("-[A-Za-z]*W(?:\\[?%h]?:%p)?"))
                || said.matches(".*\\s(?:nc|ncat|netcat)\\s.*%h\\s+%p.*");
        return handed ? read(said) : null;
    }

    /** All that is gone through once this one is reached: the servers before it, then itself. */
    String hop() {
        return jump.isEmpty() ? target : jump + "," + target;
    }

    private static String home(String key) {
        return key.startsWith("~/") || key.startsWith("~\\") ? java.nio.file.Path.of(System.getProperty("user.home"), key.substring(2)).toString()
                : key;
    }

    /** The words of the command, those between quotes in one piece. A backslash is a folder of Windows, not a sign to skip. */
    private static List<String> words(String line) {
        List<String> all = new ArrayList<>();
        StringBuilder word = new StringBuilder();
        char quote = 0;
        boolean open = false;
        for (char one : line.toCharArray()) {
            if (quote != 0) {
                if (one == quote) {
                    quote = 0;
                } else {
                    word.append(one);
                }
            } else if (one == '"' || one == '\'') {
                quote = one;
                open = true;
            } else if (Character.isWhitespace(one)) {
                if (open || !word.isEmpty()) {
                    all.add(word.toString());
                }
                word.setLength(0);
                open = false;
            } else {
                word.append(one);
            }
        }
        if (open || !word.isEmpty()) {
            all.add(word.toString());
        }
        return all;
    }
}
