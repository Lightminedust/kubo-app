package com.kubo.ui.databases.sql;

import com.kubo.databases.sql.Scheme;
import com.kubo.databases.sql.Scheme.Link;
import com.kubo.databases.sql.Scheme.Table;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.ToDoubleFunction;

/**
 * Where each table stands: those many others are tied to in the middle, one under another, each with its own around it, and those nothing
 * leads to underneath. There is one cable for two tables whatever the number of columns that make it, and no cable ever crosses another:
 * what would have to is written on the table instead, by the name of where it leads.
 *
 * @param tall  how tall all of it is
 * @param alone where those without a link begin, 0 when there are none
 * @param ties  who has to do with whom, by the names they are called, drawn or not
 */
public record SchemePlan(List<Card> cards, List<Cable> cables, double tall, double alone, Map<String, Set<String>> ties) {

    /** By which edge the cable of what is written leaves. */
    public enum Side { LEFT, RIGHT, NONE }

    /**
     * One line of a card.
     *
     * @param words the columns that lead somewhere, or a piece of a long name
     * @param to    where they lead, when it is written: no cable goes there
     * @param tint  the colour of where they lead
     * @param line  how far under the name, -1 for beside it
     */
    public record Pin(String words, Table to, int tint, Side side, int line) {
    }

    /** Several lines that leave by one cable, from the first to the last. */
    public record Clasp(int tint, Side side, int first, int last) {
    }

    /** @param tint its own colour, that of the cables that lead to it; -1 when nothing does */
    public record Card(Table table, double x, double y, double wide, double tall, double head, List<Pin> pins, List<Clasp> clasps, int lines,
            int tint) {
        /** The middle of one of its lines. */
        public double line(int which) {
            return which < 0 ? y + (head < HEAD ? head / 2 : 13) : y + head + which * LINK + LINK / 2 - 1;
        }

        /** Where its lines end. */
        public double under() {
            return y + head + (lines == 0 ? 0 : lines * LINK + 4);
        }
    }

    public record Cable(Table from, Table to, double[] points, int tint) {
    }

    /** The name of a table, its rows and its size. */
    public static final double HEAD = 38;
    public static final double LINK = 16;
    static final double SMALL = 26;
    static final double BETWEEN = 12;

    public SchemePlan {
        cards = List.copyOf(cards);
        cables = List.copyOf(cables);
    }

    public static SchemePlan of(Scheme scheme, double w) {
        return of(scheme, w, one -> 0);
    }

    /** @param drawn how much more room what is drawn on a card takes, under its name and its links */
    public static SchemePlan of(Scheme scheme, double w, ToDoubleFunction<Table> drawn) {
        SchemeBuild build = new SchemeBuild(scheme, w, drawn);
        List<Card> all = new ArrayList<>(build.cards());
        double tall = build.tall();
        List<Table> others = scheme.tables().stream().filter(one -> !build.ties().containsKey(one.called())).sorted(Comparator.comparing(Table::kind)
                .thenComparing(Comparator.comparingLong(Table::bytes).reversed())).toList();
        double alone = 0;
        if (!others.isEmpty()) {
            alone = all.isEmpty() ? 0 : tall + 44;
            int across = Math.max(1, (int) Math.floor((w + 14) / (214 + 14)));
            double each = (w - (across - 1) * 14) / across;
            double y = alone;
            for (int i = 0; i < others.size(); i += across) {
                List<Table> line = others.subList(i, Math.min(others.size(), i + across));
                double high = line.stream().mapToDouble(drawn).max().orElse(0);
                boolean own = high > 0 || line.stream().anyMatch(one -> !one.links().isEmpty());
                high = own ? HEAD + high : SMALL;
                int lines = line.stream().mapToInt(one -> itself(scheme, one, each).size()).max().orElse(0);
                high += lines == 0 ? 0 : lines * LINK + 4;
                for (int j = 0; j < line.size(); j++) {
                    List<Pin> pins = itself(scheme, line.get(j), each);
                    all.add(new Card(line.get(j), j * (each + 14), y, each, high, own ? HEAD : SMALL, pins, List.of(), pins.size(), -1));
                }
                y += high + (high > SMALL ? BETWEEN : 8);
            }
            tall = y;
        }
        return new SchemePlan(all, build.cables(), tall, alone, build.ties());
    }

    /** One that is tied to nothing but itself. */
    private static List<Pin> itself(Scheme scheme, Table table, double wide) {
        List<Pin> all = new ArrayList<>();
        for (Link link : table.links()) {
            if (scheme.to(link) == table) {
                all.add(new Pin(String.join(", ", link.from()), table, -1, Side.NONE, all.size()));
            }
        }
        return all;
    }

    public boolean tied(Table one, Table other) {
        return ties.getOrDefault(one.called(), Set.of()).contains(other.called());
    }

    Card card(Table table) {
        return cards.stream().filter(one -> one.table() == table).findFirst().orElse(null);
    }
}
