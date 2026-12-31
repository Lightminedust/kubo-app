package com.kubo.here.sh;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** The commands that are part of the shell itself. */
final class Builtins {

    /** Those that leave behind them what was set for them. */
    static final Set<String> SPECIAL = Set.of(":", ".", "break", "continue", "eval", "exec", "exit", "export", "readonly", "return", "set",
            "shift", "times", "trap", "unset");
    private static final Set<String> OTHERS = Set.of("true", "false", "cd", "pwd", "echo", "printf", "test", "[", "read", "command", "type",
            "umask", "wait", "kill", "local", "getopts", "hash", "ulimit", "alias", "unalias", "jobs", "fg", "bg");

    private Builtins() {
    }

    static boolean has(String name) {
        return SPECIAL.contains(name) || OTHERS.contains(name);
    }

    static int run(Shell shell, String name, List<String> args) throws IOException, InterruptedException {
        switch (name) {
            case ":", "true", "times", "hash", "alias", "unalias", "jobs", "fg", "bg":
                return 0;
            case "false":
                return 1;
            case "break", "continue":
                throw new Shell.Loop(args.isEmpty() ? 1 : number(args.get(0)), name.equals("continue"));
            case "exit":
                throw new Shell.Exit(args.isEmpty() ? shell.status() : number(args.get(0)));
            case "return":
                throw new Shell.Back(args.isEmpty() ? shell.status() : number(args.get(0)));
            case "eval":
                return args.isEmpty() ? 0 : shell.read(String.join(" ", args));
            case ".":
                return source(shell, args);
            case "exec":
                return args.isEmpty() ? 0 : shell.plain(args);
            case "export", "readonly":
                return export(shell, args, name.equals("export"));
            case "unset":
                for (String one : args) {
                    if (one.equals("-f") || one.equals("-v")) {
                        continue;
                    }
                    if (args.get(0).equals("-f")) {
                        shell.forget(one);
                    } else {
                        shell.unset(one);
                    }
                }
                return 0;
            case "local":
                for (String one : args) {
                    int equal = one.indexOf('=');
                    shell.local(equal < 0 ? one : one.substring(0, equal));
                    if (equal >= 0) {
                        shell.set(one.substring(0, equal), one.substring(equal + 1));
                    }
                }
                return 0;
            case "set":
                return set(shell, args);
            case "shift":
                int many = args.isEmpty() ? 1 : number(args.get(0));
                if (many > shell.args().size()) {
                    throw new Shell.Fault("1: shift: can't shift that many");
                }
                shell.args(shell.args().subList(many, shell.args().size()));
                return 0;
            case "trap":
                return trap(shell, args);
            case "cd":
                return cd(shell, args);
            case "pwd":
                line(shell, args.contains("-P") ? shell.world().disk().real(shell.folder(), true) : shell.folder());
                return 0;
            case "echo":
                boolean stays = !args.isEmpty() && args.get(0).equals("-n");
                say(shell, String.join(" ", stays ? args.subList(1, args.size()) : args) + (stays ? "" : "\n"));
                return 0;
            case "printf":
                return Printf.run(shell, args);
            case "test", "[":
                return Test.run(shell, name, args);
            case "read":
                return read(shell, args);
            case "command":
                return command(shell, args);
            case "type":
                int missing = 0;
                for (String one : args) {
                    String where = shell.find(one, true);
                    line(shell, one + (where == null ? ": not found" : where.equals(one) ? " is a shell builtin" : " is " + where));
                    missing = where == null ? 127 : missing;
                }
                return missing;
            case "umask":
                if (args.isEmpty() || args.get(0).equals("-S")) {
                    line(shell, String.format("%04o", shell.mask));
                } else if (args.get(0).matches("[0-7]+")) {
                    shell.mask = Integer.parseInt(args.get(0), 8);
                }
                return 0;
            case "wait":
                return await(shell, args);
            case "kill":
                return Kill.run(shell, args);
            case "getopts":
                return options(shell, args);
            default:
                line(shell, "unlimited");
                return 0;
        }
    }

    private static int number(String text) {
        try {
            return Integer.parseInt(text.strip());
        } catch (NumberFormatException e) {
            throw new Shell.Fault("1: Illegal number: " + text);
        }
    }

    static void say(Shell shell, String text) throws IOException {
        shell.io().out().write(Bytes.raw(text));
    }

    static void line(Shell shell, String text) throws IOException {
        say(shell, text + "\n");
    }

    private static int source(Shell shell, List<String> args) throws IOException {
        if (args.isEmpty()) {
            return 0;
        }
        String script;
        try (InputStream in = args.get(0).equals("/dev/stdin") ? shell.io().in() : shell.world().disk().open(shell.whole(args.get(0)))) {
            script = Bytes.of(Call.all(in));
        } catch (IOException e) {
            throw new Shell.Fault("1: .: cannot open " + args.get(0) + ": " + Disk.why(e));
        }
        try {
            return shell.read(script);
        } catch (Shell.Back back) {
            return back.status;
        }
    }

    private static int export(Shell shell, List<String> args, boolean export) throws IOException {
        if (args.isEmpty() || args.get(0).equals("-p")) {
            for (Map.Entry<String, String> one : new TreeMap<>(shell.environment()).entrySet()) {
                line(shell, "export " + one.getKey() + "='" + one.getValue().replace("'", "'\\''") + "'");
            }
            return 0;
        }
        for (String one : args) {
            int equal = one.indexOf('=');
            String name = equal < 0 ? one : one.substring(0, equal);
            if (!Reader.named(name)) {
                throw new Shell.Fault("1: " + (export ? "export: " : "readonly: ") + name + ": bad variable name");
            }
            if (equal >= 0) {
                shell.set(name, one.substring(equal + 1));
            }
            if (export) {
                shell.export(name);
            } else {
                shell.fix(name);
            }
        }
        return 0;
    }

    private static int set(Shell shell, List<String> args) throws IOException {
        int at = 0;
        while (at < args.size()) {
            String one = args.get(at);
            if (one.equals("--")) {
                shell.args(args.subList(at + 1, args.size()));
                return 0;
            }
            if (one.length() < 2 || one.charAt(0) != '-' && one.charAt(0) != '+') {
                shell.args(args.subList(at, args.size()));
                return 0;
            }
            boolean on = one.charAt(0) == '-';
            at++;
            for (char c : one.substring(1).toCharArray()) {
                String option = String.valueOf(c);
                if (c == 'o') {
                    option = at < args.size() ? switch (args.get(at++)) {
                        case "errexit" -> "e";
                        case "nounset" -> "u";
                        case "noglob" -> "f";
                        case "noclobber" -> "C";
                        default -> "";
                    } : "";
                }
                switch (option) {
                    case "e" -> shell.stops = on;
                    case "u" -> shell.strict = on;
                    case "f" -> shell.plain = on;
                    case "C" -> shell.keeps = on;
                    default -> {
                        // What only changes how a script is shown.
                    }
                }
            }
        }
        return 0;
    }

    private static int trap(Shell shell, List<String> given) throws IOException {
        List<String> args = !given.isEmpty() && given.get(0).equals("--") ? given.subList(1, given.size()) : given;
        if (args.isEmpty()) {
            for (Map.Entry<String, String> one : shell.traps().entrySet()) {
                line(shell, "trap -- '" + one.getValue().replace("'", "'\\''") + "' " + one.getKey());
            }
            return 0;
        }
        boolean clears = args.get(0).equals("-") || args.size() == 1 || args.get(0).matches("[0-9]+");
        for (String one : args.get(0).equals("-") || !clears ? args.subList(1, args.size()) : args) {
            String signal = one.equals("0") ? "EXIT" : one.startsWith("SIG") ? one.substring(3) : one;
            if (clears) {
                shell.traps().remove(signal);
            } else {
                shell.traps().put(signal, args.get(0));
            }
        }
        return 0;
    }

    private static int cd(Shell shell, List<String> given) throws IOException {
        List<String> args = new ArrayList<>(given);
        while (!args.isEmpty() && (args.get(0).equals("--") || args.get(0).equals("-P") || args.get(0).equals("-L"))) {
            args.remove(0);
        }
        String to = args.isEmpty() ? shell.get("HOME") : args.get(0);
        boolean back = "-".equals(to);
        if (back) {
            to = shell.get("OLDPWD");
        }
        if (to == null) {
            shell.complain("1: cd: " + (back ? "OLDPWD" : "HOME") + " not set");
            return 2;
        }
        String path = to.isEmpty() ? shell.folder() : shell.whole(to);
        Facts facts = shell.world().disk().facts(path, true);
        if (facts == null || !facts.folder()) {
            shell.complain("1: cd: can't cd to " + to);
            return 2;
        }
        shell.folder(given.contains("-P") ? shell.world().disk().real(path, true) : path);
        if (back) {
            line(shell, path);
        }
        return 0;
    }

    private static int read(Shell shell, List<String> given) throws IOException {
        List<String> names = new ArrayList<>(given);
        boolean raw = false;
        while (!names.isEmpty() && names.get(0).startsWith("-") && names.get(0).length() > 1) {
            String option = names.remove(0);
            raw |= option.contains("r");
            if (option.equals("-p") && !names.isEmpty()) {
                names.remove(0);
            }
        }
        InputStream in = shell.io().in();
        StringBuilder line = new StringBuilder();
        // What a backslash protects is not a separator.
        java.util.BitSet safe = new java.util.BitSet();
        boolean whole = false;
        int c;
        while ((c = in.read()) >= 0) {
            if (c == '\n') {
                whole = true;
                break;
            }
            if (c == '\\' && !raw) {
                c = in.read();
                if (c < 0) {
                    break;
                }
                if (c == '\n') {
                    continue;
                }
                safe.set(line.length());
            }
            if (c != 0) {
                line.append((char) c);
            }
        }
        String ifs = shell.get("IFS");
        ifs = ifs == null ? " \t\n" : ifs;
        int from = 0;
        int end = line.length();
        while (from < end && blank(line, from, ifs, safe)) {
            from++;
        }
        while (end > from && blank(line, end - 1, ifs, safe)) {
            end--;
        }
        for (int i = 0; i < names.size(); i++) {
            if (i == names.size() - 1) {
                // One separator that ends the line and is alone does not count.
                String rest = line.substring(from, end);
                int cut = rest.length() - 1;
                if (cut >= 0 && ifs.indexOf(rest.charAt(cut)) >= 0 && !safe.get(from + cut)) {
                    int before = 0;
                    for (int j = 0; j < cut; j++) {
                        before += ifs.indexOf(rest.charAt(j)) >= 0 && !safe.get(from + j) ? 1 : 0;
                    }
                    rest = before == 0 ? rest.substring(0, cut) : rest;
                }
                shell.set(names.get(i), rest);
                break;
            }
            int to = from;
            while (to < end && (ifs.indexOf(line.charAt(to)) < 0 || safe.get(to))) {
                to++;
            }
            shell.set(names.get(i), line.substring(from, to));
            from = to;
            while (from < end && blank(line, from, ifs, safe)) {
                from++;
            }
            if (from < end && ifs.indexOf(line.charAt(from)) >= 0 && !safe.get(from)) {
                from++;
                while (from < end && blank(line, from, ifs, safe)) {
                    from++;
                }
            }
        }
        return whole ? 0 : 1;
    }

    private static boolean blank(StringBuilder line, int at, String ifs, java.util.BitSet safe) {
        char c = line.charAt(at);
        return (c == ' ' || c == '\t' || c == '\n') && ifs.indexOf(c) >= 0 && !safe.get(at);
    }

    private static int command(Shell shell, List<String> given) throws IOException, InterruptedException {
        List<String> args = new ArrayList<>(given);
        boolean where = false;
        while (!args.isEmpty() && args.get(0).startsWith("-") && args.get(0).length() > 1) {
            String option = args.remove(0);
            where |= option.equals("-v") || option.equals("-V");
            if (option.equals("--")) {
                break;
            }
        }
        if (args.isEmpty()) {
            return 0;
        }
        if (!where) {
            return shell.plain(args);
        }
        int missing = 0;
        for (String one : args) {
            String found = shell.find(one, true);
            if (found == null) {
                missing = 127;
            } else {
                line(shell, found);
            }
        }
        return missing;
    }

    private static int await(Shell shell, List<String> args) {
        int status = 0;
        if (args.isEmpty()) {
            for (Shell.Job job : List.copyOf(shell.jobs())) {
                shell.await(job);
            }
            return 0;
        }
        for (String one : args) {
            status = 127;
            for (Shell.Job job : List.copyOf(shell.jobs())) {
                if (one.equals(String.valueOf(job.number()))) {
                    status = shell.await(job);
                }
            }
        }
        return status;
    }

    private static int options(Shell shell, List<String> args) {
        if (args.size() < 2) {
            return 2;
        }
        String known = args.get(0);
        String name = args.get(1);
        List<String> all = args.size() > 2 ? args.subList(2, args.size()) : shell.args();
        int next = Math.max(1, number(shell.get("OPTIND") == null ? "1" : shell.get("OPTIND")));
        String place = shell.get("_OPTAT");
        int at = place == null || place.isEmpty() ? 1 : number(place);
        String now = next <= all.size() ? all.get(next - 1) : null;
        if (now == null || !now.startsWith("-") || now.equals("-") || now.equals("--")) {
            shell.set(name, "?");
            shell.set("OPTIND", String.valueOf("--".equals(now) ? next + 1 : next));
            return 1;
        }
        char option = now.charAt(at);
        int found = option == ':' ? -1 : known.indexOf(option);
        boolean value = found >= 0 && found + 1 < known.length() && known.charAt(found + 1) == ':';
        shell.unset("OPTARG");
        boolean over = at + 1 >= now.length();
        String told = String.valueOf(option);
        if (found < 0) {
            told = "?";
            if (known.startsWith(":")) {
                shell.set("OPTARG", String.valueOf(option));
            } else {
                shell.complain("Illegal option -" + option);
            }
        } else if (value) {
            if (!over) {
                shell.set("OPTARG", now.substring(at + 1));
            } else if (next < all.size()) {
                shell.set("OPTARG", all.get(next));
                next++;
            } else {
                told = known.startsWith(":") ? ":" : "?";
                shell.set("OPTARG", String.valueOf(option));
            }
            over = true;
        }
        shell.set(name, told);
        shell.set("OPTIND", String.valueOf(over ? next + 1 : next));
        shell.set("_OPTAT", over ? "" : String.valueOf(at + 1));
        return 0;
    }
}
