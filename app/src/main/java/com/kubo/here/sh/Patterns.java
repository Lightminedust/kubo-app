package com.kubo.here.sh;

/** The patterns of the shell: {@code *}, {@code ?} and {@code [ ]}, where a backslash takes its meaning from the sign after it. */
public final class Patterns {

    private static final String SIGNS = "*?[]\\";

    private Patterns() {
    }

    /** A text that stands for itself in a pattern. */
    public static String quote(String text) {
        StringBuilder out = null;
        for (int i = 0; i < text.length(); i++) {
            if (SIGNS.indexOf(text.charAt(i)) >= 0) {
                out = out == null ? new StringBuilder(text.substring(0, i)) : out;
                out.append('\\');
            }
            if (out != null) {
                out.append(text.charAt(i));
            }
        }
        return out == null ? text : out.toString();
    }

    static String unquote(String pattern) {
        if (pattern.indexOf('\\') < 0) {
            return pattern;
        }
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < pattern.length(); i++) {
            if (pattern.charAt(i) == '\\' && i + 1 < pattern.length()) {
                i++;
            }
            out.append(pattern.charAt(i));
        }
        return out.toString();
    }

    static boolean wild(String pattern) {
        for (int i = 0; i < pattern.length(); i++) {
            char c = pattern.charAt(i);
            if (c == '\\') {
                i++;
            } else if (c == '*' || c == '?' || c == '[' && pattern.indexOf(']', i + 1) > 0) {
                return true;
            }
        }
        return false;
    }

    public static boolean matches(String pattern, String text) {
        return matches(pattern, 0, text, 0, false);
    }

    /** The same without looking at capitals. */
    public static boolean matchesAnyCase(String pattern, String text) {
        return matches(pattern, 0, text, 0, true);
    }

    private static boolean matches(String p, int i, String t, int j, boolean any) {
        // The last star passed, to come back to with one more sign taken by it.
        int star = -1;
        int from = -1;
        while (true) {
            if (i < p.length() && p.charAt(i) == '*') {
                star = i++;
                from = j;
                continue;
            }
            if (j >= t.length()) {
                return i >= p.length();
            }
            int next = i < p.length() ? one(p, i, t.charAt(j), any) : -1;
            if (next > 0) {
                i = next;
                j++;
                continue;
            }
            if (star < 0) {
                return false;
            }
            i = star + 1;
            j = ++from;
        }
    }

    /** Where the pattern goes on once this sign is taken, or -1 when it is not the one asked for. */
    private static int one(String p, int i, char c, boolean any) {
        char asked = p.charAt(i);
        if (asked == '?') {
            return i + 1;
        }
        if (asked == '[') {
            int end = set(p, i);
            if (end > 0) {
                return in(p, i + 1, end, c) || any && (in(p, i + 1, end, Character.toLowerCase(c))
                        || in(p, i + 1, end, Character.toUpperCase(c))) ? end + 1 : -1;
            }
        }
        if (asked == '\\' && i + 1 < p.length()) {
            asked = p.charAt(++i);
        }
        return asked == c || any && Character.toLowerCase(asked) == Character.toLowerCase(c) ? i + 1 : -1;
    }

    /** Where the bracket that ends a set is, or -1. */
    private static int set(String p, int i) {
        int j = i + 1;
        if (j < p.length() && (p.charAt(j) == '!' || p.charAt(j) == '^')) {
            j++;
        }
        if (j < p.length() && p.charAt(j) == ']') {
            j++;
        }
        while (j < p.length() && p.charAt(j) != ']') {
            if (p.startsWith("[:", j) && p.indexOf(":]", j + 2) > 0) {
                j = p.indexOf(":]", j + 2) + 2;
            } else {
                j += p.charAt(j) == '\\' ? 2 : 1;
            }
        }
        return j < p.length() ? j : -1;
    }

    private static boolean in(String p, int i, int end, char c) {
        boolean not = p.charAt(i) == '!' || p.charAt(i) == '^';
        if (not) {
            i++;
        }
        boolean found = false;
        while (i < end) {
            if (p.startsWith("[:", i) && p.indexOf(":]", i) > 0) {
                int close = p.indexOf(":]", i);
                found |= kind(p.substring(i + 2, close), c);
                i = close + 2;
                continue;
            }
            if (p.charAt(i) == '\\' && i + 1 < end) {
                i++;
            }
            char low = p.charAt(i++);
            char high = low;
            if (i + 1 < end && p.charAt(i) == '-') {
                i++;
                if (p.charAt(i) == '\\' && i + 1 < end) {
                    i++;
                }
                high = p.charAt(i++);
            }
            found |= c >= low && c <= high;
        }
        return found != not;
    }

    /** The families of signs, as in the C locale. */
    static boolean kind(String name, char c) {
        boolean digit = c >= '0' && c <= '9';
        boolean lower = c >= 'a' && c <= 'z';
        boolean upper = c >= 'A' && c <= 'Z';
        return switch (name) {
            case "alpha" -> lower || upper;
            case "digit" -> digit;
            case "alnum" -> lower || upper || digit;
            case "lower" -> lower;
            case "upper" -> upper;
            case "space" -> c == ' ' || c >= '\t' && c <= '\r';
            case "blank" -> c == ' ' || c == '\t';
            case "punct" -> c > ' ' && c < 0x7f && !lower && !upper && !digit;
            case "print" -> c >= ' ' && c < 0x7f;
            case "graph" -> c > ' ' && c < 0x7f;
            case "cntrl" -> c < ' ' || c == 0x7f;
            case "xdigit" -> digit || c >= 'a' && c <= 'f' || c >= 'A' && c <= 'F';
            default -> false;
        };
    }
}
