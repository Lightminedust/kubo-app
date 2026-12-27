package com.kubo.ui.databases.sql;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.Db;
import com.kubo.i18n.Words;
import com.kubo.ui.ClickMap;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.databases.DataWords;
import com.kubo.ui.docker.BoxSigns;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/** Who is connected and what they ask, those who wait hanging under the one they wait for; then the queries that take the most time. */
final class LiveSql extends ClickMap {

    interface Hands {
        /** Stops what it asks, and leaves it connected. */
        void cancel(Db.Session its);

        void end(Db.Session its);

        /** Puts it in the editor. */
        void editor(String query);

        void measure();
    }

    /** @param many how many others are just like it, at rest */
    private record Line(Db.Session its, int deep, int many) {
    }

    private static final double ROW = 38;
    private static final double REST = 25;
    private static final double SLOW = 42;
    private static final double SAID = 17;
    private static final double RIGHT = 150;

    private SqlRoom room;
    private Hands hands;
    private List<Line> lines = List.of();
    /** The one whose query is written whole: a connection, or a slow query. */
    private String open = "";

    LiveSql() {
        super(true);
    }

    void setHands(Hands hands) {
        this.hands = hands;
    }

    @Override
    protected double beyond() {
        return 8;
    }

    void show(SqlRoom room) {
        this.room = room;
        lines = room.overview() == null ? List.of() : lines(room.overview().sessions());
        paint();
    }

    private static List<Line> lines(List<Db.Session> sessions) {
        List<Line> all = new ArrayList<>();
        Set<Long> told = new HashSet<>();
        Map<Long, Db.Session> by = sessions.stream().collect(Collectors.toMap(Db.Session::id, one -> one, (one, other) -> one));
        // Who holds what others wait for, then those who wait.
        sessions.stream().filter(Db.Session::blocked).flatMap(one -> one.blockedBy().stream()).distinct().map(by::get)
                .filter(one -> one != null && !one.blocked())
                .forEach(one -> under(one, 0, sessions, told, all));
        sessions.stream().filter(one -> one.blocked() && !told.contains(one.id())).forEach(one -> under(one, 0, sessions, told, all));
        sessions.stream().filter(one -> !told.contains(one.id()) && (one.active() || one.stuck()))
                .sorted(Comparator.comparing((Db.Session one) -> !one.stuck())
                .thenComparing(Comparator.comparingLong(Db.Session::since).reversed())).forEach(one -> {
                    told.add(one.id());
                    all.add(new Line(one, 0, 1));
                });
        Map<String, List<Db.Session>> rest = new LinkedHashMap<>();
        sessions.stream().filter(one -> !told.contains(one.id())).forEach(one ->
                rest.computeIfAbsent(SqlWords.who(one) + "\n" + one.user() + "\n" + one.database()
                + "\n" + address(one), key -> new ArrayList<>()).add(one));
        rest.values().stream().sorted(Comparator.comparingInt((List<Db.Session> one) -> one.size()).reversed())
                .forEach(one -> all.add(new Line(one.get(0), 0, one.size())));
        return all;
    }

    private static void under(Db.Session its, int deep, List<Db.Session> sessions, Set<Long> told, List<Line> all) {
        if (!told.add(its.id())) {
            return;
        }
        all.add(new Line(its, deep, 1));
        sessions.stream().filter(one -> one.blockedBy().contains(its.id())).sorted(Comparator.comparingLong(Db.Session::seconds).reversed())
                .forEach(one -> under(one, deep + 1, sessions, told, all));
    }

    /** Where it comes from, without the port, which says nothing. */
    private static String address(Db.Session its) {
        String client = its.client();
        return client.matches(".*[^:]:\\d+") ? client.substring(0, client.lastIndexOf(':')) : client;
    }

    private static boolean rests(Line one) {
        return !one.its().active() && !one.its().stuck() && !one.its().blocked() && one.deep() == 0;
    }

    private List<String> whole(String query, double w) {
        return wrapped(query.replaceAll("\\s+", " ").strip(), FineSigns.SAID, w - 34, 14);
    }

    private double tall(Line one, double w) {
        return (rests(one) ? REST : ROW) + (open.equals("s" + one.its().id()) ? whole(one.its().query(), w).size() * SAID + 8 : 0);
    }

    private double tall(Db.Slow one, double w) {
        return SLOW + (open.equals("q" + one.query()) ? whole(one.query(), w).size() * SAID + 8 : 0);
    }

    private List<Db.Slow> slow() {
        return room.overview() == null ? List.of() : room.overview().slow();
    }

    @Override
    protected double content(double w) {
        if (room == null) {
            return 0;
        }
        return 58 + lines.stream().mapToDouble(one -> tall(one, w)).sum() + 34 + 30 + slow().stream().mapToDouble(one -> tall(one, w)).sum() + 24;
    }

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        if (room == null || room.overview() == null) {
            return;
        }
        double y = 14 - Math.round(offset());
        places(gc, w, y);
        y += 44;
        List<double[]> ends = new ArrayList<>();
        for (Line one : lines) {
            // The one it hangs under is the last that is less deep.
            while (ends.size() > one.deep()) {
                ends.remove(ends.size() - 1);
            }
            if (one.deep() > 0 && !ends.isEmpty()) {
                double x = 7 + (one.deep() - 1) * 24;
                FineSigns.hook(gc, x, ends.get(ends.size() - 1)[0] + 7, y, x + 17, FineSigns.FAULT, 1.4);
            }
            ends.add(new double[]{y});
            session(gc, one, w, y);
            y += tall(one, w);
        }
        y += 14;
        List<Db.Slow> slow = slow();
        double end = write(gc, Words.context("sql", "what takes its time"), 0, y, MapSigns.AMBER, NAME);
        line(gc, 0, y + 15, w, y + 15, FineSigns.HAIR);
        Db.Statistics how = room.overview().statistics();
        if (how == Db.Statistics.EXTENSION || how == Db.Statistics.RESTART) {
            verb(gc, how == Db.Statistics.RESTART ? t("measure them, it restarts") : t("measure them"), end + 16, y, MapSigns.AMBER, hands::measure);
        } else if (how == Db.Statistics.MISSING) {
            write(gc, t("this server cannot measure them"), end + 16, y, QUIET, FineSigns.LINE);
        }
        y += 40;
        long all = Math.max(1, slow.stream().mapToLong(Db.Slow::totalMs).sum());
        for (Db.Slow one : slow) {
            slow(gc, one, all, w, y);
            y += tall(one, w);
        }
    }

    /** The places there are to connect, by who holds them. */
    private void places(GraphicsContext gc, double w, double y) {
        List<Db.Session> sessions = room.overview().sessions();
        int most = room.overview().maxConnections();
        double end = write(gc, SqlWords.connections(sessions.size(), most), 0, y, TEXT, NAME) + 18;
        Map<String, Integer> by = new LinkedHashMap<>();
        sessions.forEach(one -> by.merge(SqlWords.who(one), 1, Integer::sum));
        List<Map.Entry<String, Integer>> first = by.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed()).limit(4)
                .toList();
        Color[] inks = {MapSigns.CYAN, FineSigns.VIOLET, FineSigns.BLUE, MapSigns.GREEN};
        List<BoxSigns.Part> parts = new ArrayList<>();
        int others = sessions.size();
        for (int i = 0; i < first.size(); i++) {
            parts.add(new BoxSigns.Part(first.get(i).getValue(), inks[i], 0.9, first.get(i).getKey(), inks[i], false));
            others -= first.get(i).getValue();
        }
        if (others > 0) {
            parts.add(new BoxSigns.Part(others, MUTED, 0.8, t("others"), MUTED, false));
        }
        BoxSigns.ribs(gc, end, y - 6, w - end, 11, parts, Math.max(most, sessions.size()), 6);
    }

    private void session(GraphicsContext gc, Line line, double w, double y) {
        Db.Session one = line.its();
        String key = "s" + one.id();
        double x = 7 + line.deep() * 24;
        boolean rests = rests(line);
        boolean holds = !one.blocked() && lines.stream().anyMatch(other -> other.its().blockedBy().contains(one.id()));
        Color ink = one.blocked() || holds ? FineSigns.FAULT : one.stuck() ? MapSigns.AMBER : one.active() ? MapSigns.GREEN : FineSigns.DEAD;
        boolean asks = !one.query().isBlank();
        boolean hot = asks && hit(0, y - 13, w - RIGHT, rests ? REST - 2 : ROW - 4, () -> open(key));
        FineSigns.node(gc, x, y, ink, !rests);
        double at = x + 14;
        at += write(gc, fit(SqlWords.who(one), FineSigns.STRONG, 230), at, y, rests ? MapSigns.DIM : TEXT, FineSigns.STRONG) + 10;
        if (line.many() > 1) {
            at += write(gc, "\u00d7 " + line.many(), at, y, MapSigns.CYAN, FineSigns.STRONG) + 10;
        }
        String state = one.blocked() ? t("waits for {0}", one.blockedBy().get(0)) : holds ? holding(one) : one.stuck() ? t("left a transaction open")
                : one.active() ? t("asks") : t("at rest");
        double end = w - RIGHT;
        String lasts = rests && line.many() > 1 ? "" : DataWords.lasts(one.since());
        end -= writeTo(gc, lasts, end, y, one.blocked() || one.stuck() || holds ? ink : MUTED, FineSigns.LINE) + 12;
        at += write(gc, cut(state, FineSigns.LINE, end - at), at, y, rests ? QUIET : ink, FineSigns.LINE) + 14;
        String where = String.join("  \u00b7  ", List.of(one.user().equals(SqlWords.who(one)) ? "" : one.user(), one.database(), address(one),
                line.many() > 1 ? "" : String.valueOf(one.id()))
                .stream().filter(its -> !its.isBlank()).toList());
        write(gc, cut(where, FineSigns.SAID, end - at), at, y, QUIET, FineSigns.SAID);
        if (!rests) {
            boolean whole = open.equals(key);
            if (!whole) {
                write(gc, cut(asks ? one.query().replaceAll("\\s+", " ") : "", FineSigns.SAID, w - RIGHT - x - 14), x + 14, y + 16,
                        hot ? Color.WHITE : MapSigns.DIM, FineSigns.SAID);
            }
        }
        double right = w - 4;
        if (hands != null) {
            String end0 = line.many() > 1 ? "" : t("end it");
            if (!end0.isEmpty()) {
                double wide = width(end0, SMALL);
                verb(gc, end0, right - wide, y, MUTED, () -> hands.end(one));
                right -= wide + 16;
            }
            if (one.active() && !one.query().isBlank()) {
                String stop = Words.context("verb", "stop");
                verb(gc, stop, right - width(stop, SMALL), y, MapSigns.DIM, () -> hands.cancel(one));
            }
        }
        if (open.equals(key)) {
            query(gc, one.query(), 21, w, y + (rests ? 22 : 18));
        }
    }

    private String holding(Db.Session one) {
        long many = lines.stream().filter(other -> other.its().blockedBy().contains(one.id())).count();
        return many == 1 ? t("holds another one up") : t("holds {0} others up", many);
    }

    private void query(GraphicsContext gc, String query, double x, double w, double y) {
        for (String each : whole(query, w)) {
            write(gc, each, x, y, MapSigns.DIM, FineSigns.SAID);
            y += SAID;
        }
    }

    private void slow(GraphicsContext gc, Db.Slow one, long all, double w, double y) {
        String key = "q" + one.query();
        boolean whole = open.equals(key);
        boolean hot = hit(0, y - 13, w - RIGHT, SLOW - 6, () -> open(key));
        double share = (double) one.totalMs() / all;
        Color ink = share > 0.3 ? MapSigns.AMBER : MapSigns.CYAN;
        BoxSigns.ribs(gc, 0, y - 5, 90, 9, List.of(new BoxSigns.Part(share, ink, 0.9, "", ink, false)), 1, 6);
        write(gc, Math.round(share * 100) + " %", 98, y, ink, FineSigns.STRONG);
        write(gc, cut(one.query().replaceAll("\\s+", " "), FineSigns.LINE, w - RIGHT - 146), 140, y, hot || whole ? Color.WHITE : TEXT,
                FineSigns.LINE);
        String said = t("{0} each", ms(one.meanMs())) + "  \u00b7  " + t("{0} times", DataWords.brief(one.calls()))
                + (one.rows() < 0 ? "" : "  \u00b7  "
                + t("{0} rows", DataWords.brief(Math.round(one.rows())))) + (one.database().isEmpty() ? "" : "  \u00b7  " + one.database());
        write(gc, said, 140, y + 16, QUIET, FineSigns.SAID);
        if (hands != null) {
            String words = t("in the editor");
            verb(gc, words, w - 4 - width(words, SMALL), y, MapSigns.DIM, () -> hands.editor(one.query()));
        }
        if (whole) {
            query(gc, one.query(), 140, w, y + 34);
        }
    }

    private static String ms(double its) {
        return its < 10 ? String.format(Locale.ROOT, "%.1f ms", its) : its < 10_000 ? Math.round(its) + " ms" : Math.round(its / 1000) + " s";
    }

    private void open(String key) {
        open = open.equals(key) ? "" : key;
        paint();
    }
}
