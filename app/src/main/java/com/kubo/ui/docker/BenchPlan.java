package com.kubo.ui.docker;

import com.kubo.docker.ComposeCheck.Flaw;
import com.kubo.docker.FileLinks.Link;
import com.kubo.docker.Known;
import com.kubo.model.docker.ComposeFile.Give;
import com.kubo.model.docker.ComposeFile.Port;
import com.kubo.model.docker.ComposeFile.Service;
import com.kubo.ui.ClickMap;
import com.kubo.ui.FineSigns;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Where everything of a stack's file is drawn: whom nobody calls on the left, whom they call further to the right, what each one keeps
 * under it, and the way of each cable. The more there are, the less each one takes: all of them are seen at once as long as they can be.
 */
final class BenchPlan {

    /** How much is told of each one: all that is known while it runs, what matters then, what it is made of, what it is, or its name. */
    enum Size {
        FULL(102, 28, 4), USUAL(66, 26, 2), PLAIN(46, 26, 3), SMALL(46, 21, 0), TINY(26, 13, 0);

        final double tall;
        /** From what hangs under a row to the next one. */
        private final double between;
        /** The most lines of what it keeps; without any, what it keeps is a row of signs on its lower wall. */
        final int lines;

        Size(double tall, double between, int lines) {
            this.tall = tall;
            this.between = between;
            this.lines = lines;
        }
    }

    /** Where the internet comes down, and where this server does. */
    static final double TRUNK = 28;
    static final double HERE = 46;
    static final double KEPT = 20;
    /** How wide what stands on the wall of one is, and how far one of them is from the next. */
    static final double PLATE = 38;
    static final double STEP = 21;
    /** From one line of what is wrong to the next. */
    static final double SAID = 14;
    /** How tall the place of one more is. */
    static final double GHOST = 30;
    private static final double LEAST = 132;
    private static final double MOST = 228;
    /** From one way up or down to the next, from one way along to the next, and between what comes from outside and from this server. */
    private static final double LANE = 5.5;
    private static final double HALL = 6;
    private static final double DROP = 7;

    /** One service, and what hangs from it. */
    static final class Card {
        final Service service;
        final Size size;
        final List<Entry> entries = new ArrayList<>();
        final List<Give> keeps;
        /** What is wrong with it first. */
        final Flaw flaw;
        /** One that is no longer in the files. */
        final boolean gone;
        int col;
        int row;
        double x;
        double y;
        double wide;
        /** What is said to be wrong with it, on as many lines as it takes. */
        List<String> said = List.of();

        private Card(Service service, Size size, Flaw flaw, boolean gone) {
            this.service = service;
            this.size = size;
            this.flaw = flaw;
            this.gone = gone;
            keeps = service.gives().stream().filter(give -> !give.kind().equals("tmpfs"))
                    .sorted(Comparator.comparing((Give give) -> !give.kind().equals("volume")).thenComparing(Give::readOnly)).toList();
        }

        double middle() {
            return y + size.tall / 2;
        }

        /** How many of what it keeps have a line; the last one says how many more there are. */
        int shown() {
            return Math.min(size.lines, keeps.size());
        }

        double under() {
            if (size.lines == 0) {
                return keeps.isEmpty() ? 0 : size == Size.TINY ? 6 : 11;
            }
            double lines = shown() * KEPT + (told() ? KEPT + (said.size() - 1) * SAID : 0);
            return lines == 0 ? 0 : 6 + lines;
        }

        /** What is wrong with it is said under it; when they are many it only has the sign. */
        boolean told() {
            return flaw != null && size.lines > 0;
        }

        private double sides() {
            return Math.max(0, entries.size() * STEP - size.tall);
        }

        private boolean opens(boolean here) {
            return entries.stream().anyMatch(one -> one.port != null && one.port.here() == here);
        }
    }

    /**
     * A way into one of them, on its wall.
     *
     * @param port   the port of the server it is, null for one that only the others of the stack come by
     * @param number the one inside, 0 when nothing says
     * @param called the others of the stack come by it
     */
    static final class Entry {
        final Card card;
        final Port port;
        final int number;
        boolean called;
        double y;
        double[] way = {};

        Entry(Card card, Port port, int number) {
            this.card = card;
            this.port = port;
            this.number = number;
        }

        /** Nothing says which one it is: whoever comes by it stops at the wall. */
        boolean nameless() {
            return port == null && number == 0;
        }

        double x() {
            return card.x - (nameless() ? 0 : PLATE);
        }
    }

    record Cable(Card from, Entry to, Link link, double[] points) {
    }

    /**
     * How a call goes before anything has its place.
     *
     * @param out  the space between two columns it goes up or down in
     * @param back the one it comes to after having gone along over a row, -1 when it does not have to
     */
    private record Way(Card from, Entry to, Link link, int out, int back) {
    }

    final List<Card> cards = new ArrayList<>();
    final List<Cable> cables = new ArrayList<>();
    final Size size;
    final double w;
    /** How wide one of them is. */
    double wide;
    double tall;
    /** Where one more would go: its place and how wide it is; null when there is no room for it. */
    double[] free;

    private final double wall;
    /** How many calls in a row there are at most, or how many columns make it about as wide as it is tall. */
    private int deep;
    private List<List<Card>> columns = new ArrayList<>();
    private final List<Way> ways = new ArrayList<>();
    /** By each space between two columns, the first one being before the first column: what is gone to through it, and by which way. */
    private final Map<Integer, Map<Entry, Integer>> lanes = new HashMap<>();
    /** What is gone to by the way over each row. */
    private final Map<Integer, List<Entry>> halls = new HashMap<>();
    private double[] gutters = {};
    private double[] rows = {};

    private BenchPlan(Board board, double w, double h, double wall, Size size, int cols) {
        this.w = w;
        this.wall = wall;
        this.size = size;
        board.file().services().forEach(one -> cards.add(new Card(one, size, board.first(one.name()), false)));
        board.dropped().forEach(one -> cards.add(new Card(board.draft().then().service(one), size, null, true)));
        cards.forEach(card -> entries(board, card));
        columns(board, cols);
        route(board);
        across();
        down(h);
        wire();
    }

    /** As tall as there is room for, so that a few of them say more than many; the first way that shows all of them at once. */
    static BenchPlan of(Board board, double w, double h, double wall) {
        BenchPlan last = null;
        for (Size size : Size.values()) {
            if (size.compareTo(Size.PLAIN) < 0 && board.boxes().isEmpty()) {
                // There is nothing more to tell than what the file says.
                continue;
            }
            last = null;
            for (int cols = 1; cols <= Math.max(1, board.file().services().size() + board.dropped().size()); cols++) {
                BenchPlan plan = new BenchPlan(board, w, h, wall, size, cols);
                if (last != null && plan.wide < LEAST) {
                    break;
                }
                last = plan;
                if (cols >= plan.deep && plan.tall <= h) {
                    return plan;
                }
            }
            if (last.tall <= h) {
                return last;
            }
        }
        return last;
    }

    Card card(String service) {
        return cards.stream().filter(one -> !one.gone && one.service.name().equals(service)).findFirst().orElse(null);
    }

    /** By where one comes in: its ports on the server first, then those the others of the stack call it on. */
    private static void entries(Board board, Card card) {
        if (card.gone) {
            return;
        }
        card.service.ports().forEach(port -> card.entries.add(new Entry(card, port, port.inside())));
        for (Link link : board.to(card.service.name())) {
            int number = number(card, link);
            if (link.calls()) {
                Entry its = card.entries.stream().filter(one -> one.number == number && (one.port == null || one.port.port() == number)).findFirst()
                        .orElse(null);
                if (its == null) {
                    its = new Entry(card, null, number);
                    card.entries.add(its);
                }
                its.called = true;
            }
        }
        if (card.entries.stream().noneMatch(one -> one.called) && !board.to(card.service.name()).isEmpty()) {
            Entry only = new Entry(card, null, 0);
            only.called = true;
            card.entries.add(only);
        }
    }

    private static int number(Card card, Link link) {
        Known known = Known.of(card.service.image());
        return link.port() > 0 ? link.port() : known == null ? 0 : known.port();
    }

    private static Entry into(Card card, Link link) {
        List<Entry> its = card.entries.stream().filter(one -> one.called).toList();
        int number = number(card, link);
        return its.stream().filter(one -> one.number == number).findFirst().orElse(its.get(0));
    }

    // Who is in which column

    private void columns(Board board, int cols) {
        Map<Card, List<Card>> calls = new LinkedHashMap<>();
        Map<Card, List<Card>> callers = new HashMap<>();
        for (Card card : cards) {
            List<Card> its = card.gone ? List.of() : board.from(card.service.name()).stream().map(link -> card(link.to()))
                    .filter(one -> one != null && one != card).distinct().toList();
            calls.put(card, its);
            its.forEach(one -> callers.computeIfAbsent(one, any -> new ArrayList<>()).add(card));
        }
        List<List<Card>> layers = new ArrayList<>();
        Map<Card, Integer> known = new HashMap<>();
        for (Card card : cards) {
            int at = depth(card, callers, known, new HashSet<>());
            while (layers.size() <= at) {
                layers.add(new ArrayList<>());
            }
            layers.get(at).add(card);
        }
        deep = Math.max(layers.size(), (int) Math.ceil(Math.sqrt(cards.size())));
        List<Card> first = layers.isEmpty() ? List.of() : layers.remove(0);
        // Fewer columns than there are calls in a row: those that make the shortest one together share it.
        while (layers.size() > Math.max(1, cols - 1)) {
            int at = 0;
            for (int i = 1; i + 1 < layers.size(); i++) {
                at = layers.get(i).size() + layers.get(i + 1).size() < layers.get(at).size() + layers.get(at + 1).size() ? i : at;
            }
            layers.get(at).addAll(layers.remove(at + 1));
        }
        for (int i = 0; i < cols; i++) {
            columns.add(new ArrayList<>());
        }
        if (cols == 1) {
            columns.get(0).addAll(first);
            layers.forEach(columns.get(0)::addAll);
        } else {
            spread(layers, first, calls, callers);
        }
        columns.removeIf(List::isEmpty);
        number();
        for (int again = 0; again < 3; again++) {
            for (List<Card> column : columns) {
                column.sort(Comparator.comparingDouble(card -> near(card, calls, callers)));
                number();
            }
        }
    }

    /** How many calls it is away from whom nobody calls, whatever calls itself in a ring. */
    private static int depth(Card card, Map<Card, List<Card>> callers, Map<Card, Integer> known, Set<Card> on) {
        Integer its = known.get(card);
        if (its != null) {
            return its;
        }
        on.add(card);
        int depth = 0;
        for (Card from : callers.getOrDefault(card, List.of())) {
            if (!on.contains(from)) {
                depth = Math.max(depth, 1 + depth(from, callers, known, on));
            }
        }
        on.remove(card);
        known.put(card, depth);
        return depth;
    }

    /** Those that are called on the right, in as many columns as it takes for none to be longer than the others; the rest before them. */
    private void spread(List<List<Card>> layers, List<Card> first, Map<Card, List<Card>> calls, Map<Card, List<Card>> callers) {
        int cols = columns.size();
        int most = 1;
        while (needs(layers, most) >= cols && most < cards.size() || cards.size() > most * cols) {
            most++;
        }
        int from = Math.max(1, cols - needs(layers, most));
        for (List<Card> layer : layers) {
            layer.sort(Comparator.comparingDouble(card -> callers.getOrDefault(card, List.of()).stream().mapToInt(one ->
                    first.contains(one) ? first.indexOf(one) : one.row).average().orElse(99)));
            for (int i = 0; i < layer.size(); i++) {
                Card card = layer.get(i);
                card.row = i % most;
                card.col = Math.min(cols - 1, from + i / most);
                columns.get(card.col).add(card);
            }
            from += (layer.size() + most - 1) / most;
        }
        // Whom nobody calls goes right before the first one it calls as long as there is a place; the others where there is the most room.
        List<Card> rest = new ArrayList<>(first);
        rest.sort(Comparator.comparing((Card card) -> card.gone).thenComparing(card -> calls.get(card).isEmpty())
                .thenComparing(card -> until(card, calls)));
        for (Card card : rest) {
            int to = until(card, calls) - 1;
            boolean calling = !calls.get(card).isEmpty();
            for (int col = to; col >= 0 && !(calling && columns.get(to).size() < most); col--) {
                int more = columns.get(col).size() - columns.get(to).size();
                to = more < 0 || more == 0 && !calling ? col : to;
            }
            columns.get(to).add(card);
        }
    }

    /** Before which column it has to be. */
    private int until(Card card, Map<Card, List<Card>> calls) {
        return Math.max(1, calls.get(card).stream().mapToInt(one -> one.col).min().orElse(columns.size()));
    }

    private static int needs(List<List<Card>> layers, int most) {
        return layers.stream().mapToInt(one -> (one.size() + most - 1) / most).sum();
    }

    private void number() {
        for (int col = 0; col < columns.size(); col++) {
            for (int row = 0; row < columns.get(col).size(); row++) {
                columns.get(col).get(row).col = col;
                columns.get(col).get(row).row = row;
            }
        }
    }

    /** The row of those it has to do with. */
    private static double near(Card card, Map<Card, List<Card>> calls, Map<Card, List<Card>> callers) {
        List<Card> all = new ArrayList<>(calls.get(card));
        all.addAll(callers.getOrDefault(card, List.of()));
        return card.gone ? 200 : all.stream().filter(one -> one.col != card.col).mapToInt(one -> one.row).average().orElse(100);
    }

    // Which way each cable goes

    private void route(Board board) {
        int col = 0;
        for (int i = 1; i < columns.size(); i++) {
            col = columns.get(i).size() < columns.get(col).size() ? i : col;
        }
        free = new double[]{col, columns.isEmpty() ? 0 : columns.get(col).size(), 0};
        for (Card from : cards) {
            for (Link link : from.gone ? List.<Link>of() : board.from(from.service.name())) {
                Card to = card(link.to());
                if (to != null && to != from) {
                    ways.add(way(from, into(to, link), link));
                }
            }
        }
        lanes.values().forEach(this::share);
    }

    /** Straight along the row of the one or of the other when nobody stands there, or else over the row it goes to. */
    private Way way(Card from, Entry entry, Link link) {
        Card to = entry.card;
        boolean after = to.col > from.col;
        int out = after && empty(from.row, from.col, to.col) ? to.col : from.col + 1;
        boolean once = after && (out == to.col || empty(to.row, from.col, to.col));
        lanes.computeIfAbsent(out, any -> new LinkedHashMap<>()).put(entry, 0);
        if (!once) {
            lanes.computeIfAbsent(to.col, any -> new LinkedHashMap<>()).put(entry, 0);
            List<Entry> over = halls.computeIfAbsent(to.row, any -> new ArrayList<>());
            if (!over.contains(entry)) {
                over.add(entry);
            }
        }
        return new Way(from, entry, link, out, once ? -1 : to.col);
    }

    /** All that goes to one port goes by one way. Two that are nowhere side by side share theirs; the longest one leaves first, so that nobody crosses it. */
    private void share(Map<Entry, Integer> its) {
        int gutter = lanes.entrySet().stream().filter(one -> one.getValue() == its).findFirst().orElseThrow().getKey();
        Map<Entry, int[]> spans = new LinkedHashMap<>();
        its.keySet().forEach(entry -> spans.put(entry, span(gutter, entry)));
        List<List<int[]>> taken = new ArrayList<>();
        spans.entrySet().stream().sorted(Comparator.comparingInt((Map.Entry<Entry, int[]> one) -> one.getValue()[0] - one.getValue()[1]))
                .forEach(one -> {
                    int[] span = one.getValue();
                    int at = 0;
                    while (at < taken.size() && taken.get(at).stream().anyMatch(other -> other[0] <= span[1] && span[0] <= other[1])) {
                        at++;
                    }
                    if (at == taken.size()) {
                        taken.add(new ArrayList<>());
                    }
                    taken.get(at).add(span);
                    its.put(one.getKey(), at);
                });
    }

    /** From which row to which one it goes in this space, the way along over a row being before it. */
    private int[] span(int gutter, Entry entry) {
        int to = 2 * entry.card.row + 1;
        int from = to;
        int until = to;
        for (Way way : ways) {
            if (way.to() == entry && (way.out() == gutter || way.back() == gutter)) {
                int start = way.back() == gutter ? to - 1 : 2 * way.from().row + 1;
                int end = way.back() < 0 || way.back() == gutter ? to : to - 1;
                from = Math.min(from, Math.min(start, end));
                until = way.back() < 0 || way.back() == gutter ? Math.max(until, start) : Math.max(until == to ? end : until, start);
            }
        }
        return new int[]{from, until};
    }

    private boolean empty(int row, int from, int to) {
        for (int col = from + 1; col < to; col++) {
            if (columns.get(col).size() > row || free[0] == col && free[1] == row) {
                return false;
            }
        }
        return true;
    }

    private int lanes(int gutter) {
        return 1 + lanes.getOrDefault(gutter, Map.of()).values().stream().mapToInt(one -> one).max().orElse(-1);
    }

    /** Whether one of a column is open: to this server only, or to everybody. */
    private boolean opens(int col, boolean here) {
        return col < columns.size() && columns.get(col).stream().anyMatch(card -> card.opens(here));
    }

    /** Whether what comes from there has to go further than the first column. */
    private boolean along(boolean here) {
        return cards.stream().anyMatch(card -> card.col > 0 && card.opens(here));
    }

    /** Where what comes from there goes along, right under the wall. */
    private double bus(boolean here) {
        return wall + 13 + (here && along(false) ? HALL : 0);
    }

    // Where everything is

    private void down(double h) {
        for (Card card : cards) {
            card.said = card.told() ? ClickMap.wrapped(BenchWords.said(card.flaw), FineSigns.SAID, wide - 20, 2, " ") : List.of();
        }
        int most = columns.stream().mapToInt(List::size).max().orElse(0);
        rows = new double[most + 1];
        double y = wall + (along(false) || along(true) ? bus(along(true)) - wall + 15 : 27);
        double bottom = y;
        for (int row = 0; row <= most; row++) {
            int its = row;
            y += halls.getOrDefault(row, List.of()).size() * HALL;
            rows[row] = y;
            List<Card> all = cards.stream().filter(card -> card.row == its).toList();
            if (!all.isEmpty()) {
                all.forEach(card -> card.y = rows[its]);
                bottom = y + size.tall + all.stream().mapToDouble(card -> Math.max(card.under(), card.sides())).max().orElse(0);
                y = bottom + size.between;
            }
        }
        double ghost = rows[(int) free[1]] + Math.min(GHOST, size.tall);
        tall = Math.max(bottom, ghost <= h - 14 ? ghost : 0) + 14;
        free = ghost <= Math.max(bottom, h - 14) ? new double[]{free[2], rows[(int) free[1]], wide} : null;
        for (Card card : cards) {
            int many = card.entries.size();
            double from = Math.max(card.y + Math.min(12, size.tall / 2), card.middle() - (many - 1) * STEP / 2);
            for (int i = 0; i < many; i++) {
                card.entries.get(i).y = Math.round(from + i * STEP);
            }
        }
    }

    private double hall(Entry to) {
        return Math.round(rows[to.card.row] - 10 - halls.get(to.card.row).indexOf(to) * HALL);
    }

    private void across() {
        int cols = columns.size();
        gutters = new double[cols + 1];
        double taken = 0;
        for (int col = 0; col <= cols; col++) {
            taken += space(col);
        }
        wide = Math.min(MOST, Math.floor((w - taken) / Math.max(1, cols)));
        double x = 0;
        for (int col = 0; col <= cols; col++) {
            gutters[col] = x;
            x += space(col);
            if (col < cols) {
                for (Card card : columns.get(col)) {
                    card.x = Math.round(x);
                    card.wide = wide;
                }
                free = free[0] == col ? new double[]{col, free[1], Math.round(x)} : free;
                x += wide;
            }
        }
    }

    /** Where the ways up and down of the first space begin: after what comes from outside and from this server. */
    private double start() {
        return cards.stream().anyMatch(card -> card.opens(true)) ? HERE : cards.stream().anyMatch(card -> card.opens(false)) ? TRUNK : 8;
    }

    /** What a space between two columns takes: its cables, what comes down in it to the ports of the next column, and those ports. */
    private double space(int col) {
        int many = lanes(col);
        double cables = Math.max(0, many - 1) * LANE;
        if (col == columns.size()) {
            return many > 0 ? cables + 12 : 4;
        }
        boolean plates = columns.get(col).stream().flatMap(card -> card.entries.stream()).anyMatch(entry -> !entry.nameless());
        double its = plates ? PLATE : 0;
        if (col == 0) {
            return start() + 16 + (many > 0 ? cables + 8 : 0) + its;
        }
        int drops = (opens(col, false) ? 1 : 0) + (opens(col, true) ? 1 : 0);
        return 8 + cables + (drops == 0 ? 11 : (many > 0 ? 6 : 0) + (drops - 1) * DROP + 9) + its;
    }

    private double lane(int gutter, Entry to) {
        return Math.round((gutter == 0 ? start() : gutters[gutter]) + 8 + lanes.get(gutter).get(to) * LANE) + 0.5;
    }

    private void wire() {
        for (Card card : cards) {
            for (Entry entry : card.entries) {
                if (entry.port != null) {
                    boolean here = entry.port.here();
                    double from = here ? HERE : TRUNK;
                    double drop = entry.x() - 9 - (!here && opens(card.col, true) ? DROP : 0);
                    entry.way = card.col == 0 ? new double[]{from, entry.y, entry.x(), entry.y}
                            : new double[]{from, bus(here), drop, bus(here), drop, entry.y, entry.x(), entry.y};
                }
            }
        }
        ways.forEach(way -> cables.add(new Cable(way.from(), way.to(), way.link(), points(way))));
    }

    private double[] points(Way way) {
        Entry entry = way.to();
        double x1 = way.from().x + wide + 1;
        double y1 = way.from().middle();
        double x2 = entry.x() - 6;
        double out = lane(way.out(), entry);
        if (way.back() < 0) {
            return Math.abs(y1 - entry.y) < 1.5 ? new double[]{x1, entry.y, x2, entry.y}
                    : new double[]{x1, y1, out, y1, out, entry.y, x2, entry.y};
        }
        double back = lane(way.back(), entry);
        return new double[]{x1, y1, out, y1, out, hall(entry), back, hall(entry), back, entry.y, x2, entry.y};
    }
}
