package com.kubo.databases.redis;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One command somebody gave while Kubo was listening.
 *
 * @param at   in seconds, as Redis says it
 * @param from the address of who gave it, "lua" for a script
 */
public record Heard(double at, int base, String from, List<String> words) {

    private static final Pattern LINE = Pattern.compile("^(\\d+\\.\\d+) \\[(\\d+) ([^]]*)] (.*)$", Pattern.DOTALL);

    public Heard {
        words = List.copyOf(words);
    }

    /** @return null for a line that is no command */
    public static Heard of(String line) {
        Matcher its = LINE.matcher(line);
        if (!its.matches()) {
            return null;
        }
        List<String> words = new ArrayList<>();
        String said = its.group(4);
        StringBuilder word = null;
        for (int i = 0; i < said.length(); i++) {
            char one = said.charAt(i);
            if (word == null) {
                word = one == '"' ? new StringBuilder() : null;
            } else if (one == '\\' && i + 1 < said.length()) {
                char next = said.charAt(++i);
                if (next == 'x' && i + 2 < said.length()) {
                    word.append("\\x").append(said, i + 1, i + 3);
                    i += 2;
                } else {
                    word.append(next == 'n' ? '\n' : next == 't' ? '\t' : next == 'r' ? '\r' : next);
                }
            } else if (one == '"') {
                words.add(word.toString());
                word = null;
            } else {
                word.append(one);
            }
        }
        return words.isEmpty() ? null : new Heard(Double.parseDouble(its.group(1)), Integer.parseInt(its.group(2)), its.group(3), words);
    }

    public String command() {
        return words.get(0).toUpperCase(java.util.Locale.ROOT);
    }

    /** Where it comes from without the port, which is another one each time. */
    public String address() {
        int colon = from.lastIndexOf(':');
        return colon < 0 ? from : from.substring(0, colon).replaceAll("^\\[|]$", "");
    }
}
