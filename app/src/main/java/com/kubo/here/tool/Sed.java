package com.kubo.here.tool;

import com.kubo.here.sh.Bytes;
import com.kubo.here.sh.Call;
import com.kubo.here.sh.Disk;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** {@code sed}. */
final class Sed {

    private static final class Odd extends RuntimeException {
        private static final long serialVersionUID = 1L;

        Odd(String said) {
            super(said, null, false, false);
        }
    }

    /** Which lines: one by its number, the last one, those that look like something, one in so many. */
    private record Place(char kind, long line, long step, Pattern pattern) {
    }

    private static final class Command {
        private Place from;
        private Place to;
        private boolean not;
        private char name;
        private String text = "";
        private Pattern pattern;
        private boolean all;
        private boolean prints;
        private int which = 1;
        private int jump = -1;
        private boolean open;
        private long until;
    }

    private final Call call;
    private final Options options;
    private final Regex.Kind kind;
    private final List<Command> commands = new ArrayList<>();
    private final List<Integer> blocks = new ArrayList<>();
    private final List<String> labels = new ArrayList<>();
    private String s;
    private int at;
    private Pattern lastOne;

    private String space;
    private String hold = "";
    private long number;
    private boolean ends;
    private int status;
    private List<String> after = new ArrayList<>();
    private OutputStream out;
    private List<String> files;
    private int file;
    private Lines lines;
    private InputStream open;
    /** The line after this one, once it was looked for: only when that matters, so that what comes little by little goes on. */
    private String ahead;
    private boolean looked;
    private boolean aheadEnded;
    private boolean fetched;
    private boolean ended;
    private char end;
    private boolean unfinished;

    private Sed(Call call, Options options) {
        this.call = call;
        this.options = options;
        this.kind = options.has("E") || options.has("r") ? Regex.Kind.EXTENDED : Regex.Kind.BASIC;
    }

    static int run(Call call) throws IOException {
        Options options = Options.of(call, "nEre:f:i::suz", "quiet>n", "silent>n", "regexp-extended>E", "expression>e", "file>f", "in-place=?",
                "separate>s", "unbuffered>u", "null-data>z", "posix", "debug", "follow-symlinks");
        if (options.wrong() != null) {
            return call.fail(options.wrong());
        }
        Sed sed = new Sed(call, options);
        List<String> rest = new ArrayList<>(options.rest());
        StringBuilder script = new StringBuilder();
        for (String one : options.all("e")) {
            script.append(one).append('\n');
        }
        for (String one : options.all("f")) {
            script.append(Bytes.of(call.all(one))).append('\n');
        }
        if (script.isEmpty()) {
            if (rest.isEmpty()) {
                return call.fail("no script specified");
            }
            script.append(rest.remove(0));
        }
        try {
            sed.parse(script.toString());
        } catch (Odd | Regex.Odd odd) {
            return call.fail("-e expression #1, char " + sed.at + ": " + odd.getMessage());
        }
        return sed.all(rest.isEmpty() ? List.of("-") : rest);
    }

    // What the script says

    private void parse(String script) {
        s = script;
        List<Integer> jumps = new ArrayList<>();
        while (true) {
            while (at < s.length() && (Character.isWhitespace(s.charAt(at)) || s.charAt(at) == ';')) {
                at++;
            }
            if (at >= s.length()) {
                break;
            }
            if (s.charAt(at) == '#') {
                line();
                continue;
            }
            Command one = new Command();
            one.from = place();
            blanks();
            if (one.from != null && at < s.length() && s.charAt(at) == ',') {
                at++;
                blanks();
                if (at < s.length() && (s.charAt(at) == '+' || s.charAt(at) == '~')) {
                    char sign = s.charAt(at++);
                    one.to = new Place(sign, digits(), 0, null);
                } else {
                    one.to = place();
                    if (one.to == null) {
                        throw new Odd("unexpected `,'");
                    }
                }
                blanks();
            }
            while (at < s.length() && s.charAt(at) == '!') {
                one.not = true;
                at++;
                blanks();
            }
            if (at >= s.length()) {
                throw new Odd("missing command");
            }
            one.name = s.charAt(at++);
            switch (one.name) {
                case '{' -> blocks.add(commands.size());
                case '}' -> {
                    if (blocks.isEmpty()) {
                        throw new Odd("unexpected `}'");
                    }
                    commands.get(blocks.remove(blocks.size() - 1)).jump = commands.size();
                }
                case 's' -> substitute(one);
                case 'y' -> {
                    char sign = s.charAt(at++);
                    String from = delimited(sign, false);
                    one.text = letters(from) + "\0" + letters(delimited(sign, false));
                }
                case 'a', 'i', 'c' -> one.text = text();
                case 'b', 't', 'T', ':' -> {
                    blanks();
                    int from = at;
                    while (at < s.length() && s.charAt(at) != '\n' && s.charAt(at) != ';' && (one.name == ':' || s.charAt(at) != '}')) {
                        at++;
                    }
                    one.text = s.substring(from, at).strip();
                    if (one.name == ':') {
                        labels.add(one.text + "\0" + commands.size());
                    } else {
                        jumps.add(commands.size());
                    }
                }
                case 'q', 'Q' -> {
                    blanks();
                    one.which = (int) digits();
                }
                case 'r', 'w', 'R', 'W' -> {
                    blanks();
                    int from = at;
                    line();
                    one.text = s.substring(from, at);
                }
                case 'd', 'D', 'p', 'P', 'n', 'N', 'g', 'G', 'h', 'H', 'x', '=', 'l', 'z' -> {
                    // Nothing goes with them.
                }
                default -> throw new Odd("unknown command: `" + one.name + "'");
            }
            commands.add(one);
        }
        if (!blocks.isEmpty()) {
            throw new Odd("unmatched `{'");
        }
        for (int jump : jumps) {
            Command one = commands.get(jump);
            one.jump = one.text.isEmpty() ? commands.size() : -1;
            for (String label : labels) {
                if (label.substring(0, label.indexOf('\0')).equals(one.text)) {
                    one.jump = Integer.parseInt(label.substring(label.indexOf('\0') + 1));
                }
            }
            if (one.jump < 0) {
                throw new Odd("can't find label for jump to `" + one.text + "'");
            }
        }
    }

    private void blanks() {
        while (at < s.length() && (s.charAt(at) == ' ' || s.charAt(at) == '\t')) {
            at++;
        }
    }

    private void line() {
        while (at < s.length() && s.charAt(at) != '\n') {
            at++;
        }
    }

    private long digits() {
        int from = at;
        while (at < s.length() && Character.isDigit(s.charAt(at))) {
            at++;
        }
        return from == at ? 0 : Long.parseLong(s.substring(from, at));
    }

    private Place place() {
        if (at >= s.length()) {
            return null;
        }
        char c = s.charAt(at);
        if (Character.isDigit(c)) {
            long first = digits();
            if (at < s.length() && s.charAt(at) == '~') {
                at++;
                return new Place('%', first, digits(), null);
            }
            return new Place('n', first, 0, null);
        }
        if (c == '$') {
            at++;
            return new Place('$', 0, 0, null);
        }
        if (c == '/' || c == '\\' && at + 1 < s.length()) {
            at++;
            char sign = c == '\\' ? s.charAt(at++) : c;
            String said = delimited(sign, true);
            boolean any = false;
            while (at < s.length() && (s.charAt(at) == 'I' || s.charAt(at) == 'M')) {
                any |= s.charAt(at++) == 'I';
            }
            return new Place('/', 0, 0, said.isEmpty() ? null : Regex.of(said, kind, any));
        }
        return null;
    }

    /** What is up to the sign, which is passed. */
    private String delimited(char sign, boolean regex) {
        StringBuilder said = new StringBuilder();
        boolean set = false;
        while (at < s.length()) {
            char c = s.charAt(at);
            if (c == '\\' && at + 1 < s.length()) {
                char next = s.charAt(at + 1);
                at += 2;
                if (next == sign && !(regex && "(){}|+?.*[]^$".indexOf(sign) >= 0)) {
                    said.append(sign);
                } else {
                    said.append(c).append(next);
                }
                continue;
            }
            if (regex && c == '[' && !set) {
                set = true;
            } else if (regex && c == ']' && set && !said.toString().endsWith("[") && !said.toString().endsWith("[^")) {
                set = false;
            }
            if (c == sign && !(set && kind == Regex.Kind.EXTENDED && s.indexOf(']', at) > 0 && s.indexOf(']', at) < s.indexOf(sign, at + 1))) {
                at++;
                return said.toString();
            }
            said.append(c);
            at++;
        }
        throw new Odd("unterminated address regex");
    }

    private void substitute(Command one) {
        if (at >= s.length()) {
            throw new Odd("unterminated `s' command");
        }
        char sign = s.charAt(at++);
        String asked = delimited(sign, true);
        one.text = delimited(sign, false);
        boolean any = false;
        flags:
        while (at < s.length()) {
            char c = s.charAt(at);
            switch (c) {
                case 'g' -> one.all = true;
                case 'p' -> one.prints = true;
                case 'i', 'I' -> any = true;
                case 'M', 'm', 'e' -> {
                    // Lines are taken one at a time here.
                }
                default -> {
                    if (!Character.isDigit(c)) {
                        break flags;
                    }
                    one.which = (int) digits();
                    continue;
                }
            }
            at++;
        }
        blanks();
        if (at < s.length() && s.charAt(at) != ';' && s.charAt(at) != '\n' && s.charAt(at) != '}' && s.charAt(at) != '#') {
            throw new Odd("unknown option to `s'");
        }
        one.pattern = asked.isEmpty() ? null : Regex.of(asked, kind, any);
    }

    /** The text of a, i and c: on the same line, or on those that follow a backslash. */
    private String text() {
        blanks();
        if (at < s.length() && s.charAt(at) == '\\') {
            at++;
            int look = at;
            while (look < s.length() && (s.charAt(look) == ' ' || s.charAt(look) == '\t')) {
                look++;
            }
            if (look < s.length() && s.charAt(look) == '\n') {
                at = look + 1;
            }
        }
        StringBuilder said = new StringBuilder();
        while (at < s.length() && s.charAt(at) != '\n') {
            if (s.charAt(at) == '\\' && at + 1 < s.length()) {
                at++;
            }
            said.append(s.charAt(at++));
        }
        return said.toString();
    }

    private static String letters(String text) {
        return text.replace("\\n", "\n").replace("\\t", "\t").replace("\\\\", "\\");
    }

    // What it does

    private int all(List<String> given) throws IOException {
        end = options.has("z") ? '\0' : '\n';
        boolean inPlace = options.has("i") || options.has("in-place");
        if (!inPlace) {
            out = call.out();
            for (List<String> some : options.has("s") ? given.stream().map(List::of).toList() : List.of(given)) {
                files = some;
                file = 0;
                if (options.has("s")) {
                    number = 0;
                }
                stream();
            }
            return status;
        }
        String kept = options.has("i") ? options.get("i") : options.get("in-place");
        for (String name : given) {
            String path = call.path(name);
            byte[] before;
            try {
                before = call.all(name);
            } catch (IOException e) {
                call.complain("can't read " + name + ": " + Disk.why(e));
                status = 2;
                continue;
            }
            ByteArrayOutputStream written = new ByteArrayOutputStream();
            out = written;
            files = List.of("");
            file = 0;
            lines = new Lines(new ByteArrayInputStream(before), end);
            open = InputStream.nullInputStream();
            file = 1;
            number = 0;
            ends = false;
            looked = false;
            stream();
            if (kept != null && !kept.isEmpty()) {
                try (OutputStream copy = call.disk().write(path + kept, false, false)) {
                    copy.write(before);
                }
            }
            Swap.write(call.disk(), path, written.toByteArray());
        }
        return status;
    }

    private String take() throws IOException {
        String now = looked ? ahead : fetch();
        ended = looked ? aheadEnded : fetched;
        looked = false;
        if (now != null) {
            number++;
        }
        return now;
    }

    private boolean last() throws IOException {
        if (!looked) {
            ahead = fetch();
            aheadEnded = fetched;
            looked = true;
        }
        return ahead == null;
    }

    private String fetch() throws IOException {
        while (true) {
            if (lines != null) {
                String line = lines.next();
                if (line != null) {
                    fetched = lines.ended();
                    return line;
                }
                open.close();
                lines = null;
            }
            if (files == null || file >= files.size()) {
                return null;
            }
            String name = files.get(file++);
            try {
                open = call.open(name);
                lines = new Lines(open, end);
                if (name.equals("-")) {
                    open = InputStream.nullInputStream();
                }
            } catch (IOException e) {
                call.complain("can't read " + name + ": " + Disk.why(e));
                status = 2;
            }
        }
    }

    private void put(String text) throws IOException {
        if (unfinished) {
            out.write(end);
            unfinished = false;
        }
        out.write(Bytes.raw(text));
        if (ended) {
            out.write(end);
        } else {
            unfinished = true;
        }
        if (options.has("u")) {
            out.flush();
        }
    }

    private void stream() throws IOException {
        unfinished = false;
        while (!ends) {
            String line = take();
            if (line == null) {
                break;
            }
            space = line;
            call.check();
            if (cycle() && !options.has("n")) {
                put(space);
            }
            tail();
        }
        if (lines != null && open != null) {
            open.close();
        }
    }

    private void tail() throws IOException {
        for (String one : after) {
            if (one.startsWith("\1")) {
                try {
                    byte[] held = call.all(one.substring(1));
                    if (unfinished) {
                        out.write(end);
                        unfinished = false;
                    }
                    out.write(held);
                } catch (IOException none) {
                    // A file that is not there adds nothing.
                }
            } else {
                if (unfinished) {
                    out.write(end);
                    unfinished = false;
                }
                out.write(Bytes.raw(one + "\n"));
            }
        }
        after = new ArrayList<>();
    }

    /** @return false when the line is not to be printed */
    private boolean cycle() throws IOException {
        boolean changed = false;
        int i = 0;
        while (i < commands.size()) {
            Command one = commands.get(i++);
            if (one.name == '}' || one.name == ':') {
                continue;
            }
            if (selected(one) == one.not) {
                if (one.name == '{') {
                    i = one.jump + 1;
                }
                continue;
            }
            switch (one.name) {
                case '{' -> {
                    // What is inside follows.
                }
                case 's' -> changed |= substituted(one);
                case 'y' -> {
                    int cut = one.text.indexOf('\0');
                    String from = one.text.substring(0, cut);
                    StringBuilder said = new StringBuilder(space);
                    for (int j = 0; j < said.length(); j++) {
                        int found = from.indexOf(said.charAt(j));
                        if (found >= 0) {
                            said.setCharAt(j, one.text.charAt(cut + 1 + found));
                        }
                    }
                    space = said.toString();
                }
                case 'd' -> {
                    return false;
                }
                case 'D' -> {
                    int cut = space.indexOf('\n');
                    if (cut < 0) {
                        return false;
                    }
                    space = space.substring(cut + 1);
                    tail();
                    i = 0;
                }
                case 'p' -> put(space);
                case 'P' -> put(space.indexOf('\n') < 0 ? space : space.substring(0, space.indexOf('\n')));
                case 'n' -> {
                    if (last()) {
                        if (!options.has("n")) {
                            put(space);
                        }
                        ends = true;
                        return false;
                    }
                    if (!options.has("n")) {
                        put(space);
                    }
                    tail();
                    space = take();
                }
                case 'N' -> {
                    if (last()) {
                        ends = true;
                        return true;
                    }
                    tail();
                    space = space + "\n" + take();
                }
                case 'g' -> space = hold;
                case 'G' -> space = space + "\n" + hold;
                case 'h' -> hold = space;
                case 'H' -> hold = hold + "\n" + space;
                case 'x' -> {
                    String other = hold;
                    hold = space;
                    space = other;
                }
                case 'z' -> space = "";
                case '=' -> out.write(Bytes.raw(number + "\n"));
                case 'a' -> after.add(one.text);
                case 'i' -> out.write(Bytes.raw(one.text + "\n"));
                case 'c' -> {
                    if (one.to == null || !one.open || one.not) {
                        out.write(Bytes.raw(one.text + "\n"));
                    }
                    return false;
                }
                case 'r' -> after.add("\1" + one.text);
                case 'w' -> {
                    try (OutputStream to = one.text.equals("/dev/stdout") ? OutputStream.nullOutputStream()
                            : call.disk().write(call.path(one.text), true, false)) {
                        to.write(Bytes.raw(space + "\n"));
                    }
                }
                case 'b' -> i = one.jump;
                case 't', 'T' -> {
                    if (changed == (one.name == 't')) {
                        i = one.jump;
                    }
                    changed = false;
                }
                case 'q' -> {
                    ends = true;
                    status = one.which;
                    return true;
                }
                case 'Q' -> {
                    ends = true;
                    status = one.which;
                    return false;
                }
                default -> throw new IOException("`" + one.name + "' is not done here");
            }
        }
        return true;
    }

    private boolean selected(Command one) throws IOException {
        if (one.from == null) {
            return true;
        }
        if (one.to == null) {
            return at(one.from);
        }
        if (!one.open) {
            boolean zero = one.from.kind() == 'n' && one.from.line() == 0;
            if (zero ? number != 1 : !at(one.from)) {
                return false;
            }
            switch (one.to.kind()) {
                case 'n' -> {
                    one.until = one.to.line();
                    one.open = one.until > number;
                }
                case '+' -> {
                    one.until = number + one.to.line();
                    one.open = one.until > number;
                }
                case '~' -> {
                    long step = one.to.line();
                    one.until = step == 0 ? number : (number + step - 1) / step * step;
                    one.open = one.until > number;
                }
                case '$' -> one.open = !last();
                default -> one.open = !zero || !at(one.to);
            }
            return true;
        }
        switch (one.to.kind()) {
            case 'n', '+', '~' -> {
                if (number >= one.until) {
                    one.open = false;
                }
                return number <= one.until;
            }
            case '$' -> one.open = !last();
            default -> one.open = !at(one.to);
        }
        return true;
    }

    private boolean at(Place place) throws IOException {
        return switch (place.kind()) {
            case 'n' -> number == place.line();
            case '%' -> place.step() == 0 ? number == place.line() : number >= place.line() && (number - place.line()) % place.step() == 0;
            case '$' -> last();
            default -> last(place.pattern()).matcher(space).find();
        };
    }

    /** An empty expression is the one used before it. */
    private Pattern last(Pattern asked) {
        if (asked != null) {
            lastOne = asked;
        }
        if (lastOne == null) {
            throw new Regex.Odd("no previous regular expression");
        }
        return lastOne;
    }

    private boolean substituted(Command one) throws IOException {
        Matcher matcher = last(one.pattern).matcher(space);
        StringBuilder said = new StringBuilder();
        int copied = 0;
        int before = -1;
        int many = 0;
        int look = 0;
        boolean done = false;
        while (look <= space.length() && matcher.find(look)) {
            boolean empty = matcher.start() == matcher.end();
            if (empty && matcher.start() == before) {
                // Nothing, right after something that was found: it does not count.
                look++;
                continue;
            }
            before = matcher.end();
            look = empty ? before + 1 : before;
            if (++many < one.which) {
                continue;
            }
            said.append(space, copied, matcher.start());
            replace(said, one.text, matcher);
            copied = matcher.end();
            done = true;
            if (!one.all) {
                break;
            }
        }
        if (!done) {
            return false;
        }
        said.append(space, copied, space.length());
        space = said.toString();
        if (one.prints) {
            put(space);
        }
        return true;
    }

    private static void replace(StringBuilder said, String text, Matcher found) {
        char turns = 0;
        boolean once = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            String add;
            if (c == '&') {
                add = found.group();
            } else if (c == '\\' && i + 1 < text.length()) {
                char next = text.charAt(++i);
                if (next >= '0' && next <= '9') {
                    String group = next - '0' <= found.groupCount() ? found.group(next - '0') : null;
                    add = group == null ? "" : group;
                } else if (next == 'U' || next == 'L' || next == 'E') {
                    turns = next == 'E' ? 0 : next;
                    continue;
                } else if (next == 'u' || next == 'l') {
                    once = true;
                    turns = next == 'u' ? 'U' : 'L';
                    continue;
                } else {
                    add = switch (next) {
                        case 'n' -> "\n";
                        case 't' -> "\t";
                        case 'r' -> "\r";
                        default -> String.valueOf(next);
                    };
                }
            } else {
                add = String.valueOf(c);
            }
            if (turns != 0 && !add.isEmpty()) {
                int most = once ? 1 : add.length();
                String part = add.substring(0, most);
                add = (turns == 'U' ? part.toUpperCase(java.util.Locale.ROOT) : part.toLowerCase(java.util.Locale.ROOT)) + add.substring(most);
                if (once) {
                    once = false;
                    turns = 0;
                }
            }
            said.append(add);
        }
    }
}
