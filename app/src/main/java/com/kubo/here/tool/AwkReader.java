package com.kubo.here.tool;

import com.kubo.here.tool.Awk.Act;
import com.kubo.here.tool.Awk.Expr;
import com.kubo.here.tool.Awk.Odd;
import com.kubo.here.tool.Awk.Place;
import com.kubo.here.tool.Awk.Rule;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Reads a program of {@code awk} and makes of it what {@link Awk} runs. */
final class AwkReader {

    private enum Kind { NUMBER, STRING, REGEX, NAME, CALLED, WORD, SIGN, LINE, END }

    private record Token(Kind kind, String text) {
    }

    /** A function of the program, known by its name before it is read. */
    private static final class Function {
        private Act body;
        private int size;
        private boolean[] arrays = new boolean[0];
        private boolean known;
    }

    private static final Set<String> WORDS = Set.of("BEGIN", "END", "function", "func", "if", "else", "while", "for", "do", "break", "continue",
            "next", "nextfile", "exit", "return", "delete", "in", "getline", "print", "printf");
    private static final Set<String> CALLS = Set.of("length", "substr", "index", "split", "sub", "gsub", "match", "sprintf", "tolower", "toupper",
            "int", "rand", "srand", "sqrt", "exp", "log", "sin", "cos", "atan2", "system", "close", "fflush", "systime", "strftime", "and", "or", "xor",
            "lshift", "rshift", "compl", "gensub");
    private static final String[] SIGNS = {"**=", "&&", "||", "++", "--", "+=", "-=", "*=", "/=", "%=", "^=", "**", "==", "<=", ">=", "!=", "!~", ">>",
            "{", "}", "(", ")", "[", "]", ";", ",", "+", "-", "*", "/", "%", "^", "!", ">", "<", "|", "?", ":", "~", "$", "="};

    final List<Act> first = new ArrayList<>();
    final List<Act> last = new ArrayList<>();
    final List<Rule> rules = new ArrayList<>();

    private final Awk awk;
    private final List<Token> tokens = new ArrayList<>();
    private int at;
    private final Map<String, Function> functions = new HashMap<>();
    /** The names of the function being read, with their place in its frame. */
    private Map<String, Integer> locals = Map.of();
    private boolean[] arrays;
    /** True where a sign would be read as what a line is printed to. */
    private boolean prints;
    private final List<Runnable> later = new ArrayList<>();

    AwkReader(Awk awk, String program) {
        this.awk = awk;
        scan(program);
        blanks();
        while (peek().kind() != Kind.END) {
            item();
            blanks();
        }
        // What a function does with its arrays may only be known once those it calls are read.
        for (int again = 0; again < 8; again++) {
            later.forEach(Runnable::run);
        }
        functions.forEach((name, function) -> {
            if (!function.known) {
                throw new Odd("function " + name + " not defined");
            }
        });
    }

    // Signs

    private void scan(String s) {
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == ' ' || c == '\t' || c == '\r') {
                i++;
            } else if (c == '\\' && i + 1 < s.length() && s.charAt(i + 1) == '\n') {
                i += 2;
            } else if (c == '#') {
                while (i < s.length() && s.charAt(i) != '\n') {
                    i++;
                }
            } else if (c == '\n') {
                tokens.add(new Token(Kind.LINE, "\n"));
                i++;
            } else if (c == '"') {
                int from = ++i;
                while (i < s.length() && s.charAt(i) != '"') {
                    i += s.charAt(i) == '\\' ? 2 : 1;
                }
                if (i >= s.length()) {
                    throw new Odd("runaway string constant \"" + s.substring(from, Math.min(s.length(), from + 20)) + " ...");
                }
                tokens.add(new Token(Kind.STRING, escapes(s.substring(from, i))));
                i++;
            } else if (c == '/' && !operand()) {
                int from = ++i;
                boolean set = false;
                while (i < s.length() && (s.charAt(i) != '/' || set) && s.charAt(i) != '\n') {
                    char now = s.charAt(i);
                    if (now == '\\') {
                        i++;
                    } else if (now == '[' && !set) {
                        set = true;
                        if (i + 1 < s.length() && s.charAt(i + 1) == '^') {
                            i++;
                        }
                        if (i + 1 < s.length() && s.charAt(i + 1) == ']') {
                            i++;
                        }
                    } else if (now == '[' && s.startsWith("[:", i) && s.indexOf(":]", i) > 0) {
                        i = s.indexOf(":]", i) + 1;
                    } else if (now == ']') {
                        set = false;
                    }
                    i++;
                }
                if (i >= s.length() || s.charAt(i) != '/') {
                    throw new Odd("runaway regular expression /" + s.substring(from, Math.min(s.length(), from + 20)) + " ...");
                }
                tokens.add(new Token(Kind.REGEX, s.substring(from, i).replace("\\/", "/")));
                i++;
            } else if (Character.isDigit(c) || c == '.' && i + 1 < s.length() && Character.isDigit(s.charAt(i + 1))) {
                int from = i;
                while (i < s.length() && Character.isDigit(s.charAt(i))) {
                    i++;
                }
                if (i < s.length() && s.charAt(i) == '.') {
                    i++;
                    while (i < s.length() && Character.isDigit(s.charAt(i))) {
                        i++;
                    }
                }
                if (i < s.length() && (s.charAt(i) == 'e' || s.charAt(i) == 'E')) {
                    int e = i + 1;
                    if (e < s.length() && (s.charAt(e) == '-' || s.charAt(e) == '+')) {
                        e++;
                    }
                    if (e < s.length() && Character.isDigit(s.charAt(e))) {
                        i = e;
                        while (i < s.length() && Character.isDigit(s.charAt(i))) {
                            i++;
                        }
                    }
                }
                tokens.add(new Token(Kind.NUMBER, s.substring(from, i)));
            } else if (c == '_' || c < 0x80 && Character.isLetter(c)) {
                int from = i;
                while (i < s.length() && (s.charAt(i) == '_' || s.charAt(i) < 0x80 && Character.isLetterOrDigit(s.charAt(i)))) {
                    i++;
                }
                String name = s.substring(from, i);
                boolean word = WORDS.contains(name) || CALLS.contains(name);
                tokens.add(new Token(word ? Kind.WORD : i < s.length() && s.charAt(i) == '(' ? Kind.CALLED : Kind.NAME, name));
            } else {
                String found = null;
                for (String sign : SIGNS) {
                    if (s.startsWith(sign, i)) {
                        found = sign;
                        break;
                    }
                }
                if (found == null) {
                    throw new Odd("syntax error at source line " + (s.substring(0, i).split("\n", -1).length) + ": '" + c + "'");
                }
                i += found.length();
                tokens.add(new Token(Kind.SIGN, found.equals("**") ? "^" : found.equals("**=") ? "^=" : found));
            }
        }
        tokens.add(new Token(Kind.END, "end of file"));
    }

    /** Whether what was read last is a value: a bar is then a division. */
    private boolean operand() {
        if (tokens.isEmpty()) {
            return false;
        }
        Token before = tokens.get(tokens.size() - 1);
        return switch (before.kind()) {
            case NUMBER, STRING, NAME, REGEX -> true;
            case WORD -> before.text().equals("length");
            case SIGN -> before.text().equals(")") || before.text().equals("]") || before.text().equals("$") || before.text().equals("++")
                    || before.text().equals("--");
            default -> false;
        };
    }

    static String escapes(String s) {
        if (s.indexOf('\\') < 0) {
            return s;
        }
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i++);
            if (c != '\\' || i >= s.length()) {
                out.append(c);
                continue;
            }
            char next = s.charAt(i++);
            switch (next) {
                case 'n' -> out.append('\n');
                case 't' -> out.append('\t');
                case 'r' -> out.append('\r');
                case 'a' -> out.append('\u0007');
                case 'b' -> out.append('\b');
                case 'f' -> out.append('\f');
                case 'v' -> out.append('\u000b');
                case '\\', '"', '/' -> out.append(next);
                case '\n' -> {
                    // The line goes on.
                }
                default -> {
                    if (next >= '0' && next <= '7') {
                        int value = next - '0';
                        for (int many = 0; many < 2 && i < s.length() && s.charAt(i) >= '0' && s.charAt(i) <= '7'; many++) {
                            value = value * 8 + s.charAt(i++) - '0';
                        }
                        out.append((char) (value & 0xff));
                    } else {
                        out.append('\\').append(next);
                    }
                }
            }
        }
        return out.toString();
    }

    private Token peek() {
        return tokens.get(at);
    }

    private Token next() {
        return tokens.get(at++);
    }

    private boolean sees(String text) {
        Token token = peek();
        return token.text().equals(text) && (token.kind() == Kind.SIGN || token.kind() == Kind.WORD);
    }

    private boolean takes(String text) {
        if (sees(text)) {
            at++;
            return true;
        }
        return false;
    }

    private void need(String text) {
        if (!takes(text)) {
            throw odd();
        }
    }

    private Odd odd() {
        int line = 1;
        for (int i = 0; i < at; i++) {
            line += tokens.get(i).kind() == Kind.LINE ? 1 : 0;
        }
        String said = peek().kind() == Kind.LINE ? "newline" : peek().text();
        return new Odd("line " + line + ": syntax error at or near " + said);
    }

    private void blanks() {
        while (peek().kind() == Kind.LINE || sees(";")) {
            at++;
        }
    }

    private void lines() {
        while (peek().kind() == Kind.LINE) {
            at++;
        }
    }

    // Rules

    private void item() {
        if (takes("function") || takes("func")) {
            function();
            return;
        }
        if (takes("BEGIN")) {
            lines();
            first.add(block());
            return;
        }
        if (takes("END")) {
            lines();
            last.add(block());
            return;
        }
        Expr from = null;
        Expr to = null;
        if (!sees("{")) {
            from = expr();
            if (takes(",")) {
                lines();
                to = expr();
            }
        }
        Act act = sees("{") ? block() : () -> {
            awk.say(null, ' ', awk.record() + awk.text(awk.globals.get(awk.ors)));
            return Awk.ON;
        };
        rules.add(new Rule(from, to, act, new boolean[1]));
    }

    private void function() {
        String name = next().text();
        Function function = functions.computeIfAbsent(name, none -> new Function());
        need("(");
        Map<String, Integer> names = new LinkedHashMap<>();
        while (!sees(")")) {
            lines();
            names.put(next().text(), names.size());
            lines();
            if (!takes(",")) {
                break;
            }
        }
        need(")");
        lines();
        function.size = names.size();
        function.arrays = new boolean[names.size()];
        function.known = true;
        locals = names;
        arrays = function.arrays;
        function.body = block();
        locals = Map.of();
        arrays = null;
    }

    private Act block() {
        need("{");
        List<Act> acts = new ArrayList<>();
        blanks();
        while (!sees("}")) {
            acts.add(statement());
            blanks();
        }
        need("}");
        Act[] all = acts.toArray(new Act[0]);
        return all.length == 1 ? all[0] : () -> {
            for (Act act : all) {
                int goes = act.run();
                if (goes != Awk.ON) {
                    return goes;
                }
            }
            return Awk.ON;
        };
    }

    private void end() {
        if (peek().kind() == Kind.LINE || sees(";")) {
            at++;
        } else if (!sees("}") && peek().kind() != Kind.END) {
            throw odd();
        }
    }

    /** One thing to do, after the lines that may come before it. */
    private Act body() {
        lines();
        if (takes(";")) {
            return () -> Awk.ON;
        }
        return statement();
    }

    private Act statement() {
        if (sees("{")) {
            return block();
        }
        if (takes("if")) {
            need("(");
            Expr test = expr();
            need(")");
            Act yes = body();
            int before = at;
            blanks();
            if (takes("else")) {
                Act no = body();
                return () -> Awk.truth(test.get()) ? yes.run() : no.run();
            }
            at = before;
            return () -> Awk.truth(test.get()) ? yes.run() : Awk.ON;
        }
        if (takes("while")) {
            need("(");
            Expr test = expr();
            need(")");
            if (takes(";")) {
                return loop(test, () -> Awk.ON, null, false);
            }
            return loop(test, body(), null, false);
        }
        if (takes("do")) {
            Act body = body();
            blanks();
            need("while");
            need("(");
            Expr test = expr();
            need(")");
            end();
            return loop(test, body, null, true);
        }
        if (takes("for")) {
            return forLoop();
        }
        Act one = simple();
        end();
        return one;
    }

    private Act forLoop() {
        need("(");
        if (peek().kind() == Kind.NAME && tokens.get(at + 1).text().equals("in") && tokens.get(at + 2).kind() == Kind.NAME
                && tokens.get(at + 3).text().equals(")")) {
            Place name = name(next().text());
            next();
            String of = next().text();
            Expr array = array(of);
            need(")");
            Act body = body();
            return () -> {
                for (String key : Awk.array(array.get()).keySet().toArray(new String[0])) {
                    name.set(new Awk.Input(key));
                    int goes = body.run();
                    if (goes == Awk.BREAK) {
                        break;
                    }
                    if (goes > Awk.CONTINUE) {
                        return goes;
                    }
                }
                return Awk.ON;
            };
        }
        Act start = sees(";") ? null : simple();
        need(";");
        lines();
        Expr test = sees(";") ? null : expr();
        need(";");
        lines();
        Act step = sees(")") ? null : simple();
        need(")");
        Act body = takes(";") ? () -> Awk.ON : body();
        Act loop = loop(test, body, step, false);
        return start == null ? loop : () -> {
            start.run();
            return loop.run();
        };
    }

    private Act loop(Expr test, Act body, Act step, boolean after) {
        return () -> {
            boolean first = after;
            int turns = 0;
            while (first || test == null || Awk.truth(test.get())) {
                first = false;
                if ((++turns & 1023) == 0) {
                    awk.call.check();
                }
                int goes = body.run();
                if (goes == Awk.BREAK) {
                    break;
                }
                if (goes > Awk.CONTINUE) {
                    return goes;
                }
                if (step != null) {
                    step.run();
                }
            }
            return Awk.ON;
        };
    }

    private boolean over() {
        return sees(";") || sees("}") || peek().kind() == Kind.LINE || peek().kind() == Kind.END;
    }

    private Act simple() {
        if (takes("next")) {
            return () -> Awk.NEXT;
        }
        if (takes("nextfile")) {
            return () -> Awk.NEXT_FILE;
        }
        if (takes("break")) {
            return () -> Awk.BREAK;
        }
        if (takes("continue")) {
            return () -> Awk.CONTINUE;
        }
        if (takes("exit")) {
            Expr with = over() ? null : expr();
            return () -> {
                if (with != null) {
                    awk.exit((int) Awk.number(with.get()));
                }
                return Awk.EXIT;
            };
        }
        if (takes("return")) {
            Expr with = over() ? null : expr();
            return () -> {
                awk.returned = with == null ? Awk.UNSET : with.get();
                return Awk.RETURN;
            };
        }
        if (takes("delete")) {
            Expr array = array(next().text());
            if (!takes("[")) {
                return () -> {
                    Awk.array(array.get()).clear();
                    return Awk.ON;
                };
            }
            Expr key = key();
            return () -> {
                Awk.array(array.get()).remove(awk.text(key.get()));
                return Awk.ON;
            };
        }
        if (sees("print") || sees("printf")) {
            return print(next().text().equals("printf"));
        }
        Expr one = expr();
        return () -> {
            one.get();
            return Awk.ON;
        };
    }

    private Act print(boolean format) {
        List<Expr> all = new ArrayList<>();
        prints = true;
        if (!over() && !sees(">") && !sees(">>") && !sees("|")) {
            // Brackets around all of what is printed, or around the first thing only.
            int before = at;
            boolean whole = false;
            if (takes("(")) {
                int open = 1;
                int look = at;
                while (open > 0 && tokens.get(look).kind() != Kind.END) {
                    Token token = tokens.get(look++);
                    if (token.kind() == Kind.SIGN) {
                        open += token.text().equals("(") ? 1 : token.text().equals(")") ? -1 : 0;
                    }
                }
                Token then = tokens.get(look);
                whole = then.kind() == Kind.LINE || then.kind() == Kind.END || then.kind() == Kind.SIGN
                        && Set.of(";", "}", ">", ">>", "|").contains(then.text());
                if (whole) {
                    prints = false;
                    list(all, ")");
                    need(")");
                    prints = true;
                } else {
                    at = before;
                }
            }
            if (!whole) {
                list(all, null);
            }
        }
        char how = takes(">") ? 'w' : takes(">>") ? 'a' : takes("|") ? '|' : ' ';
        Expr to = how == ' ' ? null : join();
        prints = false;
        Expr[] values = all.toArray(new Expr[0]);
        return () -> {
            String said;
            if (format) {
                List<Object> given = new ArrayList<>();
                for (int i = 1; i < values.length; i++) {
                    given.add(values[i].get());
                }
                said = awk.format(awk.text(values[0].get()), given);
            } else if (values.length == 0) {
                said = awk.record() + awk.text(awk.globals.get(awk.ors));
            } else if (values.length == 1) {
                said = awk.text(values[0].get(), awk.ofmt) + awk.text(awk.globals.get(awk.ors));
            } else {
                StringBuilder line = new StringBuilder();
                String between = awk.text(awk.globals.get(awk.ofs));
                for (int i = 0; i < values.length; i++) {
                    line.append(i > 0 ? between : "").append(awk.text(values[i].get(), awk.ofmt));
                }
                said = line.append(awk.text(awk.globals.get(awk.ors))).toString();
            }
            awk.say(to == null ? null : awk.text(to.get()), how, said);
            return Awk.ON;
        };
    }

    private void list(List<Expr> all, String end) {
        lines();
        while (end == null || !sees(end)) {
            all.add(expr());
            lines2(end);
            if (!takes(",")) {
                break;
            }
            lines();
        }
    }

    private void lines2(String end) {
        if (end != null) {
            lines();
        }
    }

    // Values

    private Expr expr() {
        Expr left = choice();
        if (left instanceof Place place) {
            for (String op : new String[]{"=", "+=", "-=", "*=", "/=", "%=", "^="}) {
                if (sees(op)) {
                    next();
                    lines();
                    Expr right = expr();
                    return set(place, op, right);
                }
            }
        }
        return left;
    }

    private static Expr set(Place place, String op, Expr right) {
        if (op.equals("=")) {
            return () -> {
                Object value = right.get();
                if (value instanceof Map) {
                    throw new Odd("can't use array in scalar context");
                }
                place.set(value);
                return value;
            };
        }
        char sign = op.charAt(0);
        return () -> {
            double value = work(sign, Awk.number(place.get()), Awk.number(right.get()));
            place.set(value);
            return value;
        };
    }

    private static double work(char sign, double a, double b) {
        switch (sign) {
            case '+':
                return a + b;
            case '-':
                return a - b;
            case '*':
                return a * b;
            case '^':
                return Math.pow(a, b);
            default:
                if (b == 0) {
                    throw new Odd("division by zero" + (sign == '%' ? " in %" : ""));
                }
                return sign == '/' ? a / b : a % b;
        }
    }

    private Expr choice() {
        Expr test = or();
        if (!takes("?")) {
            return test;
        }
        lines();
        Expr yes = expr();
        lines();
        need(":");
        lines();
        Expr no = expr();
        return () -> Awk.truth(test.get()) ? yes.get() : no.get();
    }

    private static Object so(boolean yes) {
        return yes ? ONE : ZERO;
    }

    private static final Double ONE = 1d;
    private static final Double ZERO = 0d;

    private Expr or() {
        Expr left = and();
        while (takes("||")) {
            lines();
            Expr a = left;
            Expr b = and();
            left = () -> so(Awk.truth(a.get()) || Awk.truth(b.get()));
        }
        return left;
    }

    private Expr and() {
        Expr left = in();
        while (takes("&&")) {
            lines();
            Expr a = left;
            Expr b = in();
            left = () -> so(Awk.truth(a.get()) && Awk.truth(b.get()));
        }
        return left;
    }

    private Expr in() {
        Expr left = like();
        while (takes("in")) {
            Expr key = left;
            Expr array = array(next().text());
            left = () -> so(Awk.array(array.get()).containsKey(awk.text(key.get())));
        }
        return left;
    }

    private Expr like() {
        Expr left = compare();
        while (sees("~") || sees("!~")) {
            boolean not = next().text().equals("!~");
            Expr said = left;
            java.util.function.Supplier<Pattern> pattern = regex(this::compare);
            left = () -> so(pattern.get().matcher(awk.text(said.get())).find() != not);
        }
        return left;
    }

    /** Something used as a regular expression: one written as such, or a text that is one. */
    private java.util.function.Supplier<Pattern> regex(java.util.function.Supplier<Expr> other) {
        if (peek().kind() == Kind.REGEX) {
            Pattern pattern = awk.pattern(next().text());
            return () -> pattern;
        }
        Expr said = other.get();
        return () -> awk.pattern(awk.text(said.get()));
    }

    private Expr compare() {
        Expr left = join();
        while (true) {
            String op = null;
            for (String one : new String[]{"<=", "==", "!=", ">=", "<", ">"}) {
                if (sees(one) && !(prints && one.equals(">"))) {
                    op = one;
                    break;
                }
            }
            if (op == null) {
                return left;
            }
            next();
            Expr a = left;
            Expr b = join();
            left = switch (op) {
                case "<=" -> () -> so(awk.compare(a.get(), b.get()) <= 0);
                case "==" -> () -> so(awk.compare(a.get(), b.get()) == 0);
                case "!=" -> () -> so(awk.compare(a.get(), b.get()) != 0);
                case ">=" -> () -> so(awk.compare(a.get(), b.get()) >= 0);
                case "<" -> () -> so(awk.compare(a.get(), b.get()) < 0);
                default -> () -> so(awk.compare(a.get(), b.get()) > 0);
            };
        }
    }

    private Expr join() {
        Expr left = sum();
        while (true) {
            if (sees("|") && tokens.get(at + 1).text().equals("getline") && tokens.get(at + 1).kind() == Kind.WORD) {
                at += 2;
                Expr command = left;
                Place place = placed();
                left = () -> awk.line(awk.text(command.get()), true, place);
                continue;
            }
            Token token = peek();
            boolean goes = switch (token.kind()) {
                case NUMBER, STRING, REGEX, NAME, CALLED -> true;
                case WORD -> CALLS.contains(token.text());
                case SIGN -> token.text().equals("$") || token.text().equals("(") || token.text().equals("!") || token.text().equals("-")
                        || token.text().equals("+") || token.text().equals("++") || token.text().equals("--");
                default -> false;
            };
            if (!goes) {
                return left;
            }
            Expr a = left;
            Expr b = sum();
            left = () -> awk.text(a.get()).concat(awk.text(b.get()));
        }
    }

    private Expr sum() {
        Expr left = product();
        while (sees("+") || sees("-")) {
            char sign = next().text().charAt(0);
            Expr a = left;
            Expr b = product();
            left = sign == '+' ? () -> Awk.number(a.get()) + Awk.number(b.get()) : () -> Awk.number(a.get()) - Awk.number(b.get());
        }
        return left;
    }

    private Expr product() {
        Expr left = unary();
        while (sees("*") || sees("/") || sees("%")) {
            char sign = next().text().charAt(0);
            Expr a = left;
            Expr b = unary();
            left = () -> work(sign, Awk.number(a.get()), Awk.number(b.get()));
        }
        return left;
    }

    private Expr unary() {
        if (takes("!")) {
            Expr one = unary();
            return () -> so(!Awk.truth(one.get()));
        }
        if (takes("-")) {
            Expr one = unary();
            return () -> -Awk.number(one.get());
        }
        if (takes("+")) {
            Expr one = unary();
            return () -> Awk.number(one.get());
        }
        return power();
    }

    private Expr power() {
        Expr left = step();
        if (takes("^")) {
            Expr right = sees("-") || sees("+") || sees("!") ? unary() : power();
            return () -> Math.pow(Awk.number(left.get()), Awk.number(right.get()));
        }
        return left;
    }

    private Expr step() {
        if (sees("++") || sees("--")) {
            double by = next().text().equals("++") ? 1 : -1;
            if (!(single() instanceof Place place)) {
                throw odd();
            }
            return () -> {
                double value = Awk.number(place.get()) + by;
                place.set(value);
                return value;
            };
        }
        Expr one = single();
        if (one instanceof Place place && (sees("++") || sees("--"))) {
            double by = next().text().equals("++") ? 1 : -1;
            return () -> {
                double value = Awk.number(place.get());
                place.set(value + by);
                return value;
            };
        }
        return one;
    }

    /** Where a line that is read goes, when that is said. */
    private Place placed() {
        if (sees("$") || peek().kind() == Kind.NAME) {
            return (Place) single();
        }
        return null;
    }

    private Expr key() {
        List<Expr> parts = new ArrayList<>();
        boolean before = prints;
        prints = false;
        list(parts, "]");
        prints = before;
        need("]");
        return joined(parts);
    }

    private Expr joined(List<Expr> parts) {
        if (parts.size() == 1) {
            return parts.get(0);
        }
        return () -> {
            StringBuilder said = new StringBuilder();
            for (int i = 0; i < parts.size(); i++) {
                said.append(i > 0 ? awk.text(awk.globals.get(awk.subsep)) : "").append(awk.text(parts.get(i).get()));
            }
            return said.toString();
        };
    }

    private Expr single() {
        Token token = next();
        switch (token.kind()) {
            case NUMBER -> {
                Double value = Double.valueOf(token.text());
                return () -> value;
            }
            case STRING -> {
                String value = token.text();
                return () -> value;
            }
            case REGEX -> {
                Pattern pattern = awk.pattern(token.text());
                return () -> so(pattern.matcher(awk.record()).find());
            }
            case CALLED -> {
                return called(token.text());
            }
            case NAME -> {
                if (takes("[")) {
                    Expr array = array(token.text());
                    Expr key = key();
                    return new Place() {
                        @Override
                        public Object get() {
                            Map<String, Object> all = Awk.array(array.get());
                            String at = awk.text(key.get());
                            Object value = all.get(at);
                            if (value == null) {
                                all.put(at, Awk.UNSET);
                                return Awk.UNSET;
                            }
                            return value;
                        }

                        @Override
                        public void set(Object value) {
                            String at = awk.text(key.get());
                            Awk.array(array.get()).put(at, value);
                        }
                    };
                }
                return name(token.text());
            }
            case WORD -> {
                if (token.text().equals("getline")) {
                    Place place = placed();
                    if (takes("<")) {
                        Expr from = step();
                        return () -> awk.line(awk.text(from.get()), false, place);
                    }
                    return () -> awk.line(null, false, place);
                }
                if (CALLS.contains(token.text())) {
                    return known(token.text());
                }
            }
            case SIGN -> {
                if (token.text().equals("$")) {
                    Expr which = sees("-") || sees("+") || sees("!") ? unary() : step();
                    return new Place() {
                        @Override
                        public Object get() {
                            return awk.field(Awk.number(which.get()));
                        }

                        @Override
                        public void set(Object value) {
                            awk.field(Awk.number(which.get()), value);
                        }
                    };
                }
                if (token.text().equals("(")) {
                    boolean before = prints;
                    prints = false;
                    List<Expr> parts = new ArrayList<>();
                    list(parts, ")");
                    need(")");
                    prints = before;
                    if (parts.isEmpty()) {
                        throw odd();
                    }
                    Expr one = joined(parts);
                    return () -> one.get();
                }
            }
            default -> {
                // Nothing that has a value.
            }
        }
        at--;
        throw odd();
    }

    private Place name(String name) {
        Integer local = locals.get(name);
        if (local != null) {
            int slot = local;
            return new Named(name) {
                @Override
                public Object get() {
                    return awk.frame[slot];
                }

                @Override
                public void set(Object value) {
                    awk.frame[slot] = value;
                }
            };
        }
        if (name.equals("NF")) {
            return new Place() {
                @Override
                public Object get() {
                    return awk.fields();
                }

                @Override
                public void set(Object value) {
                    awk.fields((int) Awk.number(value));
                }
            };
        }
        int slot = awk.slot(name);
        return new Named(name) {
            @Override
            public Object get() {
                return awk.globals.get(slot);
            }

            @Override
            public void set(Object value) {
                awk.globals.set(slot, value);
            }
        };
    }

    /** A variable by itself: given to a function, it may be an array. */
    private abstract static class Named implements Place {
        final String name;

        Named(String name) {
            this.name = name;
        }

        Object array() {
            Object value = get();
            if (value == Awk.UNSET) {
                value = new LinkedHashMap<String, Object>();
                set(value);
            }
            return value;
        }
    }

    private Expr array(String name) {
        Integer local = locals.get(name);
        if (local != null && arrays != null) {
            arrays[local] = true;
        }
        Place place = name(name);
        return ((Named) place)::array;
    }

    private Expr called(String name) {
        Function function = functions.computeIfAbsent(name, none -> new Function());
        need("(");
        List<Expr> given = new ArrayList<>();
        boolean before = prints;
        prints = false;
        list(given, ")");
        prints = before;
        need(")");
        // An array that is only passed on is one here too.
        boolean[] mine = arrays;
        Map<String, Integer> here = locals;
        if (mine != null) {
            later.add(() -> {
                for (int i = 0; i < given.size() && i < function.arrays.length; i++) {
                    if (function.arrays[i] && given.get(i) instanceof Named named && here.containsKey(named.name)) {
                        mine[here.get(named.name)] = true;
                    }
                }
            });
        }
        return () -> {
            if (given.size() > function.size) {
                throw new Odd("function " + name + " called with more arguments than declared");
            }
            Object[] frame = new Object[function.size];
            for (int i = 0; i < frame.length; i++) {
                if (i >= given.size()) {
                    frame[i] = Awk.UNSET;
                } else if (function.arrays[i] && given.get(i) instanceof Named named) {
                    frame[i] = named.array();
                } else {
                    frame[i] = given.get(i).get();
                }
            }
            Object[] outside = awk.frame;
            awk.frame = frame;
            awk.returned = Awk.UNSET;
            try {
                int goes = function.body.run();
                if (goes == Awk.EXIT || goes == Awk.NEXT) {
                    throw new Odd((goes == Awk.EXIT ? "exit" : "next") + " inside of a function is not done here");
                }
            } finally {
                awk.frame = outside;
            }
            Object value = awk.returned;
            awk.returned = Awk.UNSET;
            return value;
        };
    }

    /** The functions that are part of the language. */
    private Expr known(String name) {
        if (name.equals("length") && !sees("(")) {
            return () -> (double) awk.record().length();
        }
        need("(");
        boolean before = prints;
        prints = false;
        try {
            lines();
            switch (name) {
                case "split" -> {
                    Expr said = expr();
                    need(",");
                    lines();
                    Expr into = array(next().text());
                    java.util.function.Supplier<String> by = () -> awk.text(awk.globals.get(awk.fs));
                    if (takes(",")) {
                        lines();
                        if (peek().kind() == Kind.REGEX) {
                            String regex = next().text();
                            // One sign written as an expression is an expression all the same.
                            String kept = regex.length() == 1 && ".*+?^$|()[]{}\\".indexOf(regex.charAt(0)) < 0 && !regex.equals(" ") ? regex : "(" + regex + ")";
                            by = () -> kept;
                        } else {
                            Expr sign = expr();
                            by = () -> awk.text(sign.get());
                        }
                    }
                    java.util.function.Supplier<String> cut = by;
                    return () -> {
                        String text = awk.text(said.get());
                        return awk.split(text, Awk.array(into.get()), cut.get());
                    };
                }
                case "sub", "gsub" -> {
                    java.util.function.Supplier<Pattern> pattern = regex(this::expr);
                    need(",");
                    lines();
                    Expr with = expr();
                    Place place = null;
                    if (takes(",")) {
                        lines();
                        Expr in = expr();
                        if (!(in instanceof Place found)) {
                            throw odd();
                        }
                        place = found;
                    }
                    Place in = place == null ? new Place() {
                        @Override
                        public Object get() {
                            return awk.record();
                        }

                        @Override
                        public void set(Object value) {
                            awk.field(0, value);
                        }
                    } : place;
                    boolean all = name.equals("gsub");
                    return () -> awk.replace(pattern.get(), awk.text(with.get()), in, all);
                }
                case "match" -> {
                    Expr said = expr();
                    need(",");
                    lines();
                    java.util.function.Supplier<Pattern> pattern = regex(this::expr);
                    return () -> awk.match(awk.text(said.get()), pattern.get());
                }
                default -> {
                    if (name.equals("length") && peek().kind() == Kind.NAME && tokens.get(at + 1).text().equals(")")) {
                        Place one = name(peek().text());
                        next();
                        return () -> {
                            Object value = one.get();
                            return (double) (value instanceof Map<?, ?> map ? map.size() : awk.text(value).length());
                        };
                    }
                    List<Expr> given = new ArrayList<>();
                    list(given, ")");
                    return known(name, given);
                }
            }
        } finally {
            lines();
            need(")");
            prints = before;
        }
    }

    private Expr known(String name, List<Expr> given) {
        int many = given.size();
        Expr a = many > 0 ? given.get(0) : null;
        Expr b = many > 1 ? given.get(1) : null;
        Expr c = many > 2 ? given.get(2) : null;
        int least = switch (name) {
            case "substr", "index", "atan2", "and", "or", "xor", "lshift", "rshift" -> 2;
            case "length", "rand", "srand", "fflush", "systime", "strftime" -> 0;
            case "gensub" -> 3;
            default -> 1;
        };
        if (many < least) {
            throw new Odd("not enough arguments to " + name);
        }
        return switch (name) {
            case "length" -> a == null ? () -> (double) awk.record().length() : () -> (double) awk.text(a.get()).length();
            case "substr" -> () -> Awk.part(awk.text(a.get()), Awk.number(b.get()), c == null ? Double.POSITIVE_INFINITY : Awk.number(c.get()));
            case "index" -> () -> (double) (awk.text(a.get()).indexOf(awk.text(b.get())) + 1);
            case "sprintf" -> () -> {
                List<Object> values = new ArrayList<>();
                for (int i = 1; i < given.size(); i++) {
                    values.add(given.get(i).get());
                }
                return awk.format(awk.text(a.get()), values);
            };
            case "tolower" -> () -> letters(awk.text(a.get()), false);
            case "toupper" -> () -> letters(awk.text(a.get()), true);
            case "int" -> () -> {
                double value = Awk.number(a.get());
                return value < 0 ? Math.ceil(value) : Math.floor(value);
            };
            case "sqrt" -> () -> Math.sqrt(Awk.number(a.get()));
            case "exp" -> () -> Math.exp(Awk.number(a.get()));
            case "log" -> () -> Math.log(Awk.number(a.get()));
            case "sin" -> () -> Math.sin(Awk.number(a.get()));
            case "cos" -> () -> Math.cos(Awk.number(a.get()));
            case "atan2" -> () -> Math.atan2(Awk.number(a.get()), Awk.number(b.get()));
            case "rand" -> awk::random;
            case "srand" -> () -> awk.seed(a == null ? System.currentTimeMillis() / 1000d : Awk.number(a.get()));
            case "system" -> () -> awk.system(awk.text(a.get()));
            case "close" -> () -> awk.close(awk.text(a.get()));
            case "fflush" -> () -> {
                awk.flush();
                return ZERO;
            };
            case "systime" -> () -> (double) (System.currentTimeMillis() / 1000);
            case "strftime" -> () -> Dates.format(a == null ? "%a %b %e %H:%M:%S %Z %Y" : awk.text(a.get()),
                    b == null ? System.currentTimeMillis() / 1000 : (long) Awk.number(b.get()), 0, java.time.ZoneId.systemDefault());
            case "and" -> () -> (double) ((long) Awk.number(a.get()) & (long) Awk.number(b.get()));
            case "or" -> () -> (double) ((long) Awk.number(a.get()) | (long) Awk.number(b.get()));
            case "xor" -> () -> (double) ((long) Awk.number(a.get()) ^ (long) Awk.number(b.get()));
            case "lshift" -> () -> (double) ((long) Awk.number(a.get()) << (long) Awk.number(b.get()));
            case "rshift" -> () -> (double) ((long) Awk.number(a.get()) >>> (long) Awk.number(b.get()));
            default -> throw new Odd("function " + name + " is not known here");
        };
    }

    private static String letters(String text, boolean up) {
        StringBuilder out = new StringBuilder(text);
        for (int i = 0; i < out.length(); i++) {
            char c = out.charAt(i);
            if (up && c >= 'a' && c <= 'z' || !up && c >= 'A' && c <= 'Z') {
                out.setCharAt(i, (char) (c ^ 0x20));
            }
        }
        return out.toString();
    }
}
