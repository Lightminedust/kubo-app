package com.kubo.databases.sql;

import static com.kubo.i18n.Words.t;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.kubo.databases.Db.Engine;
import com.kubo.databases.sql.Scheme.Column;
import com.kubo.databases.sql.Scheme.Made;
import com.kubo.databases.sql.Scheme.Table;
import com.kubo.databases.sql.SqlShape.Wish;
import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import java.util.stream.Collectors;
import java.util.zip.GZIPInputStream;

/** Rows in a file: written as CSV, as JSON or as SQL, and read back from the first two. */
public final class SqlPaper {

    public enum Kind { CSV, JSON, SQL }

    /** What becomes of a row whose key is there already. */
    public enum Twice { STOP, KEEP, REPLACE }

    /** A figure stays as it was written, to its last zero. */
    private static final ObjectMapper JSON = new ObjectMapper()
            .enable(com.fasterxml.jackson.databind.DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .setNodeFactory(com.fasterxml.jackson.databind.node.JsonNodeFactory.withExactBigDecimals(true));
    /** How many rows go in one statement. */
    private static final int AT_ONCE = 200;
    private static final int LOOKED = 500;

    private SqlPaper() {
    }

    private static final class Stopped extends RuntimeException {
        Stopped() {
            super(t("cancelled"), null, false, false);
        }
    }

    // Out

    /** Every row of a table that meets a condition. Gives how many there were. */
    public static long write(SqlTalk talk, String database, Table table, String where, Kind kind, OutputStream out, LongConsumer rows,
            BooleanSupplier cancelled) throws IOException {
        List<Column> columns = table.columns().stream().filter(one -> kind != Kind.SQL || one.made() != Made.COMPUTED).toList();
        Writer writer = new Writer(talk.engine(), table, columns.stream().map(Column::name).toList(), columns, kind, out);
        writer.first();
        talk.each(database, SqlCommands.every(talk.engine(), table, columns, where), row -> {
            if (cancelled.getAsBoolean()) {
                throw new Stopped();
            }
            writer.row(row);
            rows.accept(writer.many);
        });
        writer.last();
        return writer.many;
    }

    /** What a query brought. */
    public static long write(Engine engine, SqlAnswer answer, Kind kind, OutputStream out) throws IOException {
        Writer writer = new Writer(engine, null, answer.names(), List.of(), kind, out);
        writer.first();
        answer.rows().forEach(writer::row);
        writer.last();
        return writer.many;
    }

    /** All that a query brings, however much it is. */
    public static long write(SqlTalk talk, String database, String query, List<String> names, Kind kind, OutputStream out) throws IOException {
        Writer writer = new Writer(talk.engine(), null, names, List.of(), kind, out);
        writer.first();
        talk.each(database, query, writer::row);
        writer.last();
        return writer.many;
    }

    private static final class Writer {
        private final Engine engine;
        private final Table table;
        private final List<String> names;
        private final List<Column> columns;
        private final Kind kind;
        private final OutputStream out;
        private long many;

        Writer(Engine engine, Table table, List<String> names, List<Column> columns, Kind kind, OutputStream out) {
            this.engine = engine;
            this.table = table;
            this.names = names;
            this.columns = columns;
            this.kind = kind;
            this.out = out;
        }

        private void say(String text) {
            try {
                out.write(text.getBytes(StandardCharsets.UTF_8));
            } catch (IOException full) {
                throw new UncheckedIOException(full);
            }
        }

        void first() {
            if (kind == Kind.CSV) {
                say(names.stream().map(SqlPaper::field).collect(Collectors.joining(",")) + "\n");
            } else if (kind == Kind.JSON) {
                say("[");
            }
        }

        void row(List<String> row) {
            switch (kind) {
                // Nothing at all is no value; an empty text stands between quotes.
                case CSV -> say(row.stream().map(one -> one == null ? "" : one.isEmpty() ? "\"\"" : field(one)).collect(Collectors.joining(","))
                        + "\n");
                case JSON -> say((many == 0 ? "\n  " : ",\n  ") + object(row));
                case SQL -> {
                    String values = "(" + java.util.stream.IntStream.range(0, row.size()).mapToObj(i -> columns.isEmpty()
                            ? SqlText.value(engine, row.get(i)) : SqlCommands.value(engine, columns.get(i), row.get(i)))
                            .collect(Collectors.joining(", ")) + ")";
                    String into = "insert into " + (table == null ? "rows" : SqlCommands.whole(engine, table)) + " (" + SqlText.names(engine, names)
                            + ") values";
                    say(many % AT_ONCE == 0 ? (many == 0 ? "" : ";\n") + into + "\n    " + values : ",\n    " + values);
                }
            }
            many++;
        }

        private String object(List<String> row) {
            ObjectNode its = JSON.createObjectNode();
            for (int i = 0; i < row.size(); i++) {
                its.set(names.get(i), node(columns.isEmpty() ? null : columns.get(i), row.get(i)));
            }
            return its.toString();
        }

        void last() {
            say(kind == Kind.JSON ? many == 0 ? "]\n" : "\n]\n" : kind == Kind.SQL && many > 0 ? ";\n" : "");
        }
    }

    private static JsonNode node(Column column, String value) {
        if (value == null) {
            return JSON.nullNode();
        }
        try {
            if (column != null && column.json()) {
                return JSON.readTree(value);
            }
            if (column != null && column.truth()) {
                return JSON.getNodeFactory().booleanNode(value.matches("(?i)t|true|1"));
            }
            if ((column == null || column.figure()) && value.matches("-?(0|[1-9]\\d{0,30})(\\.\\d+)?")) {
                return JSON.getNodeFactory().numberNode(new BigDecimal(value));
            }
        } catch (IOException notJson) {
            // It is written as the words it is.
        }
        return JSON.getNodeFactory().textNode(value);
    }

    private static String field(String value) {
        return value.matches("(?s).*[\",\\r\\n;].*") || value.startsWith(" ") || value.endsWith(" ") ? "\"" + value.replace("\"", "\"\"") + "\""
                : value;
    }

    // In

    /**
     * What a file of rows holds.
     *
     * @param first the first rows
     * @param types what each column seems to hold, as types of the engine
     * @param all   whether these are all its rows
     */
    public record Rows(Path file, List<String> names, List<List<String>> first, List<String> types, boolean all) {
    }

    private static final class Enough extends RuntimeException {
        Enough() {
            super(null, null, false, false);
        }
    }

    /** Looks at the beginning of a file. */
    public static Rows look(Engine engine, Path file) throws IOException {
        List<List<String>> first = new ArrayList<>();
        List<String> names = new ArrayList<>();
        boolean all = true;
        try {
            read(file, names, row -> {
                if (first.size() >= LOOKED) {
                    throw new Enough();
                }
                first.add(row);
            });
        } catch (Enough enough) {
            all = false;
        }
        if (names.isEmpty()) {
            throw new IOException(t("no row in this file"));
        }
        first.replaceAll(row -> whole(row, names.size()));
        List<String> types = new ArrayList<>();
        for (int i = 0; i < names.size(); i++) {
            int at = i;
            types.add(guess(engine, first.stream().map(row -> row.get(at)).filter(one -> one != null && !one.isEmpty()).toList()));
        }
        return new Rows(file, List.copyOf(names), first, types, all);
    }

    /** A row that stops before the others is of the same width: what it does not say is nothing. */
    private static List<String> whole(List<String> row, int many) {
        if (row.size() == many) {
            return row;
        }
        List<String> its = new ArrayList<>(row.subList(0, Math.min(many, row.size())));
        while (its.size() < many) {
            its.add(null);
        }
        return its;
    }

    /** What these values are, as a type of the engine. */
    static String guess(Engine engine, List<String> values) {
        boolean postgres = engine == Engine.POSTGRES;
        if (values.isEmpty()) {
            return "text";
        }
        if (values.stream().allMatch(one -> one.matches("(?i)true|false"))) {
            return postgres ? "boolean" : "tinyint(1)";
        }
        // A figure that begins with a zero is a number people write, such as the one of a phone.
        if (values.stream().allMatch(one -> one.matches("-?(0|[1-9]\\d{0,17})"))) {
            return "bigint";
        }
        if (values.stream().allMatch(one -> one.matches("-?(0|[1-9]\\d{0,20})(\\.\\d{1,12})?"))) {
            int after = values.stream().mapToInt(one -> one.indexOf('.') < 0 ? 0 : one.length() - one.indexOf('.') - 1).max().orElse(0);
            int before = values.stream().mapToInt(one -> (one.indexOf('.') < 0 ? one : one.substring(0, one.indexOf('.'))).replace("-", "").length())
                    .max().orElse(1);
            // Room is left for what comes later in the file.
            return postgres ? "numeric" : "decimal(" + (Math.max(10, before + 4) + Math.max(2, after)) + "," + Math.max(2, after) + ")";
        }
        if (values.stream().allMatch(one -> one.matches("\\d{4}-\\d{2}-\\d{2}"))) {
            return "date";
        }
        if (values.stream().allMatch(one -> one.matches("\\d{4}-\\d{2}-\\d{2}[T ]\\d{2}:\\d{2}(:\\d{2}(\\.\\d+)?)?(Z|[+-]\\d{2}(:?\\d{2})?)?"))) {
            return postgres ? values.stream().anyMatch(one -> one.matches(".*(Z|[+-]\\d{2}(:?\\d{2})?)")) ? "timestamptz" : "timestamp" : "datetime";
        }
        if (postgres && values.stream().allMatch(one -> one.matches("(?i)[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}"))) {
            return "uuid";
        }
        if (values.stream().allMatch(one -> (one.startsWith("{") || one.startsWith("[")) && json(one))) {
            return postgres ? "jsonb" : "json";
        }
        return "text";
    }

    private static boolean json(String value) {
        try {
            JSON.readTree(value);
            return true;
        } catch (IOException not) {
            return false;
        }
    }

    private static InputStream open(Path file) throws IOException {
        InputStream in = new BufferedInputStream(Files.newInputStream(file), 64 * 1024);
        in.mark(4);
        int one = in.read();
        int two = in.read();
        in.reset();
        return one == 0x1f && two == 0x8b ? new BufferedInputStream(new GZIPInputStream(in, 64 * 1024), 64 * 1024) : in;
    }

    /** Every row of a file, in the order of the names, which are known once the first row comes. */
    static void read(Path file, List<String> names, Consumer<List<String>> row) throws IOException {
        try (InputStream in = open(file)) {
            in.mark(4096);
            byte[] begin = in.readNBytes(2048);
            in.reset();
            String first = new String(begin, StandardCharsets.UTF_8).replace("\uFEFF", "").stripLeading();
            if (first.startsWith("[") || first.startsWith("{")) {
                objects(in, names, row);
            } else {
                lines(in, first, names, row);
            }
        }
    }

    /** One object for each row, in a list or one after the other. */
    private static void objects(InputStream in, List<String> names, Consumer<List<String>> row) throws IOException {
        List<Map<String, String>> held = new ArrayList<>();
        try (JsonParser parser = JSON.getFactory().createParser(in)) {
            JsonToken token = parser.nextToken();
            if (token == JsonToken.START_ARRAY) {
                token = parser.nextToken();
            }
            while (token == JsonToken.START_OBJECT) {
                JsonNode its = JSON.readTree(parser);
                Map<String, String> values = new LinkedHashMap<>();
                its.properties().forEach(one -> values.put(one.getKey(), one.getValue().isNull() ? null
                        : one.getValue().isValueNode() ? one.getValue().asText() : one.getValue().toString()));
                if (held != null) {
                    // Not every row says everything: the names are those of the first of them together.
                    held.add(values);
                    values.keySet().stream().filter(name -> !names.contains(name)).forEach(names::add);
                    if (held.size() >= 200) {
                        held.forEach(one -> row.accept(names.stream().map(one::get).collect(Collectors.toList())));
                        held = null;
                    }
                } else {
                    row.accept(names.stream().map(values::get).collect(Collectors.toList()));
                }
                token = parser.nextToken();
            }
        }
        if (held != null) {
            held.forEach(one -> row.accept(names.stream().map(one::get).collect(Collectors.toList())));
        }
    }

    private static void lines(InputStream in, String first, List<String> names, Consumer<List<String>> row) throws IOException {
        String head = first.lines().findFirst().orElse("");
        char between = ',';
        long most = -1;
        for (char one : new char[]{',', ';', '\t', '|'}) {
            long many = head.chars().filter(c -> c == one).count();
            if (many > most) {
                most = many;
                between = one;
            }
        }
        BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8), 64 * 1024);
        List<String> fields = new ArrayList<>();
        StringBuilder text = new StringBuilder();
        boolean quoted = false;
        boolean was = false;
        boolean start = true;
        int c;
        while ((c = reader.read()) >= 0) {
            if (start && c == '\uFEFF') {
                continue;
            }
            start = false;
            if (quoted) {
                if (c == '"') {
                    reader.mark(1);
                    if (reader.read() == '"') {
                        text.append('"');
                    } else {
                        reader.reset();
                        quoted = false;
                    }
                } else {
                    text.append((char) c);
                }
            } else if (c == '"' && text.isEmpty()) {
                quoted = true;
                was = true;
            } else if (c == between) {
                fields.add(text.isEmpty() && !was ? null : text.toString());
                text.setLength(0);
                was = false;
            } else if (c == '\n') {
                fields.add(text.isEmpty() && !was ? null : text.toString());
                text.setLength(0);
                was = false;
                give(fields, names, row);
                fields = new ArrayList<>();
            } else if (c != '\r') {
                text.append((char) c);
            }
        }
        if (!text.isEmpty() || !fields.isEmpty() || was) {
            fields.add(text.isEmpty() && !was ? null : text.toString());
            give(fields, names, row);
        }
    }

    private static void give(List<String> fields, List<String> names, Consumer<List<String>> row) {
        if (fields.size() == 1 && fields.get(0) == null) {
            return;
        }
        if (names.isEmpty()) {
            for (int i = 0; i < fields.size(); i++) {
                String its = fields.get(i) == null || fields.get(i).isBlank() ? "column_" + (i + 1) : fields.get(i).strip();
                String name = its;
                for (int again = 2; names.contains(name); again++) {
                    name = its + "_" + again;
                }
                names.add(name);
            }
        } else {
            row.accept(whole(fields, names.size()));
        }
    }

    /** A name of a file as one that is good for a column. */
    public static String plain(String name) {
        String its = java.text.Normalizer.normalize(name.strip(), java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9_]+", "_").replaceAll("^_+|_+$", "");
        return its.isEmpty() ? "column" : Character.isDigit(its.charAt(0)) ? "c" + its : its;
    }

    /** The columns of a table made out of a file: one that is called id and tells its rows apart is its key. */
    public static List<Wish> wishes(Rows rows) {
        List<Wish> all = new ArrayList<>();
        for (int i = 0; i < rows.names().size(); i++) {
            String name = plain(rows.names().get(i));
            int at = i;
            boolean key = name.equals("id") && rows.first().stream().map(row -> row.get(at)).filter(java.util.Objects::nonNull).distinct().count()
                    == rows.first().size() && !rows.first().isEmpty();
            all.add(new Wish(name, key && rows.types().get(i).equals("text") ? "varchar(190)" : rows.types().get(i), key, key, false, false, "",
                    null, ""));
        }
        return all;
    }

    /**
     * Puts the rows of a file in a table, all of them or none.
     *
     * @param into  the column each column of the file goes to, null for one that is left out
     * @param first what makes the table, empty when it is there
     * @return how many rows it has more
     */
    public static long bring(SqlTalk talk, String database, Table table, Rows rows, List<Column> into, Twice twice, List<String> first,
            LongConsumer done,
            BooleanSupplier cancelled) {
        Engine engine = talk.engine();
        List<Column> columns = into.stream().filter(java.util.Objects::nonNull).toList();
        if (columns.isEmpty()) {
            throw new IllegalStateException(t("no column"));
        }
        boolean counted = engine == Engine.POSTGRES && columns.stream().anyMatch(one -> one.made() == Made.COUNTED && one.byDefault().isEmpty());
        List<String> names = columns.stream().map(Column::name).toList();
        String head = "insert " + (engine == Engine.MYSQL && twice == Twice.KEEP ? "ignore " : "") + "into " + SqlCommands.whole(engine, table) + " ("
                + SqlText.names(engine, names) + ")" + (counted ? " overriding system value" : "") + " values\n";
        String tail = tail(engine, table, names, twice);
        long[] many = {0, 0};
        talk.together(database, first, send -> {
            List<String> held = new ArrayList<>();
            Runnable go = () -> {
                if (!held.isEmpty()) {
                    long added = send.apply(head + String.join(",\n", held) + tail, many[0] - held.size() + 1);
                    many[1] += Math.max(0, added);
                    held.clear();
                    done.accept(many[0]);
                }
            };
            try {
                read(rows.file(), new ArrayList<>(), row -> {
                    if (cancelled.getAsBoolean()) {
                        throw new Stopped();
                    }
                    List<String> values = new ArrayList<>();
                    List<String> its = whole(row, into.size());
                    for (int i = 0; i < into.size(); i++) {
                        if (into.get(i) != null) {
                            values.add(SqlCommands.value(engine, into.get(i), fit(into.get(i), its.get(i))));
                        }
                    }
                    held.add("(" + String.join(", ", values) + ")");
                    many[0]++;
                    if (held.size() >= AT_ONCE) {
                        go.run();
                    }
                });
            } catch (IOException unread) {
                throw new UncheckedIOException(unread);
            }
            go.run();
        });
        return many[1];
    }

    /** Nothing between two commas is nothing at all, but for a text that has to be there. */
    private static String fit(Column column, String value) {
        if (value == null) {
            return column.required() && column.words() && column.byDefault().isEmpty() ? "" : null;
        }
        return value.isEmpty() && !column.words() ? null : column.truth() ? value.matches("(?i)t|true|yes|1|oui") ? "1" : "0" : value;
    }

    private static String tail(Engine engine, Table table, List<String> names, Twice twice) {
        if (twice == Twice.STOP || table.key().isEmpty()) {
            return "";
        }
        List<String> others = names.stream().filter(one -> !table.key().contains(one)).toList();
        if (engine == Engine.MYSQL) {
            return twice == Twice.KEEP || others.isEmpty() ? "" : "\non duplicate key update " + others.stream().map(one -> SqlText.name(engine, one)
                    + " = values(" + SqlText.name(engine, one) + ")").collect(Collectors.joining(", "));
        }
        return "\non conflict" + (twice == Twice.KEEP || others.isEmpty() ? " do nothing" : " (" + SqlText.names(engine, table.key())
                + ") do update set "
                + others.stream().map(one -> SqlText.name(engine, one) + " = excluded." + SqlText.name(engine, one))
                .collect(Collectors.joining(", ")));
    }
}
