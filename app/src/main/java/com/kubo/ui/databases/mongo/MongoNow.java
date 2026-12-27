package com.kubo.ui.databases.mongo;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.Flaw;
import com.kubo.databases.mongo.Box;
import com.kubo.databases.mongo.BoxFlaw;
import com.kubo.databases.mongo.MongoFacts;
import com.kubo.databases.mongo.MongoFacts.Member;
import com.kubo.databases.mongo.MongoFacts.Role;
import com.kubo.databases.mongo.MongoTalk.Work;
import com.kubo.ui.Figures;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.databases.DataWords;
import com.kubo.ui.docker.BoxSigns;
import com.kubo.ui.drawn.SidePane;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/** A MongoDB now: what to put right, what can be done with the database that is open, its servers and what it is asked. */
final class MongoNow extends SidePane {

    interface Hands {
        void cure(Flaw flaw);

        void cure(BoxFlaw flaw);

        void save();

        void bring();

        void drop();

        void live();
    }

    /** What it is asked, in the order it is said. */
    static final List<String> ASKED = List.of("query", "getmore", "insert", "update", "delete", "command");
    private static final double FLAW = 36;
    private static final double LINE = 21;
    private static final int MOST = 7;

    private MongoRoom room;
    private List<Flaw> doors = List.of();
    private Map<String, Double> pace = Map.of();
    private List<Work> works = List.of();
    private Hands hands;
    private boolean every;
    private boolean live;

    void setHands(Hands hands) {
        this.hands = hands;
    }

    /**
     * @param pace  how many of each it was asked in a second, since it was read before
     * @param works what is being done in it, by others than Kubo
     * @param live  what it does is shown beside: it is not told twice
     */
    void show(MongoRoom room, List<Flaw> doors, Map<String, Double> pace, List<Work> works, boolean live) {
        this.room = room;
        this.doors = doors;
        this.pace = pace;
        this.works = works;
        this.live = live;
        paint();
    }

    private int flaws() {
        return doors.size() + (every || room.flaws().size() <= MOST ? room.flaws().size() : MOST);
    }

    private List<Member> members() {
        return room.facts() == null ? List.of() : room.facts().members();
    }

    @Override
    protected double content(double width) {
        if (room == null) {
            return 0;
        }
        return 6 + TITLE + Math.max(0.5, flaws()) * FLAW + (room.flaws().size() > MOST ? LINE : 0) + (room.base().isEmpty() ? 0 : 12 + TITLE + 58)
                + (live ? 0 : (members().isEmpty() ? 0 : 12 + TITLE + members().size() * LINE) + 12 + TITLE + 40
                + Math.max(1, Math.min(4, works.size()))
                * LINE) + 10;
    }

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        if (room == null) {
            return;
        }
        double y = 6 - Math.round(offset());
        y = faults(gc, w, y);
        if (!room.base().isEmpty()) {
            y = base(gc, w, y + 12);
        }
        if (!live) {
            if (!members().isEmpty()) {
                y = set(gc, w, y + 12);
            }
            busy(gc, w, y + 12);
        }
    }

    private double faults(GraphicsContext gc, double w, double y) {
        List<BoxFlaw> flaws = room.flaws();
        int all = doors.size() + flaws.size();
        boolean grave = doors.stream().anyMatch(Flaw::grave) || flaws.stream().anyMatch(BoxFlaw::grave);
        boolean known = room.facts() != null && (room.base().isEmpty() || room.boxes() != null
                && (room.boxes().isEmpty() || !room.shapes().isEmpty()));
        head(gc, all > 0 ? t("to fix") : known ? t("nothing to fix") : t("reading"), all > 0 ? grave ? FineSigns.FAULT : MapSigns.AMBER
                : known ? MapSigns.GREEN : MUTED, all == 0 ? "" : String.valueOf(all), w, y);
        y += TITLE;
        for (Flaw flaw : doors) {
            fault(gc, w, y, DataWords.ink(flaw), DataWords.said(flaw), DataWords.detail(flaw), DataWords.cure(flaw), () -> hands.cure(flaw));
            y += FLAW;
        }
        for (BoxFlaw flaw : every || flaws.size() <= MOST ? flaws : flaws.subList(0, MOST)) {
            fault(gc, w, y, MongoWords.ink(flaw), MongoWords.said(flaw), MongoWords.detail(flaw), MongoWords.cure(flaw), () -> hands.cure(flaw));
            y += FLAW;
        }
        if (flaws.size() > MOST) {
            word(gc, every ? t("less") : t("{0} more", flaws.size() - MOST), 18, y - 8, MUTED, FineSigns.SAID, () -> {
                every = !every;
                paint();
            });
            y += LINE;
        }
        return y + (all == 0 ? FLAW * 0.5 : 0);
    }

    private void fault(GraphicsContext gc, double w, double y, Color ink, String said, String detail, String cure, Runnable act) {
        FineSigns.dot(gc, 5, y - 7, ink, 3);
        double end = w - wordTo(gc, cure, w, y - 7, MapSigns.DIM, hands == null ? null : act) - 12;
        write(gc, cut(said, FineSigns.LINE, end - 18), 18, y - 7, ink, FineSigns.LINE);
        write(gc, cut(detail, FineSigns.SAID, w - 18), 18, y + 8, QUIET, FineSigns.SAID);
    }

    private double base(GraphicsContext gc, double w, double y) {
        long bytes = room.bytes();
        head(gc, room.base(), MapSigns.GREEN, bytes <= 0 ? "" : Figures.bytes(bytes), w, y);
        y += TITLE;
        List<Box> large = room.all().stream().filter(one -> one.stored() > 0).sorted(Comparator.comparingLong(Box::stored).reversed()).limit(3)
                .toList();
        if (!large.isEmpty()) {
            // What takes its room: the largest collections, the indexes, then all the others together.
            Color[] inks = {MapSigns.GREEN, MapSigns.CYAN, FineSigns.BLUE};
            List<BoxSigns.Part> parts = new ArrayList<>();
            for (int i = 0; i < large.size(); i++) {
                parts.add(new BoxSigns.Part(large.get(i).stored(), inks[i], 0.9, large.get(i).name(), inks[i], false));
            }
            long indexes = room.all().stream().mapToLong(Box::indexed).sum();
            if (indexes > 0) {
                parts.add(new BoxSigns.Part(indexes, MapSigns.AMBER, 0.8, t("indexes"), MapSigns.AMBER, false));
            }
            BoxSigns.ribs(gc, 0, y - 10, w, 10, parts, Math.max(1, bytes), 6);
        }
        y += 30;
        double x = 0;
        x += word(gc, t("save a copy"), x, y, MapSigns.DIM, FineSigns.SAID, hands == null ? null : hands::save) + 16;
        x += word(gc, t("import"), x, y, MapSigns.DIM, FineSigns.SAID, hands == null ? null : hands::bring) + 16;
        word(gc, t("delete"), x, y, MUTED, FineSigns.SAID, hands == null ? null : hands::drop);
        return y + 28;
    }

    static String role(Member one) {
        return switch (one.role()) {
            case FIRST -> t("takes what is written");
            case FOLLOWS -> one.late() < 0 ? t("follows") : one.late() < 2 ? t("up to date") : t("{0} late", DataWords.lasts(one.late()));
            case VOTES -> t("only votes");
            case STARTS -> t("is starting");
            case GONE -> t("does not answer");
            case UNKNOWN -> "";
        };
    }

    static Color ink(Member one) {
        return one.role() == Role.GONE || one.late() > 300 ? FineSigns.FAULT : one.late() > 15 || one.role() == Role.STARTS ? MapSigns.AMBER
                : one.role() == Role.FIRST ? MapSigns.GREEN : MapSigns.CYAN;
    }

    private double set(GraphicsContext gc, double w, double y) {
        head(gc, t("its servers"), MapSigns.CYAN, String.valueOf(members().size()), w, y);
        y += TITLE;
        for (Member one : members()) {
            FineSigns.node(gc, 6, y, ink(one), one.role() == Role.FIRST);
            String said = role(one);
            double end = w - writeTo(gc, said, w, y, one.role() == Role.FIRST ? MapSigns.GREEN : ink(one) == MapSigns.CYAN ? MUTED : ink(one),
                    FineSigns.SAID) - 12;
            write(gc, cut(shorter(one.name(), members()), FineSigns.LINE, end - 18), 18, y, one.self() ? Color.WHITE : MapSigns.DIM, FineSigns.LINE);
            y += LINE;
        }
        return y;
    }

    /** The servers of a hosted set are all called nearly the same: only what tells them apart is said. */
    static String shorter(String name, List<Member> all) {
        String bare = name.replaceFirst(":27017$", "");
        int dot = bare.indexOf('.');
        String end = dot < 0 ? "" : bare.substring(dot);
        boolean same = all.size() > 1 && !end.isEmpty() && !bare.matches("[\\d.]+")
                && all.stream().allMatch(one -> one.name().replaceFirst(":27017$", "")
                .endsWith(end));
        return same ? bare.substring(0, dot) : bare;
    }

    static String asked(String what) {
        return switch (what) {
            case "query" -> t("searches");
            case "getmore" -> t("next pages");
            case "insert" -> t("adds");
            case "update" -> t("changes");
            case "delete" -> t("removals");
            default -> t("others");
        };
    }

    private void busy(GraphicsContext gc, double w, double y) {
        MongoFacts its = room.facts();
        double all = pace.values().stream().mapToDouble(Double::doubleValue).sum();
        head(gc, t("what it does"), MapSigns.CYAN, its == null || pace.isEmpty() ? "" : t("{0} per second", rate(all)), w, y);
        wordTo(gc, t("see it"), w, y, MUTED, hands == null ? null : hands::live);
        y += TITLE;
        if (its != null && its.most() > 0) {
            double share = Math.min(1, (double) its.used() / its.most());
            double said = write(gc, t("{0} of {1} in memory", Figures.bytes(its.used()), Figures.bytes(its.most())), 0, y, MapSigns.GREEN,
                    FineSigns.LINE)
                    + 14;
            if (w - said > 40) {
                BoxSigns.ribs(gc, said, y - 4, w - said, 8, List.of(new BoxSigns.Part(share, MapSigns.GREEN, 0.85, "", MapSigns.GREEN, false)), 1, 6);
            }
        } else if (its != null) {
            write(gc, t("it does not say how it is"), 0, y, QUIET, FineSigns.LINE);
        }
        y += 28;
        if (works.isEmpty()) {
            write(gc, its == null ? "" : t("nobody asks anything"), 0, y, QUIET, FineSigns.LINE);
            return;
        }
        for (Work one : works.subList(0, Math.min(4, works.size()))) {
            Color ink = one.waits() ? FineSigns.FAULT : MapSigns.GREEN;
            FineSigns.dot(gc, 5, y, ink, 2.6);
            double end = w - writeTo(gc, DataWords.lasts(one.millis() / 1000), w, y, MUTED, FineSigns.LINE) - 10;
            double x = 16 + write(gc, cut(one.what() + " " + one.of(), FineSigns.LINE, 170), 16, y, MapSigns.DIM, FineSigns.LINE) + 10;
            write(gc, cut(one.said(), FineSigns.SAID, end - x), x, y, QUIET, FineSigns.SAID);
            y += LINE;
        }
    }

    static String rate(double its) {
        return its < 10 ? String.format(java.util.Locale.ROOT, "%.1f", its).replaceFirst("\\.0$", "") : DataWords.brief(Math.round(its));
    }
}
