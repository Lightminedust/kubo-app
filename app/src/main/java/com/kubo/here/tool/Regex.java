package com.kubo.here.tool;

import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/** The regular expressions of POSIX, put in the words of Java. */
final class Regex {

    /** One that cannot be read. */
    static final class Odd extends RuntimeException {
        private static final long serialVersionUID = 1L;

        Odd(String said) {
            super(said, null, false, false);
        }
    }

    enum Kind { BASIC, EXTENDED, AWK }

    private static final String WORD = "A-Za-z0-9_";
    private static final String NUL = "\\x00";

    private final String s;
    private final Kind kind;
    private final StringBuilder out = new StringBuilder();
    private int at;

    private Regex(String text, Kind kind) {
        this.s = text;
        this.kind = kind;
    }

    static Pattern of(String text, Kind kind, boolean anyCase) {
        try {
            return Pattern.compile(new Regex(text, kind).all(), Pattern.DOTALL | Pattern.UNIX_LINES | (anyCase ? Pattern.CASE_INSENSITIVE : 0));
        } catch (PatternSyntaxException e) {
            throw new Odd("Invalid regular expression: " + text);
        } catch (StackOverflowError deep) {
            throw new Odd("Regular expression too big");
        }
    }

    private String all() {
        boolean basic = kind == Kind.BASIC;
        // Whether what comes is the start of a choice: a star has nothing to repeat there, and a hat is an anchor.
        boolean start = true;
        while (at < s.length()) {
            char c = s.charAt(at);
            if (c == '\\' && at + 1 < s.length()) {
                char next = s.charAt(at + 1);
                if (basic && "(){}|+?".indexOf(next) >= 0) {
                    at += 2;
                    if (next == '(') {
                        out.append('(');
                        start = true;
                        continue;
                    }
                    if (next == '|') {
                        out.append('|');
                        start = true;
                        continue;
                    }
                    if (next == '{') {
                        interval("\\}");
                    } else {
                        out.append(next);
                    }
                    start = false;
                    continue;
                }
                at += 2;
                escape(next);
                start = false;
                continue;
            }
            at++;
            switch (c) {
                case '[' -> set();
                case '.' -> out.append('.');
                case '*' -> out.append(start && basic ? "\\*" : start ? "" : "*");
                case '^' -> {
                    boolean anchor = !basic || start;
                    out.append(anchor ? "^" : "\\^");
                    if (anchor) {
                        continue;
                    }
                }
                case '$' -> out.append(!basic || at == s.length() || s.startsWith("\\)", at) || s.startsWith("\\|", at) ? "\\z" : "\\$");
                case '(', '|' -> {
                    out.append(basic ? "\\" + c : String.valueOf(c));
                    if (!basic) {
                        start = true;
                        continue;
                    }
                }
                case ')' -> out.append(basic ? "\\)" : ")");
                case '+', '?' -> out.append(basic ? "\\" + c : start ? "" : String.valueOf(c));
                case '{' -> {
                    if (basic || !s.substring(at).matches("(?s)[0-9]*(,[0-9]*)?\\}.*") || s.startsWith("}", at) || start) {
                        out.append("\\{");
                    } else {
                        interval("}");
                    }
                }
                default -> literal(c);
            }
            start = false;
        }
        return out.toString();
    }

    private void interval(String end) {
        int to = s.indexOf(end, at);
        if (to < 0) {
            throw new Odd("Unmatched { in regular expression");
        }
        String said = s.substring(at, to);
        out.append('{').append(said.startsWith(",") ? "0" + said : said).append('}');
        at = to + end.length();
    }

    private void escape(char c) {
        switch (c) {
            case 'n' -> out.append("\\n");
            case 't' -> out.append("\\t");
            case 'r' -> out.append("\\r");
            case 'f' -> out.append("\\f");
            case 'v' -> out.append("\\x0b");
            case 'a' -> out.append("\\x07");
            case 's' -> out.append("[ \\t-\\r]");
            case 'S' -> out.append("[^ \\t-\\r]");
            case 'w' -> out.append("[" + WORD + "]");
            case 'W' -> out.append("[^" + WORD + "]");
            case 'b' -> out.append(kind == Kind.AWK ? "\\x08" : "(?:(?<=[" + WORD + "])(?![" + WORD + "])|(?<![" + WORD + "])(?=[" + WORD + "]))");
            case 'B' -> out.append("(?:(?<=[" + WORD + "])(?=[" + WORD + "])|(?<![" + WORD + "])(?![" + WORD + "]))");
            case '<' -> out.append("(?<![" + WORD + "])(?=[" + WORD + "])");
            case '>' -> out.append("(?<=[" + WORD + "])(?![" + WORD + "])");
            case '`' -> out.append("\\A");
            case '\'' -> out.append("\\z");
            default -> {
                if (c >= '1' && c <= '9' && kind != Kind.AWK) {
                    out.append("(?:\\").append(c).append(')');
                } else if (c >= '0' && c <= '7' && kind == Kind.AWK) {
                    int value = c - '0';
                    for (int many = 0; many < 2 && at < s.length() && s.charAt(at) >= '0' && s.charAt(at) <= '7'; many++) {
                        value = value * 8 + s.charAt(at++) - '0';
                    }
                    literal((char) (value & 0xff));
                } else {
                    literal(c);
                }
            }
        }
    }

    private void literal(char c) {
        if (c == 0) {
            out.append(NUL);
        } else {
            if (c < 0x80 && !Character.isLetterOrDigit(c) && c > ' ') {
                out.append('\\');
            }
            out.append(c);
        }
    }

    /** What is between square brackets. */
    private void set() {
        int from = at;
        StringBuilder set = new StringBuilder("[");
        if (at < s.length() && s.charAt(at) == '^') {
            set.append('^');
            at++;
        }
        boolean first = true;
        while (true) {
            if (at >= s.length()) {
                if (kind == Kind.AWK) {
                    throw new Odd("Unmatched [ in regular expression");
                }
                throw new Odd("Unmatched [, [^, [:, [., or [=");
            }
            char c = s.charAt(at);
            if (c == ']' && !first) {
                at++;
                break;
            }
            first = false;
            if (s.startsWith("[:", at) && s.indexOf(":]", at + 2) > 0) {
                int end = s.indexOf(":]", at + 2);
                set.append(kind(s.substring(at + 2, end)));
                at = end + 2;
                continue;
            }
            char low = sign();
            if (at + 1 < s.length() && s.charAt(at) == '-' && s.charAt(at + 1) != ']') {
                at++;
                char high = sign();
                if (high < low) {
                    throw new Odd("Invalid range end");
                }
                hex(set, low);
                set.append('-');
                hex(set, high);
            } else {
                hex(set, low);
            }
        }
        out.append(set).append(']');
        if (at == from) {
            throw new Odd("Unmatched [");
        }
    }

    private char sign() {
        if ((s.startsWith("[.", at) || s.startsWith("[=", at)) && s.indexOf(s.charAt(at + 1) + "]", at + 2) == at + 3) {
            char c = s.charAt(at + 2);
            at += 5;
            return c;
        }
        char c = s.charAt(at++);
        if (c != '\\' || at >= s.length()) {
            return c;
        }
        char next = s.charAt(at);
        if (kind == Kind.AWK) {
            at++;
            return switch (next) {
                case 'n' -> '\n';
                case 't' -> '\t';
                case 'r' -> '\r';
                case 'f' -> '\f';
                case 'v' -> '\u000b';
                case 'a' -> '\u0007';
                case 'b' -> '\b';
                default -> {
                    if (next < '0' || next > '7') {
                        yield next;
                    }
                    int value = next - '0';
                    for (int many = 0; many < 2 && at < s.length() && s.charAt(at) >= '0' && s.charAt(at) <= '7'; many++) {
                        value = value * 8 + s.charAt(at++) - '0';
                    }
                    yield (char) (value & 0xff);
                }
            };
        }
        // Here a backslash is one, except for the few that the GNU tools read before anything else.
        if (next == 'n' || next == 't' || next == 'r') {
            at++;
            return next == 'n' ? '\n' : next == 't' ? '\t' : '\r';
        }
        return c;
    }

    private static void hex(StringBuilder set, char c) {
        set.append(String.format("\\x%02x", (int) c & 0xff));
    }

    private static String kind(String name) {
        return switch (name) {
            case "alpha" -> "A-Za-z";
            case "digit" -> "0-9";
            case "alnum" -> "A-Za-z0-9";
            case "lower" -> "a-z";
            case "upper" -> "A-Z";
            case "space" -> " \\t-\\r";
            case "blank" -> " \\t";
            case "punct" -> "!-/:-@\\[-`{-~";
            case "print" -> " -~";
            case "graph" -> "!-~";
            case "cntrl" -> "\\x00-\\x1f\\x7f";
            case "xdigit" -> "A-Fa-f0-9";
            default -> throw new Odd("Invalid character class name");
        };
    }
}
