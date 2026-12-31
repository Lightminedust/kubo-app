package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.Dockerfile;
import com.kubo.docker.Dockerfile.Again;
import com.kubo.docker.Dockerfile.Stage;
import com.kubo.docker.Dockerfile.Step;
import com.kubo.docker.DockerfileCheck.Flaw;
import com.kubo.docker.DockerfileCheck.Kind;
import com.kubo.docker.DockerfileMade;
import com.kubo.i18n.Words;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import com.kubo.ui.docker.LayerHands.Part;
import com.kubo.ui.docker.LayerHands.View;
import com.kubo.ui.docker.LayerPlan.Lead;
import com.kubo.ui.docker.LayerPlan.Pile;
import com.kubo.ui.docker.LayerPlan.Row;
import com.kubo.ui.drawn.Crate;
import com.kubo.ui.drawn.DrawnMap;
import com.kubo.ui.look.Brush;
import com.kubo.ui.look.Worn;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import javafx.scene.paint.Color;

/**
 * A Dockerfile drawn as what it makes: the layers of each stage over each other, what comes in from the folder and from other stages, the
 * image that is left in the end, and what all of it costs at each change of the code.
 */
final class LayerMap extends DrawnMap {

    private View view;
    private LayerHands hands;
    /** The lines as they are written, for what is read in them. */
    private Function<Step, String> raw = Step::said;
    private Step chosen;
    private LayerPlan plan;
    private double planTall;
    /** Where the words of a line begin, after the longest one of Docker. */
    private double says;
    private View planned;
    private final Map<Object, Strand> strands = new HashMap<>();

    void setHands(LayerHands hands) {
        this.hands = hands;
    }

    void show(View view, Function<Step, String> raw, Step chosen) {
        this.view = view;
        this.raw = raw;
        this.chosen = chosen;
        paint();
    }

    private LayerPlan plan(double w) {
        double h = getHeight();
        if (plan == null || planned != view || plan.w != w || planTall != h) {
            plan = Worn.as(this, () -> LayerPlan.of(view, w, h, WALL));
            planned = view;
            planTall = h;
            says = 20 + plan.piles.stream().flatMap(one -> one.rows.stream()).mapToDouble(row -> width(LayerWords.word(row.step), FineSigns.SMALLEST))
                    .max().orElse(40);
            strands.clear();
        }
        return plan;
    }

    @Override
    protected void forget() {
        plan = null;
    }

    private Strand strand(Object key, double... p) {
        return strands.computeIfAbsent(key, any -> p.length == 4 && p[1] == p[3] ? Strand.line(p[0], p[1], p[2], p[3])
                : Strand.bent(FineSigns.ROUND, p));
    }

    @Override
    protected double content(double width) {
        return view == null || width <= 0 ? 0 : view.file().broken() != null ? TOP + 330 : plan(width).tall;
    }

    @Override
    protected void draw(Brush gc, double w, double h, double t) {
        if (view == null || w < 300) {
            return;
        }
        double up = -Math.round(offset());
        Dockerfile file = view.file();
        head(gc, w, up, t);
        int lines = file.steps().size();
        String many = file.broken() == Dockerfile.Why.EMPTY ? t("empty") : file.stages().size() > 1 ? t("{0} stages", file.stages().size())
                : lines == 1 ? t("1 line") : t("{0} lines", lines);
        long outside = file.stages().stream().filter(one -> one.from() < 0).count();
        wall(gc, w, up + WALL, view.name(), many, t("text"), hands == null ? null : hands::text, outside > 0, 0);
        if (file.broken() == Dockerfile.Why.EMPTY) {
            ready(gc, w, up);
            return;
        }
        if (file.broken() != null) {
            return;
        }
        LayerPlan its = plan(w);
        for (Pile pile : its.piles) {
            pile(gc, its, pile, up);
        }
        for (Lead lead : its.leads) {
            gc.save();
            gc.translate(0, up);
            double[] p = lead.points().clone();
            p[5] -= 4;
            p[7] -= 4;
            FineSigns.cable(gc, strand(lead, p), MapSigns.CYAN, 1.4);
            MapSigns.arrow(gc, p[6] - 4, p[7], -1, MapSigns.CYAN);
            FineSigns.dot(gc, p[0], p[1], FineSigns.START, 2.4);
            gc.restore();
        }
        image(gc, its, up);
    }

    // The whole of it

    private void head(Brush gc, double w, double up, double t) {
        Dockerfile file = view.file();
        int many = (int) file.stages().stream().filter(one -> one.from() < 0 && !one.image().equals("scratch")).map(Stage::image).distinct().count();
        world(gc, up, t, many > 0, many == 0 ? t("nothing comes from it") : many == 1 ? t("1 image comes from it")
                : t("{0} images come from it", many));
        write(gc, t("left out"), RIGHT, up + 15, QUIET, FineSigns.SAID);
        List<String> left = view.left();
        boolean hot = hands != null && hit(RIGHT - 4, up + 3, w - RIGHT, 24, () -> hands.open(null, Part.LEFT));
        write(gc, fit(left, w - SAID - 8), SAID, up + 15, hot ? Color.WHITE : left.isEmpty() ? MUTED : TEXT, FineSigns.LINE);
        write(gc, t("each change"), RIGHT, up + 41, QUIET, FineSigns.SAID);
        List<Again> all = view.again();
        List<Step> made = file.steps().stream().filter(one -> one.is("RUN", "COPY", "ADD", "WORKDIR")).toList();
        int again = (int) made.stream().filter(one -> all.get(one.index()) == Again.CODE).count();
        double x = SAID;
        int signs = Math.min(30, made.size());
        for (int i = 0; i < signs; i++, x += 8) {
            gc.setFill(all.get(made.get(i).index()) == Again.CODE ? MapSigns.AMBER : MapSigns.GREEN);
            gc.fillRect(x, up + 36, 5.5, 10);
        }
        write(gc, LayerWords.again(again, made.size()), x + (signs > 0 ? 6 : 0), up + 41, MUTED, FineSigns.SAID);
        List<Flaw> flaws = view.flaws();
        faults(gc, w, up + 67, (int) flaws.stream().filter(Flaw::grave).count(), flaws.size(), "", hands == null ? null : () ->
                hands.open(null, Part.FLAWS));
    }

    /** As many of them as there is room for, and how many more there are. */
    private static String fit(List<String> all, double room) {
        if (all.isEmpty()) {
            return t("nothing");
        }
        StringBuilder said = new StringBuilder(all.get(0));
        for (int i = 1; i < all.size(); i++) {
            String more = all.size() - i - 1 > 0 ? "  +" + (all.size() - i) : "";
            if (width(said + "  " + all.get(i) + more, FineSigns.LINE) > room) {
                return cut(said + "  +" + (all.size() - i), FineSigns.LINE, room);
            }
            said.append("  ").append(all.get(i));
        }
        return cut(said.toString(), FineSigns.LINE, room);
    }

    /** An empty file: what it may begin as, those the folder looks like first. */
    private void ready(Brush gc, double w, double up) {
        List<DockerfileMade> all = DockerfileMade.of(view.there());
        double wide = Math.min(250, (w - 60 - 2 * 18) / 3);
        write(gc, t("start with"), 60, up + TOP - 6, QUIET, FineSigns.SAID);
        for (int i = 0; i < all.size(); i++) {
            DockerfileMade one = all.get(i);
            boolean its = one.is(view.there());
            double x = 60 + i % 3 * (wide + 18);
            double y = up + TOP + 14 + i / 3 * 78;
            boolean hot = hands != null && hit(x, y, wide, 58, () -> hands.make(one));
            Color colour = its ? MapSigns.HOUSE : MUTED;
            Crate.draw(gc, x, y, wide, 58, colour, its ? Crate.Look.PLAIN : Crate.Look.OFF, hot);
            write(gc, one.name(), x + 12, y + 19, hot || its ? TEXT : MapSigns.DIM, FineSigns.WHO);
            write(gc, cut(its ? t("{0} is there", one.signs().get(0)) : Dockerfile.of(one.text()).stages().get(0).image(), FineSigns.SAID, wide - 36),
                    x + 12, y + 39,
                    its ? MapSigns.GREEN : QUIET, FineSigns.SAID);
        }
    }

    // One stage

    private void pile(Brush gc, LayerPlan its, Pile pile, double up) {
        Stage stage = pile.stage;
        boolean last = stage == view.file().last();
        double y = pile.y + up + 9;
        double end = its.x + write(gc, LayerWords.name(view.file(), stage), its.x, y, TEXT, FineSigns.STRONG) + 10;
        if (!last) {
            write(gc, view.file().kept(stage.index()) ? t("under the image") : t("only to build"), end, y, QUIET, FineSigns.SMALLEST);
        }
        for (Row row : pile.rows) {
            row(gc, its, row, up);
        }
        if (stage.from() < 0) {
            Row base = pile.rows.get(0);
            double at = Math.round(base.middle());
            gc.save();
            gc.translate(0, up);
            FineSigns.cable(gc, strand(pile, TRUNK, WALL + 1, TRUNK, at, its.x - 5, at), MapSigns.faded(MapSigns.AMBER, 0.85), 1.4);
            MapSigns.arrow(gc, its.x - 1, at, 1, MapSigns.AMBER);
            gc.restore();
        }
    }

    private void row(Brush gc, LayerPlan its, Row row, double up) {
        Step step = row.step;
        double x = its.x;
        double y = Math.round(row.y + up);
        double wide = its.wide;
        double middle = y + row.tall / 2;
        boolean hot = hands != null && hit(x, y, wide, row.tall + 1, () -> hands.open(step, null));
        boolean on = hot || chosen != null && chosen.index() == step.index();
        List<Flaw> flaws = view.of(step);
        boolean base = step.is("FROM");
        boolean again = !base && view.again().get(step.index()) == Again.CODE;
        Color colour = again || base && row.pile.stage.from() < 0 ? MapSigns.AMBER : base ? MapSigns.CYAN : MapSigns.GREEN;
        gc.setFill(WELL);
        gc.fillRect(x, y, wide, row.tall);
        gc.setFill(MapSigns.faded(colour, on ? 0.2 : base ? 0.1 : 0.055));
        gc.fillRect(x, y, wide, row.tall);
        gc.setStroke(MapSigns.faded(colour, on ? 0.95 : base ? 0.75 : 0.32));
        gc.setLineWidth(1);
        gc.strokeRect(x + 0.5, y + 0.5, wide - 1, row.tall - 1);
        gc.setFill(colour);
        gc.fillRect(x, y, 3, row.tall);
        write(gc, LayerWords.word(step), x + 11, middle, QUIET, FineSigns.SMALLEST);
        double from = x + says;
        double room = x + wide - 10 - from;
        if (base) {
            if (row.pile.stage.from() >= 0) {
                write(gc, cut(step.words().get(0), FineSigns.STRONG, room), from, middle, TEXT, FineSigns.STRONG);
            } else {
                String version = LayerWords.version(row.pile.stage.image());
                double to = from + write(gc, cut(LayerWords.image(row.pile.stage.image()), FineSigns.STRONG,
                        room - width(version, FineSigns.LINE) - 30), from, middle, TEXT,
                        FineSigns.STRONG) + 9;
                write(gc, version, to, middle, MapSigns.DIM, FineSigns.LINE);
            }
        } else {
            String[] said = LayerWords.line(step, raw.apply(step));
            boolean unknown = !Dockerfile.WORDS.contains(step.word());
            double more = flaws.isEmpty() ? 0 : 20;
            double to = from + write(gc, cut(said[0], FineSigns.LINE, room - more), from, middle,
                    unknown ? FineSigns.FAULT : hot ? Color.WHITE : TEXT, FineSigns.LINE) + 9;
            if (to + width(said[1], FineSigns.SAID) + more < x + wide - 8) {
                to += write(gc, said[1], to, middle, QUIET, FineSigns.SAID) + 12;
            }
            comes(gc, its, row, up);
            if (!flaws.isEmpty()) {
                // The words of what is wrong, when the line leaves room for them.
                String words = LayerWords.said(flaws.get(0));
                double long1 = width(words, FineSigns.SMALLEST);
                boolean fits = to + long1 + 26 < x + wide;
                if (fits) {
                    writeTo(gc, words, x + wide - 9, middle, LayerWords.ink(flaws.get(0)), FineSigns.SMALLEST);
                }
                sign(gc, x + wide - (fits ? long1 + 18 : 13), middle, LayerWords.ink(flaws.get(0)));
            }
            return;
        }
        if (!flaws.isEmpty()) {
            sign(gc, x + wide - 13, middle, LayerWords.ink(flaws.get(0)));
        }
    }

    /** What a line takes in from the folder, on its left. */
    private void comes(Brush gc, LayerPlan its, Row row, double up) {
        List<String> all = row.step.sources();
        if (all.isEmpty()) {
            return;
        }
        double y = Math.round(row.middle());
        boolean folder = all.stream().allMatch(one -> one.matches("\\./?") || !one.substring(one.lastIndexOf('/') + 1).contains("."));
        double right = its.inX - 8;
        Glyph.drawThin(gc, folder ? Glyph.Kind.FOLDER : Glyph.Kind.FILE, right - 14, Math.round(y + up - 7), 14, FineSigns.VIOLET);
        double room = right - 20 - TRUNK - 12;
        List<String> names = all.stream().map(one -> one.matches("\\./?") ? t("the whole folder") : one).toList();
        String said = String.join(", ", names);
        for (int less = 1; width(said, FineSigns.SAID) > room && less < names.size(); less++) {
            said = String.join(", ", names.subList(0, names.size() - less)) + " +" + less;
        }
        writeTo(gc, cut(said, FineSigns.SAID, room), right - 20, y + up, MapSigns.DIM, FineSigns.SAID);
        gc.save();
        gc.translate(0, up);
        FineSigns.cable(gc, strand(row, right + 3, y, its.x - 5, y), MapSigns.faded(FineSigns.VIOLET, 0.8), 1.2);
        MapSigns.arrow(gc, its.x - 1, y, 1, FineSigns.VIOLET);
        gc.restore();
    }

    // What is left in the end

    private void image(Brush gc, LayerPlan its, double up) {
        Dockerfile file = view.file();
        Pile last = its.piles.get(its.piles.size() - 1);
        double x = its.boxX;
        double y = Math.round(its.boxY + up);
        double wide = its.boxWide;
        double from = Math.round(last.end() - last.rows.get(0).tall / 2 + 5);
        double to = Math.max(its.boxY + 14, Math.min(its.boxY + its.boxTall - 14, from));
        gc.save();
        gc.translate(0, up);
        FineSigns.cable(gc, strand(file, from == to ? new double[]{its.x + its.wide, from, x - 5, to}
                : new double[]{its.x + its.wide, from, x - 16, from, x - 16, to, x - 5, to}), MapSigns.HOUSE, 1.5);
        MapSigns.arrow(gc, x - 1, to, 1, MapSigns.HOUSE);
        gc.restore();
        Crate.draw(gc, x, y, wide, its.boxTall, MapSigns.HOUSE, Crate.Look.PLAIN, false);
        write(gc, t("the image"), x + 12, y + 18, TEXT, FineSigns.WHO);
        double at = y + 39;
        double left = x + 12;
        double says = left + Math.max(50, List.of(t("starts"), Words.context("image", "as"), Words.context("container", "health"), t("holds"))
                .stream()
                .mapToDouble(one -> width(one, FineSigns.SMALLEST)).max().orElse(0) + 9);
        double room = x + wide - Crate.DOOR - 8 - says;
        String starts = LayerWords.starts(file);
        Step run = file.fact(file.fact("CMD") == null ? "ENTRYPOINT" : "CMD");
        List<String> lines = wrap(starts, run != null && !view.of(run).isEmpty() ? room - 13 : room, 2);
        boolean own = run != null;
        told(gc, t("starts"), lines.get(0), left, says, at, room, own ? TEXT : MUTED, Part.STARTS, wide, run);
        if (lines.size() > 1) {
            at += 15;
            write(gc, lines.get(1), says, at, own ? TEXT : MUTED, FineSigns.SAID);
        }
        at += 18;
        Step user = file.fact("USER");
        boolean root = view.flaws().stream().anyMatch(one -> one.kind() == Kind.ROOT);
        told(gc, Words.context("image", "as"), root ? "root" : user == null ? t("not said") : user.said(), left, says, at, room,
                root ? MapSigns.AMBER : user == null ? MUTED : TEXT, Part.USER, wide, null);
        at += 18;
        String health = LayerWords.health(file);
        told(gc, Words.context("container", "health"), health.isEmpty() ? t("nothing") : health, left, says, at, room,
                health.isEmpty() ? MUTED : TEXT, Part.HEALTH, wide, null);
        at += 18;
        long variables = file.facts("ENV").stream().flatMap(one -> one.pairs().keySet().stream()).distinct().count();
        if (at < y + its.boxTall - 6) {
            told(gc, t("holds"), variables == 1 ? t("1 variable") : t("{0} variables", variables), left, says, at, room,
                    variables == 0 ? MUTED : TEXT, Part.VARIABLES, wide, null);
        }
        double plate = y + 10;
        for (Step step : file.facts("EXPOSE")) {
            for (String port : step.words()) {
                plate(gc, x + wide + 1, plate, port.replace("/tcp", ""));
                plate += 22;
            }
        }
        double under = y + its.boxTall + 16;
        for (Step step : file.facts("VOLUME")) {
            for (String place : step.words()) {
                gc.save();
                BoxSigns.disc(gc, x + 14, under, 13, 13, FineSigns.VIOLET, false);
                gc.restore();
                write(gc, cut(place, FineSigns.SAID, wide - 40), x + 34, under, MapSigns.DIM, FineSigns.SAID);
                under += 20;
            }
        }
    }

    private void told(Brush gc, String name, String said, double left, double says, double y, double room, Color colour, Part part,
            double wide, Step step) {
        boolean hot = hands != null && hit(left - 6, y - 9, wide - Crate.DOOR - 8, 18, () -> hands.open(null, part));
        write(gc, name, left, y, QUIET, FineSigns.SMALLEST);
        write(gc, cut(said, FineSigns.SAID, room), says, y, hot ? Color.WHITE : colour, FineSigns.SAID);
        if (step != null && !view.of(step).isEmpty()) {
            sign(gc, says + room + 2, y, LayerWords.ink(view.of(step).get(0)));
        }
    }

    private void plate(Brush gc, double x, double y, String port) {
        boolean hot = hands != null && hit(x, y, LayerPlan.PLATE, 18, () -> hands.open(null, Part.PORTS));
        gc.setFill(WELL);
        gc.fillRect(x, y, LayerPlan.PLATE, 17);
        gc.setFill(MapSigns.faded(MapSigns.GREEN, hot ? 0.4 : 0.15));
        gc.fillRect(x, y, LayerPlan.PLATE, 17);
        gc.setStroke(MapSigns.GREEN);
        gc.setLineWidth(1.1);
        gc.strokeRect(x + 0.5, y + 0.5, LayerPlan.PLATE - 1, 16);
        String said = cut(port, FineSigns.SAID, LayerPlan.PLATE - 6);
        write(gc, said, x + (LayerPlan.PLATE - width(said, FineSigns.SAID)) / 2, y + 8.5, hot ? Color.WHITE : MapSigns.GREEN, FineSigns.SAID);
    }

    /** A text on as many lines as it needs, the last one cut when there are too many. */
    private static List<String> wrap(String text, double room, int most) {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            if (!line.isEmpty() && lines.size() < most - 1 && width(line + " " + word, FineSigns.SAID) > room) {
                lines.add(line.toString());
                line.setLength(0);
            }
            line.append(line.isEmpty() ? "" : " ").append(word);
        }
        lines.add(cut(line.toString(), FineSigns.SAID, room));
        return lines;
    }
}
