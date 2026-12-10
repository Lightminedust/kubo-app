package com.kubo.model.files;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The tables an SQL file describes: their columns, their keys and which table points at which.
 *
 * <p>Read from the statements themselves, the way MySQL, MariaDB, PostgreSQL and SQLite write them in a dump or a
 * migration: {@code CREATE TABLE}, keys declared inline or at the end, {@code ALTER TABLE … ADD CONSTRAINT},
 * rows counted from {@code INSERT INTO} and {@code COPY … FROM stdin}. Nothing is run and nothing is guessed: a
 * statement that cannot be read is skipped and counted.
 */
public record SqlSchema(List<Table> tables, int views, int indexes, int triggers, int statements, int skipped) {

    /** A column: its name, its type as written, and what the keys say about it. */
    public record Column(String name, String type, boolean primary, boolean notNull, boolean unique,
                         String references) {

        /** The table this column points at, empty when it points nowhere. */
        public Optional<String> target() {
            return references == null || references.isEmpty() ? Optional.empty() : Optional.of(references);
        }
    }

    /**
     * A table.
     *
     * @param rows rows the file inserts into it, -1 when it inserts none
     */
    public record Table(String name, List<Column> columns, long rows) {

        public List<Column> keys() {
            return columns.stream().filter(Column::primary).toList();
        }

        /** The tables this one points at, each once, in the order its columns name them. */
        public List<String> targets() {
            return columns.stream().map(Column::target).flatMap(Optional::stream).distinct().toList();
        }
    }

    public Optional<Table> table(String name) {
        return tables.stream().filter(table -> table.name().equalsIgnoreCase(name)).findFirst();
    }

    public int relations() {
        return (int) tables.stream().flatMap(table -> table.columns().stream()).filter(c -> c.target().isPresent())
                .count();
    }

    public long rows() {
        return tables.stream().mapToLong(table -> Math.max(0, table.rows())).sum();
    }

    // Reading

    private static final Pattern CREATE_TABLE = Pattern.compile(
            "(?is)^CREATE\\s+(?:OR\\s+REPLACE\\s+)?(?:(?:GLOBAL|LOCAL)\\s+)?(?:TEMP(?:ORARY)?\\s+|UNLOGGED\\s+)?"
                    + "TABLE\\s+(?:IF\\s+NOT\\s+EXISTS\\s+)?(" + Name.QUALIFIED + ")\\s*\\((.*)\\)[^)]*$");
    private static final Pattern ALTER_ADD = Pattern.compile(
            "(?is)^ALTER\\s+TABLE\\s+(?:ONLY\\s+)?(?:IF\\s+EXISTS\\s+)?(" + Name.QUALIFIED + ")\\s+(.*)$");
    private static final Pattern INSERT = Pattern.compile(
            "(?is)^(?:INSERT|REPLACE)\\s+(?:IGNORE\\s+)?INTO\\s+(" + Name.QUALIFIED + ")\\s*(?:\\([^)]*\\)\\s*)?"
                    + "VALUES\\s*(.*)$");
    private static final Pattern COPY = Pattern.compile(
            "(?is)^COPY\\s+(" + Name.QUALIFIED + ")\\s*(?:\\([^)]*\\))?\\s+FROM\\s+stdin");
    private static final Pattern PRIMARY = Pattern.compile("(?is)PRIMARY\\s+KEY\\s*\\(([^)]*)\\)");
    private static final Pattern UNIQUE = Pattern.compile("(?is)UNIQUE(?:\\s+(?:KEY|INDEX)\\s*" + "(?:"
            + "[`\"\\[]?[\\w$]+[`\"\\]]?)?)?\\s*\\(([^)]*)\\)");
    private static final Pattern FOREIGN = Pattern.compile(
            "(?is)FOREIGN\\s+KEY\\s*(?:[`\"\\[]?[\\w$]+[`\"\\]]?\\s*)?\\(([^)]*)\\)\\s*REFERENCES\\s+("
                    + Name.QUALIFIED + ")");
    private static final Pattern INLINE_REFERENCE = Pattern.compile("(?is)\\bREFERENCES\\s+(" + Name.QUALIFIED + ")");

    /** Reads an SQL file. Never fails: what it cannot read it skips and counts. */
    public static SqlSchema read(String text) {
        Map<String, Builder> tables = new LinkedHashMap<>();
        int views = 0;
        int indexes = 0;
        int triggers = 0;
        int statements = 0;
        int skipped = 0;
        List<String> all = statements(text == null ? "" : text);
        for (int i = 0; i < all.size(); i++) {
            String statement = all.get(i).strip();
            if (statement.isEmpty()) {
                continue;
            }
            statements++;
            String head = statement.length() > 60 ? statement.substring(0, 60) : statement;
            String upper = head.toUpperCase(Locale.ROOT).replaceAll("\\s+", " ");
            try {
                Matcher create = CREATE_TABLE.matcher(statement);
                if (create.find()) {
                    Builder table = new Builder(Name.plain(create.group(1)));
                    table.body(create.group(2));
                    tables.merge(table.key(), table, (before, now) -> now);
                    continue;
                }
                if (upper.matches("^CREATE (OR REPLACE )?(MATERIALIZED |TEMP |TEMPORARY )?VIEW.*")
                        || upper.matches("^CREATE (OR REPLACE )?(ALGORITHM=\\w+ )?(DEFINER=\\S+ )?(SQL SECURITY \\w+ )?VIEW.*")) {
                    views++;
                    continue;
                }
                if (upper.matches("^CREATE (UNIQUE )?(FULLTEXT |SPATIAL )?INDEX.*")) {
                    indexes++;
                    continue;
                }
                if (upper.matches("^CREATE (OR REPLACE )?(DEFINER=\\S+ )?TRIGGER.*")) {
                    triggers++;
                    continue;
                }
                Matcher alter = ALTER_ADD.matcher(statement);
                if (alter.find()) {
                    Builder table = tables.get(Name.plain(alter.group(1)).toLowerCase(Locale.ROOT));
                    if (table != null) {
                        table.constraints(alter.group(2));
                    }
                    continue;
                }
                Matcher insert = INSERT.matcher(statement);
                if (insert.find()) {
                    Builder table = tables.get(Name.plain(insert.group(1)).toLowerCase(Locale.ROOT));
                    if (table != null) {
                        table.addRows(tuples(insert.group(2)));
                    }
                    continue;
                }
                Matcher copy = COPY.matcher(statement);
                if (copy.find()) {
                    Builder table = tables.get(Name.plain(copy.group(1)).toLowerCase(Locale.ROOT));
                    // pg_dump: the rows follow, one a line, up to a line holding "\.".
                    long rows = copyRows(statement);
                    if (table != null) {
                        table.addRows(rows);
                    }
                }
            } catch (RuntimeException unreadable) {
                skipped++;
            }
        }
        List<Table> built = new ArrayList<>();
        for (Builder table : tables.values()) {
            built.add(table.build(tables));
        }
        return new SqlSchema(List.copyOf(built), views, indexes, triggers, statements, skipped);
    }

    /**
     * Reads what the server said about an SQLite database: its schema, then a marker line, then "table TAB rows"
     * a line. The rows are the database's own count, not a guess from the file.
     */
    public static SqlSchema fromSqlite(String output, String marker) {
        String text = output == null ? "" : output;
        int at = text.indexOf(marker);
        SqlSchema schema = read(at < 0 ? text : text.substring(0, at));
        if (at < 0) {
            return schema;
        }
        Map<String, Long> rows = new java.util.HashMap<>();
        for (String line : text.substring(at + marker.length()).split("\\R")) {
            int tab = line.lastIndexOf('\t');
            if (tab > 0) {
                try {
                    rows.put(line.substring(0, tab).toLowerCase(Locale.ROOT), Long.parseLong(line.substring(tab + 1)
                            .strip()));
                } catch (NumberFormatException notCounted) {
                    // That table stays without a count.
                }
            }
        }
        List<Table> counted = schema.tables().stream().map(table -> new Table(table.name(), table.columns(),
                rows.getOrDefault(table.name().toLowerCase(Locale.ROOT), table.rows()))).toList();
        return new SqlSchema(counted, schema.views(), schema.indexes(), schema.triggers(), schema.statements(),
                schema.skipped());
    }

    /** True when the text looks like SQL that describes tables, so a viewer is worth showing. */
    public boolean describesTables() {
        return !tables.isEmpty();
    }

    /**
     * Splits on semicolons outside quotes and comments. A pg_dump COPY block, whose rows hold no semicolons of
     * their own, is kept with its statement up to its closing "\." line.
     */
    static List<String> statements(String text) {
        List<String> out = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        int length = text.length();
        char quote = 0;
        for (int i = 0; i < length; i++) {
            char c = text.charAt(i);
            if (quote != 0) {
                current.append(c);
                if (c == '\\' && quote != '`' && i + 1 < length) {
                    current.append(text.charAt(++i));
                } else if (c == quote) {
                    if (i + 1 < length && text.charAt(i + 1) == quote) {
                        current.append(text.charAt(++i));
                    } else {
                        quote = 0;
                    }
                }
                continue;
            }
            if (c == '-' && i + 1 < length && text.charAt(i + 1) == '-' || c == '#' && atLineStart(text, i)) {
                int end = text.indexOf('\n', i);
                i = end < 0 ? length : end;
                current.append('\n');
                continue;
            }
            if (c == '/' && i + 1 < length && text.charAt(i + 1) == '*') {
                int end = text.indexOf("*/", i + 2);
                i = end < 0 ? length : end + 1;
                current.append(' ');
                continue;
            }
            if (c == '\'' || c == '"' || c == '`') {
                quote = c;
                current.append(c);
                continue;
            }
            if (c == ';') {
                String statement = current.toString();
                current.setLength(0);
                if (COPY.matcher(statement.strip()).find()) {
                    int end = text.indexOf("\n\\.", i);
                    int stop = end < 0 ? length : end + 3;
                    statement = statement + ";" + text.substring(i + 1, Math.min(stop, length));
                    i = stop - 1;
                }
                out.add(statement);
                continue;
            }
            current.append(c);
        }
        if (!current.toString().isBlank()) {
            out.add(current.toString());
        }
        return out;
    }

    private static boolean atLineStart(String text, int at) {
        for (int i = at - 1; i >= 0; i--) {
            char c = text.charAt(i);
            if (c == '\n') {
                return true;
            }
            if (!Character.isWhitespace(c)) {
                return false;
            }
        }
        return true;
    }

    /** The rows of a VALUES list: (…), (…), (…) counted at depth zero. */
    static long tuples(String values) {
        long count = 0;
        int depth = 0;
        char quote = 0;
        for (int i = 0; i < values.length(); i++) {
            char c = values.charAt(i);
            if (quote != 0) {
                if (c == '\\' && i + 1 < values.length()) {
                    i++;
                } else if (c == quote) {
                    quote = 0;
                }
                continue;
            }
            if (c == '\'' || c == '"') {
                quote = c;
            } else if (c == '(') {
                if (depth == 0) {
                    count++;
                }
                depth++;
            } else if (c == ')') {
                depth = Math.max(0, depth - 1);
            }
        }
        return count;
    }

    private static long copyRows(String block) {
        int start = block.indexOf(';');
        if (start < 0) {
            return 0;
        }
        long rows = 0;
        for (String line : block.substring(start + 1).split("\n")) {
            if (line.equals("\\.")) {
                break;
            }
            if (!line.isEmpty()) {
                rows++;
            }
        }
        return rows;
    }

    /** Splits a list on commas outside parentheses and quotes. */
    static List<String> parts(String body) {
        List<String> out = new ArrayList<>();
        int depth = 0;
        char quote = 0;
        int from = 0;
        for (int i = 0; i < body.length(); i++) {
            char c = body.charAt(i);
            if (quote != 0) {
                if (c == quote) {
                    quote = 0;
                }
                continue;
            }
            switch (c) {
                case '\'', '"', '`' -> quote = c;
                case '[' -> quote = ']';
                case '(' -> depth++;
                case ')' -> depth--;
                case ',' -> {
                    if (depth == 0) {
                        out.add(body.substring(from, i).strip());
                        from = i + 1;
                    }
                }
                default -> {
                }
            }
        }
        if (from < body.length()) {
            out.add(body.substring(from).strip());
        }
        out.removeIf(String::isEmpty);
        return out;
    }

    /** Names as they are written: quoted with "", ``, [] or bare, with or without a schema in front. */
    static final class Name {
        static final String ONE = "(?:\"[^\"]+\"|`[^`]+`|\\[[^\\]]+\\]|[\\w$]+)";
        static final String QUALIFIED = ONE + "(?:\\s*\\.\\s*" + ONE + ")*";

        private Name() {
        }

        /** The last part, unquoted: public."Users" is Users. */
        static String plain(String written) {
            String name = written.strip();
            Matcher last = Pattern.compile(ONE + "\\s*$").matcher(name);
            if (last.find()) {
                name = last.group();
            }
            name = name.strip();
            if (name.length() >= 2 && (name.startsWith("\"") && name.endsWith("\"")
                    || name.startsWith("`") && name.endsWith("`")
                    || name.startsWith("[") && name.endsWith("]"))) {
                name = name.substring(1, name.length() - 1);
            }
            return name;
        }

        static List<String> list(String written) {
            List<String> names = new ArrayList<>();
            for (String part : parts(written)) {
                // A key on a prefix, name(20), or with an order, name DESC, is still that column.
                String bare = part.replaceAll("\\(.*\\)", "").strip().split("\\s+")[0];
                names.add(plain(bare));
            }
            return names;
        }
    }

    private static final java.util.Set<String> NOT_COLUMNS = java.util.Set.of("PRIMARY", "FOREIGN", "UNIQUE",
            "KEY", "INDEX", "CONSTRAINT", "CHECK", "FULLTEXT", "SPATIAL", "EXCLUDE", "PERIOD");

    private static final class Builder {
        final String name;
        final List<String[]> columns = new ArrayList<>();
        final java.util.Set<String> primary = new java.util.HashSet<>();
        final java.util.Set<String> unique = new java.util.HashSet<>();
        final Map<String, String> references = new java.util.HashMap<>();
        final java.util.Set<String> notNull = new java.util.HashSet<>();
        long rows = -1;

        Builder(String name) {
            this.name = name;
        }

        String key() {
            return name.toLowerCase(Locale.ROOT);
        }

        void addRows(long more) {
            rows = Math.max(0, rows) + more;
        }

        void body(String body) {
            for (String part : parts(body)) {
                String first = part.split("\\s+")[0];
                String upper = first.toUpperCase(Locale.ROOT);
                if (NOT_COLUMNS.contains(upper)) {
                    constraints(part);
                    continue;
                }
                Matcher named = Pattern.compile("(?s)^(" + Name.ONE + ")\\s*(.*)$").matcher(part);
                if (!named.find()) {
                    continue;
                }
                String column = Name.plain(named.group(1));
                String rest = named.group(2).strip();
                String type = typeOf(rest);
                columns.add(new String[]{column, type});
                String upperRest = rest.toUpperCase(Locale.ROOT);
                String low = column.toLowerCase(Locale.ROOT);
                if (upperRest.contains("PRIMARY KEY")) {
                    primary.add(low);
                }
                if (upperRest.contains("NOT NULL")) {
                    notNull.add(low);
                }
                if (upperRest.matches("(?s).*\\bUNIQUE\\b.*")) {
                    unique.add(low);
                }
                Matcher reference = INLINE_REFERENCE.matcher(rest);
                if (reference.find()) {
                    references.put(low, Name.plain(reference.group(1)));
                }
            }
        }

        /** Keys declared apart from the columns, in the table's body or in an ALTER TABLE. */
        void constraints(String text) {
            Matcher key = PRIMARY.matcher(text);
            while (key.find()) {
                Name.list(key.group(1)).forEach(column -> primary.add(column.toLowerCase(Locale.ROOT)));
            }
            Matcher foreign = FOREIGN.matcher(text);
            while (foreign.find()) {
                String target = Name.plain(foreign.group(2));
                Name.list(foreign.group(1)).forEach(column -> references.put(column.toLowerCase(Locale.ROOT), target));
            }
            if (!text.toUpperCase(Locale.ROOT).contains("FOREIGN")) {
                Matcher one = UNIQUE.matcher(text);
                while (one.find()) {
                    List<String> names = Name.list(one.group(1));
                    if (names.size() == 1) {
                        unique.add(names.get(0).toLowerCase(Locale.ROOT));
                    }
                }
            }
        }

        Table build(Map<String, Builder> all) {
            List<Column> built = new ArrayList<>();
            for (String[] column : columns) {
                String low = column[0].toLowerCase(Locale.ROOT);
                String target = references.get(low);
                if (target != null && all.containsKey(target.toLowerCase(Locale.ROOT))) {
                    target = all.get(target.toLowerCase(Locale.ROOT)).name;
                }
                built.add(new Column(column[0], column[1], primary.contains(low), notNull.contains(low)
                        || primary.contains(low), unique.contains(low), target));
            }
            return new Table(name, List.copyOf(built), rows);
        }

        /** The type as written, without what follows it: varchar(255), int unsigned, timestamp with time zone. */
        private static String typeOf(String rest) {
            Matcher type = Pattern.compile("(?is)^([a-z_][\\w ]*?(?:\\s*\\([^)]*\\))?(?:\\s*\\[\\])?)"
                    + "(?=\\s+(?:NOT|NULL|DEFAULT|PRIMARY|UNIQUE|REFERENCES|CHECK|COLLATE|CHARACTER|AUTO_INCREMENT|"
                    + "AUTOINCREMENT|GENERATED|COMMENT|CONSTRAINT|ON|IDENTITY)\\b|\\s*$)").matcher(rest);
            String found = type.find() ? type.group(1) : rest.split("\\s+")[0];
            found = found.replaceAll("\\s+", " ").strip().toLowerCase(Locale.ROOT);
            return found.length() > 28 ? found.substring(0, 27) + "…" : found;
        }
    }
}
