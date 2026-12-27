package com.kubo.ui.databases.redis;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.Calls.Caller;
import com.kubo.databases.Calls.Who;
import com.kubo.databases.Flaw;
import com.kubo.databases.Store;
import com.kubo.databases.redis.Family;
import com.kubo.databases.redis.Key;
import com.kubo.databases.redis.RedisFacts;
import com.kubo.i18n.Words;
import com.kubo.ui.ClickMap;
import com.kubo.ui.Figures;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import com.kubo.ui.databases.DataSigns;
import com.kubo.ui.databases.DataWords;
import com.kubo.ui.docker.BoxSigns;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/**
 * The memory of a Redis as the stick it is: who is plugged into it, what fills it, what happens once it is full, what is copied on the
 * disk, and under it the families of its keys.
 */
final class StickMap extends ClickMap {

    enum Order { SIZE, COUNT, SOON, ASLEEP }

    private static final double PEOPLE = 28;
    private static final double BUS = 58;
    private static final double STICK = 92;
    private static final double TALL = 82;
    private static final double UNDER = STICK + TALL + 34;
    private static final double LIST = UNDER + 62;
    private static final double ROW = 50;
    private static final double GAP = 26;

    private Room room;
    private StickHands hands;
    private Order order = Order.SIZE;
    private List<Family> families = List.of();
    /** The one the pointer is on, on the stick or under it. */
    private Family lit;

    StickMap() {
        super(true);
    }

    @Override
    protected double beyond() {
        return 8;
    }

    void setHands(StickHands hands) {
        this.hands = hands;
    }

    void show(Room room) {
        this.room = room;
        sort();
        paint();
    }

    private void sort() {
        families = room.families().stream().sorted(switch (order) {
            case SIZE -> Comparator.comparingLong(room::bytes).reversed();
            case COUNT -> Comparator.comparingInt((Family one) -> one.keys().size()).reversed();
            case SOON -> Comparator.comparingLong((Family one) -> one.left() < 0 ? Long.MAX_VALUE : one.left());
            case ASLEEP -> Comparator.comparingLong(Family::idle).reversed();
        }).toList();
    }

    private int columns(double w) {
        return w > 620 && families.size() > 3 ? 2 : 1;
    }

    @Override
    protected double content(double width) {
        return room == null ? 0 : LIST + 26 + Math.ceil((double) families.size() / columns(width)) * ROW + 4;
    }

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        if (room == null) {
            return;
        }
        double up = -Math.round(offset());
        Family was = lit;
        lit = null;
        people(gc, w, up);
        stick(gc, w, up + STICK, was);
        disk(gc, w, up + UNDER);
        list(gc, w, h, up + LIST, was);
    }

    // Who is plugged into it

    private void people(GraphicsContext gc, double w, double up) {
        Store store = room.held().store();
        Flaw open = room.flaws().stream().filter(one -> one.kind() == Flaw.Kind.OPEN || one.kind() == Flaw.Kind.KNOCKED).findFirst().orElse(null);
        Store.Door wide = store.wide();
        String port = String.valueOf(wide != null ? wide.port() : store.port());
        Color ink = open != null ? DataWords.ink(open) : MapSigns.GREEN;
        double chip = FineSigns.chip(port);
        double plug = 40;
        double centre = plug + chip / 2;
        List<Caller> callers = room.callers();
        double x = plug + chip + 34;
        double bus = up + BUS;
        double y = up + PEOPLE;
        double last = centre;
        if (open != null) {
            FineSigns.sign(gc, centre - 15, y, 30, 20, Glyph.Kind.GLOBE, ink, true);
            write(gc, t("everyone"), centre - width(t("everyone"), FineSigns.SMALLEST) / 2, y - 19, ink, FineSigns.SMALLEST);
        }
        if (callers.isEmpty() && open == null) {
            write(gc, t("nobody connected"), x, y, QUIET, FineSigns.LINE);
        }
        for (int i = 0; i < callers.size(); i++) {
            Caller one = callers.get(i);
            String name = DataWords.who(one);
            String count = String.valueOf(one.count());
            double wide0 = 38 + width(name, FineSigns.LINE) + 7 + width(count, FineSigns.LINE);
            String rest = t("{0} more", callers.size() - i);
            if (x + wide0 > w - (i < callers.size() - 1 ? width(rest, FineSigns.LINE) + 24 : 0)) {
                write(gc, rest, x, y, MUTED, FineSigns.LINE);
                break;
            }
            Color colour = one.who() == Who.CONTAINER ? MapSigns.AMBER : one.who() == Who.AWAY ? MapSigns.MAGENTA : MapSigns.CYAN;
            boolean hot = hands != null && hit(x - 4, y - 12, wide0 + 8, 24, () -> hands.caller(one));
            if (one.who() == Who.CONTAINER) {
                BoxSigns.small(gc, x, y, colour, 0.5, hot ? BoxSigns.Look.LIT : BoxSigns.Look.PLAIN);
            } else {
                FineSigns.sign(gc, x, y, 30, 20, one.who() == Who.AWAY ? Glyph.Kind.GLOBE : Glyph.Kind.TERMINAL, colour, true);
            }
            write(gc, count, x + 38 + write(gc, name, x + 38, y, hot ? Color.WHITE : MapSigns.DIM, FineSigns.LINE) + 7, y, QUIET, FineSigns.LINE);
            FineSigns.cable(gc, Strand.bent(FineSigns.ROUND, x + 15, y + 11, x + 15, bus, centre + 12, bus), MapSigns.faded(colour, hot ? 1 : 0.6),
                    Math.min(2.6, 1 + Math.log10(Math.max(1, one.count()))));
            last = x + 15;
            x += wide0 + 26;
        }
        if (last > centre || open != null) {
            gc.setStroke(MapSigns.faded(open != null ? ink : MapSigns.AMBER, 0.8));
            gc.setLineWidth(1.6);
            gc.strokeLine(centre, open != null ? y + 11 : bus + 8, centre, up + STICK - 22);
            if (last > centre) {
                FineSigns.cable(gc, Strand.bent(FineSigns.ROUND, centre + 14, bus, centre, bus, centre, up + STICK - 22),
                        MapSigns.faded(MapSigns.AMBER, 0.6), 1.6);
            }
        }
        boolean hot = hands != null && hit(plug - 2, up + STICK - 23, chip + 4, 24, hands::port);
        FineSigns.chip(gc, plug, up + STICK - 11, chip, 21, port, ink, hot);
        Store its = room.held().store();
        write(gc, its.docker() && its.doors().isEmpty() ? t("only from its network") : "", plug + chip + 10, up + STICK - 10, QUIET,
                FineSigns.SMALLEST);
    }

    // The stick

    private void stick(GraphicsContext gc, double w, double y, Family was) {
        RedisFacts facts = room.facts();
        boolean limited = facts.most() > 0;
        Color edge = DataSigns.colour(Store.Kind.REDIS);
        DataSigns.board(gc, 0, y, w - 1, TALL - 12, edge, false, false);
        DataSigns.pins(gc, 0, y + TALL - 12, w - 1, 11, edge, false);
        // As many chips as there is room for, each of the same share.
        double from = 14;
        double wide = w - 28;
        int chips = (int) Math.floor(wide / 52);
        double each = wide / chips;
        int ribs = 6;
        double step = (each - 10) / ribs;
        int all = chips * ribs;
        long used = Math.max(1, facts.used());
        double share = limited ? Math.min(1, (double) used / facts.most()) : 1;
        // What Redis keeps for itself is not of any family.
        double known = room.known();
        double scale = known <= 0 ? 0 : Math.min(1, known / used);
        int full = (int) Math.max(1, Math.round(share * all));
        double top = y + 12;
        double tall = TALL - 36;
        for (int i = 0; i < chips; i++) {
            double x = from + i * each;
            gc.setStroke(MapSigns.faded(edge, 0.4));
            gc.setLineWidth(1);
            gc.strokeRect(Math.round(x) + 0.5, top + 0.5, Math.round(each - 6), tall);
        }
        int at = 0;
        for (int f = 0; f < families.size() && at < full; f++) {
            Family family = families.get(f);
            double its = known <= 0 ? 0 : (double) room.bytes(family) / known * scale * full;
            int many = (int) Math.min(full - at, its >= 0.5 ? Math.max(1, Math.round(its)) : 0);
            if (many == 0) {
                continue;
            }
            Color colour = DataSigns.colour(family.kind());
            boolean on = was != null && was.pattern().equals(family.pattern());
            double start = place(from, each, step, ribs, at);
            for (int i = 0; i < many; i++) {
                gc.setFill(on ? Color.WHITE : MapSigns.faded(colour, was == null ? f % 2 == 0 ? 0.95 : 0.6 : 0.28));
                gc.fillRect(place(from, each, step, ribs, at + i), top + 5, Math.max(2, step - 2.4), tall - 9);
            }
            double end = place(from, each, step, ribs, at + many - 1) + step;
            if (hands != null && hit(start - 1, top, end - start + 2, tall, () -> hands.family(family))) {
                lit = family;
            }
            at += many;
        }
        for (; at < all; at++) {
            boolean own = at < full;
            gc.setFill(own ? MapSigns.faded(edge, 0.42) : Color.rgb(255, 255, 255, 0.055));
            gc.fillRect(place(from, each, step, ribs, at), top + 5, Math.max(2, step - 2.4), tall - 9);
        }
        double say = y + TALL + 10;
        double x = write(gc, limited ? t("{0} of {1}", Figures.bytes(facts.used()), Figures.bytes(facts.most())) : Figures.bytes(facts.used()), 0,
                say, TEXT,
                FineSigns.STRONG) + 14;
        boolean refuses = facts.refusesWhenFull();
        String then = limited ? t("once full: {0}", DataWords.full(facts.policy()))
                : t("no limit, the server has {0}", Figures.bytes(facts.figure("total_system_memory")));
        Color ink = room.flaws().stream().anyMatch(one -> one.kind() == Flaw.Kind.FULL) ? FineSigns.FAULT : !limited || refuses ? MapSigns.AMBER
                : MUTED;
        x += write(gc, then, x, say, ink, FineSigns.LINE) + 14;
        if (facts.settable()) {
            verb(gc, t("change"), x, say, Color.WHITE, hands == null ? null : hands::limit);
        }
        bases(gc, w, say);
    }

    private static double place(double from, double each, double step, int ribs, int index) {
        return from + index / ribs * each + 4 + index % ribs * step;
    }

    /** Its databases, by their number: only those that hold something, and the one that is open. */
    private void bases(GraphicsContext gc, double w, double y) {
        List<RedisFacts.Base> all = new ArrayList<>(room.facts().bases());
        if (all.stream().noneMatch(one -> one.index() == room.base())) {
            all.add(new RedisFacts.Base(room.base(), 0, 0));
            all.sort(Comparator.comparingInt(RedisFacts.Base::index));
        }
        if (all.size() < 2) {
            return;
        }
        double x = w;
        for (int i = all.size() - 1; i >= 0; i--) {
            RedisFacts.Base one = all.get(i);
            String words = one.index() + "  " + DataWords.brief(one.keys());
            double chip = FineSigns.chip(words) - 6;
            x -= chip;
            if (x < w * 0.55) {
                break;
            }
            boolean on = one.index() == room.base();
            boolean hot = hands != null && hit(x, y - 10, chip, 20, () -> hands.base(one.index()));
            FineSigns.chip(gc, x, y, chip, 19, words, on ? FineSigns.VIOLET : hot ? TEXT : MUTED, on);
            x -= 7;
        }
        writeTo(gc, t("databases"), x - 4, y, QUIET, FineSigns.SAID);
    }

    // The disk

    private void disk(GraphicsContext gc, double w, double y) {
        RedisFacts facts = room.facts();
        Store store = room.held().store();
        boolean bad = facts.saveFailed() || facts.journalFailed();
        boolean none = facts.forgetful();
        Color ink = bad ? FineSigns.FAULT : none ? MapSigns.AMBER : FineSigns.VIOLET;
        gc.setStroke(MapSigns.faded(ink, 0.5));
        gc.setLineWidth(1.2);
        if (none || bad) {
            gc.setLineDashes(3, 3);
        }
        gc.strokeLine(10, y - 14, 10, y - 5);
        gc.setLineDashes();
        BoxSigns.disc(gc, 1, y + 5, 18, 20, ink, none);
        double x = 32;
        String said = bad ? facts.saveFailed() ? t("the last copy failed") : t("its journal is not written any more")
                : DataWords.kept(facts, room.now());
        x += write(gc, said, x, y + 5, bad ? FineSigns.FAULT : none ? MapSigns.AMBER : MapSigns.DIM, FineSigns.LINE) + 14;
        if (!none && !facts.journal() && facts.unsaved() > 0) {
            x += write(gc, facts.unsaved() == 1 ? t("1 change since") : t("{0} changes since", DataWords.brief(facts.unsaved())), x, y + 5, MUTED,
                    FineSigns.LINE) + 14;
        }
        if (facts.known() && !facts.saving() && facts.settable()) {
            x += verb(gc, t("copy now"), x, y + 5, Color.WHITE, hands == null ? null : hands::save) + 18;
        }
        String where = store.volume().isEmpty() ? store.keeps() : store.volume();
        if (!where.isEmpty() && !none) {
            String its = fit(where, FineSigns.SAID, w - x - 20);
            boolean hot = hands != null && hit(x - 4, y - 5, width(its, FineSigns.SAID) + 8, 20, hands::folder);
            write(gc, its, x, y + 5, hot ? Color.WHITE : QUIET, FineSigns.SAID);
        }
    }

    // The families

    private void list(GraphicsContext gc, double w, double h, double y, Family was) {
        double x = write(gc, Words.context("redis", "keys"), 0, y, FineSigns.VIOLET, NAME) + 10;
        String many = room.pattern().equals("*") ? DataWords.brief(room.total()) : room.pattern() + "  " + DataWords.brief(room.read());
        x += write(gc, many, x, y, QUIET, FineSigns.LINE) + 14;
        if (!room.pattern().equals("*")) {
            x += verb(gc, Words.context("redis", "all of them"), x, y, Color.WHITE, hands == null ? null : hands::all) + 16;
        } else if (!room.whole() && room.total() > room.read()) {
            x += write(gc, t("measured on {0}", DataWords.brief(room.read())), x, y, MapSigns.AMBER, FineSigns.LINE) + 12;
            x += verb(gc, t("read more"), x, y, Color.WHITE, hands == null ? null : hands::more) + 16;
        }
        verb(gc, t("new key"), x, y, Color.WHITE, hands == null ? null : hands::create);
        double right = w;
        List<Order> orders = new ArrayList<>(List.of(Order.values()));
        java.util.Collections.reverse(orders);
        for (Order one : orders) {
            String word = switch (one) {
                case SIZE -> t("biggest");
                case COUNT -> t("most keys");
                case SOON -> t("end first");
                case ASLEEP -> t("least used");
            };
            right -= width(word, FineSigns.SAID);
            boolean on = one == order;
            boolean hot = hit(right - 5, y - 10, width(word, FineSigns.SAID) + 10, 20, () -> {
                order = one;
                sort();
                paint();
            });
            write(gc, word, right, y, on ? Color.WHITE : hot ? TEXT : QUIET, FineSigns.SAID);
            if (on) {
                line(gc, right, y + 9, right + width(word, FineSigns.SAID), y + 9, FineSigns.VIOLET);
            }
            right -= 16;
        }
        line(gc, 0, y + 15, w, y + 15, FineSigns.HAIR);
        if (families.isEmpty()) {
            write(gc, room.pattern().equals("*") ? t("it is empty") : t("no key like that"), 0, y + 36, QUIET, FineSigns.LINE);
            return;
        }
        int columns = columns(w);
        int lines = (int) Math.ceil((double) families.size() / columns);
        double wide = (w - (columns - 1) * GAP) / columns;
        long most = families.stream().mapToLong(room::bytes).max().orElse(1);
        for (int i = 0; i < families.size(); i++) {
            double top = y + 26 + i % lines * ROW;
            if (top < h && top + ROW > 0) {
                family(gc, families.get(i), i / lines * (wide + GAP), top, wide, most, was);
            }
        }
    }

    private void family(GraphicsContext gc, Family family, double x, double top, double wide, long most, Family was) {
        boolean hot = hands != null && hit(x, top, wide, ROW - 6, () -> hands.family(family));
        if (hot) {
            lit = family;
        }
        boolean on = hot || was != null && was.pattern().equals(family.pattern());
        if (on) {
            gc.setFill(HOVER);
            gc.fillRect(x, top, wide, ROW - 6);
        }
        Color colour = DataSigns.colour(family.kind());
        double y = top + 13;
        DataSigns.type(gc, family.kind(), x + 6, top + 22, colour);
        double left = x + 46;
        double end = x + wide - 6;
        String size = (room.whole() || family.alone() ? "" : "~") + Figures.bytes(room.bytes(family));
        double right = end - writeTo(gc, size, end, y, MapSigns.DIM, FineSigns.LINE) - 12;
        name(gc, family.pattern(), left, y, right - left, on ? Color.WHITE : TEXT, colour);
        double y2 = top + 31;
        String many = family.alone() ? alone(family) : DataWords.brief(room.many(family));
        String time = time(family);
        double at = end - writeTo(gc, time, end, y2, family.left() < 0 ? QUIET : family.left() < 3_600_000 ? MapSigns.AMBER : MUTED,
                FineSigns.SAID) - 12;
        int all = 16;
        int full = (int) Math.max(1, Math.round((double) room.bytes(family) / Math.max(1, most) * all));
        for (int i = 0; i < all; i++) {
            gc.setFill(i < full ? MapSigns.faded(colour, 0.9) : Color.rgb(255, 255, 255, 0.06));
            gc.fillRect(left + i * 6, y2 - 4, 3.6, 8);
        }
        write(gc, cut(many, FineSigns.SAID, at - left - all * 6 - 10), left + all * 6 + 10, y2, MUTED, FineSigns.SAID);
    }

    private static String alone(Family family) {
        return kind(family.kind());
    }

    static String kind(Key.Kind kind) {
        return switch (kind) {
            case TEXT -> t("text");
            case HASH -> t("fields");
            case LIST -> t("queue");
            case SET -> Words.context("redis", "set");
            case RANKED -> t("ranking");
            case STREAM -> t("stream");
            case JSON -> "json";
            case OTHER -> t("other");
        };
    }

    /** When they go: all of them, some of them, or none. */
    private static String time(Family family) {
        if (family.left() < 0) {
            long idle = family.idle();
            return idle > 86_400L * 7 ? t("not read in {0}", DataWords.lasts(idle)) : t("stay for good");
        }
        long left = family.left() / 1000;
        return family.leaving() < family.keys().size() ? t("{0} of {1} end", DataWords.brief(family.leaving()), DataWords.brief(family.keys().size()))
                : family.alone() ? t("ends in {0}", DataWords.lasts(left)) : t("end in about {0}", DataWords.lasts(left));
    }

    /** What stands for anything in the name of a family is in its colour. */
    static void name(GraphicsContext gc, String pattern, double x, double y, double room, Color ink, Color star) {
        String its = fit(pattern, NAME, room);
        int from = 0;
        for (int i = 0; i <= its.length(); i++) {
            if (i == its.length() || its.charAt(i) == '*') {
                x += write(gc, its.substring(from, i), x, y, ink, NAME);
                if (i < its.length()) {
                    x += write(gc, "*", x, y, star, NAME);
                }
                from = i + 1;
            }
        }
    }
}
