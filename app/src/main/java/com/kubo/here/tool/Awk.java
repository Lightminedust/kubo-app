package com.kubo.here.tool;

import com.kubo.here.sh.Bytes;
import com.kubo.here.sh.Call;
import com.kubo.here.sh.Disk;
import com.kubo.here.sh.Format;
import com.kubo.here.sh.Io;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** {@code awk}: what its programs work on. {@link AwkReader} makes of their text what is run here. */
final class Awk {

    /** A mistake in a program, or something it does that cannot be done. */
    static final class Odd extends RuntimeException {
        private static final long serialVersionUID = 1L;

        Odd(String said) {
            super(said, null, false, false);
        }
    }

    /** Something that gives a value: a {@code String}, a {@code Double}, an {@link Input}, or {@link #UNSET}. */
    @FunctionalInterface
    interface Expr {
        Object get();
    }

    /** One that can be given a value too. */
    interface Place extends Expr {
        void set(Object value);
    }

    /** Something done; it tells where the program goes on. */
    @FunctionalInterface
    interface Act {
        int run();
    }

    static final int ON = 0;
    static final int BREAK = 1;
    static final int CONTINUE = 2;
    static final int NEXT = 3;
    static final int EXIT = 4;
    static final int RETURN = 5;
    static final int NEXT_FILE = 6;

    /** What came from outside: a number when it looks like one. */
    static final class Input {
        private final String text;
        private byte number;
        private double value;

        Input(String text) {
            this.text = text;
        }

        private boolean number() {
            if (number == 0) {
                number = (byte) (Format.numeric(text) ? 1 : 2);
                value = number == 1 ? Format.number(text) : 0;
            }
            return number == 1;
        }
    }

    static final Object UNSET = new Object();

    /** One rule: when, and what. */
    record Rule(Expr from, Expr to, Act act, boolean[] open) {
    }

    final Call call;
    final List<Object> globals = new ArrayList<>();
    final Map<String, Integer> names = new HashMap<>();
    Object[] frame;
    Object returned = UNSET;
    private int status;
    private boolean leaving;

    private String record = "";
    private boolean whole = true;
    private boolean cut;
    private final List<Object> fields = new ArrayList<>();
    private double seen;
    private double seenHere;

    private Records main;
    private InputStream open;
    private int file;
    private boolean any;
    private final Map<String, Records> readers = new HashMap<>();
    private final Map<String, OutputStream> writers = new LinkedHashMap<>();
    private final Map<String, Pattern> patterns = new HashMap<>();
    private java.util.Random dice = new java.util.Random(0);
    private double seed;

    final int fs;
    final int ofs;
    final int ors;
    final int rs;
    final int nr;
    final int fnr;
    final int filename;
    final int subsep;
    final int rstart;
    final int rlength;
    final int convfmt;
    final int ofmt;
    final int argc;
    final int argv;

    private Awk(Call call) {
        this.call = call;
        fs = slot("FS", " ");
        ofs = slot("OFS", " ");
        ors = slot("ORS", "\n");
        rs = slot("RS", "\n");
        nr = slot("NR", 0d);
        fnr = slot("FNR", 0d);
        filename = slot("FILENAME", UNSET);
        subsep = slot("SUBSEP", "\u001c");
        rstart = slot("RSTART", 0d);
        rlength = slot("RLENGTH", -1d);
        convfmt = slot("CONVFMT", "%.6g");
        ofmt = slot("OFMT", "%.6g");
        argc = slot("ARGC", 0d);
        argv = slot("ARGV", new LinkedHashMap<String, Object>());
        Map<String, Object> told = new LinkedHashMap<>();
        call.exported().forEach((key, value) -> told.put(key, new Input(value)));
        slot("ENVIRON", told);
    }

    private int slot(String name, Object value) {
        int at = slot(name);
        globals.set(at, value);
        return at;
    }

    int slot(String name) {
        return names.computeIfAbsent(name, none -> {
            globals.add(UNSET);
            return globals.size() - 1;
        });
    }

    static int run(Call call) throws IOException {
        Awk awk = new Awk(call);
        List<String> args = new ArrayList<>(call.args());
        StringBuilder program = null;
        while (!args.isEmpty() && args.get(0).startsWith("-") && args.get(0).length() > 1) {
            String one = args.remove(0);
            if (one.equals("--")) {
                break;
            }
            char letter = one.charAt(1);
            if (one.startsWith("--") || "Fvf".indexOf(letter) < 0) {
                call.complain("unknown option " + one + " ignored");
                continue;
            }
            String value = one.length() > 2 ? one.substring(2) : args.isEmpty() ? "" : args.remove(0);
            if (letter == 'F') {
                awk.globals.set(awk.fs, value.equals("t") ? "\t" : AwkReader.escapes(value));
            } else if (letter == 'v') {
                if (!awk.assign(value)) {
                    return awk.stop("invalid variable assignment " + value);
                }
            } else {
                program = (program == null ? new StringBuilder() : program).append(Bytes.of(call.all(value))).append('\n');
            }
        }
        String text = program == null ? args.isEmpty() ? null : args.remove(0) : program.toString();
        if (text == null) {
            return awk.stop("usage: awk [-F fs][-v var=value][prog | -f progfile][file ...]");
        }
        Map<String, Object> given = new LinkedHashMap<>();
        given.put("0", "awk");
        for (int i = 0; i < args.size(); i++) {
            given.put(String.valueOf(i + 1), new Input(args.get(i)));
        }
        awk.globals.set(awk.argv, given);
        awk.globals.set(awk.argc, (double) args.size() + 1);
        try {
            return awk.all(new AwkReader(awk, text));
        } catch (Odd | Regex.Odd odd) {
            awk.close();
            return awk.stop(odd.getMessage());
        } catch (UncheckedIOException e) {
            awk.shut();
            throw e.getCause();
        } catch (StackOverflowError deep) {
            awk.close();
            return awk.stop("program goes too deep");
        }
    }

    private int stop(String why) {
        call.complain(why);
        return 2;
    }

    private boolean assign(String said) {
        int equal = said.indexOf('=');
        if (equal <= 0 || !said.substring(0, equal).matches("[A-Za-z_][A-Za-z0-9_]*")) {
            return false;
        }
        globals.set(slot(said.substring(0, equal)), new Input(AwkReader.escapes(said.substring(equal + 1))));
        return true;
    }

    private int all(AwkReader program) throws IOException {
        for (Act act : program.first) {
            if (act.run() == EXIT) {
                leaving = true;
                break;
            }
        }
        if (!leaving && (!program.rules.isEmpty() || !program.last.isEmpty())) {
            while (!leaving && next()) {
                int goes = ON;
                for (Rule rule : program.rules) {
                    if (applies(rule)) {
                        goes = rule.act().run();
                        if (goes >= NEXT) {
                            break;
                        }
                    }
                }
                if (goes == EXIT) {
                    leaving = true;
                } else if (goes == NEXT_FILE) {
                    skip();
                }
            }
        }
        for (Act act : program.last) {
            if (act.run() == EXIT) {
                break;
            }
        }
        close();
        return status;
    }

    private boolean applies(Rule rule) {
        if (rule.from() == null) {
            return true;
        }
        if (rule.to() == null) {
            return truth(rule.from().get());
        }
        if (!rule.open()[0]) {
            if (!truth(rule.from().get())) {
                return false;
            }
            rule.open()[0] = true;
        }
        if (truth(rule.to().get())) {
            rule.open()[0] = false;
        }
        return true;
    }

    void exit(int with) {
        status = with & 0xff;
    }

    // Values

    static double number(Object value) {
        if (value instanceof Double number) {
            return number;
        }
        if (value instanceof Input input) {
            return input.number() ? input.value : Format.number(input.text);
        }
        return value instanceof String text ? Format.number(text) : scalar(value);
    }

    private static double scalar(Object value) {
        if (value != UNSET) {
            throw new Odd("can't use array in scalar context");
        }
        return 0;
    }

    String text(Object value) {
        return text(value, convfmt);
    }

    String text(Object value, int how) {
        if (value instanceof String text) {
            return text;
        }
        if (value instanceof Input input) {
            return input.text;
        }
        if (value instanceof Double number) {
            double exact = number;
            if (exact == Math.rint(exact) && Math.abs(exact) < 1e18) {
                return Long.toString((long) exact);
            }
            if (exact == Math.rint(exact) && !Double.isInfinite(exact)) {
                return new java.math.BigDecimal(exact).toPlainString();
            }
            return format(text(globals.get(how), how), List.of(value));
        }
        scalar(value);
        return "";
    }

    static boolean truth(Object value) {
        if (value instanceof Double number) {
            return number != 0;
        }
        if (value instanceof Input input) {
            return input.number() ? input.value != 0 : !input.text.isEmpty();
        }
        return value instanceof String text && !text.isEmpty();
    }

    int compare(Object a, Object b) {
        boolean first = a instanceof Double || a == UNSET || a instanceof Input one && one.number();
        boolean second = b instanceof Double || b == UNSET || b instanceof Input two && two.number();
        return first && second ? Double.compare(number(a) + 0.0, number(b) + 0.0) : text(a).compareTo(text(b));
    }

    Pattern pattern(String said) {
        return patterns.computeIfAbsent(said, one -> Regex.of(one, Regex.Kind.AWK, false));
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> array(Object value) {
        if (value instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        throw new Odd("can't use scalar as array");
    }

    // Records and fields

    private void record(String said) {
        record = said;
        whole = true;
        cut = false;
    }

    private void cut() {
        if (!cut) {
            cut = true;
            fields.clear();
            for (String one : split(record, text(globals.get(fs)), text(globals.get(rs)).isEmpty())) {
                fields.add(new Input(one));
            }
        }
    }

    List<String> split(String said, String by, boolean lines) {
        List<String> parts = new ArrayList<>();
        int n = said.length();
        if (n == 0) {
            return parts;
        }
        if (by.equals(" ")) {
            int i = 0;
            while (true) {
                while (i < n && blank(said.charAt(i))) {
                    i++;
                }
                if (i >= n) {
                    return parts;
                }
                int from = i;
                while (i < n && !blank(said.charAt(i))) {
                    i++;
                }
                parts.add(said.substring(from, i));
            }
        }
        if (by.isEmpty()) {
            for (int i = 0; i < n; i++) {
                parts.add(said.substring(i, i + 1));
            }
            return parts;
        }
        if (by.length() == 1 && !(by.equals("\\"))) {
            char sign = by.charAt(0);
            int from = 0;
            for (int i = 0; i < n; i++) {
                if (said.charAt(i) == sign || lines && said.charAt(i) == '\n') {
                    parts.add(said.substring(from, i));
                    from = i + 1;
                }
            }
            parts.add(said.substring(from));
            return parts;
        }
        Matcher matcher = pattern(lines ? "(" + by + ")|\n" : by).matcher(said);
        int from = 0;
        while (matcher.find()) {
            if (matcher.end() > matcher.start()) {
                parts.add(said.substring(from, matcher.start()));
                from = matcher.end();
            }
        }
        parts.add(said.substring(from));
        return parts;
    }

    private static boolean blank(char c) {
        return c == ' ' || c == '\t' || c == '\n';
    }

    Object field(double asked) {
        int at = (int) asked;
        if (at < 0) {
            throw new Odd("attempt to access field " + at);
        }
        if (at == 0) {
            return new Input(record());
        }
        cut();
        return at <= fields.size() ? fields.get(at - 1) : UNSET;
    }

    String record() {
        if (!whole) {
            StringBuilder said = new StringBuilder();
            String between = text(globals.get(ofs));
            for (int i = 0; i < fields.size(); i++) {
                said.append(i > 0 ? between : "").append(text(fields.get(i)));
            }
            record = said.toString();
            whole = true;
        }
        return record;
    }

    void field(double asked, Object value) {
        int at = (int) asked;
        if (at == 0) {
            record(text(value));
            return;
        }
        if (at < 0) {
            throw new Odd("attempt to access field " + at);
        }
        cut();
        while (fields.size() < at) {
            fields.add(UNSET);
        }
        fields.set(at - 1, value instanceof Double ? text(value) : value);
        whole = false;
    }

    double fields() {
        cut();
        return fields.size();
    }

    void fields(int many) {
        cut();
        while (fields.size() > many) {
            fields.remove(fields.size() - 1);
        }
        while (fields.size() < many) {
            fields.add(UNSET);
        }
        whole = false;
    }

    private boolean next() throws IOException {
        call.check();
        String line = fetch();
        if (line == null) {
            return false;
        }
        record(line);
        return true;
    }

    private void skip() throws IOException {
        if (main != null) {
            open.close();
            main = null;
        }
    }

    /** The next record of what the program was given to read. */
    private String fetch() throws IOException {
        while (true) {
            if (main != null) {
                String line = main.next(this);
                if (line != null) {
                    seen = number(globals.get(nr)) + 1;
                    seenHere = number(globals.get(fnr)) + 1;
                    globals.set(nr, seen);
                    globals.set(fnr, seenHere);
                    return line;
                }
                skip();
            }
            Map<String, Object> args = array(globals.get(argv));
            int many = (int) number(globals.get(argc));
            String name = null;
            while (++file < many) {
                Object one = args.get(String.valueOf(file));
                String said = one == null ? "" : text(one);
                if (!said.isEmpty() && !assign(said)) {
                    name = said;
                    break;
                }
            }
            if (name == null) {
                if (any) {
                    return null;
                }
                name = "-";
            }
            any = true;
            try {
                open = call.open(name);
            } catch (IOException e) {
                call.complain("cannot open \"" + name + "\" (" + Disk.why(e) + ")");
                status = 2;
                continue;
            }
            main = new Records(open);
            if (name.equals("-")) {
                open = InputStream.nullInputStream();
            } else {
                globals.set(filename, name);
            }
            globals.set(fnr, 0d);
        }
    }

    /**
     * {@code getline}.
     *
     * @param from  what is read: nothing for what the program reads, else a file, or a command when it is a pipe
     * @param place where the line goes, null for the record
     */
    double line(String from, boolean pipe, Place place) {
        try {
            String said;
            if (from == null) {
                said = fetch();
            } else {
                Records reader = readers.get(from);
                if (reader == null) {
                    try {
                        reader = new Records(pipe ? new ByteArrayInputStream(output(from)) : call.open(from));
                    } catch (IOException e) {
                        return -1;
                    }
                    readers.put(from, reader);
                }
                said = reader.next(this);
                if (said != null && pipe) {
                    globals.set(nr, number(globals.get(nr)) + 1);
                }
            }
            if (said == null) {
                return 0;
            }
            if (place == null) {
                record(said);
            } else {
                place.set(new Input(said));
            }
            return 1;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private byte[] output(String command) throws IOException {
        call.out().flush();
        ByteArrayOutputStream said = new ByteArrayOutputStream();
        call.other(List.of("sh", "-c", command), new Io(InputStream.nullInputStream(), said, call.io().err()));
        return said.toByteArray();
    }

    // What it says

    void say(String to, char how, String text) {
        try {
            if (to == null) {
                call.say(text);
                return;
            }
            OutputStream out = writers.get(to);
            if (out == null) {
                out = how == '|' ? new ByteArrayOutputStream() : switch (to) {
                    case "/dev/stdout", "-" -> call.out();
                    case "/dev/stderr" -> call.io().err();
                    default -> call.disk().write(call.path(to), how == 'a', false);
                };
                writers.put(to, out);
            }
            out.write(Bytes.raw(text));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    double close(String name) {
        double end = -1;
        try {
            if (readers.remove(name) != null) {
                end = 0;
            }
            OutputStream out = writers.remove(name);
            if (out instanceof ByteArrayOutputStream piped) {
                call.out().flush();
                end = call.other(List.of("sh", "-c", name), new Io(new ByteArrayInputStream(piped.toByteArray()), call.io().out(), call.io().err()));
            } else if (out != null) {
                if (out == call.out() || out == call.io().err()) {
                    out.flush();
                } else {
                    out.close();
                }
                end = 0;
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return end;
    }

    private void close() {
        for (String name : List.copyOf(writers.keySet())) {
            close(name);
        }
        shut();
    }

    private void shut() {
        try {
            if (open != null) {
                open.close();
            }
        } catch (IOException gone) {
            // It was only read.
        }
    }

    double system(String command) {
        try {
            call.out().flush();
            return call.other(List.of("sh", "-c", command));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    void flush() {
        try {
            call.out().flush();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // Functions

    String format(String how, List<Object> values) {
        StringBuilder out = new StringBuilder();
        int next = 0;
        int i = 0;
        while (i < how.length()) {
            char c = how.charAt(i);
            if (c != '%') {
                out.append(c);
                i++;
                continue;
            }
            if (i + 1 < how.length() && how.charAt(i + 1) == '%') {
                out.append('%');
                i += 2;
                continue;
            }
            int j = i + 1;
            StringBuilder flags = new StringBuilder();
            while (j < how.length() && "-+ 0#".indexOf(how.charAt(j)) >= 0) {
                flags.append(how.charAt(j++));
            }
            int[] sizes = {0, -1};
            for (int part = 0; part < 2; part++) {
                if (part == 1) {
                    if (j >= how.length() || how.charAt(j) != '.') {
                        break;
                    }
                    j++;
                    sizes[1] = 0;
                }
                if (j < how.length() && how.charAt(j) == '*') {
                    sizes[part] = next < values.size() ? (int) number(values.get(next++)) : 0;
                    j++;
                }
                while (j < how.length() && Character.isDigit(how.charAt(j))) {
                    sizes[part] = sizes[part] * 10 + how.charAt(j++) - '0';
                }
            }
            if (sizes[0] < 0) {
                flags.append('-');
                sizes[0] = -sizes[0];
            }
            while (j < how.length() && "hlLqjzt".indexOf(how.charAt(j)) >= 0) {
                j++;
            }
            if (j >= how.length()) {
                out.append(how, i, how.length());
                break;
            }
            char kind = how.charAt(j);
            Format.Spec spec = new Format.Spec(flags.toString(), sizes[0], sizes[1], kind);
            if ("sdiouxXcfFeEgG".indexOf(kind) < 0) {
                out.append(how, i, j + 1);
                i = j + 1;
                continue;
            }
            if (next >= values.size()) {
                throw new Odd("not enough arguments to satisfy format string \"" + how + "\"");
            }
            Object value = values.get(next++);
            switch (kind) {
                case 's' -> out.append(Format.text(spec, text(value)));
                case 'c' -> {
                    boolean code = value instanceof Double || value instanceof Input one && one.number();
                    String said = code ? String.valueOf((char) ((int) number(value) & 0xff)) : text(value);
                    out.append(Format.text(new Format.Spec(spec.flags(), spec.width(), 1, 's'), said));
                }
                case 'd', 'i', 'o', 'u', 'x', 'X' -> {
                    double number = number(value);
                    out.append(Double.isNaN(number) || Math.abs(number) >= 9.2e18
                            ? Format.real(new Format.Spec(spec.flags(), spec.width(), 0, 'f'), number) : Format.whole(spec, (long) number));
                }
                default -> out.append(Format.real(spec, number(value)));
            }
            i = j + 1;
        }
        return out.toString();
    }

    double split(String said, Map<String, Object> into, String by) {
        into.clear();
        int many = 0;
        for (String one : split(said, by, false)) {
            into.put(String.valueOf(++many), new Input(one));
        }
        return many;
    }

    double match(String said, Pattern pattern) {
        Matcher matcher = pattern.matcher(said);
        boolean found = matcher.find();
        globals.set(rstart, found ? matcher.start() + 1d : 0d);
        globals.set(rlength, found ? (double) (matcher.end() - matcher.start()) : -1d);
        return found ? matcher.start() + 1 : 0;
    }

    double replace(Pattern pattern, String with, Place place, boolean all) {
        String said = text(place.get());
        Matcher matcher = pattern.matcher(said);
        StringBuilder out = null;
        int copied = 0;
        int before = -1;
        int many = 0;
        int look = 0;
        while (look <= said.length() && matcher.find(look)) {
            boolean empty = matcher.start() == matcher.end();
            if (empty && matcher.start() == before) {
                look++;
                continue;
            }
            before = matcher.end();
            look = empty ? before + 1 : before;
            many++;
            out = out == null ? new StringBuilder() : out;
            out.append(said, copied, matcher.start());
            for (int i = 0; i < with.length(); i++) {
                char c = with.charAt(i);
                if (c == '\\' && i + 1 < with.length() && (with.charAt(i + 1) == '&' || with.charAt(i + 1) == '\\')) {
                    out.append(with.charAt(++i));
                } else if (c == '&') {
                    out.append(said, matcher.start(), matcher.end());
                } else {
                    out.append(c);
                }
            }
            copied = matcher.end();
            if (!all) {
                break;
            }
        }
        if (out != null) {
            place.set(out.append(said, copied, said.length()).toString());
        }
        return many;
    }

    static String part(String said, double from, double many) {
        double start = Math.rint(from);
        double end = Double.isInfinite(many) ? Double.POSITIVE_INFINITY : Math.rint(from) + Math.rint(many);
        if (Double.isNaN(start) || Double.isNaN(end)) {
            return "";
        }
        int first = (int) Math.max(1, Math.min(start, said.length() + 1d));
        int last = (int) Math.max(first, Math.min(end, said.length() + 1d));
        return said.substring(first - 1, last - 1);
    }

    double random() {
        return dice.nextDouble();
    }

    double seed(double with) {
        double before = seed;
        seed = with;
        dice = new java.util.Random(Double.doubleToLongBits(with));
        return before;
    }

    /** What is read, cut where the program says that a record ends. */
    private static final class Records {
        private final InputStream in;
        private byte[] held = new byte[16 * 1024];
        private int from;
        private int to;
        private boolean over;
        private boolean started;

        Records(InputStream in) {
            this.in = in;
        }

        private boolean more() throws IOException {
            if (over) {
                return false;
            }
            if (to == held.length) {
                int many = to - from;
                byte[] into = from > held.length / 2 ? held : new byte[Math.multiplyExact(held.length, 2)];
                System.arraycopy(held, from, into, 0, many);
                held = into;
                from = 0;
                to = many;
            }
            int read = in.read(held, to, held.length - to);
            if (read < 0) {
                over = true;
                return false;
            }
            to += read;
            return true;
        }

        private String take(int length, int skip) {
            String said = new String(held, from, length, java.nio.charset.StandardCharsets.ISO_8859_1);
            from += length + skip;
            return said;
        }

        String next(Awk awk) throws IOException {
            String by = awk.text(awk.globals.get(awk.rs));
            if (by.length() == 1) {
                int look = 0;
                while (true) {
                    for (int i = from + look; i < to; i++) {
                        if (held[i] == (byte) by.charAt(0)) {
                            return take(i - from, 1);
                        }
                    }
                    look = to - from;
                    if (!more()) {
                        return from == to ? null : take(to - from, 0);
                    }
                }
            }
            if (by.isEmpty()) {
                // Records are what empty lines part; those at the start count for nothing.
                while (true) {
                    while (from < to && held[from] == '\n') {
                        from++;
                    }
                    if (from < to || !more()) {
                        break;
                    }
                }
                int look = 0;
                while (true) {
                    for (int i = from + look; i + 1 < to; i++) {
                        if (held[i] == '\n' && held[i + 1] == '\n') {
                            return take(i - from, 2);
                        }
                    }
                    look = Math.max(0, to - from - 1);
                    if (!more()) {
                        if (from == to) {
                            return null;
                        }
                        boolean line = held[to - 1] == '\n';
                        return take(to - from - (line ? 1 : 0), line ? 1 : 0);
                    }
                }
            }
            // Anything else is looked for in the whole of it.
            if (!started) {
                started = true;
                while (more()) {
                    // Until its end.
                }
            }
            if (from == to) {
                return null;
            }
            String rest = new String(held, from, to - from, java.nio.charset.StandardCharsets.ISO_8859_1);
            Matcher matcher = awk.pattern(by).matcher(rest);
            if (matcher.find() && matcher.end() > matcher.start()) {
                return take(matcher.start(), matcher.end() - matcher.start());
            }
            boolean line = rest.endsWith("\n");
            return take(rest.length() - (line ? 1 : 0), line ? 1 : 0);
        }
    }
}
