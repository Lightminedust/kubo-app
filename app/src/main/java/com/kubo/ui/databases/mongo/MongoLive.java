package com.kubo.ui.databases.mongo;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.mongo.Bson;
import com.kubo.databases.mongo.MongoFacts;
import com.kubo.databases.mongo.MongoFacts.Member;
import com.kubo.databases.mongo.MongoFacts.Role;
import com.kubo.databases.mongo.MongoTalk.Work;
import com.kubo.databases.mongo.MongoText;
import com.kubo.i18n.Words;
import com.kubo.ui.ClickMap;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow.Strand;
import com.kubo.ui.MapSigns;
import com.kubo.ui.databases.DataSigns;
import com.kubo.ui.databases.DataWords;
import com.kubo.ui.databases.sql.SqlWords;
import com.kubo.ui.docker.BoxSigns;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/** A MongoDB at work: the servers that copy one another, how much of each it is asked, what is being done now, and what took its time. */
final class MongoLive extends ClickMap {

    interface Hands {
        void end(Work its);

        void put(String command);

        /** Notes what takes its time from now on, or no longer. */
        void watch(boolean on);
    }

    /** Questions that are the same but for what they look for. */
    private record Slow(String of, String what, String shape, int many, long millis, long read, long given, String index) {
    }

    private static final double ROW = 38;
    private static final double RIGHT = 90;

    private MongoRoom room;
    private Map<String, Double> pace = Map.of();
    private List<Work> works = List.of();
    private List<Slow> slow;
    private boolean refused;
    private boolean told;
    private Hands hands;

    MongoLive() {
        super(true);
    }

    void setHands(Hands hands) {
        this.hands = hands;
    }

    @Override
    protected double beyond() {
        return 8;
    }

    void show(MongoRoom room, Map<String, Double> pace, List<Work> works) {
        this.room = room;
        this.pace = pace;
        this.works = works;
        paint();
    }

    /** @param noted what the server noted, null when it notes nothing; @param refused it would not say */
    void slow(List<Map<String, Object>> noted, boolean refused) {
        this.refused = refused;
        told = true;
        slow = noted == null ? null : together(noted);
        paint();
    }

    private static List<Slow> together(List<Map<String, Object>> noted) {
        Map<String, Slow> all = new LinkedHashMap<>();
        for (Map<String, Object> one : noted) {
            Map<String, Object> command = Bson.map(one.get("command"));
            Object asked = command.containsKey("filter") ? command.get("filter") : command.containsKey("pipeline") ? command.get("pipeline")
                    : command.containsKey("q") ? command.get("q") : Map.of();
            String said = MongoText.line(bare(asked)) + (command.get("sort") == null ? "" : "  sort " + MongoText.line(command.get("sort")));
            String of = Bson.text(one.get("ns"));
            of = of.substring(of.indexOf('.') + 1);
            Slow its = new Slow(of, Bson.text(one.get("op")), said, 1, Bson.figure(one.get("millis")), Bson.figure(one.get("docsExamined")),
                    Bson.figure(one.get("nreturned")), Bson.text(one.get("planSummary")));
            all.merge(its.of() + its.what() + its.shape(), its, (was, now) -> new Slow(was.of(), was.what(), was.shape(), was.many() + 1, was.millis()
                    + now.millis(), Math.max(was.read(), now.read()), Math.max(was.given(), now.given()), was.index()));
        }
        return all.values().stream().sorted(Comparator.comparingLong(Slow::millis).reversed()).limit(30).toList();
    }

    /** The question without what was looked for: the same one, whoever asks. */
    private static Object bare(Object its) {
        if (its instanceof Map<?, ?>) {
            Map<String, Object> all = new LinkedHashMap<>();
            Bson.map(its).forEach((name, value) -> all.put(name, bare(value)));
            return all;
        }
        if (its instanceof List<?> list) {
            return list.isEmpty() || !(list.get(0) instanceof Map<?, ?>) ? new ArrayList<>(List.of("\u2026")) : new ArrayList<>(
                    list.stream().map(MongoLive::bare).toList());
        }
        return its instanceof String text && text.startsWith("$") || its instanceof Number ? its : "\u2026";
    }

    private List<Member> members() {
        return room == null || room.facts() == null ? List.of() : room.facts().members();
    }

    private double set() {
        return members().size() < 2 ? 0 : 104;
    }

    @Override
    protected double content(double w) {
        return room == null ? 0 : 58 + set() + 74 + 34 + Math.max(1, works.size()) * ROW + 24 + 40
                + (slow == null ? 1 : Math.max(1, slow.size())) * 42 + 20;
    }

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        if (room == null || room.facts() == null) {
            return;
        }
        double y = 14 - Math.round(offset());
        places(gc, w, y);
        y += 44;
        if (set() > 0) {
            servers(gc, w, y);
            y += set();
        }
        paces(gc, w, y);
        y += 74;
        double end = write(gc, t("what is being done"), 0, y, MapSigns.GREEN, NAME) + 12;
        write(gc, works.isEmpty() ? t("nobody asks anything") : String.valueOf(works.size()), end, y, QUIET, FineSigns.LINE);
        line(gc, 0, y + 15, w, y + 15, FineSigns.HAIR);
        y += 34;
        for (Work one : works) {
            work(gc, one, w, y);
            y += ROW;
        }
        y += 14;
        slows(gc, w, y);
    }

    private void places(GraphicsContext gc, double w, double y) {
        MongoFacts its = room.facts();
        if (its.lines() <= 0) {
            write(gc, t("it does not say how it is"), 0, y, QUIET, FineSigns.LINE);
            return;
        }
        int most = its.lines() + its.free();
        double end = write(gc, SqlWords.connections(its.lines(), most), 0, y, TEXT, NAME) + 18;
        double share = (double) its.lines() / most;
        Color ink = share >= 0.8 ? FineSigns.FAULT : share >= 0.6 ? MapSigns.AMBER : MapSigns.CYAN;
        BoxSigns.ribs(gc, end, y - 6, w - end, 11, List.of(new BoxSigns.Part(share, ink, 0.9, "", ink, false)), 1, 6);
    }

    /** The one that takes what is written, and those that copy it. */
    private void servers(GraphicsContext gc, double w, double y) {
        List<Member> all = members().stream().sorted(Comparator.comparing((Member one) -> one.role() != Role.FIRST)).toList();
        double each = Math.min(300, w / all.size());
        double bus = y + 58;
        double from = 24;
        for (int i = 0; i < all.size(); i++) {
            Member one = all.get(i);
            double x = i * each;
            Color ink = MongoNow.ink(one);
            boolean first = one.role() == Role.FIRST;
            if (i > 0) {
                boolean dead = one.role() == Role.GONE;
                Strand way = Strand.bent(FineSigns.ROUND, from, y + 28, from, bus, x + 24, bus, x + 24, y + 30);
                if (dead) {
                    FineSigns.dashed(gc, way, MapSigns.faded(ink, 0.7), 1.2);
                } else {
                    FineSigns.cable(gc, way, MapSigns.faded(ink, 0.8), 1.4);
                }
                if (one.role() != Role.VOTES) {
                    gc.setFill(ink);
                    gc.fillPolygon(new double[]{x + 20, x + 24, x + 28}, new double[]{y + 32, y + 26, y + 32}, 3);
                }
            }
            DataSigns.engine(gc, room.held().store().kind(), x + 6, y + 8, 36, 32, 0, first, one.role() == Role.GONE);
            write(gc, cut(MongoNow.shorter(one.name(), all), FineSigns.STRONG, each - 64), x + 54, y, one.self() ? Color.WHITE : TEXT,
                    FineSigns.STRONG);
            write(gc, cut(MongoNow.role(one), FineSigns.SAID, each - 64), x + 54, y + 16, first ? MapSigns.GREEN : ink == MapSigns.CYAN ? MUTED : ink,
                    FineSigns.SAID);
        }
    }

    private void paces(GraphicsContext gc, double w, double y) {
        double most = Math.max(1, pace.values().stream().mapToDouble(Double::doubleValue).max().orElse(1));
        double each = w / MongoNow.ASKED.size();
        for (int i = 0; i < MongoNow.ASKED.size(); i++) {
            String what = MongoNow.ASKED.get(i);
            double its = pace.getOrDefault(what, 0.0);
            double x = i * each;
            Color ink = switch (what) {
                case "insert", "update" -> MapSigns.AMBER;
                case "delete" -> FineSigns.FAULT;
                case "command" -> MUTED;
                default -> MapSigns.CYAN;
            };
            write(gc, MongoNow.asked(what), x, y, MUTED, FineSigns.SAID);
            write(gc, pace.isEmpty() ? "" : MongoNow.rate(its) + " /s", x, y + 18, its > 0 ? TEXT : QUIET, FineSigns.STRONG);
            BoxSigns.ribs(gc, x, y + 31, each - 18, 8, List.of(new BoxSigns.Part(its / most, ink, 0.9, "", ink, false)), 1, 6);
        }
    }

    private void work(GraphicsContext gc, Work one, double w, double y) {
        Color ink = one.waits() ? FineSigns.FAULT : one.millis() > 5_000 ? MapSigns.AMBER : MapSigns.GREEN;
        FineSigns.node(gc, 7, y, ink, true);
        double at = 21;
        at += write(gc, cut(one.from().isEmpty() ? one.who() : one.from(), FineSigns.STRONG, 260), at, y, TEXT, FineSigns.STRONG) + 10;
        double end = w - RIGHT;
        end -= writeTo(gc, one.millis() < 1_000 ? one.millis() + " ms" : DataWords.lasts(one.millis() / 1000), end, y, ink, FineSigns.LINE) + 12;
        at += write(gc, cut(one.waits() ? t("waits") : one.what().equals("getmore") ? t("next pages") : one.what(), FineSigns.LINE, end - at), at, y,
                ink, FineSigns.LINE) + 12;
        write(gc, cut(one.of() + (one.who().isEmpty() || one.from().isEmpty() ? "" : "  \u00b7  " + one.who()), FineSigns.SAID, end - at), at, y,
                MUTED,
                FineSigns.SAID);
        write(gc, cut(one.said(), FineSigns.SAID, w - RIGHT - 21), 21, y + 16, MapSigns.DIM, FineSigns.SAID);
        if (hands != null) {
            String stop = t("end it");
            verb(gc, stop, w - 4 - width(stop, SMALL), y, MUTED, () -> hands.end(one));
        }
    }

    private void slows(GraphicsContext gc, double w, double y) {
        double end = write(gc, Words.context("sql", "what takes its time"), 0, y, MapSigns.AMBER, NAME) + 16;
        line(gc, 0, y + 15, w, y + 15, FineSigns.HAIR);
        if (refused) {
            write(gc, t("this server does not note it"), end, y, QUIET, FineSigns.LINE);
            return;
        }
        if (!told) {
            return;
        }
        if (slow == null) {
            verb(gc, t("note what takes over 100 ms"), end, y, MapSigns.AMBER, () -> hands.watch(true));
            return;
        }
        verb(gc, t("stop noting it"), end, y, MUTED, () -> hands.watch(false));
        y += 40;
        if (slow.isEmpty()) {
            write(gc, t("nothing over 100 ms so far"), 0, y, QUIET, FineSigns.LINE);
            return;
        }
        long all = Math.max(1, slow.stream().mapToLong(Slow::millis).sum());
        for (Slow one : slow) {
            double share = (double) one.millis() / all;
            Color ink = share > 0.3 ? MapSigns.AMBER : MapSigns.CYAN;
            boolean whole = one.index().startsWith("COLLSCAN");
            BoxSigns.ribs(gc, 0, y - 5, 90, 9, List.of(new BoxSigns.Part(share, ink, 0.9, "", ink, false)), 1, 6);
            write(gc, Math.round(share * 100) + " %", 98, y, ink, FineSigns.STRONG);
            double x = 140 + write(gc, one.of(), 140, y, TEXT, FineSigns.STRONG) + 10;
            write(gc, cut(one.shape(), FineSigns.LINE, w - x), x, y, MapSigns.DIM, FineSigns.LINE);
            write(gc, t("{0} each", one.millis() / one.many() + " ms") + "  \u00b7  " + t("{0} times", DataWords.brief(one.many()))
                    + (one.read() <= 0 ? ""
                    : "  \u00b7  " + t("reads {0} documents to give {1}", DataWords.many(one.read()), DataWords.many(one.given()))), 140,
                    y + 16, whole
                    ? MapSigns.AMBER : QUIET, FineSigns.SAID);
            y += 42;
        }
    }
}
