package com.kubo.databases.sql;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.Db.Engine;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/** SQL as it is written: its words, where each statement ends, and what it does to the data. */
public final class SqlText {

    public enum Kind { WORD, NAME, TEXT, NUMBER, COMMENT, SIGN }

    /** @param open a quote or a comment that is not closed */
    public record Token(int start, int end, Kind kind, String text, boolean open) {

        public boolean is(String word) {
            return kind == Kind.WORD && text.equalsIgnoreCase(word);
        }

        public boolean sign(String sign) {
            return kind == Kind.SIGN && text.equals(sign);
        }

        /** What it names, without its quotes. */
        public String name() {
            if (kind != Kind.NAME) {
                return text;
            }
            char quote = text.charAt(0);
            String inside = text.substring(1, open || text.length() < 2 ? text.length() : text.length() - 1);
            return inside.replace("" + quote + quote, "" + quote);
        }
    }

    /** What a statement does. */
    public enum Act {
        /** Changes nothing. */
        READ,
        /** Changes rows. */
        WRITE,
        /** Makes or changes what holds them. */
        DEFINE,
        /** Takes something away for good. */
        DROP,
        /** Is only about this session. */
        SESSION
    }

    /**
     * One statement.
     *
     * @param tokens without its comments
     */
    public record Statement(int start, int end, String text, List<Token> tokens) {

        public Act act() {
            return SqlText.act(tokens);
        }

        /** Whether the engine refuses it inside a transaction. */
        public boolean alone() {
            String first = word(tokens, 0);
            String second = word(tokens, 1);
            return Set.of("vacuum", "optimize", "checkpoint").contains(first)
                    || Set.of("create", "drop", "alter").contains(first) && Set.of("database", "tablespace", "system", "subscription")
                    .contains(second)
                    || tokens.stream().limit(6).anyMatch(one -> one.is("concurrently"));
        }

        /** Whether every row of a table is changed or goes. */
        public boolean everything() {
            String first = word(tokens, 0);
            return Set.of("update", "delete").contains(first) && tokens.stream().noneMatch(one -> one.is("where") || one.is("limit"))
                    || first.equals("truncate");
        }
    }

    private static final Set<String> READS = Set.of("select", "values", "table", "show", "describe", "desc", "explain", "with", "analyze", "check");
    private static final Set<String> WRITES = Set.of("insert", "update", "delete", "merge", "replace", "copy", "call", "do", "load", "import");
    private static final Set<String> SESSION = Set.of("begin", "start", "commit", "rollback", "savepoint", "release", "set", "reset", "use", "lock",
            "unlock", "listen", "unlisten", "notify", "prepare", "execute", "deallocate", "declare", "fetch", "close", "discard", "end", "abort");
    private static final Set<String> OPENS = Set.of("begin", "case", "loop", "repeat");

    private SqlText() {
    }

    // Cutting

    public static List<Token> cut(Engine engine, String text) {
        List<Token> all = new ArrayList<>();
        int at = 0;
        while (at < text.length()) {
            char c = text.charAt(at);
            char next = at + 1 < text.length() ? text.charAt(at + 1) : 0;
            if (Character.isWhitespace(c)) {
                at++;
            } else if (c == '-' && next == '-' || c == '#' && engine == Engine.MYSQL) {
                int end = text.indexOf('\n', at);
                at = add(all, text, at, end < 0 ? text.length() : end, Kind.COMMENT, false);
            } else if (c == '/' && next == '*') {
                int end = comment(engine, text, at);
                at = add(all, text, at, end < 0 ? text.length() : end, Kind.COMMENT, end < 0);
            } else if (c == '\'' || (c == 'E' || c == 'e') && next == '\'' && engine == Engine.POSTGRES) {
                int from = c == '\'' ? at : at + 1;
                int end = close(text, from, '\'', engine == Engine.MYSQL || from > at);
                at = add(all, text, at, end < 0 ? text.length() : end, Kind.TEXT, end < 0);
            } else if (c == '"' || c == '`' && engine == Engine.MYSQL) {
                int end = close(text, at, c, c == '"' && engine == Engine.MYSQL);
                // MySQL takes a text between double quotes too.
                at = add(all, text, at, end < 0 ? text.length() : end, c == '"' && engine == Engine.MYSQL ? Kind.TEXT : Kind.NAME, end < 0);
            } else if (c == '$' && engine == Engine.POSTGRES && dollar(text, at) != null) {
                String tag = dollar(text, at);
                int end = text.indexOf(tag, at + tag.length());
                at = add(all, text, at, end < 0 ? text.length() : end + tag.length(), Kind.TEXT, end < 0);
            } else if (Character.isDigit(c) || c == '.' && Character.isDigit(next)) {
                int end = at + 1;
                while (end < text.length() && (Character.isLetterOrDigit(text.charAt(end)) || text.charAt(end) == '.' || text.charAt(end) == '_')) {
                    end++;
                }
                at = add(all, text, at, end, Kind.NUMBER, false);
            } else if (letter(c)) {
                int end = at + 1;
                while (end < text.length() && (letter(text.charAt(end)) || Character.isDigit(text.charAt(end)) || text.charAt(end) == '$')) {
                    end++;
                }
                at = add(all, text, at, end, Kind.WORD, false);
            } else {
                int wide = 1;
                for (String sign : List.of("->>", "#>>", "<=>", "::", "->", "#>", "<=", ">=", "<>", "!=", "||", "@>", "<@", "~*", "!~", ":=")) {
                    if (text.startsWith(sign, at)) {
                        wide = sign.length();
                        break;
                    }
                }
                at = add(all, text, at, at + wide, Kind.SIGN, false);
            }
        }
        return all;
    }

    private static boolean letter(char c) {
        return Character.isLetter(c) || c == '_' || c == '@';
    }

    private static int add(List<Token> all, String text, int start, int end, Kind kind, boolean open) {
        all.add(new Token(start, end, kind, text.substring(start, end), open));
        return end;
    }

    private static int comment(Engine engine, String text, int at) {
        int deep = 0;
        for (int i = at; i + 1 < text.length(); i++) {
            if (text.charAt(i) == '/' && text.charAt(i + 1) == '*' && (deep == 0 || engine == Engine.POSTGRES)) {
                deep++;
                i++;
            } else if (text.charAt(i) == '*' && text.charAt(i + 1) == '/') {
                i++;
                if (--deep == 0) {
                    return i + 1;
                }
            }
        }
        return -1;
    }

    private static int close(String text, int at, char quote, boolean escapes) {
        for (int i = at + 1; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\\' && escapes) {
                i++;
            } else if (c == quote) {
                if (i + 1 < text.length() && text.charAt(i + 1) == quote) {
                    i++;
                } else {
                    return i + 1;
                }
            }
        }
        return -1;
    }

    /** What opens a text between dollars, as in {@code $body$}. */
    private static String dollar(String text, int at) {
        for (int i = at + 1; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '$') {
                return text.substring(at, i + 1);
            }
            if (!Character.isLetterOrDigit(c) && c != '_' || i == at + 1 && Character.isDigit(c)) {
                return null;
            }
        }
        return null;
    }

    // Statements

    public static List<Statement> statements(Engine engine, String text) {
        List<Statement> all = new ArrayList<>();
        List<Token> its = new ArrayList<>();
        String stop = ";";
        int deep = 0;
        int from = 0;
        List<Token> tokens = cut(engine, text);
        for (int i = 0; i < tokens.size(); i++) {
            Token one = tokens.get(i);
            if (one.kind() == Kind.COMMENT) {
                continue;
            }
            if (its.isEmpty() && one.is("delimiter") && engine == Engine.MYSQL) {
                int end = text.indexOf('\n', one.end());
                end = end < 0 ? text.length() : end;
                stop = text.substring(one.end(), end).strip();
                stop = stop.isEmpty() ? ";" : stop;
                while (i + 1 < tokens.size() && tokens.get(i + 1).start() < end) {
                    i++;
                }
                from = end;
                continue;
            }
            boolean body = stop.equals(";") && body(its);
            if (body && one.kind() == Kind.WORD) {
                deep += deeper(tokens, i);
            }
            if (deep <= 0 && text.startsWith(stop, one.start()) && one.kind() == Kind.SIGN) {
                statement(all, text, from, one.start(), its);
                its = new ArrayList<>();
                deep = 0;
                from = one.start() + stop.length();
                while (i + 1 < tokens.size() && tokens.get(i + 1).start() < from) {
                    i++;
                }
                continue;
            }
            its.add(one);
        }
        statement(all, text, from, text.length(), its);
        return all;
    }

    private static void statement(List<Statement> all, String text, int from, int end, List<Token> tokens) {
        if (!tokens.isEmpty()) {
            int start = tokens.get(0).start();
            int last = tokens.get(tokens.size() - 1).end();
            all.add(new Statement(start, Math.min(end, last), text.substring(start, Math.min(end, last)), List.copyOf(tokens)));
        }
    }

    /** Whether what is written is a routine, whose semicolons are its own. */
    private static boolean body(List<Token> tokens) {
        return !tokens.isEmpty() && tokens.get(0).is("create") && tokens.stream().limit(12).anyMatch(one -> one.is("procedure") || one.is("function")
                || one.is("trigger") || one.is("event"));
    }

    private static int deeper(List<Token> tokens, int at) {
        String word = tokens.get(at).text().toLowerCase(Locale.ROOT);
        boolean ends = at > 0 && tokens.get(at - 1).is("end");
        if (word.equals("end")) {
            return -1;
        }
        if (ends) {
            return 0;
        }
        if (word.equals("if") || word.equals("while")) {
            // "if exists" and the function if() are no blocks.
            boolean call = at + 1 < tokens.size() && (tokens.get(at + 1).sign("(") || tokens.get(at + 1).is("exists")
                    || tokens.get(at + 1).is("not"));
            return call ? 0 : 1;
        }
        return OPENS.contains(word) ? 1 : 0;
    }

    /** The one somebody is in: where the caret stands, or the one just before. */
    public static Statement at(List<Statement> all, int caret) {
        Statement before = null;
        for (Statement one : all) {
            if (one.start() <= caret) {
                before = one;
            }
        }
        return before == null && !all.isEmpty() ? all.get(0) : before;
    }

    // What it does

    static String word(List<Token> tokens, int at) {
        return tokens.size() > at && tokens.get(at).kind() == Kind.WORD ? tokens.get(at).text().toLowerCase(Locale.ROOT) : "";
    }

    static Act act(List<Token> tokens) {
        String first = word(tokens, 0);
        for (int i = 0; first.isEmpty() && i < tokens.size() && tokens.get(i).sign("("); i++) {
            first = word(tokens, i + 1);
        }
        if (first.equals("drop") || first.equals("truncate")) {
            return Act.DROP;
        }
        if (first.equals("alter") && tokens.stream().anyMatch(one -> one.is("drop"))) {
            return Act.DROP;
        }
        if (WRITES.contains(first)) {
            return Act.WRITE;
        }
        if (SESSION.contains(first)) {
            return Act.SESSION;
        }
        if (first.equals("with") && tokens.stream().anyMatch(one -> one.is("insert") || one.is("delete") || one.is("merge")
                || one.is("update") && !following(tokens, one, "for"))) {
            return Act.WRITE;
        }
        if (first.equals("explain")) {
            // Only one that is run for good does what it says.
            boolean runs = tokens.stream().limit(12).anyMatch(one -> one.is("analyze") || one.is("analyse"));
            return runs && tokens.stream().skip(1).anyMatch(one -> one.is("insert") || one.is("update") || one.is("delete") || one.is("merge"))
                    ? Act.WRITE
                    : Act.READ;
        }
        if (first.equals("select") && top(tokens).contains("into")) {
            return Act.DEFINE;
        }
        return READS.contains(first) ? Act.READ : Act.DEFINE;
    }

    /** Whether this word comes right after another. */
    private static boolean following(List<Token> tokens, Token one, String before) {
        int at = tokens.indexOf(one);
        return at > 0 && (tokens.get(at - 1).is(before) || at > 1 && tokens.get(at - 2).is(before));
    }

    /** The words that are in no parenthesis. */
    private static List<String> top(List<Token> tokens) {
        List<String> all = new ArrayList<>();
        int deep = 0;
        for (Token one : tokens) {
            deep += one.sign("(") ? 1 : one.sign(")") ? -1 : 0;
            if (deep == 0 && one.kind() == Kind.WORD) {
                all.add(one.text().toLowerCase(Locale.ROOT));
            }
        }
        return all;
    }

    /** What stops it from being sent at all, empty when nothing does: the client on the other end would wait for the rest. */
    public static String unfinished(List<Token> tokens) {
        int deep = 0;
        for (Token one : tokens) {
            if (one.open()) {
                return one.kind() == Kind.COMMENT ? t("a comment is not closed") : t("a quote is not closed");
            }
            if (one.sign("\\")) {
                return t("a backslash is for psql, not for the database");
            }
            deep += one.sign("(") ? 1 : one.sign(")") ? -1 : 0;
            if (deep < 0) {
                return t("a parenthesis is closed that was not opened");
            }
        }
        return deep > 0 ? t("a parenthesis is not closed") : "";
    }

    // Writing

    /** A name as it is written in SQL, between quotes only when it has to be. */
    public static String name(Engine engine, String name) {
        if (name.matches("[a-z_][a-z0-9_]*") && !SqlBook.reserved(name)) {
            return name;
        }
        return engine == Engine.POSTGRES ? "\"" + name.replace("\"", "\"\"") + "\"" : "`" + name.replace("`", "``") + "`";
    }

    public static String names(Engine engine, List<String> names) {
        return names.stream().map(one -> name(engine, one)).collect(Collectors.joining(", "));
    }

    /** A value between quotes, null for none. */
    public static String value(Engine engine, String value) {
        if (value == null) {
            return "null";
        }
        String its = value.replace("'", "''");
        return "'" + (engine == Engine.MYSQL ? its.replace("\\", "\\\\") : its) + "'";
    }

    /** The statement without the values it holds, for a journal: one of them may be a password. */
    public static String masked(Engine engine, String text) {
        StringBuilder all = new StringBuilder();
        int from = 0;
        for (Token one : cut(engine, text)) {
            if (one.kind() == Kind.TEXT) {
                all.append(text, from, one.start()).append("'…'");
                from = one.end();
            }
        }
        String said = all.append(text.substring(from)).toString().replaceAll("\\s+", " ").strip();
        return said.length() > 300 ? said.substring(0, 300) + "…" : said;
    }
}
