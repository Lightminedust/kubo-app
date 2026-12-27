package com.kubo.databases.sql;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.Db.Engine;
import com.kubo.databases.sql.Scheme.Column;
import com.kubo.databases.sql.Scheme.Kind;
import com.kubo.databases.sql.Scheme.Link;
import com.kubo.databases.sql.Scheme.Table;
import com.kubo.databases.sql.SqlText.Statement;
import com.kubo.databases.sql.SqlText.Token;
import com.kubo.docker.Hints;
import com.kubo.docker.Hints.Ask;
import com.kubo.docker.Hints.Hint;
import com.kubo.docker.Hints.Said;
import com.kubo.i18n.Words;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What can be written where somebody is in a query, out of the tables there really are: their names, whole joins by what leads from one
 * to another, their columns, the values a column takes; and what is wrong before it is sent.
 */
public final class SqlHints {

    /**
     * Something the database would refuse, or that somebody may not have meant.
     *
     * @param line    counted from 1
     * @param from    where the word that is wrong begins, -1 when no other word cures it
     * @param instead what is meant, by all appearances; empty when that is not known
     */
    public record Wrong(int line, boolean grave, String words, int from, int to, String instead) {
    }

    /** A table under the name the query gives it. */
    private record Used(String as, Table table) {
    }

    private static final int MOST = 60;
    /** What a table is named after. */
    private static final Set<String> BEFORE_TABLE = Set.of("from", "join", "into", "update", "table", "truncate", "references", "describe");
    private static final Set<String> GOES_ON = Set.of("where", "and", "or", "on", "having", "select", "distinct", "by", "set", "when", "then", "else",
            "case",
            "not", "returning", "using", "between", "like", "ilike", "in", "is", "all", "any");
    /** Functions that take a "from" of their own. */
    private static final Set<String> OWN_FROM = Set.of("extract", "trim", "substring", "overlay", "position", "ltrim", "rtrim", "btrim");
    private static final List<String> STARTS = List.of("select", "insert into", "update", "delete from", "with", "create table", "create index on",
            "create view",
            "alter table", "drop table", "truncate", "explain", "begin", "commit", "rollback");
    private static final List<String> AFTER_TABLE = List.of("where", "join", "left join", "inner join", "right join", "full join", "cross join",
            "on", "as",
            "group by", "order by", "having", "limit", "offset", "union all", "union", "using", "set", "values", "returning", "and", "or");
    private static final List<String> IN_EXPRESSION = List.of("and", "or", "not", "is null", "is not null", "in (" + Hints.CARET + ")", "between",
            "like",
            "from", "as", "asc", "desc", "case when " + Hints.CARET + " then  end", "distinct", "null", "true", "false", "where", "group by",
            "order by", "limit",
            "having", "over ()", "interval ''", "exists (" + Hints.CARET + ")");
    private static final List<String> ON_A_TABLE = List.of("add column", "drop column", "alter column", "rename column", "rename to",
            "add constraint",
            "add primary key (" + Hints.CARET + ")", "add foreign key (" + Hints.CARET + ") references");
    private static final Pattern NO_TABLE = Pattern.compile("(?i)relation \"([^\"]+)\" does not exist|Table '([^']+)' doesn't exist|Unknown table '([^']+)'");
    private static final Pattern NO_NAME = Pattern.compile("(?i)missing FROM-clause entry for table \"([^\"]+)\"");
    private static final Pattern NO_COLUMN = Pattern.compile("(?i)column \"?([\\w.$]+)\"? does not exist|Unknown column '([^']+)'");

    private final Engine engine;
    private final Scheme scheme;
    private final String text;
    private final int caret;
    private final List<Token> tokens;
    private final List<Used> used;
    /** Those that end before the word that is being typed. */
    private final List<Token> before = new ArrayList<>();
    private String typed = "";
    private int from;
    private Token within;
    private boolean loud;

    private SqlHints(Engine engine, Scheme scheme, String text, int caret) {
        this.engine = engine;
        this.scheme = scheme;
        this.text = text;
        this.caret = caret;
        List<Statement> all = SqlText.statements(engine, text);
        Statement its = SqlText.at(all, caret);
        // Past the end of one, the next is being begun.
        boolean past = its != null && caret > its.end() && text.substring(Math.min(its.end(), caret), caret).contains(";");
        tokens = its == null || past ? List.of() : its.tokens();
        used = used(tokens);
        from = caret;
        // Those of a statement come without its comments.
        within = SqlText.cut(engine, text).stream().filter(one -> one.kind() == SqlText.Kind.COMMENT && one.start() < caret
                && (caret < one.end() || caret == one.end() && (one.open() || !one.text().endsWith("*/")))).findFirst().orElse(null);
        for (Token one : tokens) {
            if (one.start() >= caret) {
                break;
            }
            if (one.end() < caret || one.end() == caret && !(one.kind() == SqlText.Kind.WORD || one.open())) {
                before.add(one);
            } else if (one.kind() == SqlText.Kind.TEXT || one.kind() == SqlText.Kind.COMMENT || one.kind() == SqlText.Kind.NUMBER) {
                within = one;
            } else {
                typed = text.substring(one.start(), caret);
                from = one.start();
            }
        }
        loud = tokens.stream().filter(one -> one.kind() == SqlText.Kind.WORD && SqlBook.word(one.text())).limit(3)
                .anyMatch(one -> one.text().equals(one.text().toUpperCase(Locale.ROOT)) && !one.text().equals(typed));
    }

    // Reading the query

    /** The tables it names, with the name each has in it. */
    private List<Used> used(List<Token> all) {
        List<Used> its = new ArrayList<>();
        for (int i = 0; i < all.size(); i++) {
            if (!names(all, i)) {
                continue;
            }
            int at = i + 1;
            do {
                while (at < all.size() && (all.get(at).is("only") || all.get(at).is("if") || all.get(at).is("exists") || all.get(at).is("not")
                        || all.get(at).is("table"))) {
                    at++;
                }
                int[] end = {at};
                Table table = table(path(all, end));
                at = end[0];
                String as = "";
                if (at < all.size() && all.get(at).is("as")) {
                    at++;
                }
                if (at < all.size() && (all.get(at).kind() == SqlText.Kind.NAME || all.get(at).kind() == SqlText.Kind.WORD
                        && !SqlBook.word(all.get(at).text()))) {
                    as = all.get(at++).name();
                }
                if (table != null) {
                    its.add(new Used(as.isEmpty() ? table.name() : as, table));
                }
            } while (all.get(i).is("from") && at < all.size() && at > i + 1 && all.get(at++).sign(","));
        }
        return its;
    }

    /** The table each name of a query stands for. */
    public static Map<String, String> tables(Engine engine, Scheme scheme, String text) {
        SqlHints its = new SqlHints(engine, scheme, text, 0);
        Map<String, String> all = new HashMap<>();
        its.used(its.tokens).forEach(one -> all.put(one.as(), one.table().name()));
        return all;
    }

    /** Whether what follows this word is the name of a table. */
    private static boolean names(List<Token> all, int at) {
        Token one = all.get(at);
        if (one.kind() != SqlText.Kind.WORD || !BEFORE_TABLE.contains(one.text().toLowerCase(Locale.ROOT))) {
            return false;
        }
        Token last = at > 0 ? all.get(at - 1) : null;
        if (one.is("update")) {
            return last == null || !(last.is("for") || last.is("on") || last.is("key") || last.is("do") || last.is("no"));
        }
        if (one.is("from")) {
            return !(last != null && last.is("distinct")) && !ownFrom(all, at);
        }
        return true;
    }

    /** extract(epoch from moment): what follows is no table. */
    private static boolean ownFrom(List<Token> all, int at) {
        int deep = 0;
        for (int i = at - 1; i >= 0; i--) {
            deep += all.get(i).sign(")") ? 1 : all.get(i).sign("(") ? -1 : 0;
            if (deep < 0) {
                return i > 0 && all.get(i - 1).kind() == SqlText.Kind.WORD && OWN_FROM.contains(all.get(i - 1).text().toLowerCase(Locale.ROOT));
            }
        }
        return false;
    }

    /** The parts of a name, and where it ends. */
    private static List<String> path(List<Token> all, int[] at) {
        List<String> its = new ArrayList<>();
        while (at[0] < all.size() && (all.get(at[0]).kind() == SqlText.Kind.WORD || all.get(at[0]).kind() == SqlText.Kind.NAME)) {
            its.add(all.get(at[0]++).name());
            if (at[0] >= all.size() || !all.get(at[0]).sign(".")) {
                break;
            }
            at[0]++;
        }
        return its;
    }

    private Table table(List<String> path) {
        if (path.isEmpty()) {
            return null;
        }
        String name = path.get(path.size() - 1);
        if (path.size() > 1) {
            String where = path.get(path.size() - 2);
            return scheme.tables().stream().filter(one -> one.name().equalsIgnoreCase(name) && (one.schema().equalsIgnoreCase(where)
                    || one.schema().isEmpty() && scheme.database().equalsIgnoreCase(where))).findFirst().orElse(null);
        }
        return scheme.table(name);
    }

    private Token last(int back) {
        return before.size() < back ? null : before.get(before.size() - back);
    }

    private String word(int back) {
        Token one = last(back);
        return one == null || one.kind() != SqlText.Kind.WORD ? "" : one.text().toLowerCase(Locale.ROOT);
    }

    // What can be written

    /** @return null where nothing can be proposed */
    public static Ask ask(Engine engine, Scheme scheme, String text, int caret) {
        return new SqlHints(engine, scheme, text, caret).ask();
    }

    private Ask ask() {
        if (within != null) {
            return within.kind() == SqlText.Kind.TEXT ? inQuotes() : null;
        }
        Token last = last(1);
        if (last != null && last.sign(".")) {
            return dotted();
        }
        String word = word(1);
        if (before.isEmpty()) {
            return new Ask(from, typed, false, "", starts());
        }
        if (names(before, before.size() - 1) || word.equals("exists") && Set.of("table", "if").contains(word(2))) {
            List<Hint> all = new ArrayList<>();
            if (word.equals("join")) {
                all.addAll(joins());
            }
            all.addAll(tables());
            if (word.equals("truncate") || word.equals("update") || word.equals("from")) {
                all.removeIf(one -> one.label().isEmpty());
            }
            return value(all);
        }
        if (last.sign(",") && fromList()) {
            return value(tables());
        }
        String first = SqlText.word(before, 0);
        if (first.equals("insert") && word(before.size() - 1).equals("into")) {
            Ask its = inserting();
            if (its != null) {
                return its;
            }
        }
        if (word.equals("on") && used.size() > 1) {
            List<Hint> all = new ArrayList<>(conditions());
            all.addAll(columns());
            return value(all);
        }
        Column column = compared();
        if (column != null) {
            List<Hint> all = values(column, "'", "'");
            if (!all.isEmpty()) {
                return value(all);
            }
        }
        if (typing(first)) {
            return value(SqlBook.types(engine).stream().map(one -> new Hint(one, one, "", Hints.Kind.VALUE)).toList());
        }
        if (first.equals("alter") && before.size() <= 4 && !used.isEmpty() && !Set.of("add", "drop", "column", "alter", "rename").contains(word)) {
            return value(words(ON_A_TABLE));
        }
        List<Hint> all = new ArrayList<>();
        boolean goes = GOES_ON.contains(word) || last.kind() == SqlText.Kind.SIGN && !last.sign(")") || word.equals("column");
        if (goes) {
            all.addAll(columns());
            all.addAll(calls());
            all.addAll(words(IN_EXPRESSION));
        } else {
            all.addAll(words(AFTER_TABLE));
            all.addAll(words(IN_EXPRESSION));
            all.addAll(columns());
            all.addAll(calls());
        }
        return new Ask(from, typed, word.equals("set") || word.equals("by") || word.equals("where") || word.equals("column"), "", fitting(all));
    }

    /** Asked at once, before a letter is typed: there is only so much that fits here. */
    private Ask value(List<Hint> all) {
        return new Ask(from, typed, true, "", fitting(all));
    }

    /** Those that begin with what is typed, then those that hold it. */
    private List<Hint> fitting(List<Hint> all) {
        String its = typed.toLowerCase(Locale.ROOT);
        Map<String, Hint> first = new LinkedHashMap<>();
        Map<String, Hint> then = new LinkedHashMap<>();
        for (Hint one : all) {
            String label = one.label().toLowerCase(Locale.ROOT);
            if (label.startsWith(its)) {
                first.putIfAbsent(label, one);
            } else if (its.length() > 1 && label.contains(its)) {
                then.putIfAbsent(label, one);
            }
        }
        then.keySet().removeAll(first.keySet());
        List<Hint> both = new ArrayList<>(first.values());
        both.addAll(then.values());
        return both.size() > MOST ? both.subList(0, MOST) : both;
    }

    private String said(String word) {
        return loud ? word.toUpperCase(Locale.ROOT) : word;
    }

    private List<Hint> words(List<String> words) {
        return words.stream().filter(one -> engine == Engine.POSTGRES || !Set.of("returning", "full join").contains(one)).map(one -> {
            String label = one.replaceAll("[ (']*" + Hints.CARET + ".*| ?\\(\\)| ''", "");
            return new Hint(said(one) + (one.indexOf(Hints.CARET) >= 0 || one.endsWith(")") || one.endsWith("'") ? "" : " "), said(label), "",
                    Hints.Kind.VALUE);
        }).toList();
    }

    private List<Hint> starts() {
        List<Hint> all = new ArrayList<>();
        for (Table one : scheme.tables().stream().filter(table -> table.kind() == Kind.TABLE).limit(12).toList()) {
            all.add(new Hint("select * from " + name(one) + " limit 100", "select * from " + one.called(), size(one), Hints.Kind.READY));
        }
        List<Hint> words = new ArrayList<>(STARTS.stream().map(one -> new Hint(said(one) + " ", said(one), "", Hints.Kind.VALUE)).toList());
        words.addAll(all);
        return fitting(words);
    }

    /** A name as it is written here, with its schema when it is not where everything is. */
    private String name(Table table) {
        return (table.schema().isEmpty() || table.schema().equals("public") ? "" : SqlText.name(engine, table.schema()) + ".")
                + SqlText.name(engine, table.name());
    }

    private static String size(Table table) {
        return table.rows() < 0 || !table.holds() ? "" : table.rows() == 1 ? t("1 row") : t("{0} rows", figure(table.rows()));
    }

    static String figure(long many) {
        return String.format(Locale.ROOT, "%,d", many).replace(',', ' ');
    }

    private List<Hint> tables() {
        List<Hint> all = new ArrayList<>();
        for (Table one : scheme.tables()) {
            all.add(new Hint(name(one) + " ", one.called(), one.holds() ? size(one) : t("view"), Hints.Kind.NAME));
        }
        for (String made : made(tokens)) {
            all.add(0, new Hint(made + " ", made, "with", Hints.Kind.NAME));
        }
        return all;
    }

    private static List<String> made(List<Token> tokens) {
        List<String> all = new ArrayList<>();
        for (int i = 2; i < tokens.size(); i++) {
            if (tokens.get(i).sign("(") && tokens.get(i - 1).is("as") || i > 2 && tokens.get(i).sign("(") && tokens.get(i - 1).is("materialized")) {
                int at = i - 2;
                while (at > 0 && (tokens.get(at).is("not") || tokens.get(at).is("as"))) {
                    at--;
                }
                // with name (a, b) as (
                if (tokens.get(at).sign(")")) {
                    while (at > 0 && !tokens.get(at).sign("(")) {
                        at--;
                    }
                    at--;
                }
                if (at > 0 && (tokens.get(at - 1).is("with") || tokens.get(at - 1).is("recursive") || tokens.get(at - 1).sign(","))) {
                    all.add(tokens.get(at).name());
                }
            }
        }
        return all;
    }

    /** What leads from the tables that are there to others, and back, written whole. */
    private List<Hint> joins() {
        List<Hint> all = new ArrayList<>();
        for (Used one : used) {
            for (Link link : one.table().links()) {
                Table to = scheme.to(link);
                if (to != null) {
                    all.add(join(one, to, link, true));
                }
            }
            for (Map.Entry<Table, Link> into : scheme.into(one.table())) {
                all.add(join(one, into.getKey(), into.getValue(), false));
            }
        }
        return all;
    }

    private Hint join(Used one, Table other, Link link, boolean out) {
        String as = used.stream().anyMatch(its -> its.as().equalsIgnoreCase(other.name())) ? other.name().substring(0, 1) + "2" : "";
        String its = as.isEmpty() ? SqlText.name(engine, other.name()) : as;
        List<String> pairs = new ArrayList<>();
        for (int i = 0; i < Math.min(link.from().size(), link.to().size()); i++) {
            String mine = SqlText.name(engine, out ? link.from().get(i) : link.to().get(i));
            String theirs = SqlText.name(engine, out ? link.to().get(i) : link.from().get(i));
            pairs.add(its + "." + theirs + " = " + SqlText.name(engine, one.as()) + "." + mine);
        }
        String on = said("on") + " " + String.join(" " + said("and") + " ", pairs);
        return new Hint(name(other) + (as.isEmpty() ? "" : " " + as) + " " + on + " ", other.called() + " " + on, size(other), Hints.Kind.READY);
    }

    /** What the last table that was named shares with those before it. */
    private List<Hint> conditions() {
        List<Hint> all = new ArrayList<>();
        Used last = used.get(used.size() - 1);
        for (Used one : used.subList(0, used.size() - 1)) {
            for (Used[] both : new Used[][]{{one, last}, {last, one}}) {
                for (Link link : both[0].table().links()) {
                    if (scheme.to(link) == both[1].table() && link.from().size() == 1) {
                        String its = SqlText.name(engine, both[1].as()) + "." + SqlText.name(engine, link.to().get(0)) + " = "
                                + SqlText.name(engine, both[0].as())
                                + "." + SqlText.name(engine, link.from().get(0));
                        all.add(new Hint(its + " ", its, "", Hints.Kind.READY));
                    }
                }
            }
        }
        return all;
    }

    /** After a dot: the columns of what stands before it, or the tables of a schema. */
    private Ask dotted() {
        Token one = last(2);
        if (one == null || one.kind() != SqlText.Kind.WORD && one.kind() != SqlText.Kind.NAME) {
            return null;
        }
        String name = one.name();
        List<Hint> all = new ArrayList<>();
        for (Used its : used) {
            if (its.as().equalsIgnoreCase(name)) {
                its.table().columns().forEach(column -> all.add(column(its.table(), column, "")));
            }
        }
        if (all.isEmpty()) {
            scheme.tables().stream().filter(its -> its.schema().equalsIgnoreCase(name))
                    .forEach(its -> all.add(new Hint(SqlText.name(engine, its.name()) + " ",
                    its.name(), size(its), Hints.Kind.NAME)));
        }
        Table table = all.isEmpty() ? scheme.table(name) : null;
        if (table != null) {
            table.columns().forEach(column -> all.add(column(table, column, "")));
        }
        return value(all);
    }

    private Hint column(Table table, Column column, String as) {
        Link link = table.link(column.name());
        String said = column.said() + (link == null ? "" : "  \u2192 " + link.table());
        return new Hint((as.isEmpty() ? "" : SqlText.name(engine, as) + ".") + SqlText.name(engine, column.name()),
                (as.isEmpty() ? "" : as + ".") + column.name(),
                said, Hints.Kind.KEY);
    }

    /** The columns of the tables that are named, said with their table when two have the same. */
    private List<Hint> columns() {
        List<Hint> all = new ArrayList<>();
        Map<String, Integer> many = new LinkedHashMap<>();
        used.forEach(one -> one.table().columns().forEach(column -> many.merge(column.name(), 1, Integer::sum)));
        for (Used one : used) {
            for (Column column : one.table().columns()) {
                all.add(column(one.table(), column, many.get(column.name()) > 1 ? one.as() : ""));
            }
        }
        if (used.size() > 1) {
            used.forEach(one -> all.add(new Hint(SqlText.name(engine, one.as()) + ".", one.as(), one.table().called(), Hints.Kind.NAME)));
        }
        return all;
    }

    private List<Hint> calls() {
        return SqlBook.calls(engine).stream().map(one -> {
            boolean none = one.needs().equals("()") || one.needs().startsWith("() ") || one.needs().equals("(*)");
            return new Hint(one.name() + (none ? one.needs() : "(" + Hints.CARET + ")"), one.name(), one.needs(), Hints.Kind.VALUE);
        }).toList();
    }

    /** Whether the comma that was just written is one between tables. */
    private boolean fromList() {
        int deep = 0;
        for (int i = before.size() - 2; i >= 0; i--) {
            Token one = before.get(i);
            deep += one.sign(")") ? 1 : one.sign("(") ? -1 : 0;
            if (deep < 0) {
                return false;
            }
            if (deep == 0 && one.kind() == SqlText.Kind.WORD && SqlBook.reserved(one.text()) && !one.is("as")) {
                return one.is("from") && names(before, i);
            }
        }
        return false;
    }

    /** Its columns, one by one or all at once with room for their values. */
    private Ask inserting() {
        if (used.isEmpty()) {
            return null;
        }
        Table table = used.get(0).table();
        long opened = before.stream().filter(one -> one.sign("(")).count();
        long closed = before.stream().filter(one -> one.sign(")")).count();
        boolean values = before.stream().anyMatch(one -> one.is("values") || one.is("select"));
        if (values) {
            return null;
        }
        List<Column> own = table.columns().stream().filter(one -> one.made() == Scheme.Made.NO).toList();
        if (opened == 0) {
            String names = SqlText.names(engine, own.stream().map(Column::name).toList());
            return value(List.of(new Hint("(" + names + ") " + said("values") + " (" + Hints.CARET + ")", "(" + names + ")", "", Hints.Kind.READY),
                    new Hint("(" + Hints.CARET + ")", "(…)", "", Hints.Kind.VALUE)));
        }
        if (opened > closed) {
            Set<String> there = new HashSet<>();
            before.stream().skip(3).forEach(one -> there.add(one.name().toLowerCase(Locale.ROOT)));
            return value(own.stream().filter(one -> !there.contains(one.name().toLowerCase(Locale.ROOT))).map(one -> column(table, one, ""))
                    .toList());
        }
        return value(words(List.of("values (" + Hints.CARET + ")", "select")));
    }

    /** The column whose value is being written, null for none. */
    private Column compared() {
        Token last = last(1);
        int at = before.size() - 1;
        if (last != null && (last.sign("=") || last.sign("!=") || last.sign("<>"))) {
            at--;
        } else if (last != null && (last.sign("(") || last.sign(","))) {
            while (at >= 0 && !before.get(at).sign("(")) {
                if (before.get(at).kind() == SqlText.Kind.WORD) {
                    return null;
                }
                at--;
            }
            at--;
            if (at < 0 || !before.get(at).is("in")) {
                return null;
            }
            at -= at > 0 && before.get(at - 1).is("not") ? 2 : 1;
        } else {
            return null;
        }
        return at < 0 ? null : column(before, at);
    }

    private Column column(List<Token> all, int at) {
        Token one = all.get(at);
        if (one.kind() != SqlText.Kind.WORD && one.kind() != SqlText.Kind.NAME) {
            return null;
        }
        String of = at > 1 && all.get(at - 1).sign(".") ? all.get(at - 2).name() : "";
        for (Used its : used) {
            Column found = of.isEmpty() || its.as().equalsIgnoreCase(of) ? its.table().column(one.name()) : null;
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static List<Hint> values(Column column, String open, String close) {
        if (column.truth()) {
            return open.isEmpty() ? List.of() : List.of(new Hint("true", "true", "", Hints.Kind.VALUE),
                    new Hint("false", "false", "", Hints.Kind.VALUE));
        }
        return column.choices().stream().map(one -> new Hint(open + one.replace("'", "''") + close, one, "", Hints.Kind.VALUE)).toList();
    }

    /** Inside the quotes of a value that has only so many. */
    private Ask inQuotes() {
        Column column = compared();
        if (column == null || column.choices().isEmpty()) {
            return null;
        }
        typed = text.substring(within.start() + 1, caret);
        from = within.start() + 1;
        boolean closed = !within.open() && caret < within.end();
        return value(values(column, "", closed ? "" : "'"));
    }

    /** Whether a type is what comes now. */
    private boolean typing(String first) {
        Token last = last(1);
        if (last == null || !Set.of("create", "alter").contains(first) || last.kind() != SqlText.Kind.WORD && last.kind() != SqlText.Kind.NAME) {
            return false;
        }
        if (last.is("type")) {
            return first.equals("alter");
        }
        Token two = last(2);
        if (two == null || SqlBook.reserved(last.text()) && last.kind() == SqlText.Kind.WORD) {
            return false;
        }
        if (first.equals("alter")) {
            return two.is("column") && word(3).equals("add") || two.is("add");
        }
        return SqlText.word(before, 1).equals("table") && (two.sign(",") || two.sign("("))
                && before.stream().filter(one -> one.sign("(")).count() == before.stream().filter(one -> one.sign(")")).count() + 1;
    }

    // What a word is

    /** What stands under the caret, in a few words; else what the statement goes on with. */
    public static Said said(Engine engine, Scheme scheme, String text, int caret) {
        SqlHints its = new SqlHints(engine, scheme, text, caret);
        for (int i = 0; i < its.tokens.size(); i++) {
            Token one = its.tokens.get(i);
            if (one.start() <= caret && one.end() >= caret && (one.kind() == SqlText.Kind.WORD || one.kind() == SqlText.Kind.NAME)) {
                Said found = its.about(i);
                if (found != null) {
                    return found;
                }
            }
        }
        String shape = SqlBook.shape(engine, SqlText.word(its.tokens, 0), SqlText.word(its.tokens, 1));
        return shape.isEmpty() ? null : new Said("", shape);
    }

    private Said about(int at) {
        Token one = tokens.get(at);
        if (at + 1 < tokens.size() && tokens.get(at + 1).sign("(") && one.kind() == SqlText.Kind.WORD) {
            for (SqlBook.Call call : SqlBook.calls(engine)) {
                if (call.name().equalsIgnoreCase(one.text())) {
                    return new Said(call.name(), call.needs());
                }
            }
        }
        for (Used used : used) {
            if (used.as().equalsIgnoreCase(one.name()) || used.table().name().equalsIgnoreCase(one.name())) {
                Table table = used.table();
                return new Said(table.called(), (table.holds() && table.rows() >= 0 ? size(table) + "  \u00b7  " : "")
                        + String.join(", ", table.columns().stream()
                        .map(Column::name).toList()));
            }
        }
        Column column = column(tokens, at);
        if (column == null || SqlBook.reserved(one.text()) && one.kind() == SqlText.Kind.WORD) {
            return null;
        }
        Table of = used.stream().map(Used::table).filter(its -> its.columns().contains(column)).findFirst().orElseThrow();
        Link link = of.link(column.name());
        List<String> all = new ArrayList<>(List.of(column.said()));
        if (of.key().contains(column.name())) {
            all.add(Words.context("sql", "key"));
        } else if (column.required()) {
            all.add(t("never empty"));
        }
        if (link != null) {
            all.add("\u2192 " + link.table() + "." + String.join(", ", link.to()));
        }
        if (!column.choices().isEmpty()) {
            all.add(String.join(", ", column.choices()));
        }
        return new Said(of.name() + "." + column.name(), String.join("  \u00b7  ", all));
    }

    // What is wrong

    /** What the database would refuse in a text, and what would touch more than was meant. */
    public static List<Wrong> wrong(Engine engine, Scheme scheme, String text) {
        List<Wrong> all = new ArrayList<>();
        Set<String> made = new HashSet<>();
        for (Statement one : SqlText.statements(engine, text)) {
            SqlHints its = new SqlHints(engine, scheme, text, one.start());
            String unfinished = SqlText.unfinished(one.tokens());
            if (!unfinished.isEmpty()) {
                all.add(new Wrong(line(text, open(one)), true, unfinished, -1, -1, ""));
                continue;
            }
            if (!scheme.tables().isEmpty()) {
                its.names(one, made, all);
            }
            if (one.everything() && !SqlText.word(one.tokens(), 0).equals("truncate")) {
                Token first = one.tokens().get(0);
                all.add(new Wrong(line(text, first.start()), false, first.is("delete") ? t("without where, every row goes")
                        : t("without where, every row changes"),
                        -1, -1, ""));
            }
            for (int i = 1; i < one.tokens().size(); i++) {
                Token last = one.tokens().get(i - 1);
                if (one.tokens().get(i).is("null") && (last.sign("=") || last.sign("!=") || last.sign("<>")) && !setting(one.tokens(), i)) {
                    all.add(new Wrong(line(text, last.start()), false, t("nothing is ever equal to null"), last.start(), one.tokens().get(i).end(),
                            last.sign("=") ? "is null" : "is not null"));
                }
            }
        }
        return all;
    }

    /** column = null after "set" gives it no value, which is what is meant. */
    private static boolean setting(List<Token> all, int at) {
        for (int i = at; i >= 0; i--) {
            if (all.get(i).is("where") || all.get(i).is("on") || all.get(i).is("having")) {
                return false;
            }
            if (all.get(i).is("set")) {
                return true;
            }
        }
        return false;
    }

    /** Where what is not closed begins. */
    private static int open(Statement one) {
        List<Integer> opened = new ArrayList<>();
        for (Token its : one.tokens()) {
            if (its.open() || its.sign("\\")) {
                return its.start();
            }
            if (its.sign("(")) {
                opened.add(its.start());
            } else if (its.sign(")")) {
                if (opened.isEmpty()) {
                    return its.start();
                }
                opened.remove(opened.size() - 1);
            }
        }
        return opened.isEmpty() ? one.start() : opened.get(opened.size() - 1);
    }

    static int line(String text, int at) {
        return (int) text.substring(0, Math.min(Math.max(0, at), text.length())).chars().filter(one -> one == '\n').count() + 1;
    }

    private void names(Statement one, Set<String> made, List<Wrong> all) {
        List<Token> its = one.tokens();
        String first = SqlText.word(its, 0);
        if (first.equals("create")) {
            for (int i = 1; i < its.size(); i++) {
                if (its.get(i).is("table") || its.get(i).is("view")) {
                    int[] at = {i + 1};
                    while (at[0] < its.size() && (its.get(at[0]).is("if") || its.get(at[0]).is("not") || its.get(at[0]).is("exists"))) {
                        at[0]++;
                    }
                    List<String> path = path(its, at);
                    if (!path.isEmpty()) {
                        made.add(path.get(path.size() - 1).toLowerCase(Locale.ROOT));
                    }
                    break;
                }
            }
        }
        if (Set.of("create", "drop", "alter", "copy", "grant", "revoke", "comment", "show", "lock", "set").contains(first)) {
            return;
        }
        Set<String> own = new HashSet<>();
        made(its).forEach(name -> own.add(name.toLowerCase(Locale.ROOT)));
        for (int i = 0; i < its.size(); i++) {
            if (!names(its, i) || i + 1 >= its.size()) {
                continue;
            }
            int[] at = {i + 1};
            if (its.get(at[0]).is("table") || its.get(at[0]).is("only")) {
                at[0]++;
            }
            int start = at[0];
            List<String> path = path(its, at);
            if (path.isEmpty() || SqlBook.reserved(its.get(start).text()) && its.get(start).kind() == SqlText.Kind.WORD
                    || at[0] < its.size() && its.get(at[0]).sign("(") && !first.equals("insert") || table(path) != null) {
                continue;
            }
            String name = path.get(path.size() - 1);
            String low = name.toLowerCase(Locale.ROOT);
            if (own.contains(low) || made.contains(low) || low.startsWith("pg_") || path.size() > 1 && !known(path.get(path.size() - 2))
                    || scheme.cut()) {
                continue;
            }
            String near = closest(name, scheme.tables().stream().map(Table::name).toList());
            Token word = its.get(at[0] - 1);
            all.add(new Wrong(line(text, word.start()), true, t("there is no table {0}", name), word.start(), word.end(), near.isEmpty() ? ""
                    : SqlText.name(engine, near)));
        }
        for (int i = 2; i < its.size(); i++) {
            Token word = its.get(i);
            if (!its.get(i - 1).sign(".") || word.kind() != SqlText.Kind.WORD && word.kind() != SqlText.Kind.NAME || i > 3
                    && its.get(i - 3).sign(".")) {
                continue;
            }
            String of = its.get(i - 2).name();
            List<Used> named = used.stream().filter(one0 -> one0.as().equalsIgnoreCase(of)).toList();
            if (named.isEmpty() || own.contains(of.toLowerCase(Locale.ROOT))
                    || named.stream().anyMatch(one0 -> one0.table().column(word.name()) != null)
                    || i + 1 < its.size() && its.get(i + 1).sign("(") || Set.of("ctid", "xmin", "tableoid").contains(word.text())) {
                continue;
            }
            Table table = named.get(0).table();
            String near = closest(word.name(), table.columns().stream().map(Column::name).toList());
            all.add(new Wrong(line(text, word.start()), true, t("{0} has no column {1}", table.name(), word.name()), word.start(), word.end(),
                    near.isEmpty() ? ""
                    : SqlText.name(engine, near)));
        }
    }

    private boolean known(String schema) {
        return scheme.tables().stream().anyMatch(one -> one.schema().equalsIgnoreCase(schema)) || scheme.database().equalsIgnoreCase(schema);
    }

    /**
     * Why the database refused a statement, with its place in the whole text and what was meant when that can be told.
     *
     * @param line where the database says it is, counted from the first line of the statement, 0 when it does not say
     */
    public static Wrong refused(Engine engine, Scheme scheme, Statement statement, String why, int line) {
        String text = statement.text();
        SqlHints its = new SqlHints(engine, scheme, text, 0);
        Set<String> names = new LinkedHashSet<>();
        Matcher table = NO_TABLE.matcher(why);
        Matcher column = NO_COLUMN.matcher(why);
        Matcher named = NO_NAME.matcher(why);
        String missing = "";
        if (table.find()) {
            missing = one(table);
            scheme.tables().forEach(one -> names.add(one.name()));
        } else if (named.find()) {
            missing = named.group(1);
            its.used.forEach(one -> names.add(one.as()));
        } else if (column.find()) {
            missing = one(column);
            String of = missing.contains(".") ? missing.substring(0, missing.lastIndexOf('.')) : "";
            if (!of.isEmpty() && its.used.stream().noneMatch(one -> one.as().equalsIgnoreCase(of))) {
                // What stands before the dot is what is wrong.
                missing = of;
                its.used.forEach(one -> names.add(one.as()));
            } else {
                its.used.forEach(one -> one.table().columns().forEach(its0 -> names.add(its0.name())));
            }
        }
        String name = missing.substring(missing.lastIndexOf('.') + 1);
        for (Token one : statement.tokens()) {
            if (!name.isEmpty() && (one.kind() == SqlText.Kind.WORD || one.kind() == SqlText.Kind.NAME) && one.name().equalsIgnoreCase(name)) {
                String near = closest(name, names);
                return new Wrong(line(text, one.start() - statement.start()), true, why, one.start(), one.end(),
                        near.isEmpty() ? "" : SqlText.name(engine, near));
            }
        }
        return new Wrong(Math.max(1, line), true, why, -1, -1, "");
    }

    private static String one(Matcher found) {
        for (int i = 1; i <= found.groupCount(); i++) {
            if (found.group(i) != null) {
                return found.group(i);
            }
        }
        return "";
    }

    /** The one that is meant, by all appearances; empty when none looks like it. */
    static String closest(String name, Collection<String> all) {
        String its = name.toLowerCase(Locale.ROOT);
        String best = "";
        int least = Math.max(1, Math.min(3, its.length() / 3)) + 1;
        for (String one : all) {
            int far = far(its, one.toLowerCase(Locale.ROOT));
            if (far < least) {
                least = far;
                best = one;
            }
        }
        return best;
    }

    /** How many letters are to be changed; two that changed places count as one. */
    private static int far(String a, String b) {
        int[][] all = new int[a.length() + 1][b.length() + 1];
        for (int i = 0; i <= a.length(); i++) {
            for (int j = 0; j <= b.length(); j++) {
                if (i == 0 || j == 0) {
                    all[i][j] = i + j;
                    continue;
                }
                int same = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                all[i][j] = Math.min(Math.min(all[i - 1][j] + 1, all[i][j - 1] + 1), all[i - 1][j - 1] + same);
                if (i > 1 && j > 1 && a.charAt(i - 1) == b.charAt(j - 2) && a.charAt(i - 2) == b.charAt(j - 1)) {
                    all[i][j] = Math.min(all[i][j], all[i - 2][j - 2] + 1);
                }
            }
        }
        return all[a.length()][b.length()];
    }
}
