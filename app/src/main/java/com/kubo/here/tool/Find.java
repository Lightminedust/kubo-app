package com.kubo.here.tool;

import com.kubo.here.sh.Bytes;
import com.kubo.here.sh.Call;
import com.kubo.here.sh.Disk;
import com.kubo.here.sh.Facts;
import com.kubo.here.sh.Patterns;

import java.io.IOException;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

/** {@code find}. */
final class Find {

    private static final class Odd extends RuntimeException {
        private static final long serialVersionUID = 1L;

        Odd(String said) {
            super(said, null, false, false);
        }
    }

    private static final class Quit extends RuntimeException {
        private static final long serialVersionUID = 1L;

        Quit() {
            super(null, null, false, false);
        }
    }

    /** A file that was come to. */
    private static final class Seen {
        private final String path;
        private final String real;
        private final String start;
        private final int depth;
        private final Facts facts;
        private boolean pruned;

        private Seen(String path, String real, String start, int depth, Facts facts) {
            this.path = path;
            this.real = real;
            this.start = start;
            this.depth = depth;
            this.facts = facts;
        }

        private String name() {
            String plain = path.length() > 1 ? path.replaceAll("(?<=.)/+$", "") : path;
            return plain.equals("/") ? plain : plain.substring(plain.lastIndexOf('/') + 1);
        }
    }

    @FunctionalInterface
    private interface Test {
        boolean of(Seen file) throws IOException;
    }

    private final Call call;
    private final List<String> words;
    private int at;
    private boolean follows;
    private boolean followsStart;
    private int most = Integer.MAX_VALUE;
    private int least;
    private boolean insideFirst;
    private boolean oneDisk;
    private boolean acts;
    private int status;
    private final List<Runnable> last = new ArrayList<>();

    private Find(Call call) {
        this.call = call;
        this.words = call.args();
    }

    static int run(Call call) throws IOException {
        Find find = new Find(call);
        try {
            return find.all();
        } catch (Odd odd) {
            return call.fail(odd.getMessage());
        }
    }

    private int all() throws IOException {
        while (at < words.size() && (words.get(at).equals("-L") || words.get(at).equals("-H") || words.get(at).equals("-P"))) {
            follows = words.get(at).equals("-L");
            followsStart = !words.get(at).equals("-P");
            at++;
        }
        List<String> starts = new ArrayList<>();
        while (at < words.size() && !words.get(at).startsWith("-") && !words.get(at).equals("!") && !words.get(at).equals("(")) {
            starts.add(words.get(at++));
        }
        Test test = at < words.size() ? either() : file -> true;
        if (at < words.size()) {
            throw new Odd("paths must precede expression: `" + words.get(at) + "'");
        }
        Test whole = acts ? test : file -> {
            if (test.of(file)) {
                call.line(file.path);
            }
            return true;
        };
        try {
            for (String start : starts.isEmpty() ? List.of(".") : starts) {
                String real = call.path(start);
                Facts facts;
                try {
                    facts = look(real, followsStart);
                } catch (IOException e) {
                    status = call.fail("'" + start + "': " + Disk.why(e));
                    continue;
                }
                walk(new Seen(start, real, start, 0, facts), whole, facts.device());
            }
        } catch (Quit done) {
            // Asked by the search itself.
        }
        last.forEach(Runnable::run);
        return status;
    }

    private Facts look(String real, boolean follow) throws IOException {
        if (follow) {
            Facts facts = call.disk().facts(real, true);
            if (facts != null) {
                return facts;
            }
        }
        return call.disk().look(real, false);
    }

    private void walk(Seen file, Test test, long disk) throws IOException {
        call.check();
        boolean shown = file.depth >= least;
        if (!insideFirst && shown) {
            test.of(file);
        }
        if (file.facts.folder() && !file.pruned && file.depth < most && !(oneDisk && file.depth > 0 && file.facts.device() != disk)) {
            Map<String, Facts> inside = null;
            try {
                inside = new TreeMap<>(call.disk().entries(file.real));
            } catch (IOException e) {
                status = call.fail("'" + file.path + "': " + Disk.why(e));
            }
            if (inside != null) {
                for (Map.Entry<String, Facts> one : inside.entrySet()) {
                    String real = file.real.equals("/") ? "/" + one.getKey() : file.real + "/" + one.getKey();
                    Facts facts = one.getValue();
                    if (follows && facts.kind() == 'l') {
                        Facts to = call.disk().facts(real, true);
                        facts = to == null ? facts : to;
                    }
                    walk(new Seen(file.path.endsWith("/") ? file.path + one.getKey() : file.path + "/" + one.getKey(), real, file.start,
                            file.depth + 1, facts), test, disk);
                }
            }
        }
        if (insideFirst && shown) {
            test.of(file);
        }
    }

    // What is looked for

    private Test either() {
        Test left = both();
        while (at < words.size() && (words.get(at).equals("-o") || words.get(at).equals("-or"))) {
            at++;
            Test a = left;
            Test b = both();
            left = file -> a.of(file) || b.of(file);
        }
        while (at < words.size() && words.get(at).equals(",")) {
            at++;
            Test a = left;
            Test b = both();
            left = file -> {
                a.of(file);
                return b.of(file);
            };
        }
        return left;
    }

    private Test both() {
        Test left = one();
        while (at < words.size() && !words.get(at).equals("-o") && !words.get(at).equals("-or") && !words.get(at).equals(")")
                && !words.get(at).equals(",")) {
            if (words.get(at).equals("-a") || words.get(at).equals("-and")) {
                at++;
            }
            Test a = left;
            Test b = one();
            left = file -> a.of(file) && b.of(file);
        }
        return left;
    }

    private String value(String of) {
        if (at >= words.size()) {
            throw new Odd("missing argument to `" + of + "'");
        }
        return words.get(at++);
    }

    /** {@code 5}, {@code +5} or {@code -5}. */
    private static boolean many(String asked, long value) {
        long number = Long.parseLong(asked.startsWith("+") || asked.startsWith("-") ? asked.substring(1) : asked);
        return asked.startsWith("+") ? value > number : asked.startsWith("-") ? value < number : value == number;
    }

    private Test one() {
        if (at >= words.size()) {
            throw new Odd("expected an expression");
        }
        String word = words.get(at++);
        long now = System.currentTimeMillis();
        switch (word) {
            case "!", "-not":
                Test not = one();
                return file -> !not.of(file);
            case "(":
                Test inside = either();
                if (at >= words.size() || !words.get(at).equals(")")) {
                    throw new Odd("invalid expression; you have used a '(' and there is no ')'");
                }
                at++;
                return inside;
            case "-true":
                return file -> true;
            case "-false":
                return file -> false;
            case "-name", "-iname":
                String name = value(word);
                return word.equals("-name") ? file -> Patterns.matches(name, file.name()) : file -> Patterns.matchesAnyCase(name, file.name());
            case "-path", "-wholename", "-ipath":
                String path = value(word);
                return word.equals("-ipath") ? file -> Patterns.matchesAnyCase(path, file.path) : file -> Patterns.matches(path, file.path);
            case "-regex", "-iregex":
                Pattern regex = Regex.of(value(word), Regex.Kind.BASIC, word.equals("-iregex"));
                return file -> regex.matcher(file.path).matches();
            case "-lname":
                String to = value(word);
                return file -> file.facts.kind() == 'l' && Patterns.matches(to, file.facts.target());
            case "-type":
                String kinds = value(word);
                return file -> kinds.indexOf(file.facts.kind()) >= 0;
            case "-xtype":
                String real = value(word);
                return file -> {
                    Facts facts = call.disk().facts(file.real, true);
                    return real.indexOf(facts == null ? 'l' : facts.kind()) >= 0;
                };
            case "-maxdepth":
                most = Integer.parseInt(value(word));
                return file -> true;
            case "-mindepth":
                least = Integer.parseInt(value(word));
                return file -> true;
            case "-depth", "-d":
                insideFirst = true;
                return file -> true;
            case "-xdev", "-mount":
                oneDisk = true;
                return file -> true;
            case "-follow":
                follows = true;
                return file -> true;
            case "-noleaf", "-ignore_readdir_race", "-warn", "-nowarn":
                return file -> true;
            case "-size":
                String size = value(word);
                char unit = Character.isDigit(size.charAt(size.length() - 1)) ? 'b' : size.charAt(size.length() - 1);
                String number = Character.isDigit(size.charAt(size.length() - 1)) ? size : size.substring(0, size.length() - 1);
                long by = switch (unit) {
                    case 'c' -> 1L;
                    case 'w' -> 2L;
                    case 'k' -> 1024L;
                    case 'M' -> 1024L * 1024;
                    case 'G' -> 1024L * 1024 * 1024;
                    default -> 512L;
                };
                return file -> many(number, (file.facts.size() + by - 1) / by);
            case "-empty":
                return file -> file.facts.folder() ? call.disk().entries(file.real).isEmpty() : file.facts.file() && file.facts.size() == 0;
            case "-mtime", "-atime", "-ctime":
                String days = value(word);
                return file -> many(days, Math.floorDiv(now - time(file.facts, word.charAt(1)) / 1_000_000L, 86_400_000L));
            case "-mmin", "-amin", "-cmin":
                String minutes = value(word);
                return file -> many(minutes, Math.floorDiv(now - time(file.facts, word.charAt(1)) / 1_000_000L, 60_000L));
            case "-user", "-group":
                String who = value(word);
                return word.equals("-user") ? file -> file.facts.owner().equals(who) || String.valueOf(file.facts.user()).equals(who)
                        : file -> file.facts.groupName().equals(who) || String.valueOf(file.facts.group()).equals(who);
            case "-nouser", "-nogroup":
                return file -> file.facts.owner().equals("?");
            case "-perm":
                String rights = value(word);
                char sign = rights.charAt(0);
                int mode = Rights.of(sign == '-' || sign == '/' ? rights.substring(1) : rights, 0, false);
                return sign == '-' ? file -> (file.facts.mode() & mode) == mode : sign == '/' ? file -> mode == 0 || (file.facts.mode() & mode) != 0
                        : file -> file.facts.mode() == mode;
            case "-readable":
                return file -> call.disk().readable(file.real);
            case "-writable":
                return file -> call.disk().writable(file.real);
            case "-executable":
                return file -> call.disk().executable(file.real);
            case "-links":
                String links = value(word);
                return file -> many(links, file.facts.links());
            case "-inum":
                String inode = value(word);
                return file -> many(inode, file.facts.inode());
            case "-samefile":
                String same = value(word);
                Facts first = call.disk().facts(call.path(same), true);
                return file -> first != null && first.inode() == file.facts.inode() && first.device() == file.facts.device();
            case "-prune":
                return file -> {
                    file.pruned = true;
                    return true;
                };
            case "-quit":
                acts = true;
                return file -> {
                    throw new Quit();
                };
            case "-print", "-print0":
                acts = true;
                String end = word.equals("-print") ? "\n" : "\0";
                return file -> {
                    call.say(file.path + end);
                    return true;
                };
            case "-printf":
                acts = true;
                String how = value(word);
                return file -> {
                    call.say(told(how, file));
                    return true;
                };
            case "-delete":
                acts = true;
                insideFirst = true;
                return file -> {
                    String why = Moves.kept(call.disk(), file.real);
                    if (why == null) {
                        int done = Moves.rm(call.with(List.of("-f", "-d", "--", file.path)));
                        status |= done;
                        return done == 0;
                    }
                    status = call.fail("cannot delete '" + file.path + "': " + why);
                    return false;
                };
            case "-exec", "-execdir", "-ok":
                acts = true;
                return exec(word);
            default:
                if (word.startsWith("-newer")) {
                    return newer(word);
                }
                throw new Odd(word.startsWith("-") ? "unknown predicate `" + word + "'" : "paths must precede expression: `" + word + "'");
        }
    }

    private static long time(Facts facts, char kind) {
        return kind == 'a' ? facts.accessed() : kind == 'c' ? facts.changed() : kind == 'B' ? facts.born() : facts.modified();
    }

    private Test newer(String word) {
        String kinds = word.length() == 8 ? word.substring(6) : "mm";
        String said = value(word);
        long than;
        if (kinds.charAt(1) == 't') {
            Dates.When when = Dates.read(said, ZoneId.systemDefault());
            if (when == null) {
                throw new Odd("I cannot figure out how to interpret '" + said + "' as a date or time");
            }
            than = when.seconds() * 1_000_000_000L + when.nanos();
        } else {
            Facts other = call.disk().facts(call.path(said), true);
            if (other == null) {
                throw new Odd("'" + said + "': No such file or directory");
            }
            than = time(other, kinds.charAt(1));
        }
        return file -> time(file.facts, kinds.charAt(0)) > than;
    }

    private Test exec(String word) {
        List<String> command = new ArrayList<>();
        while (at < words.size() && !words.get(at).equals(";") && !(words.get(at).equals("+") && !command.isEmpty()
                && command.get(command.size() - 1).equals("{}"))) {
            command.add(words.get(at++));
        }
        if (at >= words.size() || command.isEmpty()) {
            throw new Odd("missing argument to `" + word + "'");
        }
        boolean together = words.get(at++).equals("+");
        if (!together) {
            return file -> {
                List<String> now = new ArrayList<>();
                for (String one : command) {
                    now.add(one.replace("{}", file.path));
                }
                return call.other(now) == 0;
            };
        }
        command.remove(command.size() - 1);
        List<String> found = new ArrayList<>();
        Runnable flush = () -> {
            if (!found.isEmpty()) {
                List<String> now = new ArrayList<>(command);
                now.addAll(found);
                found.clear();
                try {
                    status |= call.other(now) == 0 ? 0 : 1;
                } catch (IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
            }
        };
        last.add(flush);
        return file -> {
            found.add(file.path);
            if (found.size() >= 1000) {
                flush.run();
            }
            return true;
        };
    }

    private String told(String how, Seen file) {
        StringBuilder out = new StringBuilder();
        Facts facts = file.facts;
        for (int i = 0; i < how.length(); i++) {
            char c = how.charAt(i);
            if (c == '\\' && i + 1 < how.length()) {
                char next = how.charAt(++i);
                if (next >= '0' && next <= '7') {
                    int value = 0;
                    int from = i;
                    while (i < how.length() && i < from + 3 && how.charAt(i) >= '0' && how.charAt(i) <= '7') {
                        value = value * 8 + how.charAt(i++) - '0';
                    }
                    i--;
                    out.append((char) (value & 0xff));
                } else {
                    out.append(switch (next) {
                        case 'n' -> "\n";
                        case 't' -> "\t";
                        case 'r' -> "\r";
                        case 'a' -> "\u0007";
                        case 'c' -> "";
                        default -> String.valueOf(next);
                    });
                }
                continue;
            }
            if (c != '%' || i + 1 >= how.length()) {
                out.append(c);
                continue;
            }
            int from = ++i;
            while (i < how.length() - 1 && "-0123456789.".indexOf(how.charAt(i)) >= 0) {
                i++;
            }
            String width = how.substring(from, i);
            char kind = how.charAt(i);
            String said = switch (kind) {
                case 'p' -> file.path;
                case 'f' -> file.name();
                case 'h' -> file.path.lastIndexOf('/') < 0 ? "." : file.path.substring(0, file.path.lastIndexOf('/'));
                case 'P' -> file.path.length() <= file.start.length() ? "" : file.path.substring(file.start.length()).replaceFirst("^/", "");
                case 'H' -> file.start;
                case 's' -> String.valueOf(facts.size());
                case 'k' -> String.valueOf((facts.size() + 1023) / 1024);
                case 'b' -> String.valueOf((facts.size() + 4095) / 4096 * 8);
                case 'd' -> String.valueOf(file.depth);
                case 'D' -> String.valueOf(facts.device());
                case 'i' -> String.valueOf(facts.inode());
                case 'n' -> String.valueOf(facts.links());
                case 'l' -> facts.kind() == 'l' ? facts.target() : "";
                case 'm' -> Integer.toOctalString(facts.mode());
                case 'M' -> facts.letters();
                case 'u' -> facts.owner();
                case 'U' -> String.valueOf(facts.user());
                case 'g' -> facts.groupName();
                case 'G' -> String.valueOf(facts.group());
                case 'y' -> String.valueOf(facts.kind());
                case 'Y' -> {
                    Facts to = facts.kind() == 'l' ? call.disk().facts(file.real, true) : facts;
                    yield to == null ? "N" : String.valueOf(to.kind());
                }
                case 't', 'a', 'c' -> moment(time(facts, kind == 't' ? 'm' : kind), "%a %b %e %H:%M:%S.%N0 %Y");
                case 'T', 'A', 'C', 'B' -> {
                    long at = time(facts, kind == 'T' ? 'm' : Character.toLowerCase(kind) == 'b' ? 'B' : Character.toLowerCase(kind));
                    char part = i + 1 < how.length() ? how.charAt(++i) : '@';
                    yield part == '@' ? Math.floorDiv(at, 1_000_000_000L) + "." + String.format("%09d", Math.floorMod(at, 1_000_000_000L)) + "0"
                            : part == '+' ? moment(at, "%Y-%m-%d+%H:%M:%S.%N0") : part == 'S' ? moment(at, "%S.%N0") : moment(at, "%" + part);
                }
                case '%' -> "%";
                default -> "%" + kind;
            };
            if (!width.isEmpty()) {
                boolean left = width.startsWith("-");
                int wide = Integer.parseInt(width.replaceAll("[^0-9].*$|^-", "").isEmpty() ? "0" : width.replaceAll("^-|\\..*$", ""));
                String blank = " ".repeat(Math.max(0, wide - said.length()));
                said = left ? said + blank : blank + said;
            }
            out.append(said);
        }
        return out.toString();
    }

    private static String moment(long at, String how) {
        return Bytes.in(Dates.format(how, Math.floorDiv(at, 1_000_000_000L), (int) Math.floorMod(at, 1_000_000_000L), ZoneId.systemDefault()));
    }
}
