package com.kubo.here.sh;

import com.kubo.here.sh.Node.Part;
import com.kubo.here.sh.Node.Word;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Turns the words of a script into what a command is called with. On the way, a word is kept as a pattern in which every sign
 * that stands for itself has a backslash.
 */
final class Expansion {

    private final Shell shell;
    /** How the last command run for a word ended, for a line that has no other. */
    int asked;

    Expansion(Shell shell) {
        this.shell = shell;
    }

    /** The words being made. */
    private final class Fields {
        private final List<String> done = new ArrayList<>();
        private StringBuilder now;

        private void add(String pattern) {
            if (now == null) {
                now = new StringBuilder();
            }
            now.append(pattern);
        }

        private void end() {
            if (now != null) {
                done.add(now.toString());
                now = null;
            }
        }

        /** A value outside of quotes: it is cut where the separators are. */
        private void cut(String value) {
            String ifs = shell.get("IFS");
            if (ifs == null) {
                ifs = " \t\n";
            }
            int i = 0;
            while (i < value.length()) {
                char c = value.charAt(i);
                if (ifs.indexOf(c) < 0) {
                    int from = i;
                    while (i < value.length() && ifs.indexOf(value.charAt(i)) < 0) {
                        i++;
                    }
                    add(value.substring(from, i).replace("\\", "\\\\"));
                    continue;
                }
                i = blanks(value, i, ifs);
                if (i < value.length() && ifs.indexOf(value.charAt(i)) >= 0) {
                    if (now == null) {
                        now = new StringBuilder();
                    }
                    i = blanks(value, i + 1, ifs);
                }
                end();
            }
        }

        private static int blanks(String value, int i, String ifs) {
            while (i < value.length() && " \t\n".indexOf(value.charAt(i)) >= 0 && ifs.indexOf(value.charAt(i)) >= 0) {
                i++;
            }
            return i;
        }
    }

    List<String> fields(List<Word> words) {
        List<String> all = new ArrayList<>();
        for (Word word : words) {
            String bare = word.bare();
            if (bare != null && !Patterns.wild(bare) && !bare.startsWith("~")) {
                all.add(bare);
                continue;
            }
            Fields fields = new Fields();
            add(word, fields, false);
            fields.end();
            for (String field : fields.done) {
                if (shell.globs() && Patterns.wild(field)) {
                    List<String> found = files(field);
                    if (!found.isEmpty()) {
                        all.addAll(found);
                        continue;
                    }
                }
                all.add(Patterns.unquote(field));
            }
        }
        return all;
    }

    /** @param inner true for a word given in case a variable has no value: what it says is cut as a value is */
    private void add(Word word, Fields fields, boolean inner) {
        List<Part> parts = word.parts();
        for (int i = 0; i < parts.size(); i++) {
            switch (parts.get(i)) {
                case Part.Text text -> {
                    String said = text.text();
                    if (text.quoted()) {
                        fields.add(Patterns.quote(said));
                    } else {
                        if (i == 0 && said.startsWith("~")) {
                            int slash = said.indexOf('/');
                            String home = home(slash < 0 ? said : said.substring(0, slash));
                            if (home != null && (slash >= 0 || parts.size() == 1)) {
                                fields.add(Patterns.quote(home));
                                said = slash < 0 ? "" : said.substring(slash);
                            }
                        }
                        if (inner) {
                            fields.cut(said);
                        } else {
                            fields.add(said);
                        }
                    }
                }
                case Part.Value value -> value(value, fields);
                case Part.Output output -> {
                    String said = output(output.body());
                    if (output.quoted()) {
                        fields.add(Patterns.quote(said));
                    } else {
                        fields.cut(said);
                    }
                }
                case Part.Sum sum -> fields.add(sum(sum));
            }
        }
    }

    private void value(Part.Value value, Fields fields) {
        boolean all = value.name().equals("@") || value.name().equals("*") && !value.quoted();
        String op = value.op();
        if (all && (op.isEmpty() || op.length() <= 2 && "-+".indexOf(op.charAt(op.length() - 1)) >= 0)) {
            List<String> args = shell.args();
            boolean none = args.isEmpty() || op.startsWith(":") && args.size() == 1 && args.get(0).isEmpty();
            if (op.endsWith("+") && none) {
                return;
            }
            if (op.endsWith("+") || op.endsWith("-") && none) {
                add(value.arg(), fields, !value.quoted());
                return;
            }
            for (int i = 0; i < args.size(); i++) {
                if (i > 0) {
                    fields.end();
                }
                if (value.quoted()) {
                    fields.add(Patterns.quote(args.get(i)));
                } else {
                    fields.cut(args.get(i));
                }
            }
            return;
        }
        if (op.length() <= 2 && !op.isEmpty() && "-+".indexOf(op.charAt(op.length() - 1)) >= 0) {
            String held = shell.get(value.name());
            boolean none = held == null || op.startsWith(":") && held.isEmpty();
            if (none == op.endsWith("-")) {
                if (value.quoted()) {
                    fields.add("");
                }
                add(value.arg(), fields, !value.quoted());
                return;
            }
            if (op.endsWith("+")) {
                if (value.quoted()) {
                    fields.add("");
                }
                return;
            }
        }
        String said = value(value);
        if (value.quoted()) {
            fields.add(Patterns.quote(said));
        } else {
            fields.cut(said);
        }
    }

    /** A word that stays one whatever it holds. */
    String text(Word word) {
        String bare = word.bare();
        if (bare != null && !bare.startsWith("~")) {
            return bare;
        }
        return one(word, false);
    }

    /** The same for a pattern, where what is quoted stands for itself. */
    String pattern(Word word) {
        return one(word, true);
    }

    private String one(Word word, boolean pattern) {
        StringBuilder out = new StringBuilder();
        List<Part> parts = word.parts();
        for (int i = 0; i < parts.size(); i++) {
            Part part = parts.get(i);
            String said;
            boolean quoted;
            switch (part) {
                case Part.Text text -> {
                    said = text.text();
                    quoted = text.quoted();
                    if (i == 0 && !quoted && said.startsWith("~")) {
                        int slash = said.indexOf('/');
                        String home = home(slash < 0 ? said : said.substring(0, slash));
                        if (home != null && (slash >= 0 || parts.size() == 1)) {
                            said = home + (slash < 0 ? "" : said.substring(slash));
                        }
                    }
                }
                case Part.Value value -> {
                    quoted = value.quoted();
                    String op = value.op();
                    if (pattern && op.length() <= 2 && !op.isEmpty() && "-+".indexOf(op.charAt(op.length() - 1)) >= 0) {
                        String held = shell.get(value.name());
                        boolean none = held == null || op.startsWith(":") && held.isEmpty();
                        if (none == op.endsWith("-")) {
                            out.append(one(value.arg(), true));
                            continue;
                        }
                    }
                    said = value(value);
                }
                case Part.Output output -> {
                    said = output(output.body());
                    quoted = output.quoted();
                }
                case Part.Sum sum -> {
                    said = sum(sum);
                    quoted = true;
                }
            }
            out.append(pattern && quoted ? Patterns.quote(said) : said);
        }
        return out.toString();
    }

    private String sum(Part.Sum sum) {
        return String.valueOf(Sums.of(one(sum.expression(), false), new Sums.Values() {
            @Override
            public String get(String name) {
                return held(name);
            }

            @Override
            public void set(String name, String value) {
                shell.set(name, value);
            }
        }));
    }

    /** What a variable holds; one that is not set is an error when the script asked for that. */
    private String held(String name) {
        String value = shell.get(name);
        if (value == null && shell.strict() && !name.equals("@") && !name.equals("*")) {
            throw new Shell.Fault(name + ": parameter not set");
        }
        return value;
    }

    private String value(Part.Value value) {
        String op = value.op();
        String name = value.name();
        if (op.isEmpty()) {
            String held = held(name);
            return held == null ? "" : held;
        }
        if (op.equals("length")) {
            String held = held(name);
            return String.valueOf(held == null ? 0 : held.length());
        }
        char sign = op.charAt(op.length() - 1);
        if (sign == '#' || sign == '%') {
            String held = held(name);
            return held == null || held.isEmpty() ? "" : cut(held, pattern(value.arg()), op);
        }
        String held = shell.get(name);
        boolean none = held == null || op.startsWith(":") && held.isEmpty();
        switch (sign) {
            case '+':
                return none ? "" : text(value.arg());
            case '-':
                return none ? text(value.arg()) : held;
            case '=':
                if (none) {
                    held = text(value.arg());
                    shell.set(name, held);
                }
                return held;
            default:
                if (none) {
                    String why = text(value.arg());
                    throw new Shell.Fault(name + ": " + (why.isEmpty() ? "parameter not set" : why));
                }
                return held;
        }
    }

    /** What is left once the start or the end that looks like the pattern is gone. */
    static String cut(String held, String pattern, String op) {
        boolean start = op.startsWith("#");
        boolean most = op.length() == 2;
        if (!Patterns.wild(pattern)) {
            String said = Patterns.unquote(pattern);
            return start ? held.startsWith(said) ? held.substring(said.length()) : held
                    : held.endsWith(said) ? held.substring(0, held.length() - said.length()) : held;
        }
        // Everything up to a sign, or from it: looked for at once.
        if (start && pattern.startsWith("*") && !Patterns.wild(pattern.substring(1))) {
            String said = Patterns.unquote(pattern.substring(1));
            int at = most ? held.lastIndexOf(said) : held.indexOf(said);
            return at < 0 ? held : held.substring(at + said.length());
        }
        if (!start && pattern.endsWith("*") && !pattern.endsWith("\\*") && !Patterns.wild(pattern.substring(0, pattern.length() - 1))) {
            String said = Patterns.unquote(pattern.substring(0, pattern.length() - 1));
            int at = most ? held.indexOf(said) : held.lastIndexOf(said);
            return at < 0 ? held : held.substring(0, at);
        }
        int length = held.length();
        for (int i = 0; i <= length; i++) {
            int many = most ? length - i : i;
            if (start && Patterns.matches(pattern, held.substring(0, many))) {
                return held.substring(many);
            }
            if (!start && Patterns.matches(pattern, held.substring(length - many))) {
                return held.substring(0, length - many);
            }
        }
        return held;
    }

    private String output(Node body) {
        ByteArrayOutputStream said = new ByteArrayOutputStream();
        asked = shell.output(body, said);
        byte[] raw = said.toByteArray();
        int end = raw.length;
        while (end > 0 && raw[end - 1] == '\n') {
            end--;
        }
        String text = new String(raw, 0, end, java.nio.charset.StandardCharsets.ISO_8859_1);
        return text.indexOf('\0') >= 0 ? text.replace("\0", "") : text;
    }

    private String home(String tilde) {
        if (tilde.equals("~")) {
            return shell.get("HOME");
        }
        try (InputStream in = shell.world().disk().open("/etc/passwd")) {
            for (String line : Bytes.of(Call.all(in)).split("\n")) {
                String[] cells = line.split(":", -1);
                if (cells.length > 5 && cells[0].equals(tilde.substring(1))) {
                    return cells[5];
                }
            }
        } catch (java.io.IOException unknown) {
            // Left as it was written.
        }
        return null;
    }

    // Files

    /** The files a pattern stands for, in order; none when nothing is like it. */
    private List<String> files(String pattern) {
        List<String> found = new ArrayList<>();
        found.add(pattern.startsWith("/") ? "/" : "");
        String[] parts = pattern.split("/+");
        boolean folder = pattern.endsWith("/");
        for (int i = pattern.startsWith("/") ? 1 : 0; i < parts.length; i++) {
            boolean last = i == parts.length - 1;
            List<String> next = new ArrayList<>();
            for (String before : found) {
                String start = before.isEmpty() || before.endsWith("/") ? before : before + "/";
                if (!Patterns.wild(parts[i])) {
                    String path = start + Patterns.unquote(parts[i]);
                    if (!last || shell.world().disk().facts(shell.whole(path), false) != null) {
                        next.add(path);
                    }
                    continue;
                }
                List<String> names = shell.world().disk().names(shell.whole(before.isEmpty() ? "." : before));
                for (String name : names) {
                    if ((!name.startsWith(".") || parts[i].startsWith(".")) && Patterns.matches(parts[i], name)) {
                        String path = start + name;
                        if (last && !folder || isFolder(path)) {
                            next.add(path);
                        }
                    }
                }
            }
            found = next;
        }
        if (folder) {
            found.replaceAll(path -> path + "/");
        }
        java.util.Collections.sort(found);
        return found;
    }

    private boolean isFolder(String path) {
        Facts facts = shell.world().disk().facts(shell.whole(path), true);
        return facts != null && facts.folder();
    }
}
