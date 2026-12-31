package com.kubo.here.sh;

import java.io.IOException;
import java.util.List;

/** {@code printf}: a text with holes, used again as long as there are words to fill them. */
public final class Printf {

    private final String format;
    private final List<String> args;
    private final StringBuilder out = new StringBuilder();
    private int next;
    private boolean ends;
    private String wrong;

    private Printf(String format, List<String> args) {
        this.format = format;
        this.args = args;
    }

    static int run(Shell shell, List<String> given) throws IOException {
        List<String> args = !given.isEmpty() && given.get(0).equals("--") ? given.subList(1, given.size()) : given;
        if (args.isEmpty()) {
            shell.complain("1: printf: usage: printf format [arg ...]");
            return 2;
        }
        Printf printf = new Printf(args.get(0), args.subList(1, args.size()));
        printf.all();
        Builtins.say(shell, printf.out.toString());
        if (printf.wrong != null) {
            shell.complain("1: printf: " + printf.wrong);
            return 1;
        }
        return 0;
    }

    private void all() {
        do {
            int before = next;
            once();
            if (next == before) {
                return;
            }
        } while (!ends && next < args.size());
    }

    private String arg() {
        return next < args.size() ? args.get(next++) : null;
    }

    private void once() {
        int i = 0;
        while (i < format.length() && !ends) {
            char c = format.charAt(i);
            if (c == '\\') {
                i = escape(format, i, out, false);
                continue;
            }
            if (c != '%') {
                out.append(c);
                i++;
                continue;
            }
            if (i + 1 < format.length() && format.charAt(i + 1) == '%') {
                out.append('%');
                i += 2;
                continue;
            }
            int j = i + 1;
            StringBuilder flags = new StringBuilder();
            while (j < format.length() && "-+ 0#".indexOf(format.charAt(j)) >= 0) {
                flags.append(format.charAt(j++));
            }
            int width = 0;
            if (j < format.length() && format.charAt(j) == '*') {
                width = (int) number(arg());
                if (width < 0) {
                    flags.append('-');
                    width = -width;
                }
                j++;
            }
            while (j < format.length() && Character.isDigit(format.charAt(j))) {
                width = width * 10 + format.charAt(j++) - '0';
            }
            int precision = -1;
            if (j < format.length() && format.charAt(j) == '.') {
                precision = 0;
                j++;
                if (j < format.length() && format.charAt(j) == '*') {
                    precision = (int) number(arg());
                    j++;
                }
                while (j < format.length() && Character.isDigit(format.charAt(j))) {
                    precision = precision * 10 + format.charAt(j++) - '0';
                }
            }
            while (j < format.length() && "hlLqjzt".indexOf(format.charAt(j)) >= 0) {
                j++;
            }
            if (j >= format.length()) {
                wrong = format.substring(i) + ": invalid directive";
                return;
            }
            put(new Format.Spec(flags.toString(), width, precision, format.charAt(j)));
            i = j + 1;
        }
    }

    private void put(Format.Spec spec) {
        String arg = arg();
        switch (spec.kind()) {
            case 's' -> out.append(Format.text(spec, arg == null ? "" : arg));
            case 'c' -> out.append(Format.text(spec, arg == null || arg.isEmpty() ? "" : arg.substring(0, 1)));
            case 'b' -> {
                StringBuilder said = new StringBuilder();
                String text = arg == null ? "" : arg;
                int i = 0;
                while (i < text.length() && !ends) {
                    if (text.charAt(i) == '\\') {
                        i = escape(text, i, said, true);
                    } else {
                        said.append(text.charAt(i++));
                    }
                }
                out.append(Format.text(spec, said.toString()));
            }
            case 'd', 'i', 'u', 'o', 'x', 'X' -> out.append(Format.whole(spec, number(arg)));
            case 'f', 'F', 'e', 'E', 'g', 'G' -> {
                if (arg != null && !arg.isEmpty() && !Format.numeric(arg)) {
                    wrong = arg + ": not completely converted";
                }
                out.append(Format.real(spec, arg == null ? 0 : Format.number(arg)));
            }
            default -> {
                wrong = "%" + spec.kind() + ": invalid directive";
                ends = true;
            }
        }
    }

    private long number(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        if (text.charAt(0) == '\'' || text.charAt(0) == '"') {
            return text.length() > 1 ? text.charAt(1) : 0;
        }
        String said = text.strip();
        boolean minus = said.startsWith("-");
        String digits = minus || said.startsWith("+") ? said.substring(1) : said;
        try {
            long value = digits.startsWith("0x") || digits.startsWith("0X") ? Long.parseUnsignedLong(digits.substring(2), 16)
                    : digits.length() > 1 && digits.startsWith("0") ? Long.parseUnsignedLong(digits, 8) : Long.parseUnsignedLong(digits);
            return minus ? -value : value;
        } catch (NumberFormatException e) {
            wrong = text + ": expected numeric value";
            int end = 0;
            while (end < digits.length() && Character.isDigit(digits.charAt(end))) {
                end++;
            }
            return end == 0 || end > 18 ? 0 : Long.parseLong(digits.substring(0, end)) * (minus ? -1 : 1);
        }
    }

    /** What a backslash and what follows it stand for; gives where the text goes on. */
    private int escape(String text, int i, StringBuilder to, boolean inside) {
        if (i + 1 >= text.length()) {
            to.append('\\');
            return i + 1;
        }
        char c = text.charAt(i + 1);
        int j = i + 2;
        switch (c) {
            case 'n' -> to.append('\n');
            case 't' -> to.append('\t');
            case 'r' -> to.append('\r');
            case 'a' -> to.append('\u0007');
            case 'b' -> to.append('\b');
            case 'f' -> to.append('\f');
            case 'v' -> to.append('\u000b');
            case 'e' -> to.append('\u001b');
            case '\\' -> to.append('\\');
            case 'c' -> ends = true;
            case 'x' -> {
                int value = 0;
                int from = j;
                while (j < text.length() && j < from + 2 && Character.digit(text.charAt(j), 16) >= 0) {
                    value = value * 16 + Character.digit(text.charAt(j++), 16);
                }
                to.append(j == from ? "\\x" : String.valueOf((char) value));
            }
            default -> {
                if (c >= '0' && c <= '7') {
                    int value = c - '0';
                    int most = inside && c == '0' ? 3 : 2;
                    for (int many = 0; many < most && j < text.length() && text.charAt(j) >= '0' && text.charAt(j) <= '7'; many++) {
                        value = value * 8 + text.charAt(j++) - '0';
                    }
                    to.append((char) (value & 0xff));
                } else {
                    to.append('\\').append(c);
                }
            }
        }
        return j;
    }
}
