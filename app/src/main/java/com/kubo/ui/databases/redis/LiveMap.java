package com.kubo.ui.databases.redis;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.redis.Family;
import com.kubo.databases.redis.Heard;
import com.kubo.databases.redis.Key;
import com.kubo.databases.redis.RedisBook;
import com.kubo.i18n.Words;
import com.kubo.ui.ClickMap;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.databases.DataSigns;
import com.kubo.ui.databases.DataWords;
import com.kubo.ui.docker.BoxSigns;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/** What a Redis is asked as it is asked: which program reads which family of keys, and which one writes it. */
final class LiveMap extends ClickMap {

    private static final double TOP = 74;
    private static final double ROW = 30;
    private static final double LINE = 19;
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss.SSS");
    private static final int PEOPLE = 9;
    private static final int THINGS = 12;

    private Room room;
    private LivePlan plan;
    /** How much of the time is gone, 0 to 1; negative when nobody listens. */
    private double done = -1;
    private String trouble = "";
    /** Only what this one asks, or only what is asked of this family. */
    private String only = "";
    private IntConsumer onListen;
    private Runnable onStop;
    private Consumer<Family> onFamily;

    LiveMap() {
        super(true);
    }

    @Override
    protected double beyond() {
        return 8;
    }

    void setHands(IntConsumer onListen, Runnable onStop, Consumer<Family> onFamily) {
        this.onListen = onListen;
        this.onStop = onStop;
        this.onFamily = onFamily;
    }

    void show(Room room, LivePlan plan, double done, String trouble) {
        this.room = room;
        this.plan = plan;
        this.done = done;
        this.trouble = trouble;
        paint();
    }

    private List<LivePlan.Tie> ties() {
        return plan == null ? List.of() : plan.ties();
    }

    private static List<String> names(List<LivePlan.Tie> ties, boolean who, int most) {
        Map<String, Integer> all = new LinkedHashMap<>();
        ties.forEach(one -> all.merge(who ? one.who() : one.what(), one.all(), Integer::sum));
        // What is about no key, or about one that was not read, comes after what is.
        return all.entrySet().stream().sorted(java.util.Comparator.comparing((Map.Entry<String, Integer> one) -> one.getKey().startsWith("\u0000"))
                .thenComparing(Map.Entry.<String, Integer>comparingByValue().reversed())).limit(most).map(Map.Entry::getKey).toList();
    }

    private double graph() {
        int lines = Math.max(names(ties(), true, PEOPLE).size(), names(ties(), false, THINGS).size());
        return lines == 0 ? 0 : TOP + lines * ROW + 14;
    }

    private List<Heard> last() {
        return plan == null ? List.of() : plan.last();
    }

    @Override
    protected double content(double width) {
        return graph() + (last().isEmpty() ? 0 : 34 + last().size() * LINE + 6);
    }

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        double up = -Math.round(offset());
        bar(gc, w, up + 14);
        if (!trouble.isEmpty()) {
            write(gc, cut(trouble, FineSigns.LINE, w), 0, up + 56, FineSigns.FAULT, FineSigns.LINE);
        }
        List<LivePlan.Tie> ties = ties();
        if (ties.isEmpty()) {
            if (plan != null && done < 0 && trouble.isEmpty()) {
                write(gc, t("nothing was asked"), 0, up + 56, QUIET, FineSigns.LINE);
            }
            return;
        }
        graph(gc, ties, w, up + TOP);
        asked(gc, w, h, up + graph());
    }

    /** How long is listened to, and how much of it is gone. */
    private void bar(GraphicsContext gc, double w, double y) {
        double x = 0;
        if (done >= 0) {
            x += write(gc, t("listening"), 0, y, MapSigns.GREEN, NAME) + 14;
            double wide = Math.min(300, w * 0.36);
            BoxSigns.ribs(gc, x, y - 5, wide, 10, List.of(new BoxSigns.Part(done, MapSigns.GREEN, 0.9, "", MapSigns.GREEN, false)), 1, 6);
            x += wide + 14;
            x += verb(gc, com.kubo.i18n.Words.context("verb", "stop"), x, y, Color.WHITE, onStop) + 20;
        } else {
            x += write(gc, plan == null ? t("listen for") : t("listen again for"), 0, y, MapSigns.DIM, FineSigns.LINE) + 12;
            for (int seconds : new int[]{10, 30, 60}) {
                String words = seconds + " s";
                double chip = FineSigns.chip(words);
                boolean hot = onListen != null && hit(x, y - 11, chip, 22, () -> onListen.accept(seconds));
                FineSigns.chip(gc, x, y, chip, 21, words, MapSigns.GREEN, hot);
                x += chip + 8;
            }
            x += 12;
        }
        if (plan != null && plan.heard() > 0) {
            String said = t("{0} commands", DataWords.brief(plan.heard())) + (plan.lasted() < 1 ? "" : "  ·  " + t("{0} a second",
                    DataWords.brief(Math.round(plan.heard() / plan.lasted()))));
            write(gc, said, x, y, MUTED, FineSigns.LINE);
        }
        if (!only.isEmpty()) {
            double wide = width(Words.context("redis", "all of it"), SMALL);
            verb(gc, Words.context("redis", "all of it"), w - wide - 4, y, Color.WHITE, () -> {
                only = "";
                paint();
            });
        }
    }

    private void graph(GraphicsContext gc, List<LivePlan.Tie> ties, double w, double top) {
        List<String> people = names(ties, true, PEOPLE);
        List<String> things = names(ties, false, THINGS);
        double left = 170;
        double right = w * 0.6;
        write(gc, Words.context("redis", "reads"), right - 116, top - 24, MapSigns.CYAN, FineSigns.SAID);
        write(gc, Words.context("redis", "writes"), right - 60, top - 24, MapSigns.AMBER, FineSigns.SAID);
        double from = top + 8 + Math.max(0, things.size() - people.size()) * ROW / 2;
        double to = top + 8 + Math.max(0, people.size() - things.size()) * ROW / 2;
        int most = ties.get(0).all();
        for (LivePlan.Tie tie : ties) {
            int a = people.indexOf(tie.who());
            int b = things.indexOf(tie.what());
            if (a < 0 || b < 0) {
                continue;
            }
            boolean dim = !only.isEmpty() && !only.equals(tie.who()) && !only.equals(tie.what());
            double y1 = from + a * ROW;
            double y2 = to + b * ROW;
            for (boolean write : new boolean[]{false, true}) {
                int count = write ? tie.writes() : tie.reads();
                if (count > 0) {
                    Color ink = MapSigns.faded(tie.what().equals(LivePlan.ITSELF) ? QUIET : write ? MapSigns.AMBER : MapSigns.CYAN, dim ? 0.1 : 0.75);
                    double thick = 1 + 3.2 * Math.sqrt((double) count / most);
                    double beside = tie.reads() > 0 && tie.writes() > 0 ? write ? 2.4 : -2.4 : 0;
                    gc.setStroke(ink);
                    gc.setLineWidth(thick);
                    gc.beginPath();
                    gc.moveTo(left, y1 + beside);
                    gc.bezierCurveTo((left + right) / 2, y1 + beside, (left + right) / 2, y2 + beside, right - 10, y2 + beside);
                    gc.stroke();
                    if (write) {
                        MapSigns.arrow(gc, right - 6, y2 + beside, 1, ink);
                    }
                }
            }
        }
        for (int i = 0; i < people.size(); i++) {
            String who = people.get(i);
            double y = from + i * ROW;
            boolean hot = hit(0, y - 13, left, 26, () -> only(who));
            BoxSigns.small(gc, 0, y, MapSigns.AMBER, 0.5, hot || only.equals(who) ? BoxSigns.Look.LIT : BoxSigns.Look.PLAIN);
            write(gc, fit(who, FineSigns.STRONG, left - 50), 40, y, only.isEmpty() || only.equals(who) || hot ? TEXT : QUIET, FineSigns.STRONG);
        }
        for (int i = 0; i < things.size(); i++) {
            thing(gc, things.get(i), ties, w, right, to + i * ROW);
        }
    }

    private void thing(GraphicsContext gc, String what, List<LivePlan.Tie> ties, double w, double x, double y) {
        Family family = room.family(what);
        boolean hot = hit(x, y - 13, w - x, 26, () -> only(what), family == null ? null : () -> onFamily.accept(family));
        boolean lit = only.isEmpty() || only.equals(what) || hot;
        int count = ties.stream().filter(one -> one.what().equals(what)).mapToInt(LivePlan.Tie::all).sum();
        Color colour = family == null ? MapSigns.MUTED : DataSigns.colour(family.kind());
        DataSigns.type(gc, family == null ? Key.Kind.OTHER : family.kind(), x + 4, y, lit ? colour : MapSigns.faded(colour, 0.4));
        String name = what.equals(LivePlan.ITSELF) ? t("about no key") : what.equals(LivePlan.OTHER) ? t("other keys") : what;
        double end = w - writeTo(gc, DataWords.brief(count), w - 4, y, lit ? MUTED : QUIET, FineSigns.LINE) - 14;
        String commands = commands(ties, what);
        name = fit(name, FineSigns.STRONG, end - x - 44);
        double at = x + 42 + write(gc, name, x + 42, y, lit ? family == null ? MUTED : TEXT : QUIET, FineSigns.STRONG) + 12;
        write(gc, cut(commands, FineSigns.SMALLEST, end - at), at, y, QUIET, FineSigns.SMALLEST);
    }

    private static String commands(List<LivePlan.Tie> ties, String what) {
        Map<String, Integer> all = new LinkedHashMap<>();
        ties.stream().filter(one -> one.what().equals(what)).forEach(one ->
                one.commands().forEach((name, count) -> all.merge(name, count, Integer::sum)));
        return String.join(" ", all.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed()).limit(3)
                .map(Map.Entry::getKey).toList());
    }

    private void only(String its) {
        only = only.equals(its) ? "" : its;
        paint();
    }

    /** The last that were asked, word for word. */
    private void asked(GraphicsContext gc, double w, double h, double top) {
        List<Heard> all = last();
        if (all.isEmpty()) {
            return;
        }
        double end = write(gc, t("the last ones"), 0, top + 10, FineSigns.VIOLET, NAME);
        write(gc, String.valueOf(all.size()), end + 10, top + 10, QUIET, FineSigns.LINE);
        line(gc, 0, top + 24, w, top + 24, FineSigns.HAIR);
        double y = top + 40;
        List<Heard> shown = new ArrayList<>(all);
        java.util.Collections.reverse(shown);
        for (Heard one : shown) {
            if (y > h + LINE) {
                break;
            }
            if (y > -LINE) {
                RedisBook.Word word = RedisBook.of(one.words());
                RedisBook.Act act = word == null ? RedisBook.Act.SELF : word.act();
                write(gc, CLOCK.format(Instant.ofEpochMilli(Math.round(one.at() * 1000)).atZone(ZoneId.systemDefault())), 0, y, QUIET,
                        FineSigns.SMALLEST);
                String name = word == null ? one.command() : word.name();
                double x = 92 + write(gc, name, 92, y, act == RedisBook.Act.END ? FineSigns.FAULT : act == RedisBook.Act.WRITE ? MapSigns.AMBER : act
                        == RedisBook.Act.READ ? MapSigns.CYAN : MUTED, FineSigns.LINE) + 8;
                x = Math.max(x, 190);
                String rest = String.join(" ", one.words().subList(Math.min(one.words().size(), word == null ? 1 : word.long0()),
                        one.words().size())).replaceAll("\\s+", " ");
                write(gc, cut(rest.length() > 300 ? rest.substring(0, 300) : rest, FineSigns.LINE, w - x), x, y, MapSigns.DIM, FineSigns.LINE);
            }
            y += LINE;
        }
    }
}
