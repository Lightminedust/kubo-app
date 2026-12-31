package com.kubo.here.tool;

import com.kubo.here.sh.Bytes;
import com.kubo.here.sh.Call;
import com.kubo.here.sh.Disk;
import com.kubo.here.sh.Facts;
import com.kubo.here.sh.Patterns;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** {@code grep}. */
final class Grep {

    private final Call call;
    private final Options options;
    private final List<String> words = new ArrayList<>();
    private final List<Pattern> patterns = new ArrayList<>();
    private final boolean not;
    private final boolean fixed;
    private final boolean anyCase;
    private final boolean whole;
    private final boolean word;
    private boolean named;
    private boolean found;
    private boolean wrong;

    private Grep(Call call, Options options) {
        this.call = call;
        this.options = options;
        this.not = options.has("v");
        this.fixed = options.has("F");
        this.anyCase = options.has("i") || options.has("y");
        this.whole = options.has("x");
        this.word = options.has("w");
    }

    static int run(Call call) throws IOException {
        Options options = Options.of(call, "EFGPivcnolLqshHwxre:f:m:A:B:C:IazbRyTUd:", "extended-regexp>E", "fixed-strings>F", "basic-regexp>G",
                "perl-regexp>P", "ignore-case>i", "invert-match>v", "count>c", "line-number>n", "only-matching>o", "files-with-matches>l",
                "files-without-match>L", "quiet>q", "silent>q", "no-messages>s", "no-filename>h", "with-filename>H", "word-regexp>w",
                "line-regexp>x", "recursive>r", "regexp>e", "file>f", "max-count>m", "after-context>A", "before-context>B", "context>C",
                "text>a", "null-data>z", "include=", "exclude=", "exclude-dir=", "color=?", "line-buffered", "binary-files=", "null>Z");
        if (options.wrong() != null) {
            call.complain(options.wrong());
            return 2;
        }
        return new Grep(call, options).all();
    }

    private int all() throws IOException {
        List<String> files = new ArrayList<>(options.rest());
        StringBuilder asked = new StringBuilder();
        boolean any = false;
        for (String one : options.all("e")) {
            asked.append(any ? "\n" : "").append(one);
            any = true;
        }
        for (String one : options.all("f")) {
            String said;
            try {
                said = Bytes.of(call.all(one));
            } catch (IOException e) {
                call.complain(one + ": " + Disk.why(e));
                return 2;
            }
            if (!said.isEmpty()) {
                asked.append(any ? "\n" : "").append(said.endsWith("\n") ? said.substring(0, said.length() - 1) : said);
                any = true;
            }
        }
        if (!options.has("e") && !options.has("f")) {
            if (files.isEmpty()) {
                call.complain("no pattern");
                return 2;
            }
            asked.append(files.remove(0));
            any = true;
        }
        if (any) {
            for (String one : asked.toString().split("\n", -1)) {
                if (fixed) {
                    words.add(one);
                }
                if (!fixed || anyCase || word || options.has("o")) {
                    try {
                        patterns.add(fixed ? Pattern.compile(Pattern.quote(one), anyCase ? Pattern.CASE_INSENSITIVE : 0)
                                : options.has("P") ? Pattern.compile(one, Pattern.DOTALL | (anyCase ? Pattern.CASE_INSENSITIVE : 0))
                                : Regex.of(one, options.has("E") ? Regex.Kind.EXTENDED : Regex.Kind.BASIC, anyCase));
                    } catch (Regex.Odd | java.util.regex.PatternSyntaxException odd) {
                        call.complain(odd.getMessage());
                        return 2;
                    }
                }
            }
        }
        boolean deep = options.has("r") || options.has("R");
        if (files.isEmpty()) {
            files.add(deep ? "." : "-");
        }
        named = !options.has("h") && (options.has("H") || deep || files.size() > 1);
        for (String one : files) {
            if (options.has("q") && found) {
                return 0;
            }
            file(one, deep, true);
        }
        return found && options.has("q") ? 0 : wrong ? 2 : found ? 0 : 1;
    }

    private void file(String name, boolean deep, boolean asked) throws IOException {
        call.check();
        Facts facts = name.equals("-") ? null : call.disk().facts(call.path(name), true);
        if (facts != null && facts.folder()) {
            if (!deep) {
                tell(name + ": Is a directory");
                return;
            }
            Map<String, Facts> inside;
            try {
                inside = call.disk().entries(call.path(name));
            } catch (IOException e) {
                tell(name + ": " + Disk.why(e));
                return;
            }
            for (Map.Entry<String, Facts> one : inside.entrySet()) {
                char kind = one.getValue().kind();
                if (kind == 'd' ? options.all("exclude-dir").stream().anyMatch(no -> Patterns.matches(no, one.getKey()))
                        : kind != 'f' || !options.all("include").isEmpty()
                                && options.all("include").stream().noneMatch(yes -> Patterns.matches(yes, one.getKey()))
                                || options.all("exclude").stream().anyMatch(no -> Patterns.matches(no, one.getKey()))) {
                    continue;
                }
                file(name.equals(".") && !asked ? one.getKey() : name + (name.endsWith("/") ? "" : "/") + one.getKey(), true, false);
            }
            return;
        }
        InputStream in;
        try {
            in = call.open(name);
        } catch (IOException e) {
            tell(name + ": " + Disk.why(e));
            return;
        }
        try {
            read(name, in);
        } catch (java.io.InterruptedIOException stopped) {
            throw stopped;
        } finally {
            if (!name.equals("-")) {
                in.close();
            }
        }
    }

    private void tell(String why) {
        wrong = true;
        if (!options.has("s")) {
            call.complain(why);
        }
    }

    private void read(String name, InputStream given) throws IOException {
        InputStream in = given;
        boolean text = options.has("a") || "text".equals(options.get("binary-files"));
        boolean binary = false;
        if (!text) {
            in = in.markSupported() ? in : new java.io.BufferedInputStream(in, 32 * 1024);
            in.mark(32 * 1024);
            byte[] start = new byte[8192];
            int many = in.read(start);
            in.reset();
            for (int i = 0; i < many && !binary; i++) {
                binary = start[i] == 0 && !options.has("z");
            }
            if (binary && options.has("I")) {
                return;
            }
        }
        String label = named ? (name.equals("-") ? "(standard input)" : name) : null;
        boolean lists = options.has("l") || options.has("L");
        boolean quiet = options.has("q");
        boolean counts = options.has("c");
        long most = options.get("m") == null ? Long.MAX_VALUE : Long.parseLong(options.get("m"));
        int before = around("B");
        int after = around("A");
        char end = options.has("z") ? '\0' : '\n';
        Lines lines = new Lines(in, end);
        ArrayDeque<String> kept = new ArrayDeque<>();
        long number = 0;
        long many = 0;
        long last = 0;
        int follow = 0;
        String line;
        while (many < most || follow > 0) {
            line = lines.next();
            if (line == null) {
                break;
            }
            number++;
            boolean hit = many < most && matches(line) != not;
            if (!hit) {
                if (follow > 0) {
                    follow--;
                    say(label, number, '-', line, end);
                    last = number;
                } else if (before > 0) {
                    kept.addLast(line);
                    if (kept.size() > before) {
                        kept.removeFirst();
                    }
                }
                continue;
            }
            many++;
            found = true;
            if (quiet || lists) {
                break;
            }
            if (counts) {
                continue;
            }
            if (binary) {
                call.complain((name.equals("-") ? "(standard input)" : name) + ": binary file matches");
                break;
            }
            if (options.has("o")) {
                if (!not) {
                    parts(label, number, line, end);
                }
                continue;
            }
            if ((before > 0 || after > 0) && last > 0 && number - kept.size() > last + 1) {
                call.line("--");
            }
            long at = number - kept.size();
            for (String one : kept) {
                say(label, at++, '-', one, end);
            }
            kept.clear();
            say(label, number, ':', line, end);
            last = number;
            follow = after;
        }
        if (options.has("l") && many > 0 || options.has("L") && many == 0) {
            call.line(name.equals("-") ? "(standard input)" : name);
        } else if (counts && !quiet && !lists) {
            call.line((label == null ? "" : label + ":") + many);
        }
    }

    private int around(String side) {
        String asked = options.get(side) == null ? options.get("C") : options.get(side);
        return asked == null ? 0 : Integer.parseInt(asked);
    }

    private void say(String label, long number, char sign, String line, char end) throws IOException {
        call.say((label == null ? "" : label + sign) + (options.has("n") ? String.valueOf(number) + sign : "") + line + end);
    }

    /** Only what was looked for. */
    private void parts(String label, long number, String line, char end) throws IOException {
        int at = 0;
        while (at <= line.length()) {
            int from = -1;
            int to = -1;
            for (Pattern pattern : patterns) {
                Matcher matcher = pattern.matcher(line);
                int look = at;
                while (look <= line.length() && matcher.find(look)) {
                    if (fits(line, matcher)) {
                        if (from < 0 || matcher.start() < from || matcher.start() == from && matcher.end() > to) {
                            from = matcher.start();
                            to = matcher.end();
                        }
                        break;
                    }
                    look = matcher.start() + 1;
                }
            }
            if (from < 0) {
                return;
            }
            if (to > from) {
                say(label, number, ':', line.substring(from, to), end);
            }
            at = to > from ? to : to + 1;
        }
    }

    private boolean matches(String line) {
        if (fixed && !anyCase && !word) {
            for (String one : words) {
                if (whole ? line.equals(one) : line.contains(one)) {
                    return true;
                }
            }
            return false;
        }
        for (Pattern pattern : patterns) {
            Matcher matcher = pattern.matcher(line);
            if (whole) {
                if (matcher.matches()) {
                    return true;
                }
                continue;
            }
            int look = 0;
            while (look <= line.length() && matcher.find(look)) {
                if (fits(line, matcher)) {
                    return true;
                }
                look = matcher.start() + 1;
            }
        }
        return false;
    }

    /** Whether what was found is a word, or the line, when that is asked. */
    private boolean fits(String line, Matcher found) {
        if (whole) {
            return found.start() == 0 && found.end() == line.length();
        }
        return !word || (found.start() == 0 || !letter(line.charAt(found.start() - 1)))
                && (found.end() == line.length() || !letter(line.charAt(found.end())));
    }

    private static boolean letter(char c) {
        return c == '_' || c < 0x80 && Character.isLetterOrDigit(c);
    }
}
