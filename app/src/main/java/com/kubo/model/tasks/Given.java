package com.kubo.model.tasks;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What a line gives its script to work with: a folder, a file named after the day, an option. */
final class Given {

    private static final Pattern PLACE = Pattern.compile("\\$(?:([1-9@*])|\\{([1-9@*])(?::?-([^}]*))?})");
    private static final Pattern FUNCTION = Pattern.compile("(\\s*)(?:function\\s+[\\w-]+\\s*(?:\\(\\s*\\))?|[\\w-]+\\s*\\(\\s*\\))\\s*(?:\\{.*)?");
    private static final Pattern PRIVATE = Pattern.compile("(?i)pass|pwd|token|secret|key|auth|credential");

    private Given() {
    }

    /** The words after the script on its line, without their quotes, up to where another command starts. */
    static List<String> to(String script, String command) {
        Matcher after = Pattern.compile("(?:^|[\\s/'\"])" + Pattern.quote(Paths.base(script)) + "['\"]?\\s+(.*)$", Pattern.DOTALL)
                .matcher(command);
        return after.find() ? words(after.group(1)) : List.of();
    }

    private static List<String> words(String text) {
        List<String> words = new ArrayList<>();
        StringBuilder word = new StringBuilder();
        boolean open = false;
        char quote = 0;
        int deep = 0;
        for (int i = 0; i < text.length(); i++) {
            char at = text.charAt(i);
            if (deep > 0) {
                deep += at == '(' ? 1 : at == ')' ? -1 : 0;
                word.append(at);
            } else if (at == '$' && i + 1 < text.length() && text.charAt(i + 1) == '(' && quote != '\'') {
                word.append("$(");
                deep = 1;
                i++;
            } else if (quote != 0) {
                if (at == quote) {
                    quote = 0;
                } else {
                    word.append(at);
                }
            } else if (at == '\'' || at == '"') {
                quote = at;
                open = true;
            } else if (Character.isWhitespace(at) || ";|&<>()".indexOf(at) >= 0) {
                boolean stream = (at == '<' || at == '>') && word.toString().matches("\\d");
                if ((open || !word.isEmpty()) && !stream) {
                    words.add(word.toString());
                }
                word.setLength(0);
                open = false;
                if (!Character.isWhitespace(at)) {
                    return words;
                }
            } else {
                word.append(at);
            }
        }
        if (open || !word.isEmpty()) {
            words.add(word.toString());
        }
        return words;
    }

    /**
     * The script with these in the place of its "$1" and the others: not in its functions, which are given something else,
     * nor between single quotes, where they are those of awk.
     */
    static String filled(String text, List<String> given) {
        StringBuilder all = new StringBuilder();
        String function = null;
        boolean single = false;
        for (String line : text.split("(?<=\n)")) {
            String plain = line.stripTrailing();
            Matcher opens = FUNCTION.matcher(plain);
            if (function != null) {
                function = plain.startsWith(function + "}") ? null : function;
                all.append(line);
            } else if (!single && opens.matches()) {
                function = plain.endsWith("}") ? null : opens.group(1);
                all.append(line);
            } else {
                single = filled(line, given, single, all);
            }
        }
        return all.toString();
    }

    /** Gives back whether the line ends inside single quotes. */
    private static boolean filled(String line, List<String> given, boolean quoted, StringBuilder all) {
        boolean single = quoted;
        boolean twice = false;
        Matcher place = PLACE.matcher(line);
        for (int i = 0; i < line.length(); i++) {
            char at = line.charAt(i);
            if (!single && !twice && at == '#' && (i == 0 || Character.isWhitespace(line.charAt(i - 1)))) {
                all.append(line, i, line.length());
                return false;
            }
            if (at == '\'' && !twice) {
                single = !single;
            } else if (at == '"' && !single) {
                twice = !twice;
            } else if (at == '\\' && !single && i + 1 < line.length()) {
                all.append(at).append(line.charAt(++i));
                continue;
            } else if (at == '$' && !single && place.find(i) && place.start() == i) {
                String which = place.group(1) != null ? place.group(1) : place.group(2);
                String value = "@*".contains(which) ? given.isEmpty() ? null : String.join(" ", given)
                        : which.charAt(0) - '0' <= given.size() ? given.get(which.charAt(0) - '1') : null;
                all.append(value != null ? value : place.group(3) != null ? place.group(3) : place.group());
                i = place.end() - 1;
                continue;
            }
            all.append(at);
        }
        return single;
    }

    /**
     * What a script is asked, to tell two of its lines apart: a word or two that anybody may read. Not what an option is
     * given, nor anything that looks like it opens a door.
     */
    static String told(List<String> given) {
        StringBuilder told = new StringBuilder();
        for (int i = 0; i < Math.min(2, given.size()); i++) {
            String word = given.get(i).startsWith("/") ? Paths.base(given.get(i)) : given.get(i);
            boolean option = word.startsWith("-");
            boolean takes = option && i + 1 < given.size() && !given.get(i + 1).startsWith("-");
            if (takes || word.length() > 16 || PRIVATE.matcher(word).find()
                    || !word.matches(option ? "-[A-Za-z]|--[a-z][a-z-]*" : "[a-z][a-z.-]*")) {
                break;
            }
            told.append(' ').append(word);
        }
        return told.toString();
    }
}
