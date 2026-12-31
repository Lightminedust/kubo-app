package com.kubo.here.sh;

import java.io.IOException;
import java.util.List;

/** {@code test} and {@code [ ]}: whether something is so. */
final class Test {

    private static final class Odd extends RuntimeException {
        Odd(String said) {
            super(said, null, false, false);
        }
    }

    private final Shell shell;
    private final List<String> args;
    private int at;

    private Test(Shell shell, List<String> args) {
        this.shell = shell;
        this.args = args;
    }

    static int run(Shell shell, String name, List<String> given) {
        List<String> args = given;
        if (name.equals("[")) {
            if (given.isEmpty() || !given.get(given.size() - 1).equals("]")) {
                shell.complain("1: [: missing ]");
                return 2;
            }
            args = given.subList(0, given.size() - 1);
        }
        if (args.isEmpty()) {
            return 1;
        }
        try {
            Test test = new Test(shell, args);
            boolean so = test.or();
            if (test.at < args.size()) {
                throw new Odd(args.get(test.at) + ": unexpected operator");
            }
            return so ? 0 : 1;
        } catch (Odd odd) {
            shell.complain("1: " + name + ": " + odd.getMessage());
            return 2;
        }
    }

    private boolean or() {
        boolean so = and();
        while (at < args.size() && args.get(at).equals("-o")) {
            at++;
            so |= and();
        }
        return so;
    }

    private boolean and() {
        boolean so = not();
        while (at < args.size() && args.get(at).equals("-a")) {
            at++;
            so &= not();
        }
        return so;
    }

    private boolean not() {
        int left = args.size() - at;
        if (left == 0) {
            throw new Odd("argument expected");
        }
        String first = args.get(at);
        // With three words the one in the middle says what is asked, whatever the others look like.
        if (left >= 3 && two(args.get(at + 1))) {
            at += 3;
            return compare(first, args.get(at - 2), args.get(at - 1));
        }
        if (first.equals("!") && left > 1) {
            at++;
            return !not();
        }
        if (first.equals("(") && left > 2) {
            at++;
            boolean so = or();
            if (at >= args.size() || !args.get(at).equals(")")) {
                throw new Odd("closing paren expected");
            }
            at++;
            return so;
        }
        if (left > 1 && first.length() == 2 && first.charAt(0) == '-' && "bcdefghkLnprsStuwxzOGN".indexOf(first.charAt(1)) >= 0
                && !(left > 2 && (args.get(at + 1).equals("-a") || args.get(at + 1).equals("-o")))) {
            at += 2;
            return one(first.charAt(1), args.get(at - 1));
        }
        at++;
        return !first.isEmpty();
    }

    private static boolean two(String sign) {
        return switch (sign) {
            case "=", "==", "!=", "<", ">", "-eq", "-ne", "-gt", "-ge", "-lt", "-le", "-nt", "-ot", "-ef" -> true;
            default -> false;
        };
    }

    private boolean compare(String a, String sign, String b) {
        return switch (sign) {
            case "=", "==" -> a.equals(b);
            case "!=" -> !a.equals(b);
            case "<" -> a.compareTo(b) < 0;
            case ">" -> a.compareTo(b) > 0;
            case "-eq" -> number(a) == number(b);
            case "-ne" -> number(a) != number(b);
            case "-gt" -> number(a) > number(b);
            case "-ge" -> number(a) >= number(b);
            case "-lt" -> number(a) < number(b);
            case "-le" -> number(a) <= number(b);
            case "-ef" -> same(a, b);
            default -> {
                Facts first = facts(a, true);
                Facts second = facts(b, true);
                boolean newer = sign.equals("-nt");
                yield newer ? first != null && (second == null || first.modified() > second.modified())
                        : second != null && (first == null || first.modified() < second.modified());
            }
        };
    }

    private boolean same(String a, String b) {
        try {
            Disk disk = shell.world().disk();
            return facts(a, true) != null && facts(b, true) != null && disk.real(shell.whole(a), false).equals(disk.real(shell.whole(b), false));
        } catch (IOException gone) {
            return false;
        }
    }

    private static long number(String text) {
        try {
            return Long.parseLong(text.strip().replaceFirst("^\\+", ""));
        } catch (NumberFormatException e) {
            throw new Odd("Illegal number: " + text);
        }
    }

    private Facts facts(String path, boolean follow) {
        return path.isEmpty() ? null : shell.world().disk().facts(shell.whole(path), follow);
    }

    private boolean one(char sign, String text) {
        switch (sign) {
            case 'n':
                return !text.isEmpty();
            case 'z':
                return text.isEmpty();
            case 't':
                return false;
            case 'r':
                return !text.isEmpty() && shell.world().disk().readable(shell.whole(text));
            case 'w':
                return !text.isEmpty() && shell.world().disk().writable(shell.whole(text));
            case 'x':
                return !text.isEmpty() && shell.world().disk().executable(shell.whole(text));
            default:
        }
        Facts facts = facts(text, sign != 'L' && sign != 'h');
        if (facts == null) {
            return false;
        }
        return switch (sign) {
            case 'e' -> true;
            case 'f' -> facts.kind() == 'f';
            case 'd' -> facts.kind() == 'd';
            case 'L', 'h' -> facts.kind() == 'l';
            case 's' -> facts.size() > 0 || facts.kind() == 'd';
            case 'S' -> facts.kind() == 's';
            case 'p' -> facts.kind() == 'p';
            case 'c' -> facts.kind() == 'c';
            case 'b' -> facts.kind() == 'b';
            case 'u' -> (facts.mode() & 04000) != 0;
            case 'g' -> (facts.mode() & 02000) != 0;
            case 'k' -> (facts.mode() & 01000) != 0;
            default -> true;
        };
    }
}
