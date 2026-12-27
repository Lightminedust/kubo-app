package com.kubo.databases.sql;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.Db.Engine;
import com.kubo.databases.sql.Scheme.Column;
import com.kubo.databases.sql.Scheme.Link;
import com.kubo.databases.sql.Scheme.Table;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Questions that are written whole, out of the tables a database really has.
 *
 * @param said what is asked, in the words of somebody
 */
public record SqlReady(String said, String query) {

    private static final Set<String> NAMING = Set.of("name", "title", "email", "label", "login", "username", "nom", "titre", "slug", "reference",
            "code");
    private static final Set<String> SUMMED = Set.of("total", "amount", "price", "cost", "quantity", "qty", "montant", "prix", "sum", "value",
            "score", "points", "size",
            "bytes", "duration", "count", "stock");

    /** @param most how many at the most, the most telling first */
    public static List<SqlReady> of(Engine engine, Scheme scheme, int most) {
        List<Table> tables = scheme.tables().stream().filter(Table::holds).filter(one -> !one.columns().isEmpty())
                .sorted(Comparator.comparingLong(Table::rows).reversed()).toList();
        // One of each kind first, then the same of other tables.
        List<List<SqlReady>> kinds = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            kinds.add(new ArrayList<>());
        }
        for (Table one : tables.stream().limit(30).toList()) {
            Asked its = new Asked(engine, scheme, one);
            its.latest(kinds.get(0));
            its.top(kinds.get(1));
            its.split(kinds.get(2));
            its.days(kinds.get(3));
            its.alone(kinds.get(4));
            its.twice(kinds.get(5));
        }
        Map<String, SqlReady> all = new LinkedHashMap<>();
        for (int round = 0; round < 4; round++) {
            for (List<SqlReady> kind : kinds) {
                if (round < kind.size() && all.size() < most) {
                    all.putIfAbsent(kind.get(round).said(), kind.get(round));
                }
            }
        }
        if (all.isEmpty() && !tables.isEmpty()) {
            Table one = tables.get(0);
            all.put("", new SqlReady(t("what is in {0}", one.called()), "select *\nfrom " + new Asked(engine, scheme, one).name(one)
                    + "\nlimit 100;\n"));
        }
        return List.copyOf(all.values());
    }

    private static final class Asked {
        private final Engine engine;
        private final Scheme scheme;
        private final Table table;

        Asked(Engine engine, Scheme scheme, Table table) {
            this.engine = engine;
            this.scheme = scheme;
            this.table = table;
        }

        String name(Table its) {
            return (its.schema().isEmpty() || its.schema().equals("public") ? "" : SqlText.name(engine, its.schema()) + ".")
                    + SqlText.name(engine, its.name());
        }

        private String name(Column its) {
            return SqlText.name(engine, its.name());
        }

        /** When a row came: "created_at" before any other day it holds. */
        private Column moment() {
            return table.columns().stream().filter(one -> one.moment() && !one.type().toLowerCase(Locale.ROOT).startsWith("time ")
                    && !one.type().equals("time"))
                    .min(Comparator.comparing((Column one) -> !one.name().toLowerCase(Locale.ROOT)
                    .matches(".*(creat|placed|date|_at$|time|sent|paid).*"))
                            .thenComparing(one -> !one.name().toLowerCase(Locale.ROOT).contains("creat"))).orElse(null);
        }

        private Column summed() {
            return table.columns().stream().filter(one -> one.figure() && !table.key().contains(one.name()) && table.link(one.name()) == null)
                    .filter(one -> SUMMED.stream().anyMatch(word -> one.name().toLowerCase(Locale.ROOT).contains(word))).findFirst().orElse(null);
        }

        private static Column naming(Table its) {
            return its.columns().stream().filter(one -> one.words() && NAMING.contains(one.name().toLowerCase(Locale.ROOT))).findFirst()
                    .orElse(its.columns().stream().filter(one -> one.words() && NAMING.stream()
                    .anyMatch(word -> one.name().toLowerCase(Locale.ROOT).contains(word)))
                            .findFirst().orElse(null));
        }

        void latest(List<SqlReady> all) {
            Column when = moment();
            if (when != null) {
                all.add(new SqlReady(t("the last ones in {0}", table.called()),
                        "select *\nfrom " + name(table) + "\norder by " + name(when) + " desc\nlimit 50;\n"));
            }
        }

        /** What leads somewhere, added up by where it leads. */
        void top(List<SqlReady> all) {
            Column figure = summed();
            for (Link link : table.links()) {
                Table to = scheme.to(link);
                Column named = to == null || to == table || link.from().size() != 1 ? null : naming(to);
                if (named == null) {
                    continue;
                }
                String other = SqlText.name(engine, to.name());
                String mine = SqlText.name(engine, table.name());
                String sum = figure == null ? "count(*)" : "sum(" + mine + "." + name(figure) + ")";
                all.add(new SqlReady(figure == null ? t("{0} with the most {1}", to.name(), table.name())
                        : t("{0} by {1} of their {2}", to.name(), figure.name(), table.name()),
                        "select " + other + "." + name(named) + ", " + (figure == null ? "" : "count(*) as many, ") + sum + " as "
                        + (figure == null ? "many" : "in_all") + "\nfrom "
                                + name(table) + "\njoin " + name(to) + " on " + other + "." + SqlText.name(engine, link.to().get(0)) + " = "
                                + mine + "."
                                + SqlText.name(engine, link.from().get(0)) + "\ngroup by " + other + "." + SqlText.name(engine, link.to().get(0))
                                + ", " + other + "."
                                + name(named) + "\norder by " + (figure == null ? "many" : "in_all") + " desc\nlimit 20;\n"));
                return;
            }
        }

        void split(List<SqlReady> all) {
            table.columns().stream().filter(one -> !one.choices().isEmpty()
                    || one.name().toLowerCase(Locale.ROOT).matches("status|state|type|kind|role|statut|etat|country"))
                    .filter(one -> !table.key().contains(one.name())).findFirst()
                    .ifPresent(one -> all.add(new SqlReady(t("{0} by {1}", table.called(), one.name()),
                            "select " + name(one) + ", count(*) as many\nfrom " + name(table) + "\ngroup by " + name(one)
                            + "\norder by many desc;\n")));
        }

        void days(List<SqlReady> all) {
            Column when = moment();
            if (when != null && table.rows() > 1) {
                boolean postgres = engine == Engine.POSTGRES;
                String day = postgres ? "date_trunc('day', " + name(when) + ")::date" : "date(" + name(when) + ")";
                all.add(new SqlReady(t("{0} day by day", table.called()), "select " + day + " as day, count(*) as many\nfrom " + name(table)
                        + "\nwhere " + name(when)
                        + " >= " + (postgres ? "now() - interval '30 days'" : "now() - interval 30 day") + "\ngroup by day\norder by day desc;\n"));
            }
        }

        /** What nothing leads to. */
        void alone(List<SqlReady> all) {
            for (Map.Entry<Table, Link> into : scheme.into(table)) {
                Link link = into.getValue();
                Table from = into.getKey();
                if (from == table || link.from().size() != 1) {
                    continue;
                }
                String mine = SqlText.name(engine, table.name());
                String other = SqlText.name(engine, from.name());
                all.add(new SqlReady(t("{0} without any {1}", table.called(), from.name()),
                        "select " + mine + ".*\nfrom " + name(table) + "\nleft join " + name(from)
                        + " on " + other + "." + SqlText.name(engine, link.from().get(0)) + " = " + mine + "."
                        + SqlText.name(engine, link.to().get(0)) + "\nwhere "
                        + other + "." + SqlText.name(engine, link.from().get(0)) + " is null\nlimit 100;\n"));
                return;
            }
        }

        void twice(List<SqlReady> all) {
            Column named = naming(table);
            if (named != null && table.rows() > 1) {
                all.add(new SqlReady(t("the same {0} twice in {1}", named.name(), table.called()),
                        "select " + name(named) + ", count(*) as many\nfrom " + name(table)
                        + "\ngroup by " + name(named) + "\nhaving count(*) > 1\norder by many desc;\n"));
            }
        }
    }
}
