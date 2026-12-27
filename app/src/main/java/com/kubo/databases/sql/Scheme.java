package com.kubo.databases.sql;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * What a database is made of: its tables, their columns, and what leads from one to another.
 *
 * @param cut whether there are more tables than were read
 */
public record Scheme(String database, List<Table> tables, boolean cut) {

    public static final Scheme EMPTY = new Scheme("", List.of(), false);

    public enum Kind { TABLE, VIEW, STORED, FOREIGN }

    /** Who fills a column when nobody does. */
    public enum Made { NO, COUNTED, COMPUTED }

    /**
     * @param byDefault what is written when nothing is given, as SQL, empty for nothing
     * @param choices   the only values it takes, empty when it takes others
     */
    public record Column(String name, String type, boolean required, String byDefault, Made made, String comment, List<String> choices) {

        public Column {
            choices = List.copyOf(choices);
        }

        private String low() {
            return type.toLowerCase(Locale.ROOT);
        }

        public boolean figure() {
            return low().matches("(small|big|tiny|medium)?int(eger)?\\b.*|numeric.*|decimal.*|real|double.*|float.*|(big|small)?serial|money|oid")
                    && !array();
        }

        public boolean truth() {
            return low().equals("boolean") || low().equals("tinyint(1)");
        }

        public boolean moment() {
            return low().startsWith("timestamp") || low().startsWith("date") || low().startsWith("time");
        }

        public boolean json() {
            return low().startsWith("json");
        }

        public boolean bytes() {
            return low().equals("bytea") || low().contains("blob") || low().startsWith("binary") || low().startsWith("varbinary");
        }

        public boolean bits() {
            return low().startsWith("bit");
        }

        public boolean place() {
            return low().matches("(geometry|geography|point|polygon|linestring|multi\\w+|geomcollection).*");
        }

        public boolean array() {
            return low().endsWith("[]");
        }

        /** Whether it holds words somebody may look for. */
        public boolean words() {
            return low().matches("(character varying|character|varchar|char|text|tinytext|mediumtext|longtext|citext|name|enum|uuid|inet)\\b.*")
                    || !choices.isEmpty() || json() || array();
        }

        /** The type in the words people use. */
        public String said() {
            return type.replace("character varying", "varchar").replace("timestamp with time zone", "timestamptz")
                    .replace("timestamp without time zone",
                    "timestamp").replace("double precision", "double").replace("time without time zone", "time").replace("character(", "char(");
        }
    }

    /** What leads from one table to another. */
    public record Link(String name, List<String> from, String schema, String table, List<String> to, String onDelete) {

        public Link {
            from = List.copyOf(from);
            to = List.copyOf(to);
        }
    }

    /**
     * @param rows  about how many it has, -1 when that is not known
     * @param bytes what it takes with its indexes, 0 for what holds nothing
     * @param key   the columns that tell a row from the others, empty when none do
     */
    public record Table(String schema, String name, Kind kind, long rows, long bytes, String comment, List<Column> columns, List<Link> links,
                        List<String> key) {

        public Table {
            columns = List.copyOf(columns);
            links = List.copyOf(links);
            key = List.copyOf(key);
        }

        /** Its name, with where it is when that is not where everything is. */
        public String called() {
            return schema.isEmpty() || schema.equals("public") ? name : schema + "." + name;
        }

        public Column column(String name) {
            return columns.stream().filter(one -> one.name().equalsIgnoreCase(name)).findFirst().orElse(null);
        }

        /** What this column leads to, null when it leads nowhere. */
        public Link link(String column) {
            return links.stream().filter(one -> one.from().size() == 1 && one.from().get(0).equals(column)).findFirst().orElse(null);
        }

        public boolean holds() {
            return kind == Kind.TABLE;
        }

        public Table weighed(long rows, long bytes) {
            return new Table(schema, name, kind, rows, bytes, comment, columns, links, key);
        }
    }

    public Scheme {
        tables = List.copyOf(tables);
    }

    /** By its name as it is called, or by the name alone. */
    public Table table(String called) {
        for (Table one : tables) {
            if (one.called().equalsIgnoreCase(called)) {
                return one;
            }
        }
        return tables.stream().filter(one -> one.name().equalsIgnoreCase(called)).findFirst().orElse(null);
    }

    public Table table(String schema, String name) {
        return tables.stream().filter(one -> one.schema().equals(schema) && one.name().equals(name)).findFirst().orElse(null);
    }

    public Table to(Link link) {
        return table(link.schema(), link.table());
    }

    /** Who leads to it, and by what. */
    public List<Map.Entry<Table, Link>> into(Table table) {
        List<Map.Entry<Table, Link>> all = new ArrayList<>();
        for (Table one : tables) {
            for (Link link : one.links()) {
                if (link.table().equals(table.name()) && link.schema().equals(table.schema())) {
                    all.add(Map.entry(one, link));
                }
            }
        }
        return all;
    }

    public long bytes() {
        return tables.stream().mapToLong(Table::bytes).sum();
    }
}
