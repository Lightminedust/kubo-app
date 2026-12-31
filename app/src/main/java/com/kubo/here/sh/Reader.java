package com.kubo.here.sh;

import com.kubo.here.sh.Node.Part;
import com.kubo.here.sh.Node.Redirect;
import com.kubo.here.sh.Node.Word;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Reads a script of sh, as POSIX defines it. */
public final class Reader {

    /** A script that is not one. */
    public static final class Odd extends RuntimeException {
        Odd(String said) {
            super(said, null, false, false);
        }
    }

    private enum Kind { WORD, SIGN, NUMBER, LINE, END }

    private record Token(Kind kind, String text, Word word) {

        boolean is(String sign) {
            return kind == Kind.SIGN && text.equals(sign);
        }
    }

    /** A text that follows the line it is asked on. */
    private record Here(String end, boolean quoted, boolean tabs, Word into) {
    }

    private static final String[] SIGNS = {"<<-", "&&", "||", ";;", "<<", ">>", "<&", ">&", "<>", ">|", "&", "|", ";", "<", ">", "(", ")"};
    private static final Set<String> TO = Set.of("<", ">", ">>", "<<", "<<-", "<&", ">&", "<>", ">|");
    private static final String STOPS = " \t\n;&|<>()";
    private static final Set<String> OPENERS = Set.of("{", "if", "while", "until", "for", "case");

    private final String s;
    private int at;
    private Token ahead;
    private List<Here> waiting = new ArrayList<>();

    private Reader(String script) {
        this.s = script;
    }

    /** @throws Odd when it cannot be read */
    public static Node read(String script) {
        Reader reader = new Reader(script);
        Node all = reader.body();
        if (reader.peek().kind() != Kind.END) {
            throw reader.odd();
        }
        return all;
    }

    // Commands

    private Node body(String... ends) {
        List<Node> items = new ArrayList<>();
        lines();
        while (!over(ends)) {
            Node one = either();
            if (peek().is("&")) {
                next();
                one = new Node.Aside(one);
            } else if (peek().is(";")) {
                next();
            } else if (peek().kind() != Kind.LINE && !over(ends)) {
                throw odd();
            }
            items.add(one);
            lines();
        }
        return items.size() == 1 ? items.get(0) : new Node.Sequence(List.copyOf(items));
    }

    private boolean over(String[] ends) {
        Token token = peek();
        if (token.kind() == Kind.END || token.is(")") || token.is(";;")) {
            return true;
        }
        for (String end : ends) {
            if (word(token, end)) {
                return true;
            }
        }
        return false;
    }

    private Node either() {
        Node first = pipeline();
        while (peek().is("&&") || peek().is("||")) {
            boolean and = next().is("&&");
            lines();
            first = new Node.Either(first, and, pipeline());
        }
        return first;
    }

    private Node pipeline() {
        boolean not = false;
        while (word(peek(), "!")) {
            next();
            not = !not;
        }
        List<Node> stages = new ArrayList<>();
        stages.add(command());
        while (peek().is("|")) {
            next();
            lines();
            stages.add(command());
        }
        return stages.size() == 1 && !not ? stages.get(0) : new Node.Pipeline(List.copyOf(stages), not);
    }

    private Node command() {
        Token token = peek();
        if (token.is("(")) {
            next();
            Node body = body();
            sign(")");
            return bound(new Node.Sub(body));
        }
        String opener = token.kind() == Kind.WORD ? token.word().bare() : null;
        if (opener == null || !OPENERS.contains(opener)) {
            return simple();
        }
        next();
        return bound(switch (opener) {
            case "{" -> {
                Node body = body("}");
                need("}");
                yield body;
            }
            case "if" -> decision();
            case "for" -> loop();
            case "case" -> choice();
            default -> {
                Node test = body("do");
                need("do");
                Node body = body("done");
                need("done");
                yield new Node.While(test, opener.equals("until"), body);
            }
        });
    }

    private Node decision() {
        List<Node.Branch> branches = new ArrayList<>();
        Node otherwise = null;
        Node test = body("then");
        need("then");
        branches.add(new Node.Branch(test, body("elif", "else", "fi")));
        while (true) {
            if (word(peek(), "elif")) {
                next();
                test = body("then");
                need("then");
                branches.add(new Node.Branch(test, body("elif", "else", "fi")));
            } else if (word(peek(), "else")) {
                next();
                otherwise = body("fi");
            } else {
                need("fi");
                return new Node.If(List.copyOf(branches), otherwise);
            }
        }
    }

    private Node loop() {
        Token name = next();
        if (name.kind() != Kind.WORD || name.word().bare() == null) {
            throw odd();
        }
        lines();
        List<Word> in = null;
        if (word(peek(), "in")) {
            next();
            in = new ArrayList<>();
            while (peek().kind() == Kind.WORD) {
                in.add(next().word());
            }
        }
        if (peek().is(";")) {
            next();
        }
        lines();
        need("do");
        Node body = body("done");
        need("done");
        return new Node.For(name.word().bare(), in, body);
    }

    private Node choice() {
        Token what = next();
        if (what.kind() != Kind.WORD) {
            throw odd();
        }
        lines();
        need("in");
        lines();
        List<Node.Arm> arms = new ArrayList<>();
        while (!word(peek(), "esac")) {
            if (peek().is("(")) {
                next();
            }
            List<Word> patterns = new ArrayList<>();
            do {
                if (!patterns.isEmpty()) {
                    next();
                }
                Token pattern = next();
                if (pattern.kind() != Kind.WORD) {
                    throw odd();
                }
                patterns.add(pattern.word());
            } while (peek().is("|"));
            sign(")");
            Node body = body("esac");
            arms.add(new Node.Arm(List.copyOf(patterns), body));
            if (peek().is(";;")) {
                next();
            }
            lines();
        }
        next();
        return new Node.Case(what.word(), List.copyOf(arms));
    }

    private Node bound(Node body) {
        List<Redirect> redirects = new ArrayList<>();
        while (peek().kind() == Kind.NUMBER || peek().kind() == Kind.SIGN && TO.contains(peek().text())) {
            redirects.add(redirect());
        }
        return redirects.isEmpty() ? body : new Node.Bound(body, List.copyOf(redirects));
    }

    private Node simple() {
        List<Node.Assign> sets = new ArrayList<>();
        List<Word> words = new ArrayList<>();
        List<Redirect> redirects = new ArrayList<>();
        while (true) {
            Token token = peek();
            if (token.kind() == Kind.NUMBER || token.kind() == Kind.SIGN && TO.contains(token.text())) {
                redirects.add(redirect());
                continue;
            }
            if (token.kind() != Kind.WORD) {
                break;
            }
            next();
            Node.Assign set = words.isEmpty() ? assign(token.word()) : null;
            if (set != null) {
                sets.add(set);
                continue;
            }
            words.add(token.word());
            if (words.size() == 1 && sets.isEmpty() && redirects.isEmpty() && peek().is("(")) {
                String name = token.word().bare();
                next();
                sign(")");
                lines();
                if (name == null) {
                    throw odd();
                }
                return new Node.Function(name, command());
            }
        }
        if (sets.isEmpty() && words.isEmpty() && redirects.isEmpty()) {
            throw odd();
        }
        return new Node.Simple(List.copyOf(sets), List.copyOf(words), List.copyOf(redirects));
    }

    /** {@code name=value}, or null when it is not. */
    private static Node.Assign assign(Word word) {
        if (word.parts().isEmpty() || !(word.parts().get(0) instanceof Part.Text first) || first.quoted()) {
            return null;
        }
        int equal = first.text().indexOf('=');
        if (equal <= 0 || !named(first.text().substring(0, equal))) {
            return null;
        }
        List<Part> rest = new ArrayList<>(word.parts());
        String after = first.text().substring(equal + 1);
        if (after.isEmpty()) {
            rest.remove(0);
        } else {
            rest.set(0, new Part.Text(after, false));
        }
        return new Node.Assign(first.text().substring(0, equal), new Word(List.copyOf(rest)));
    }

    static boolean named(String text) {
        for (int i = 0; i < text.length(); i++) {
            if (!named(text.charAt(i), i == 0)) {
                return false;
            }
        }
        return !text.isEmpty();
    }

    private static boolean named(char c, boolean first) {
        return c == '_' || c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || !first && c >= '0' && c <= '9';
    }

    private Redirect redirect() {
        int fd = -1;
        if (peek().kind() == Kind.NUMBER) {
            fd = Integer.parseInt(next().text());
        }
        String op = next().text();
        if (fd < 0) {
            fd = op.startsWith("<") ? 0 : 1;
        }
        if (op.startsWith("<<")) {
            // Its text comes after the line: what ends it is read as it is written.
            Token end = next();
            if (end.kind() != Kind.WORD) {
                throw odd();
            }
            StringBuilder name = new StringBuilder();
            boolean quoted = false;
            for (Part part : end.word().parts()) {
                if (!(part instanceof Part.Text text)) {
                    throw odd();
                }
                name.append(text.text());
                quoted |= text.quoted();
            }
            Word into = new Word(new ArrayList<>());
            waiting.add(new Here(name.toString(), quoted, op.equals("<<-"), into));
            return new Redirect(fd, "<<", into);
        }
        Token target = next();
        if (target.kind() == Kind.NUMBER) {
            return new Redirect(fd, op, new Word(List.of(new Part.Text(target.text(), false))));
        }
        if (target.kind() != Kind.WORD) {
            throw odd();
        }
        return new Redirect(fd, op, target.word());
    }

    // Signs

    private Token peek() {
        if (ahead == null) {
            ahead = scan();
        }
        return ahead;
    }

    private Token next() {
        Token token = peek();
        ahead = null;
        return token;
    }

    private void lines() {
        while (peek().kind() == Kind.LINE) {
            next();
        }
    }

    private static boolean word(Token token, String text) {
        return token.kind() == Kind.WORD && text.equals(token.word().bare());
    }

    private void need(String text) {
        lines();
        if (!word(peek(), text)) {
            throw odd();
        }
        next();
    }

    private void sign(String text) {
        lines();
        if (!peek().is(text)) {
            throw odd();
        }
        next();
    }

    private Odd odd() {
        Token token = ahead;
        String said = token == null || token.kind() == Kind.END ? "end of file" : token.kind() == Kind.LINE ? "newline"
                : token.word() != null && token.word().bare() != null ? token.word().bare() : token.text();
        return new Odd("Syntax error: \"" + said + "\" unexpected");
    }

    private Token scan() {
        while (at < s.length()) {
            char c = s.charAt(at);
            if (c == ' ' || c == '\t') {
                at++;
            } else if (c == '\\' && at + 1 < s.length() && s.charAt(at + 1) == '\n') {
                at += 2;
            } else if (c == '#') {
                while (at < s.length() && s.charAt(at) != '\n') {
                    at++;
                }
            } else {
                break;
            }
        }
        if (at >= s.length()) {
            heres();
            return new Token(Kind.END, "", null);
        }
        if (s.charAt(at) == '\n') {
            at++;
            heres();
            return new Token(Kind.LINE, "\n", null);
        }
        for (String sign : SIGNS) {
            if (s.startsWith(sign, at)) {
                at += sign.length();
                return new Token(Kind.SIGN, sign, null);
            }
        }
        int digits = at;
        while (digits < s.length() && Character.isDigit(s.charAt(digits))) {
            digits++;
        }
        if (digits > at && digits - at < 3 && digits < s.length() && (s.charAt(digits) == '<' || s.charAt(digits) == '>')) {
            String number = s.substring(at, digits);
            at = digits;
            return new Token(Kind.NUMBER, number, null);
        }
        return new Token(Kind.WORD, "", loose(STOPS));
    }

    /** The texts asked on the line that ends here. */
    private void heres() {
        List<Here> now = waiting;
        waiting = new ArrayList<>();
        for (Here here : now) {
            StringBuilder text = new StringBuilder();
            while (at < s.length()) {
                int end = s.indexOf('\n', at);
                String line = s.substring(at, end < 0 ? s.length() : end);
                at = end < 0 ? s.length() : end + 1;
                if (here.tabs()) {
                    line = line.replaceFirst("^\t+", "");
                }
                if (line.equals(here.end())) {
                    break;
                }
                text.append(line).append('\n');
            }
            if (here.quoted()) {
                here.into().parts().add(new Part.Text(text.toString(), true));
            } else {
                Reader inside = new Reader(text.toString());
                inside.quoted(here.into().parts(), '\0', false);
            }
        }
    }

    // Words

    /** A word up to one of these signs outside of quotes. */
    private Word loose(String stops) {
        List<Part> parts = new ArrayList<>();
        StringBuilder text = new StringBuilder();
        while (at < s.length()) {
            char c = s.charAt(at);
            if (stops.indexOf(c) >= 0) {
                break;
            }
            if (c == '\\') {
                at++;
                if (at >= s.length()) {
                    text.append('\\');
                } else if (s.charAt(at) == '\n') {
                    at++;
                } else {
                    flush(parts, text);
                    parts.add(new Part.Text(String.valueOf(s.charAt(at++)), true));
                }
            } else if (c == '\'') {
                flush(parts, text);
                int end = s.indexOf('\'', at + 1);
                if (end < 0) {
                    throw new Odd("Syntax error: Unterminated quoted string");
                }
                parts.add(new Part.Text(s.substring(at + 1, end), true));
                at = end + 1;
            } else if (c == '"') {
                flush(parts, text);
                at++;
                int before = parts.size();
                quoted(parts, '"', false);
                if (parts.size() == before) {
                    parts.add(new Part.Text("", true));
                }
                if (at >= s.length()) {
                    throw new Odd("Syntax error: Unterminated quoted string");
                }
                at++;
            } else if (c == '$' || c == '`') {
                Part value = value(false);
                if (value == null) {
                    text.append(c);
                    at++;
                } else {
                    flush(parts, text);
                    parts.add(value);
                }
            } else {
                text.append(c);
                at++;
            }
        }
        flush(parts, text);
        return new Word(List.copyOf(parts));
    }

    private static void flush(List<Part> parts, StringBuilder text) {
        if (!text.isEmpty()) {
            parts.add(new Part.Text(text.toString(), false));
            text.setLength(0);
        }
    }

    /**
     * What is between double quotes, or what is read as if it were.
     *
     * @param end   what ends it, left unread; 0 when nothing does before the end of the text
     * @param inner true inside of ${ }, where quotes may open again
     */
    private void quoted(List<Part> parts, char end, boolean inner) {
        StringBuilder text = new StringBuilder();
        while (at < s.length()) {
            char c = s.charAt(at);
            if (c == end && end != 0) {
                break;
            }
            if (c == '\\' && at + 1 < s.length()) {
                char next = s.charAt(at + 1);
                if (next == '\n') {
                    at += 2;
                } else if (next == '$' || next == '`' || next == '\\' || next == '"' && end != 0 || next == end && end != 0) {
                    text.append(next);
                    at += 2;
                } else {
                    text.append(c);
                    at++;
                }
            } else if (inner && c == '"') {
                at++;
                if (!text.isEmpty()) {
                    parts.add(new Part.Text(text.toString(), true));
                    text.setLength(0);
                }
                quoted(parts, '"', false);
                at++;
            } else if (c == '$' || c == '`') {
                Part value = value(true);
                if (value == null) {
                    text.append(c);
                    at++;
                } else {
                    if (!text.isEmpty()) {
                        parts.add(new Part.Text(text.toString(), true));
                        text.setLength(0);
                    }
                    parts.add(value);
                }
            } else {
                text.append(c);
                at++;
            }
        }
        if (!text.isEmpty()) {
            parts.add(new Part.Text(text.toString(), true));
        }
    }

    /** What starts with a dollar or a backquote, or null for a dollar that is only one. */
    private Part value(boolean quoted) {
        if (s.charAt(at) == '`') {
            StringBuilder inside = new StringBuilder();
            at++;
            while (at < s.length() && s.charAt(at) != '`') {
                char c = s.charAt(at++);
                if (c == '\\' && at < s.length() && ("`\\$".indexOf(s.charAt(at)) >= 0 || quoted && s.charAt(at) == '"')) {
                    c = s.charAt(at++);
                }
                inside.append(c);
            }
            at++;
            return new Part.Output(read(inside.toString()), quoted);
        }
        if (at + 1 >= s.length()) {
            return null;
        }
        char c = s.charAt(at + 1);
        if (c == '(') {
            int sum = s.startsWith("((", at + 1) ? closed(at + 3) : -1;
            if (sum >= 0) {
                Reader inside = new Reader(s.substring(at + 3, sum));
                List<Part> parts = new ArrayList<>();
                inside.quoted(parts, '\0', false);
                at = sum + 2;
                return new Part.Sum(new Word(List.copyOf(parts)), quoted);
            }
            at += 2;
            Token before = ahead;
            List<Here> outside = waiting;
            ahead = null;
            waiting = new ArrayList<>();
            Node body = body();
            if (!peek().is(")")) {
                throw odd();
            }
            ahead = before;
            waiting = outside;
            return new Part.Output(body, quoted);
        }
        if (c == '{') {
            at += 2;
            return braces(quoted);
        }
        if (named(c, true)) {
            int end = at + 2;
            while (end < s.length() && named(s.charAt(end), false)) {
                end++;
            }
            String name = s.substring(at + 1, end);
            at = end;
            return new Part.Value(name, "", null, quoted);
        }
        if (Character.isDigit(c) || "@*#?-$!".indexOf(c) >= 0) {
            at += 2;
            return new Part.Value(String.valueOf(c), "", null, quoted);
        }
        return null;
    }

    /** Where the two brackets that end a sum are, or -1 when they are not together: it is a command then. */
    private int closed(int from) {
        int open = 0;
        for (int i = from; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '(') {
                open++;
            } else if (c == ')') {
                if (open == 0) {
                    return i + 1 < s.length() && s.charAt(i + 1) == ')' ? i : -1;
                }
                open--;
            }
        }
        return -1;
    }

    private Part braces(boolean quoted) {
        int from = at;
        if (s.startsWith("#", at) && at + 1 < s.length() && s.charAt(at + 1) != '}' && "-=?+:%".indexOf(s.charAt(at + 1)) < 0) {
            int end = s.indexOf('}', at);
            String name = s.substring(at + 1, Math.max(at + 1, end));
            if (end < 0 || !named(name) && !name.matches("[0-9]+|[@*#?$!-]")) {
                throw new Odd("Bad substitution");
            }
            at = end + 1;
            return new Part.Value(name, "length", null, quoted);
        }
        while (at < s.length() && named(s.charAt(at), false)) {
            at++;
        }
        if (at == from && at < s.length() && "@*#?-$!".indexOf(s.charAt(at)) >= 0) {
            at++;
        }
        String name = s.substring(from, at);
        if (at >= s.length() || !named(name) && !name.matches("[0-9]+|[@*#?$!-]")) {
            throw new Odd("Bad substitution");
        }
        if (s.charAt(at) == '}') {
            at++;
            return new Part.Value(name, "", null, quoted);
        }
        int op = at;
        if (s.charAt(at) == ':') {
            at++;
        }
        if (at >= s.length() || "-=?+#%".indexOf(s.charAt(at)) < 0 || at > op && "#%".indexOf(s.charAt(at)) >= 0) {
            throw new Odd("Bad substitution");
        }
        char sign = s.charAt(at++);
        boolean cuts = sign == '#' || sign == '%';
        if (cuts && at < s.length() && s.charAt(at) == sign) {
            at++;
        }
        String done = s.substring(op, at);
        Word arg;
        if (quoted && !cuts) {
            List<Part> parts = new ArrayList<>();
            quoted(parts, '}', true);
            arg = new Word(List.copyOf(parts));
        } else {
            arg = loose("}");
        }
        if (at >= s.length()) {
            throw new Odd("Syntax error: Missing '}'");
        }
        at++;
        return new Part.Value(name, done, arg, quoted);
    }
}
