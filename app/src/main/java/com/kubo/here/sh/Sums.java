package com.kubo.here.sh;

/** Works out what is between {@code $((} and {@code ))}: whole numbers, as in C. */
final class Sums {

    /** What a sum may read and change. */
    interface Values {
        String get(String name);

        void set(String name, String value);
    }

    private static final String[][] LEVELS = {{"||"}, {"&&"}, {"|"}, {"^"}, {"&"}, {"==", "!="}, {"<=", ">=", "<", ">"}, {"<<", ">>"},
            {"+", "-"}, {"*", "/", "%"}};

    private final String s;
    private final Values values;
    private int at;
    /** What is on the side not taken is read and does nothing. */
    private int idle;

    private Sums(String text, Values values) {
        this.s = text;
        this.values = values;
    }

    static long of(String text, Values values) {
        Sums sums = new Sums(text, values);
        sums.blanks();
        if (sums.at >= text.length()) {
            return 0;
        }
        long value = sums.set();
        sums.blanks();
        if (sums.at < text.length()) {
            throw sums.odd();
        }
        return value;
    }

    private Reader.Odd odd() {
        return new Reader.Odd("arithmetic expression: expecting EOF: \"" + s + "\"");
    }

    private void blanks() {
        while (at < s.length() && Character.isWhitespace(s.charAt(at))) {
            at++;
        }
    }

    /** A value given to a name, or a choice. */
    private long set() {
        blanks();
        int from = at;
        int end = at;
        while (end < s.length() && (s.charAt(end) == '_' || Character.isLetterOrDigit(s.charAt(end)))) {
            end++;
        }
        String name = s.substring(at, end);
        if (Reader.named(name)) {
            at = end;
            blanks();
            for (String op : new String[]{"=", "+=", "-=", "*=", "/=", "%=", "&=", "|=", "^=", "<<=", ">>="}) {
                if (s.startsWith(op, at) && !(op.equals("=") && s.startsWith("==", at))) {
                    at += op.length();
                    long value = set();
                    if (op.length() > 1) {
                        value = work(op.substring(0, op.length() - 1), number(name), value);
                    }
                    if (idle == 0) {
                        values.set(name, String.valueOf(value));
                    }
                    return value;
                }
            }
        }
        at = from;
        return choice();
    }

    private long choice() {
        long test = level(0);
        blanks();
        if (at < s.length() && s.charAt(at) == '?') {
            at++;
            idle += test == 0 ? 1 : 0;
            long yes = set();
            idle -= test == 0 ? 1 : 0;
            blanks();
            if (at >= s.length() || s.charAt(at) != ':') {
                throw odd();
            }
            at++;
            idle += test != 0 ? 1 : 0;
            long no = set();
            idle -= test != 0 ? 1 : 0;
            return test != 0 ? yes : no;
        }
        return test;
    }

    private long level(int level) {
        if (level == LEVELS.length) {
            return single();
        }
        long left = level(level + 1);
        while (true) {
            blanks();
            String op = null;
            for (String one : LEVELS[level]) {
                if (s.startsWith(one, at) && !longer(one)) {
                    op = one;
                    break;
                }
            }
            if (op == null) {
                return left;
            }
            at += op.length();
            boolean known = op.equals("||") && left != 0 || op.equals("&&") && left == 0;
            idle += known ? 1 : 0;
            long right = level(level + 1);
            idle -= known ? 1 : 0;
            left = work(op, left, right);
        }
    }

    /** Whether the sign found is the start of another one. */
    private boolean longer(String op) {
        char next = at + op.length() < s.length() ? s.charAt(at + op.length()) : ' ';
        return switch (op) {
            case "|" -> next == '|' || next == '=';
            case "&" -> next == '&' || next == '=';
            case "<", ">" -> next == s.charAt(at) || next == '=';
            case "^", "+", "-", "*", "/", "%", "<<", ">>" -> next == '=';
            default -> false;
        };
    }

    private long work(String op, long a, long b) {
        return switch (op) {
            case "||" -> a != 0 || b != 0 ? 1 : 0;
            case "&&" -> a != 0 && b != 0 ? 1 : 0;
            case "|" -> a | b;
            case "^" -> a ^ b;
            case "&" -> a & b;
            case "==" -> a == b ? 1 : 0;
            case "!=" -> a != b ? 1 : 0;
            case "<=" -> a <= b ? 1 : 0;
            case ">=" -> a >= b ? 1 : 0;
            case "<" -> a < b ? 1 : 0;
            case ">" -> a > b ? 1 : 0;
            case "<<" -> a << b;
            case ">>" -> a >> b;
            case "+" -> a + b;
            case "-" -> a - b;
            case "*" -> a * b;
            default -> {
                if (b == 0) {
                    if (idle > 0) {
                        yield 0;
                    }
                    throw new Reader.Odd("arithmetic expression: division by zero: \"" + s + "\"");
                }
                yield op.equals("/") ? a / b : a % b;
            }
        };
    }

    private long single() {
        blanks();
        if (at >= s.length()) {
            throw odd();
        }
        char c = s.charAt(at);
        if (c == '(') {
            at++;
            long value = set();
            blanks();
            if (at >= s.length() || s.charAt(at) != ')') {
                throw odd();
            }
            at++;
            return value;
        }
        if ("+-!~".indexOf(c) >= 0) {
            at++;
            long value = single();
            return switch (c) {
                case '-' -> -value;
                case '!' -> value == 0 ? 1 : 0;
                case '~' -> ~value;
                default -> value;
            };
        }
        int from = at;
        while (at < s.length() && (s.charAt(at) == '_' || Character.isLetterOrDigit(s.charAt(at)))) {
            at++;
        }
        String word = s.substring(from, at);
        if (word.isEmpty()) {
            throw odd();
        }
        return Character.isDigit(c) ? parse(word) : number(word);
    }

    private long number(String name) {
        String value = values.get(name);
        return value == null || value.isBlank() ? 0 : parse(value.strip());
    }

    private long parse(String text) {
        try {
            boolean minus = text.startsWith("-");
            String digits = minus || text.startsWith("+") ? text.substring(1) : text;
            long value = digits.startsWith("0x") || digits.startsWith("0X") ? Long.parseUnsignedLong(digits.substring(2), 16)
                    : digits.length() > 1 && digits.startsWith("0") ? Long.parseLong(digits, 8) : Long.parseLong(digits);
            return minus ? -value : value;
        } catch (NumberFormatException e) {
            throw new Reader.Odd("Illegal number: " + text);
        }
    }
}
