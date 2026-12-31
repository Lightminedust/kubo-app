package com.kubo.ui.packages;

import com.kubo.ui.ClickMap;
import com.kubo.ui.Figures;
import com.kubo.ui.Flow;
import com.kubo.ui.LifeLine;
import com.kubo.ui.MapSigns;
import com.kubo.ui.look.Brush;
import com.kubo.ui.packages.PackageWords.Said;
import javafx.scene.paint.Color;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.DoubleFunction;
import java.util.function.IntFunction;

/**
 * Where something comes from, what it changes and who feels it: three columns, the middle one a cabinet, with a strand from
 * one to the other where one has to do with the other. Under the pointer, each keeps its own strands lit and no other.
 */
abstract class Columns extends ClickMap {

    enum Goes {
        /** It would: nothing goes through yet. */
        WAITS,
        /** It is so. */
        HOLDS,
        /** Something goes through now. */
        RUNS
    }

    /**
     * Something on one side.
     *
     * @param key   what the lines of the cabinet call it by
     * @param port  the port it answers on, empty for none
     * @param ink   the colour of its strands
     * @param under what else is to be said of it, empty for nothing
     * @param act   what a click on it does, null for nothing
     */
    record End(String key, String port, String name, Color ink, String under, Color said, Runnable act) {

        End(String key, String name, Color ink, String under, Runnable act) {
            this(key, "", name, ink, under, MUTED, act);
        }
    }

    /**
     * Several of them that are in the same case.
     *
     * @param title what case that is, empty when there is nothing to say
     * @param more  how many others there are, empty for none
     */
    record Group(String title, Color ink, List<End> ends, String more, Runnable all) {

        Group {
            ends = List.copyOf(ends);
        }

        static Group of(List<End> ends) {
            return new Group("", MUTED, ends, "", null);
        }
    }

    /** @param first false for one that is only drawn under the pointer: something else is tied to that end already */
    record Tie(String end, Color ink, Goes goes, boolean first) {
    }

    interface Painter {
        /** @param y the top of the line, and {@code t} the clock of what moves */
        void at(Brush gc, double left, double right, double y, double t);
    }

    /** One line in the cabinet. */
    record Line(double tall, List<Tie> from, List<Tie> to, boolean picked, Runnable act, Painter painter) {

        Line {
            from = List.copyOf(from);
            to = List.copyOf(to);
        }

        static Line of(double tall, Painter painter) {
            return new Line(tall, List.of(), List.of(), false, null, painter);
        }
    }

    /**
     * What there is to draw.
     *
     * @param title  on the edge of the cabinet, in the colour of its edge
     * @param edge   how much of that colour the edge has
     * @param corner at the other end of the same edge, empty for nothing
     * @param chain  the ends on the left lead to one another, and only the last one to the cabinet
     * @param lines  what is in the cabinet, for the room there is
     * @param most   how wide the cabinet gets
     * @param life   what happened to it, in no more moments than it is asked for; null for nothing
     */
    record Scene(String title, Color ink, double edge, String corner, List<End> left, boolean chain, DoubleFunction<List<Line>> lines,
                 List<Group> right, double most, IntFunction<LifeLine.Life> life) {

        Scene {
            left = List.copyOf(left);
            right = List.copyOf(right);
        }
    }

    private record Placed(End end, double y) {
    }

    private record Titled(Group group, double y, double more) {
    }

    /**
     * @param from  where the strands of the left leave, and {@code to} where those of the right arrive
     * @param lefts how wide the left side is, and {@code rights} the right one
     * @param tall  how tall it all is, without what is under it
     */
    private record Plan(double from, double cabinet, double wide, double to, double end, double lefts, double rights, double top,
                        double body, List<Line> lines, double[] tops, List<Placed> left, List<Placed> right, List<Titled> titles,
                        double tall) {

        double middle(int line) {
            return tops[line] + lines.get(line).tall() / 2;
        }
    }

    /** A word that does something. */
    record Cure(String words, Runnable act) {
    }

    /** A name in a cabinet that leads somewhere. */
    record Name(String words, Color ink, Runnable act) {
    }

    static final double ROW = 21;
    static final double TEXT_LINE = 15;
    private static final double VERBS = 24;
    private static final double TOP = 10;
    private static final double INSET = 16;
    private static final double END = 21;
    private static final double UNDER = 13;
    /** From one line of a name to the next. */
    private static final double NEXT = 15;
    private static final double TITLE_TALL = 17;
    private static final double MORE = 18;
    private static final double APART = 11;
    /** Under the columns, before the life of what is looked at. */
    private static final double LIFE = 16;
    /** What is left of the strands that are not looked at. */
    private static final double FAR = 0.16;

    private Scene scene;
    private Plan plan;
    /** The width it was made for. */
    private double planned;

    protected Columns() {
        super(true);
    }

    protected final void show(Scene scene) {
        this.scene = scene;
        plan = null;
        paint();
    }

    // Where it all is

    @Override
    protected double content(double width) {
        if (scene == null) {
            return 0;
        }
        return plan(width).tall() + (scene.life() == null ? 0 : LIFE + LifeLine.tall(scene.life().apply(LifeLine.MOST)));
    }

    /** How tall it is at this width, for the screen to give it that much. */
    final double needed(double width) {
        return needs(Math.max(120, width));
    }

    private static double wide(End end) {
        return (end.port().isEmpty() ? 0 : MapSigns.port(end.port()) + 7) + Math.max(width(end.name(), LABEL), width(end.under(), SMALL));
    }

    /** The name of an end in a side that wide: on two lines rather than cut. */
    private static List<String> named(End end, double side) {
        double room = side - (end.port().isEmpty() ? 0 : MapSigns.port(end.port()) + 7);
        return width(end.name(), LABEL) <= room ? List.of(end.name()) : wrapped(end.name(), LABEL, room, 2);
    }

    private static double tall(End end, double side) {
        return END + (named(end, side).size() - 1) * NEXT + (end.under().isEmpty() ? 0 : UNDER);
    }

    private static double tall(Group group, double side) {
        return (group.title().isEmpty() ? 0 : TITLE_TALL) + group.ends().stream().mapToDouble(end -> tall(end, side)).sum()
                + (group.more().isEmpty() ? 0 : MORE);
    }

    /** Everything stands where the letters it was measured in left it room. */
    @Override
    protected void forget() {
        plan = null;
    }

    private Plan plan(double w) {
        if (plan != null && planned == w) {
            return plan;
        }
        planned = w;
        boolean tight = w < 720;
        double lefts = Math.min(tight ? 116 : 190, scene.left().stream().mapToDouble(Columns::wide).max().orElse(0));
        double rights = Math.min(tight ? 150 : 236, scene.right().stream().mapToDouble(group -> Math.max(width(group.title(), SMALL),
                Math.max(width(group.more(), SMALL), group.ends().stream().mapToDouble(Columns::wide).max().orElse(0)))).max().orElse(0));
        int gaps = (lefts > 0 ? 1 : 0) + (rights > 0 ? 1 : 0);
        double least = tight ? 40 : 64;
        double wide = Math.round(Math.max(210, Math.min(scene.most(), w - 12 - lefts - rights - gaps * least)));
        double spare = Math.max(0, w - 12 - lefts - rights - wide - gaps * least);
        // The strands are given room first: short ones say nothing of where they go.
        double gap = least + (gaps == 0 ? 0 : Math.min(96, spare / gaps));
        double x = 4 + Math.max(0, w - 12 - lefts - rights - wide - gaps * gap) / 2;
        double from = x + lefts + 9;
        double cabinet = Math.round(x + (lefts > 0 ? lefts + gap : 0)) + 0.5;
        double to = cabinet + wide + gap - 1;

        List<Line> lines = scene.lines().apply(wide - 2 * INSET);
        double inside = lines.stream().mapToDouble(Line::tall).sum();
        double body = INSET + inside + 9;
        double beside = Math.max(scene.left().stream().mapToDouble(end -> tall(end, lefts) + APART).sum(), scene.right().stream()
                .mapToDouble(group -> tall(group, rights) + APART).sum()) - APART;
        double high = Math.max(body, beside);
        double top = TOP + Math.round(Math.max(0, (high - body) / 2));
        double[] tops = new double[lines.size()];
        double y = top + INSET;
        for (int i = 0; i < tops.length; i++) {
            tops[i] = y;
            y += lines.get(i).tall();
        }

        // Each stands where what it is tied to is, as far as the others leave it room.
        Map<String, List<Double>> tied = new HashMap<>();
        for (int i = 0; i < tops.length; i++) {
            double middle = tops[i] + lines.get(i).tall() / 2;
            lines.get(i).from().stream().filter(Tie::first).forEach(tie -> tied.computeIfAbsent("<" + tie.end(), any ->
                    new ArrayList<>()).add(middle));
            lines.get(i).to().stream().filter(Tie::first).forEach(tie -> tied.computeIfAbsent(">" + tie.end(), any -> new ArrayList<>())
                    .add(middle));
        }
        double centre = top + body / 2;
        List<Placed> left = new ArrayList<>();
        List<End> ends = new ArrayList<>(scene.left());
        if (!scene.chain()) {
            ends.sort(Comparator.comparingDouble(end -> middle(tied, "<" + end.key(), centre)));
        }
        double all = ends.stream().mapToDouble(end -> tall(end, lefts) + APART).sum() - APART;
        double[] at = spread(ends.stream().mapToDouble(end -> (scene.chain() ? centre - all / 2 : middle(tied, "<" + end.key(), centre)
                - END / 2)).toArray(), ends.stream().mapToDouble(end -> tall(end, lefts)).toArray(), APART, TOP, TOP + high);
        for (int i = 0; i < at.length; i++) {
            left.add(new Placed(ends.get(i), at[i] + END / 2));
        }
        List<Placed> right = new ArrayList<>();
        List<Titled> titles = new ArrayList<>();
        List<Group> groups = scene.right();
        double[] starts = spread(groups.stream().mapToDouble(group -> group.ends().stream().mapToDouble(end -> middle(tied, ">"
                + end.key(), centre)).average().orElse(centre) - tall(group, rights) / 2).toArray(), groups.stream().mapToDouble(group ->
                tall(group, rights)).toArray(), APART, TOP, TOP + high);
        for (int i = 0; i < starts.length; i++) {
            Group group = groups.get(i);
            double line = starts[i] + (group.title().isEmpty() ? 0 : TITLE_TALL);
            List<End> its = new ArrayList<>(group.ends());
            its.sort(Comparator.comparingDouble(end -> first(tied, ">" + end.key())));
            for (End end : its) {
                right.add(new Placed(end, line + END / 2));
                line += tall(end, rights);
            }
            titles.add(new Titled(group, starts[i] + 7, line + MORE / 2));
        }
        plan = new Plan(from, cabinet, wide, to, Math.min(w - 4, to + rights + 8), lefts, rights, top, body, lines, tops, left, right, titles,
                TOP + high + 6);
        return plan;
    }

    private static double middle(Map<String, List<Double>> tied, String key, double otherwise) {
        return tied.getOrDefault(key, List.of()).stream().mapToDouble(Double::doubleValue).average().orElse(otherwise);
    }

    private static double first(Map<String, List<Double>> tied, String key) {
        return tied.getOrDefault(key, List.of()).stream().mapToDouble(Double::doubleValue).min().orElse(Double.MAX_VALUE);
    }

    /**
     * Where each of these blocks starts, in this order and none over another: where it wants to, and for those that want the
     * same place, around the middle of what they want.
     */
    static double[] spread(double[] wanted, double[] tall, double apart, double top, double bottom) {
        int blocks = wanted.length;
        int[] first = new int[blocks];
        int[] count = new int[blocks];
        double[] sum = new double[blocks];
        double[] high = new double[blocks];
        int last = -1;
        for (int i = 0; i < blocks; i++) {
            last++;
            first[last] = i;
            count[last] = 1;
            sum[last] = wanted[i];
            high[last] = tall[i];
            while (last > 0 && start(sum[last - 1], count[last - 1], high[last - 1], top, bottom) + high[last - 1] + apart
                    > start(sum[last], count[last], high[last], top, bottom)) {
                sum[last - 1] += sum[last] - count[last] * (high[last - 1] + apart);
                count[last - 1] += count[last];
                high[last - 1] += apart + high[last];
                last--;
            }
        }
        double[] at = new double[blocks];
        for (int pool = 0; pool <= last; pool++) {
            double y = start(sum[pool], count[pool], high[pool], top, bottom);
            for (int i = first[pool]; i < first[pool] + count[pool]; i++) {
                at[i] = y;
                y += tall[i] + apart;
            }
        }
        return at;
    }

    private static double start(double sum, int count, double high, double top, double bottom) {
        return Math.max(top, Math.min(bottom - high, sum / count));
    }

    // Drawing

    @Override
    protected void draw(Brush gc, double w, double h, double t) {
        if (scene == null) {
            return;
        }
        Plan all = plan(w);
        gc.save();
        gc.translate(0, -offset());
        Set<String> lit = lit(all);
        strands(gc, all, lit, t);
        cabinet(gc, all, lit, t);
        sides(gc, all, lit);
        gc.restore();
        if (scene.life() != null) {
            LifeLine.draw(this, gc, scene.life(), 4, w - 8, all.tall() + LIFE - offset(), t);
        }
    }

    /** What the pointer is on, with all that is tied to it: "3" for a line, "&lt;key" and "&gt;key" for the two sides; null for nothing. */
    private Set<String> lit(Plan all) {
        Set<String> lit = new HashSet<>();
        for (int i = 0; i < all.lines().size(); i++) {
            Line line = all.lines().get(i);
            if (!(line.from().isEmpty() && line.to().isEmpty()) && over(all.cabinet(), all.tops()[i] - offset(), all.wide(), line.tall())) {
                lit.add(String.valueOf(i));
                line.from().forEach(tie -> lit.add("<" + tie.end()));
                line.to().forEach(tie -> lit.add(">" + tie.end()));
            }
        }
        for (Placed one : all.left()) {
            if (!scene.chain() && over(0, one.y() - END / 2 - offset(), all.from() + 6, tall(one.end(), all.lefts()))) {
                tied(all, lit, "<" + one.end().key());
            }
        }
        for (Placed one : all.right()) {
            if (over(all.to() - 8, one.y() - END / 2 - offset(), all.end() - all.to() + 8, tall(one.end(), all.rights()))) {
                tied(all, lit, ">" + one.end().key());
            }
        }
        return lit.isEmpty() ? null : lit;
    }

    /** Everything that is tied to what stands on a side. Nothing when it has no strand. */
    private static void tied(Plan all, Set<String> lit, String key) {
        for (int i = 0; i < all.lines().size(); i++) {
            List<Tie> ties = key.startsWith("<") ? all.lines().get(i).from() : all.lines().get(i).to();
            if (ties.stream().anyMatch(tie -> tie.end().equals(key.substring(1)))) {
                lit.add(key);
                lit.add(String.valueOf(i));
            }
        }
    }

    private void strands(Brush gc, Plan all, Set<String> lit, double t) {
        Map<String, Double> left = new HashMap<>();
        Map<String, Double> right = new HashMap<>();
        all.left().forEach(one -> left.put(one.end().key(), one.y()));
        all.right().forEach(one -> right.put(one.end().key(), one.y()));
        double wall = all.cabinet() + all.wide();
        for (int i = 0; i < all.lines().size(); i++) {
            double y = all.middle(i);
            for (Tie tie : all.lines().get(i).from()) {
                Double from = left.get(tie.end());
                if (from != null) {
                    strand(gc, all.from(), from, all.cabinet(), y, tie, lit, lit != null && lit.contains(String.valueOf(i))
                            && lit.contains("<" + tie.end()), t, i * 0.37);
                }
            }
            for (Tie tie : all.lines().get(i).to()) {
                Double to = right.get(tie.end());
                if (to != null) {
                    strand(gc, wall, y, all.to() - 6, to, tie, lit, lit != null && lit.contains(String.valueOf(i))
                            && lit.contains(">" + tie.end()), t, i * 0.61);
                }
            }
        }
        if (scene.chain()) {
            chain(gc, all, t);
        }
    }

    /** From what was asked for down to what is looked at: each needs the next one. */
    private void chain(Brush gc, Plan all, double t) {
        for (int i = 0; i < all.left().size(); i++) {
            Placed one = all.left().get(i);
            boolean last = i == all.left().size() - 1;
            Color ink = one.end().ink();
            if (last) {
                Flow.path(gc, all.from(), one.y(), all.cabinet(), all.top() + INSET + 10, ink, true, t, 0);
            } else {
                Flow.fibre(gc, Flow.Strand.line(all.from(), one.y(), all.from(), all.left().get(i + 1).y()), ink, true, t, i * 0.4);
            }
        }
    }

    private static void strand(Brush gc, double x1, double y1, double x2, double y2, Tie tie, Set<String> lit, boolean on,
                               double t, double offset) {
        if (!tie.first() && !on) {
            return;
        }
        gc.setGlobalAlpha(lit == null || on ? 1 : FAR);
        if (tie.goes() == Goes.WAITS) {
            Flow.proposed(gc, x1, y1, x2, y2, tie.ink());
        } else {
            Flow.path(gc, x1, y1, x2, y2, tie.ink(), tie.goes() == Goes.RUNS || on, t, offset);
        }
        gc.setGlobalAlpha(1);
    }

    private void cabinet(Brush gc, Plan all, Set<String> lit, double t) {
        double x = all.cabinet();
        double top = all.top();
        double wide = all.wide();
        boolean calls = !scene.ink().equals(MapSigns.DIM);
        MapSigns.cabinet(gc, x, top, wide, all.body(), scene.ink(), calls ? 0.04 : 0.025, scene.edge());
        for (int i = 0; i < all.lines().size(); i++) {
            Line line = all.lines().get(i);
            double y = all.tops()[i];
            double middle = all.middle(i);
            double from = Math.max(0, y - offset());
            boolean hot = line.act() != null && y + line.tall() - offset() > from && hit(x + 1, from, wide - 2, y + line.tall() - offset()
                    - from, line.act());
            if (hot || line.picked()) {
                gc.setFill(line.picked() ? PICKED : HOVER);
                gc.fillRect(x + 1.5, y, wide - 3, line.tall());
            }
            gc.setGlobalAlpha(lit == null || lit.contains(String.valueOf(i)) || line.from().isEmpty() && line.to().isEmpty() ? 1 : 0.5);
            line.painter().at(gc, x + INSET, x + wide - INSET, y, t);
            line.from().stream().filter(Tie::first).findFirst().ifPresent(tie -> MapSigns.start(gc, x, middle, tie.ink()));
            line.to().stream().filter(tie -> tie.first() || lit != null).findFirst().ifPresent(tie -> MapSigns.start(gc, x + wide, middle,
                    tie.ink()));
            gc.setGlobalAlpha(1);
        }
        MapSigns.onEdge(gc, cut(scene.title(), HEADING, wide - 48 - (scene.corner().isEmpty() ? 0 : width(scene.corner(), SMALL) + 24)),
                x + 16, top, calls ? scene.ink() : TEXT, HEADING);
        if (!scene.corner().isEmpty()) {
            MapSigns.onEdge(gc, scene.corner(), x + wide - 16 - width(scene.corner(), SMALL), top, MUTED, SMALL);
        }
    }

    private void sides(Brush gc, Plan all, Set<String> lit) {
        for (Placed one : all.left()) {
            End end = one.end();
            gc.setGlobalAlpha(lit == null || scene.chain() || lit.contains("<" + end.key()) ? 1 : 0.35);
            double right = all.from() - 9;
            double wide = Math.min(right - 2, wide(end));
            boolean hot = end.act() != null && hit(right - wide - 4, one.y() - END / 2 - offset(), wide + 12, tall(end, all.lefts()),
                    end.act());
            double y = one.y();
            for (String name : named(end, all.lefts())) {
                writeTo(gc, cut(name, LABEL, right - 2), right, y, hot ? MapSigns.CYAN : TEXT, LABEL);
                y += NEXT;
            }
            if (!end.under().isEmpty()) {
                writeTo(gc, cut(end.under(), SMALL, right - 2), right, y, end.said(), SMALL);
            }
            MapSigns.start(gc, all.from(), one.y(), end.ink());
            gc.setGlobalAlpha(1);
        }
        double x = all.to();
        for (Titled title : all.titles()) {
            Group group = title.group();
            if (!group.title().isEmpty()) {
                write(gc, cut(group.title(), SMALL, all.end() - x + 4), x, title.y(), group.ink(), SMALL);
            }
            if (!group.more().isEmpty()) {
                if (group.all() == null) {
                    write(gc, group.more(), x, title.more(), MUTED, SMALL);
                } else {
                    gc.save();
                    gc.translate(0, offset());
                    verb(gc, group.more(), x, title.more() - offset(), MapSigns.CYAN, group.all());
                    gc.restore();
                }
            }
        }
        for (Placed one : all.right()) {
            End end = one.end();
            gc.setGlobalAlpha(lit == null || lit.contains(">" + end.key()) ? 1 : 0.35);
            boolean hot = end.act() != null && hit(x - 8, one.y() - END / 2 - offset(), Math.min(all.end() - x, wide(end)) + 14, tall(end,
                    all.rights()), end.act());
            MapSigns.arrow(gc, x - 1, one.y(), 1, end.ink());
            double at = x + 4;
            if (!end.port().isEmpty()) {
                double wide = MapSigns.port(end.port());
                MapSigns.port(gc, end.port(), at, one.y(), wide, end.ink(), true, false, hot);
                at += wide + 7;
            }
            double y = one.y();
            for (String name : named(end, all.rights())) {
                write(gc, cut(name, LABEL, all.end() - at + 6), at, y, hot ? MapSigns.CYAN : TEXT, LABEL);
                y += NEXT;
            }
            if (!end.under().isEmpty()) {
                write(gc, cut(end.under(), SMALL, all.end() - at + 6), at, y, end.said(), SMALL);
            }
            gc.setGlobalAlpha(1);
        }
    }

    /**
     * A word that acts, in a cabinet: {@link #verb} counts from the top of the tile, what is in a cabinet from the top of the
     * whole picture. Gives back how wide it is.
     */
    protected final double act(Brush gc, String words, double x, double y, Color colour, Runnable act) {
        gc.save();
        gc.translate(0, offset());
        double wide = verb(gc, words, x, y - offset(), colour, act);
        gc.restore();
        return wide;
    }

    /** A box that acts, in a cabinet. True when the pointer is on it. */
    protected final boolean on(double x, double y, double wide, double tall, Runnable act) {
        return act != null && hit(x, y - offset(), wide, tall, act);
    }

    // The pieces of a cabinet

    static Line words(String words, double room, int most, Color ink) {
        List<String> lines = wrapped(words, SMALL, room, most);
        return Line.of(lines.size() * TEXT_LINE + 4, (gc, left, right, y, t) -> {
            for (int i = 0; i < lines.size(); i++) {
                write(gc, lines.get(i), left, y + TEXT_LINE * i + 8, ink, SMALL);
            }
        });
    }

    final Line verbs(double room, Cure... cures) {
        List<List<Cure>> lines = new ArrayList<>(List.of(new ArrayList<>()));
        double at = 0;
        for (Cure cure : cures) {
            double wide = width(cure.words(), SMALL);
            if (at > 0 && at + wide > room) {
                lines.add(new ArrayList<>());
                at = 0;
            }
            lines.get(lines.size() - 1).add(cure);
            at += wide + 16;
        }
        return Line.of(lines.size() * VERBS, (gc, left, right, y, t) -> {
            for (int i = 0; i < lines.size(); i++) {
                double x = left;
                for (Cure cure : lines.get(i)) {
                    x += act(gc, cure.words(), x, y + 9 + i * VERBS, MapSigns.CYAN, cure.act()) + 16;
                }
            }
        });
    }

    /** What something is, then its names one after the other on as many lines as they need. */
    final Line named(String label, double labels, List<Name> names, double room, int most) {
        List<List<Name>> lines = new ArrayList<>(List.of(new ArrayList<>()));
        double at = 0;
        for (Name name : names) {
            double wide = width(name.words(), SMALL);
            if (at > 0 && at + wide > room - labels) {
                if (lines.size() == most) {
                    break;
                }
                lines.add(new ArrayList<>());
                at = 0;
            }
            lines.get(lines.size() - 1).add(name);
            at += wide + 14;
        }
        return Line.of(lines.size() * 18 + 4, (gc, left, right, y, t) -> {
            write(gc, label, left, y + 9, MUTED, SMALL);
            for (int i = 0; i < lines.size(); i++) {
                double x = left + labels;
                double line = y + 9 + i * 18;
                for (Name name : lines.get(i)) {
                    String words = cut(name.words(), SMALL, right - x);
                    double wide = width(words, SMALL);
                    boolean hot = on(x - 4, line - 9, wide + 8, 18, name.act());
                    write(gc, words, x, line, hot ? MapSigns.CYAN : name.ink(), SMALL);
                    if (name.act() != null) {
                        line(gc, x, line + 8, x + wide, line + 8, hot ? MapSigns.CYAN : RULE);
                    }
                    x += wide + 14;
                }
            }
        });
    }

    /** A name, what is said of it, and how big it is. What has no room is left out, the name last. */
    static void row(Brush gc, String name, Color ink, Said said, String size, double sizes, double left,
                            double right, double y) {
        double middle = y + ROW / 2;
        writeTo(gc, size, right, middle, MUTED, SMALL);
        double end = right - (sizes > 0 ? sizes + 12 : 0);
        double named = left + width(name, NAME);
        if (!said.words().isEmpty() && named + 12 + width(said.words(), SMALL) <= end) {
            end -= writeTo(gc, said.words(), end, middle, said.ink(), SMALL) + 12;
        }
        write(gc, cut(name, NAME, end - left), left, middle, ink, NAME);
    }

    static double widest(List<String> words) {
        return words.stream().mapToDouble(one -> width(one, SMALL)).max().orElse(0);
    }

    static String size(long bytes) {
        return bytes <= 0 ? "" : Figures.bytes(bytes);
    }

    static final Said NOTHING = new Said("", MUTED);

    /** Something is on its way, in the words of what it is: a light goes to and fro under them. */
    static Line waits(String words) {
        return Line.of(24, (gc, left, right, y, t) -> {
            write(gc, words, left, y + 9, MapSigns.CYAN, SMALL);
            double wide = Math.min(right - left, Math.max(60, width(words, SMALL)));
            slide(gc, left, y + 18, wide, t);
        });
    }

    /** A bar of which nobody knows how far it is. */
    static void slide(Brush gc, double x, double y, double wide, double t) {
        gc.setFill(RULE);
        gc.fillRect(x, y, wide, 2);
        double part = wide * 0.28;
        double at = (Math.sin(t * 2.4) + 1) / 2 * (wide - part);
        gc.setFill(MapSigns.CYAN);
        gc.fillRect(x + at, y, part, 2);
    }

    // For the tests

    final Scene sceneForTest() {
        return scene;
    }

    /** The lines of the cabinet, from the top. */
    final List<Line> linesForTest(double width) {
        return plan(width).lines();
    }
}
