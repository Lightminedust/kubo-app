package com.kubo.here.tool;

import com.kubo.here.sh.Bytes;
import com.kubo.here.sh.Call;
import com.kubo.here.sh.Disk;
import com.kubo.here.sh.Io;
import com.kubo.here.sh.Run;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** The commands that run other ones. */
final class Running {

    private Running() {
    }

    /** {@code sh}, given a script, a file that holds one, or one to read. */
    static int sh(Call call) throws IOException {
        List<String> args = new ArrayList<>(call.args());
        StringBuilder options = new StringBuilder();
        boolean script = false;
        boolean reads = false;
        while (!args.isEmpty() && (args.get(0).startsWith("-") || args.get(0).startsWith("+")) && args.get(0).length() > 1) {
            String one = args.remove(0);
            if (one.equals("--")) {
                break;
            }
            if (one.startsWith("--")) {
                continue;
            }
            for (char c : one.substring(1).toCharArray()) {
                switch (c) {
                    case 'c' -> script = true;
                    case 's' -> reads = true;
                    case 'o' -> {
                        String named = args.isEmpty() ? "" : args.remove(0);
                        options.append(named.equals("errexit") ? "e" : named.equals("nounset") ? "u" : named.equals("noglob") ? "f" : "");
                    }
                    default -> options.append(c);
                }
            }
        }
        if (script) {
            if (args.isEmpty()) {
                return call.fail("-c requires an argument");
            }
            String said = args.remove(0);
            String named = args.isEmpty() ? call.name() : args.remove(0);
            return call.script(said, named, args, options.toString());
        }
        if (reads || args.isEmpty()) {
            return call.script(Bytes.of(call.in().readAllBytes()), call.name(), args, options.toString());
        }
        String file = args.remove(0);
        String said;
        try {
            said = Bytes.of(call.all(file));
        } catch (IOException e) {
            call.complain("0: cannot open " + file + ": " + Disk.why(e));
            return 2;
        }
        return call.script(said.replace("\r\n", "\n"), file, args, options.toString());
    }

    static int xargs(Call call) throws IOException {
        Options options = Options.of(call, "+0rtpxn:I:P:d:L:s:a:E:i::", "null>0", "no-run-if-empty>r", "max-args>n", "max-procs>P", "delimiter>d", "max-lines>L",
                "replace=?", "arg-file>a", "verbose>t");
        if (options.wrong() != null) {
            return call.fail(options.wrong());
        }
        String said = Bytes.of(call.all(options.get("a") == null ? "-" : options.get("a")));
        String mark = options.get("I") != null ? options.get("I") : options.has("i") ? "{}" : null;
        List<String> words;
        if (options.has("0") || options.get("d") != null) {
            char sign = options.has("0") ? '\0' : AwkReader.escapes(options.get("d")).charAt(0);
            words = new ArrayList<>(List.of(said.split(java.util.regex.Pattern.quote(String.valueOf(sign)), -1)));
            if (words.get(words.size() - 1).isEmpty()) {
                words.remove(words.size() - 1);
            }
        } else if (mark != null || options.get("L") != null) {
            words = new ArrayList<>();
            for (String line : said.split("\n")) {
                if (!line.isBlank()) {
                    words.add(line.strip());
                }
            }
        } else {
            words = words(said);
        }
        List<String> command = options.rest().isEmpty() ? List.of("echo") : options.rest();
        if (words.isEmpty() && (options.has("r") || mark != null)) {
            return 0;
        }
        int each = mark != null ? 1 : options.get("n") != null ? Integer.parseInt(options.get("n")) : options.get("L") != null ? Integer.parseInt(options.get("L")) : 1000;
        int status = 0;
        for (int i = 0; i == 0 || i < words.size(); i += each) {
            call.check();
            List<String> some = words.subList(Math.min(i, words.size()), Math.min(words.size(), i + each));
            List<String> now = new ArrayList<>();
            if (mark != null) {
                for (String one : command) {
                    now.add(one.replace(mark, some.isEmpty() ? "" : some.get(0)));
                }
            } else {
                now.addAll(command);
                for (String one : some) {
                    if (options.get("L") != null) {
                        now.addAll(words(one));
                    } else {
                        now.add(one);
                    }
                }
            }
            int end = call.other(now, new Io(InputStream.nullInputStream(), call.io().out(), call.io().err()));
            if (end == 126 || end == 127) {
                return end;
            }
            if (end == 255) {
                return 124;
            }
            status = end == 0 ? status : 123;
        }
        return status;
    }

    /** Words as xargs parts them: blanks and lines, quotes, backslashes. */
    private static List<String> words(String said) {
        List<String> words = new ArrayList<>();
        StringBuilder now = null;
        int i = 0;
        while (i < said.length()) {
            char c = said.charAt(i++);
            if (c == ' ' || c == '\t' || c == '\n') {
                if (now != null) {
                    words.add(now.toString());
                    now = null;
                }
                continue;
            }
            now = now == null ? new StringBuilder() : now;
            if (c == '\'' || c == '"') {
                int end = said.indexOf(c, i);
                end = end < 0 ? said.length() : end;
                now.append(said, i, end);
                i = Math.min(said.length(), end + 1);
            } else if (c == '\\' && i < said.length()) {
                now.append(said.charAt(i++));
            } else {
                now.append(c);
            }
        }
        if (now != null) {
            words.add(now.toString());
        }
        return words;
    }

    /** {@code 5}, {@code 1.5s}, {@code 2m}, {@code 1h}: in milliseconds. */
    static long duration(String said) {
        java.util.regex.Matcher parts = java.util.regex.Pattern.compile("(\\d*\\.?\\d+|\\d+\\.)([smhd]?)").matcher(said);
        if (!parts.matches()) {
            throw new Regex.Odd("invalid time interval '" + said + "'");
        }
        double many = Double.parseDouble(parts.group(1));
        return (long) (many * 1000 * switch (parts.group(2)) {
            case "m" -> 60;
            case "h" -> 3600;
            case "d" -> 86400;
            default -> 1;
        });
    }

    static int sleep(Call call) throws InterruptedException {
        long all = 0;
        for (String one : call.args()) {
            all += one.equals("infinity") ? Long.MAX_VALUE / 4 : duration(one);
        }
        Thread.sleep(all);
        return 0;
    }

    static int timeout(Call call) throws IOException, InterruptedException {
        Options options = Options.of(call, "+k:s:v", "kill-after>k", "signal>s", "foreground", "preserve-status", "verbose>v");
        if (options.wrong() != null || options.rest().size() < 2) {
            call.complain(options.wrong() == null ? "missing operand" : options.wrong());
            return 125;
        }
        long most = duration(options.rest().get(0));
        List<String> command = options.rest().subList(1, options.rest().size());
        if (most == 0) {
            return call.other(command);
        }
        Run part = call.run().part();
        Future<Integer> end = part.beside(() -> call.within(part, command));
        try {
            return end.get(most, TimeUnit.MILLISECONDS);
        } catch (TimeoutException late) {
            part.stop();
            try {
                // What it said until then is let through before this goes on.
                end.get(5, TimeUnit.SECONDS);
            } catch (ExecutionException | TimeoutException stopped) {
                // As asked.
            }
            return 124;
        } catch (ExecutionException e) {
            call.check();
            if (e.getCause() instanceof IOException io) {
                throw io;
            }
            if (e.getCause() instanceof RuntimeException odd) {
                throw odd;
            }
            throw new IllegalStateException(e.getCause());
        } finally {
            part.over();
        }
    }

    static int env(Call call) throws IOException {
        List<String> args = new ArrayList<>(call.args());
        Map<String, String> sets = new LinkedHashMap<>();
        boolean bare = false;
        while (!args.isEmpty()) {
            String one = args.get(0);
            if (one.equals("-i") || one.equals("-") || one.equals("--ignore-environment")) {
                bare = true;
            } else if (one.equals("-u") && args.size() > 1) {
                args.remove(0);
                sets.put(args.get(0), null);
            } else if (one.startsWith("--unset=")) {
                sets.put(one.substring(8), null);
            } else if (one.equals("--")) {
                args.remove(0);
                break;
            } else if (one.matches("(?s)[A-Za-z_][A-Za-z0-9_]*=.*")) {
                sets.put(one.substring(0, one.indexOf('=')), one.substring(one.indexOf('=') + 1));
            } else if (!one.startsWith("-")) {
                break;
            }
            args.remove(0);
        }
        if (!args.isEmpty()) {
            return call.other(args, sets, bare);
        }
        Map<String, String> all = bare ? new LinkedHashMap<>() : new java.util.TreeMap<>(call.exported());
        sets.forEach((key, value) -> {
            if (value == null) {
                all.remove(key);
            } else {
                all.put(key, value);
            }
        });
        for (Map.Entry<String, String> one : all.entrySet()) {
            call.line(one.getKey() + "=" + one.getValue());
        }
        return 0;
    }

    static int printenv(Call call) throws IOException {
        if (call.args().isEmpty()) {
            return env(call);
        }
        String value = call.exported().get(call.args().get(0));
        if (value == null) {
            return 1;
        }
        call.line(value);
        return 0;
    }

    /** What it runs goes on when the script that asked for it is over. */
    static int nohup(Call call) throws IOException {
        List<String> args = new ArrayList<>(call.args());
        while (!args.isEmpty() && args.get(0).startsWith("-")) {
            args.remove(0);
        }
        call.loose();
        return args.isEmpty() ? 125 : call.other(args);
    }

    /** {@code nice} and {@code ionice}: what they run is run, at the pace of everything else. */
    static int nice(Call call) throws IOException {
        List<String> args = new ArrayList<>(call.args());
        while (!args.isEmpty() && args.get(0).startsWith("-")) {
            String one = args.remove(0);
            if ((one.equals("-n") || one.equals("-c") || one.equals("--adjustment")) && !args.isEmpty()) {
                args.remove(0);
            }
        }
        if (args.isEmpty()) {
            call.line("0");
            return 0;
        }
        return call.other(args);
    }

    static int which(Call call) throws IOException {
        int status = 0;
        for (String one : call.args()) {
            if (one.startsWith("-")) {
                continue;
            }
            String where = call.find(one);
            if (where == null || !where.startsWith("/")) {
                status = 1;
            } else {
                call.line(where);
            }
        }
        return status;
    }
}
