package com.kubo.docker;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BiConsumer;

/** The variables of a Compose file put in their place, the way Compose does it: ${NAME}, $NAME, ${NAME:-otherwise}, ${NAME:?why}, $$. */
final class Filled {

    private Filled() {
    }

    /**
     * @param env  what gives the variables their values
     * @param used told of every variable that is met, with what the text says to take when nothing gives it a value, or null
     */
    static String of(String text, Map<String, String> env, BiConsumer<String, String> used) {
        if (text.indexOf('$') < 0) {
            return text;
        }
        StringBuilder out = new StringBuilder();
        int at = 0;
        while (at < text.length()) {
            char c = text.charAt(at);
            if (c != '$' || at + 1 >= text.length()) {
                out.append(c);
                at++;
            } else if (text.charAt(at + 1) == '$') {
                out.append('$');
                at += 2;
            } else if (text.charAt(at + 1) == '{') {
                int close = close(text, at + 2);
                if (close < 0) {
                    out.append(text, at, text.length());
                    break;
                }
                out.append(one(text.substring(at + 2, close), env, used));
                at = close + 1;
            } else {
                int end = name(text, at + 1);
                if (end == at + 1) {
                    out.append(c);
                    at++;
                } else {
                    String name = text.substring(at + 1, end);
                    used.accept(name, null);
                    out.append(env.getOrDefault(name, ""));
                    at = end;
                }
            }
        }
        return out.toString();
    }

    private static int name(String text, int from) {
        int at = from;
        while (at < text.length() && (Character.isLetterOrDigit(text.charAt(at)) && text.charAt(at) < 128
                && (at > from || !Character.isDigit(text.charAt(at)))
                || text.charAt(at) == '_')) {
            at++;
        }
        return at;
    }

    /** Where the brace that is open closes, others inside it apart. */
    private static int close(String text, int from) {
        int deep = 1;
        for (int i = from; i < text.length(); i++) {
            if (text.charAt(i) == '{' && text.charAt(i - 1) == '$') {
                deep++;
            } else if (text.charAt(i) == '}' && --deep == 0) {
                return i;
            }
        }
        return -1;
    }

    private static String one(String inside, Map<String, String> env, BiConsumer<String, String> used) {
        int end = name(inside, 0);
        String name = inside.substring(0, end);
        String rest = inside.substring(end);
        String value = env.get(name);
        boolean colon = rest.startsWith(":");
        String sign = rest.length() > (colon ? 1 : 0) ? rest.substring(colon ? 1 : 0, colon ? 2 : 1) : "";
        String other = sign.isEmpty() ? "" : rest.substring(colon ? 2 : 1);
        boolean gives = value != null && !(colon && value.isEmpty());
        switch (sign) {
            case "-" -> {
                String otherwise = of(other, env, used);
                used.accept(name, otherwise);
                return gives ? value : otherwise;
            }
            case "+" -> {
                used.accept(name, "");
                return gives ? of(other, env, used) : "";
            }
            default -> {
                used.accept(name, null);
                return value == null ? "" : value;
            }
        }
    }

    /** The variables a text takes, each with what the text says to take otherwise, or null. */
    static Map<String, String> uses(String text) {
        Map<String, String> all = new LinkedHashMap<>();
        of(text, Map.of(), (name, otherwise) -> all.merge(name, otherwise == null ? "\0" : otherwise, (one, two) -> one.equals("\0") ? two : one));
        all.replaceAll((name, otherwise) -> otherwise.equals("\0") ? null : otherwise);
        return all;
    }
}
