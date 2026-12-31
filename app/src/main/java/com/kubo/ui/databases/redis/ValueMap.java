package com.kubo.ui.databases.redis;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.redis.Value;
import com.kubo.databases.redis.Value.Entries;
import com.kubo.databases.redis.Value.Entry;
import com.kubo.databases.redis.Value.Fields;
import com.kubo.databases.redis.Value.Group;
import com.kubo.databases.redis.Value.Items;
import com.kubo.databases.redis.Value.Members;
import com.kubo.databases.redis.Value.Pair;
import com.kubo.databases.redis.Value.Rank;
import com.kubo.databases.redis.Value.Ranks;
import com.kubo.databases.redis.RedisTalk;
import com.kubo.ui.ClickMap;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.databases.DataWords;
import com.kubo.ui.look.Brush;
import com.kubo.ui.look.Worn;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;
import javafx.scene.paint.Color;

/**
 * What a key holds, drawn as what it is: a table of fields, a queue with its two ends, a set, a ranking, or what came one after the
 * other with those who follow it.
 */
final class ValueMap extends ClickMap {

    private static final double HEAD = 34;
    private static final double ROW = 27;
    private static final double GROUP = 24;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd/MM  HH:mm:ss");

    /** Where a member of a set stands. */
    private record Spot(double x, double y, double wide) {
    }

    private Value value = new Value.Gone();
    private Color colour = MapSigns.MUTED;
    private int picked = -1;
    private IntConsumer onPick;
    private Runnable onMore;
    private Runnable onAdd;
    private boolean readOnly;
    private List<Spot> spots = List.of();
    private double spotsFor = -1;
    /** The widest of the names that were read. */
    private double names;
    /** Its scores are moments, as in a queue of things to do later. */
    private boolean moments;

    ValueMap() {
        super(true);
    }

    @Override
    protected double beyond() {
        return 8;
    }

    void setHands(IntConsumer onPick, Runnable onMore, Runnable onAdd) {
        this.onPick = onPick;
        this.onMore = onMore;
        this.onAdd = onAdd;
    }

    /** @param fresh another key than the one before */
    void show(Value value, Color colour, boolean fresh) {
        this.value = value;
        this.colour = colour;
        spotsFor = -1;
        Worn.as(this, this::measure);
        moments = value instanceof Ranks its && !its.all().isEmpty() && its.all().stream().allMatch(one -> moment(one.score()) > 0);
        if (fresh) {
            picked = -1;
            scrollTo(0);
        }
        paint();
    }

    /** How wide the longest name is. */
    private void measure() {
        names = switch (value) {
            case Fields its -> its.all().stream().mapToDouble(one -> width(Value.shown(one.name()), FineSigns.LINE)).max().orElse(0);
            case Ranks its -> its.all().stream().mapToDouble(one -> width(Value.shown(one.member()), FineSigns.LINE)).max().orElse(0);
            default -> 0;
        };
    }

    @Override
    protected void forget() {
        spotsFor = -1;
        Worn.as(this, this::measure);
    }

    void pick(int index) {
        picked = index;
        paint();
    }

    /** How many of them were read. */
    private int read() {
        return switch (value) {
            case Fields its -> its.all().size();
            case Items its -> its.all().size();
            case Members its -> its.all().size();
            case Ranks its -> its.all().size();
            case Entries its -> its.all().size();
            default -> 0;
        };
    }

    private long total() {
        return switch (value) {
            case Fields its -> its.total();
            case Items its -> its.total();
            case Members its -> its.total();
            case Ranks its -> its.total();
            case Entries its -> its.total();
            default -> 0;
        };
    }

    private double groups() {
        return value instanceof Entries its && !its.groups().isEmpty() ? its.groups().size() * GROUP + 22 : 0;
    }

    @Override
    protected double head() {
        return HEAD;
    }

    @Override
    protected double content(double width) {
        double more = read() < total() ? 34 : 6;
        if (value instanceof Members its) {
            spots(its, width);
            return HEAD + 14 + (spots.isEmpty() ? 0 : spots.get(spots.size() - 1).y() + 22) + more;
        }
        return HEAD + 8 + groups() + read() * ROW + more;
    }

    @Override
    protected void draw(Brush gc, double w, double h, double t) {
        String what = switch (value) {
            case Fields its -> its.total() == 1 ? t("1 field") : t("{0} fields", DataWords.many(its.total()));
            case Items its -> its.total() == 1 ? t("1 item") : t("{0} items", DataWords.many(its.total()));
            case Members its -> its.total() == 1 ? t("1 member") : t("{0} members", DataWords.many(its.total()));
            case Ranks its -> its.total() == 1 ? t("1 member") : t("{0} members", DataWords.many(its.total()));
            case Entries its -> its.total() == 1 ? t("1 entry") : t("{0} entries", DataWords.many(its.total()));
            case Value.Other its -> t("kubo does not read {0}", its.type());
            case Value.Gone its -> t("it is not there any more");
            default -> "";
        };
        double x = write(gc, what, 0, 12, colour, NAME) + 14;
        if (read() < total()) {
            x += write(gc, t("{0} read", DataWords.many(read())), x, 12, QUIET, FineSigns.LINE) + 14;
        }
        if (!readOnly && (total() > 0 || read() > 0)) {
            verb(gc, switch (value) {
                case Fields its -> t("new field");
                case Items its -> t("new item");
                case Entries its -> t("new entry");
                default -> t("new member");
            }, x, 12, Color.WHITE, onAdd);
        }
        line(gc, 0, 26, w, 26, FineSigns.HAIR);
        clipUnderHead(gc, w, h);
        double top = HEAD + 8 - offset();
        if (value instanceof Entries its) {
            groups(gc, its, w, top);
            top += groups();
        }
        if (value instanceof Members its) {
            members(gc, its, w, h, top);
        } else {
            int first = Math.max(0, (int) ((HEAD - top) / ROW));
            int last = Math.min(read(), (int) ((h - top) / ROW) + 1);
            rail(gc, top, h);
            for (int i = first; i < last; i++) {
                row(gc, i, w, Math.round(top + i * ROW));
            }
        }
        if (read() < total()) {
            double y = content(w) - offset() - 14;
            verb(gc, t("read more"), value instanceof Members ? 0 : 58, y, Color.WHITE, onMore);
        }
        gc.restore();
    }

    /** Whether the pointer is on it; it is picked with a click. */
    private boolean on(int index, double x, double y, double wide, double tall) {
        return onPick != null && y + tall / 2 > HEAD && hit(x, y, wide, tall, () -> onPick.accept(index));
    }

    /** What holds the items of a queue or of a stream together, from the first to the last. */
    private void rail(Brush gc, double top, double h) {
        if (!(value instanceof Items) && !(value instanceof Entries) || read() == 0) {
            return;
        }
        double end = Math.min(h, top + read() * ROW - ROW / 2);
        gc.setStroke(MapSigns.faded(colour, 0.6));
        gc.setLineWidth(1.4);
        gc.strokeLine(44.5, Math.max(HEAD, top + ROW / 2), 44.5, end);
    }

    private void row(Brush gc, int index, double w, double y) {
        double middle = y + ROW / 2;
        boolean hot = on(index, 0, y, w, ROW - 1);
        if (index == picked || hot) {
            gc.setFill(index == picked ? MapSigns.faded(colour, 0.14) : HOVER);
            gc.fillRect(0, y, w, ROW - 1);
        }
        switch (value) {
            case Fields its -> field(gc, its.all().get(index), w, middle, hot);
            case Items its -> item(gc, its, index, w, middle, hot);
            case Ranks its -> rank(gc, its, index, w, middle, hot);
            case Entries its -> entry(gc, its, index, w, middle, hot);
            default -> {
            }
        }
    }

    private void field(Brush gc, Pair its, double w, double y, boolean hot) {
        double names = Math.min(Math.min(w * 0.34, 260), Math.max(110, this.names + 14));
        String name = cut(Value.shown(its.name()), FineSigns.LINE, names - 20);
        writeTo(gc, name, names, y, hot ? Color.WHITE : colour, FineSigns.LINE);
        gc.setFill(MapSigns.faded(colour, 0.5));
        gc.fillRect(names + 11, y - 9, 2, 18);
        value(gc, its.value(), names + 26, y, w - names - 30, hot);
    }

    /** A value on one line, in the colour of what it is. */
    private static void value(Brush gc, byte[] bytes, double x, double y, double room, boolean hot) {
        String said = Value.shown(bytes).replace('\n', ' ').replace('\r', ' ');
        Color ink = said.matches("-?\\d+(\\.\\d+)?") ? MapSigns.AMBER : said.matches("true|false|null") ? FineSigns.VIOLET : hot ? Color.WHITE : TEXT;
        write(gc, said.isEmpty() ? t("empty") : cut(said.length() > 400 ? said.substring(0, 400) : said, FineSigns.LINE, room), x, y,
                said.isEmpty() ? QUIET : ink,
                FineSigns.LINE);
    }

    private void item(Brush gc, Items its, int index, double w, double y, boolean hot) {
        long at = its.from() + index;
        writeTo(gc, String.valueOf(at), 32, y, QUIET, FineSigns.SAID);
        FineSigns.dot(gc, 45, y, colour, 3.2);
        double x = 60;
        if (at == 0 || at == its.total() - 1) {
            String end = at == 0 ? t("head") : t("tail");
            FineSigns.node(gc, 45, y, colour, true);
            double chip = FineSigns.chip(end) - 8;
            FineSigns.chip(gc, x, y, chip, 18, end, colour, false);
            x += chip + 12;
        }
        value(gc, its.all().get(index), x, y, w - x - 6, hot);
    }

    private void rank(Brush gc, Ranks its, int index, double w, double y, boolean hot) {
        Rank one = its.all().get(index);
        double low = Math.min(0, its.all().stream().mapToDouble(Rank::score).min().orElse(0));
        double most = its.all().stream().mapToDouble(Rank::score).max().orElse(1);
        writeTo(gc, String.valueOf(its.from() + index + 1), 32, y, index + its.from() < 3 ? TEXT : QUIET,
                index + its.from() < 3 ? FineSigns.STRONG : FineSigns.SAID);
        String score = moments ? TIME.format(Instant.ofEpochMilli(moment(one.score())).atZone(ZoneId.systemDefault()))
                : RedisTalk.figure(one.score());
        double wide = most <= low ? 1 : (one.score() - low) / (most - low);
        double from = Math.max(170, Math.min(w * 0.6, 48 + names + 30));
        double bars = Math.min(w - from, 460);
        gc.setFill(MapSigns.faded(colour, hot ? 1 : 0.8));
        double scores = Math.max(70, width(score, FineSigns.LINE) + 10);
        gc.fillRect(from + scores, y - 5, Math.max(2, (bars - scores - 4) * wide), 10);
        writeTo(gc, score, from + scores - 12, y, MapSigns.AMBER, FineSigns.LINE);
        value(gc, one.member(), 48, y, from - 60, hot);
    }

    /** The moment a score stands for in milliseconds, 0 when it is only a figure. */
    static long moment(double score) {
        return score > 1.2e9 && score < 2.5e9 ? Math.round(score * 1000) : score > 1.2e12 && score < 2.5e12 ? Math.round(score) : 0;
    }

    private void entry(Brush gc, Entries its, int index, double w, double y, boolean hot) {
        Entry one = its.all().get(index);
        FineSigns.dot(gc, 45, y, colour, 3.2);
        // Those who follow it are where they got to.
        long here = its.groups().stream().filter(group -> group.last().equals(one.id())).count();
        if (here > 0) {
            MapSigns.arrow(gc, 32, y, 1, MapSigns.GREEN);
        }
        String time = one.at() > 0 ? TIME.format(Instant.ofEpochMilli(one.at()).atZone(ZoneId.systemDefault())) : one.id();
        double x = 60 + Math.max(112, write(gc, time, 60, y, QUIET, FineSigns.SAID) + 14);
        for (Pair pair : one.fields()) {
            String name = Value.shown(pair.name());
            if (x + width(name, FineSigns.LINE) + 30 > w) {
                break;
            }
            x += write(gc, name, x, y, colour, FineSigns.LINE) + 7;
            String said = cut(Value.shown(pair.value()).replace('\n', ' '), FineSigns.LINE, Math.min(w - x - 4, 260));
            x += write(gc, said, x, y, hot ? Color.WHITE : TEXT, FineSigns.LINE) + 18;
        }
    }

    private void groups(Brush gc, Entries its, double w, double top) {
        double y = top + 8;
        for (Group one : its.groups()) {
            boolean late = one.behind() > 100 || one.waiting() > 100;
            MapSigns.arrow(gc, 32, y, 1, late ? MapSigns.AMBER : MapSigns.GREEN);
            double x = 48 + write(gc, one.name(), 48, y, TEXT, FineSigns.STRONG) + 14;
            x += write(gc, one.readers() == 1 ? t("1 reader") : t("{0} readers", one.readers()), x, y, MUTED, FineSigns.LINE) + 14;
            x += write(gc, one.behind() < 0 ? "" : one.behind() == 0 ? t("up to date") : t("{0} behind", DataWords.many(one.behind())), x, y,
                    one.behind() > 100 ? MapSigns.AMBER
                    : one.behind() == 0 ? MapSigns.GREEN : MUTED, FineSigns.LINE) + 14;
            if (one.waiting() > 0) {
                write(gc, t("{0} given, not done", DataWords.many(one.waiting())), x, y, one.waiting() > 100 ? MapSigns.AMBER : MUTED,
                        FineSigns.LINE);
            }
            y += GROUP;
        }
        if (!its.groups().isEmpty()) {
            line(gc, 0, y - 2, w, y - 2, FineSigns.HAIR);
        }
    }

    private void spots(Members its, double w) {
        if (spotsFor == w && spots.size() == its.all().size()) {
            return;
        }
        spotsFor = w;
        List<Spot> all = new ArrayList<>();
        double x = 0;
        double y = 0;
        for (byte[] one : its.all()) {
            double wide = Math.min(w, FineSigns.chip(cut(Value.shown(one).replace('\n', ' '), FineSigns.LINE, w - 40)));
            if (x > 0 && x + wide > w) {
                x = 0;
                y += 30;
            }
            all.add(new Spot(x, y, wide));
            x += wide + 8;
        }
        spots = all;
    }

    private void members(Brush gc, Members its, double w, double h, double top) {
        spots(its, w);
        for (int i = 0; i < spots.size(); i++) {
            Spot spot = spots.get(i);
            double y = top + 12 + spot.y();
            if (y > HEAD - 12 && y < h + 12) {
                boolean hot = on(i, spot.x(), y - 11, spot.wide(), 22);
                FineSigns.chip(gc, spot.x(), y, spot.wide(), 22, cut(Value.shown(its.all().get(i)).replace('\n', ' '), FineSigns.LINE, w - 40),
                        colour, i == picked || hot);
            }
        }
    }

    void setReadOnly(boolean readOnly) {
        this.readOnly = readOnly;
        paint();
    }
}
