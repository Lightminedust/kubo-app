package com.kubo.ui.gemmie;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.ui.ClickMap;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow.Strand;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;

import java.util.ArrayList;
import java.util.List;

/** The studio, what it makes, and every way there is from Kubo to it: where to talk, how to help it grow, what to read. */
final class GemmieMap extends ClickMap {

    private enum Sign { REDDIT, PLAY, MAIL, BUG, STAR, LINK, BOOK, CLOCK, HEART }

    /** @param done what the word says once it has acted, or null when what it does is seen */
    private record Way(Sign sign, String name, String said, String verb, String done, Runnable act) {
    }

    private record Group(String name, Color colour, List<Way> ways) {
    }

    private static final double STUDIO = 330;
    private static final double SQUARE = 58;
    private static final double TOP = 34;
    private static final double RAIL = STUDIO + 58;
    private static final double SIGN = RAIL + 26;
    private static final double WORDS = SIGN + 50;
    private static final double ROW = 41;
    private static final double GROUP = 30;

    private final List<Group> groups = new ArrayList<>();
    /** The studio at the left; without it only the ways are drawn. */
    private final boolean studio;
    private final String version;
    private Way last;

    private GemmieMap(boolean studio, String version) {
        super(false);
        this.studio = studio;
        this.version = version == null ? "kubo" : "kubo " + version;
    }

    /** Everything there is. */
    static GemmieMap whole(String version, Runnable onLibrary, Runnable onNews, Runnable onThanks) {
        GemmieMap map = new GemmieMap(true, version);
        map.groups.add(new Group(t("talk to us"), MapSigns.CYAN, List.of(reddit(), youtube(), mail(),
                new Way(Sign.BUG, t("a bug"), Gemmie.shown(Gemmie.ISSUES), t("report"), null, () -> Gemmie.open(Gemmie.ISSUES)))));
        map.groups.add(new Group(t("help it grow"), MapSigns.AMBER, List.of(star(),
                new Way(Sign.LINK, t("share Kubo"), Gemmie.shown(Gemmie.KUBO_SITE), t("copy link"), t("link copied"), () ->
                Gemmie.copy(Gemmie.KUBO_SITE)))));
        map.groups.add(new Group(t("read"), FineSigns.VIOLET, List.of(
                new Way(Sign.BOOK, t("library"), t("how Kubo works"), t("open"), null, onLibrary),
                new Way(Sign.CLOCK, t("what's new"), t("each version"), t("open"), null, onNews),
                new Way(Sign.HEART, t("the message"), t("read it again"), t("open"), null, onThanks))));
        return map;
    }

    /** What the message asks for, and nothing else. */
    static GemmieMap asks(String version) {
        GemmieMap map = new GemmieMap(false, version);
        map.groups.add(new Group("", MapSigns.CYAN, List.of(reddit(), youtube(), star(), mail())));
        return map;
    }

    private static Way reddit() {
        return new Way(Sign.REDDIT, "r/Gemmie", "reddit.com", t("join"), null, () -> Gemmie.open(Gemmie.REDDIT));
    }

    private static Way youtube() {
        return new Way(Sign.PLAY, "Gemmie", "youtube.com", t("open"), null, () -> Gemmie.open(Gemmie.YOUTUBE));
    }

    private static Way star() {
        return new Way(Sign.STAR, t("a star for Kubo"), "github.com", t("open"), null, () -> Gemmie.open(Gemmie.GITHUB));
    }

    private static Way mail() {
        return new Way(Sign.MAIL, Gemmie.EMAIL, t("ideas, questions"), t("write"), null, () -> Gemmie.open("mailto:" + Gemmie.EMAIL));
    }

    @Override
    protected double content(double width) {
        double y = 2 * TOP + 8;
        for (Group group : groups) {
            y += (group.name().isEmpty() ? 0 : GROUP) + group.ways().size() * ROW;
        }
        return y;
    }

    @Override
    protected double beyond() {
        return 8;
    }

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        gc.save();
        gc.translate(-left(), -Math.round(offset()));
        double end = w + left();
        if (studio) {
            studio(gc);
        }
        kubo(gc, end);
        double y = 2 * TOP + 8;
        double from = TOP + 17;
        for (Group group : groups) {
            if (!group.name().isEmpty()) {
                heading(gc, group.name(), group.colour(), "", SIGN, end, y + GROUP / 2 - 2);
                y += GROUP;
            }
            for (Way way : group.ways()) {
                double middle = y + ROW / 2;
                FineSigns.hook(gc, RAIL, from, middle, SIGN - 6, MapSigns.faded(MapSigns.ALERT, 0.55), 1.3);
                MapSigns.arrow(gc, SIGN - 2, middle, 1, MapSigns.faded(MapSigns.ALERT, 0.7));
                from = middle - 8;
                way(gc, way, group.colour(), middle, end);
                y += ROW;
            }
        }
        gc.restore();
    }

    /** What is left out at the left. */
    private double left() {
        return studio ? 0 : RAIL - 20;
    }

    /** What is under the pointer is told where it is drawn, and the drawing is moved: so is what is hit. */
    private boolean on(double x, double y, double wide, double tall, Runnable act) {
        return hit(x - left(), y - Math.round(offset()), wide, tall, act);
    }

    private void way(GraphicsContext gc, Way way, Color colour, double y, double end) {
        boolean hot = on(SIGN - 4, y - ROW / 2 + 1, end - SIGN + 4, ROW - 2, () -> {
            last = way;
            way.act().run();
            paint();
        });
        if (hot) {
            gc.setFill(HOVER);
            gc.fillRoundRect(SIGN - 4, y - ROW / 2 + 1, end - SIGN + 4, ROW - 2, 6, 6);
        }
        FineSigns.box(gc, SIGN + 4, Math.round(y - 14), 32, 28, colour, hot ? 0.25 : 0.1, MapSigns.faded(colour, hot ? 1 : 0.75), 1.2);
        sign(gc, way.sign(), SIGN + 20, Math.round(y), hot ? Color.WHITE : colour);
        write(gc, way.name(), WORDS, y - 8, hot ? Color.WHITE : TEXT, FineSigns.HEAD);
        write(gc, way.said(), WORDS, y + 9, MUTED, FineSigns.SAID);
        boolean did = way == last && way.done() != null;
        String verb = did ? way.done() : way.verb();
        double wide = writeTo(gc, verb, end - 8, y, did ? MapSigns.GREEN : hot ? MapSigns.CYAN : MapSigns.DIM, FineSigns.LINE);
        if (!did) {
            line(gc, end - 8 - wide, y + 9, end - 8, y + 9, hot ? MapSigns.CYAN : FineSigns.UNDER);
        }
    }

    private static void sign(GraphicsContext gc, Sign sign, double x, double y, Color colour) {
        gc.setFill(colour);
        switch (sign) {
            case REDDIT -> write(gc, "r/", x - width("r/", FineSigns.HEAD) / 2, y, colour, FineSigns.HEAD);
            case PLAY -> gc.fillPolygon(new double[]{x - 4, x - 4, x + 6}, new double[]{y - 6, y + 6, y}, 3);
            case STAR -> star(gc, x, y, 7.5);
            case HEART -> {
                gc.fillOval(x - 6, y - 5, 6.4, 6.4);
                gc.fillOval(x - 0.4, y - 5, 6.4, 6.4);
                gc.fillPolygon(new double[]{x - 5.6, x + 5.6, x}, new double[]{y - 0.2, y - 0.2, y + 6.5}, 3);
            }
            default -> Glyph.drawThin(gc, switch (sign) {
                case MAIL -> Glyph.Kind.MAIL;
                case BUG -> Glyph.Kind.WRENCH;
                case LINK -> Glyph.Kind.LINK;
                case BOOK -> Glyph.Kind.FILE;
                default -> Glyph.Kind.CLOCK;
            }, x - 7, y - 7, 14, colour);
        }
    }

    private static void star(GraphicsContext gc, double x, double y, double r) {
        double[] xs = new double[10];
        double[] ys = new double[10];
        for (int i = 0; i < 10; i++) {
            double its = i % 2 == 0 ? r : r * 0.42;
            double angle = -Math.PI / 2 + i * Math.PI / 5;
            xs[i] = x + its * Math.cos(angle);
            ys[i] = y + its * Math.sin(angle);
        }
        gc.fillPolygon(xs, ys, 10);
    }

    /** What it makes: Kubo, and the line from the studio to it. */
    private void kubo(GraphicsContext gc, double end) {
        double left = RAIL - 20;
        if (studio) {
            double from = 82 + width("GEMMIE/", GemmieMark.font(26)) + 14;
            FineSigns.cable(gc, Strand.line(from, TOP, left - 8, TOP), MapSigns.faded(MapSigns.ALERT, 0.8), 1.6);
            MapSigns.arrow(gc, left - 3, TOP, 1, MapSigns.ALERT);
        }
        gc.setFill(MapSigns.ALERT);
        gc.fillRect(left, TOP - 15, 40, 30);
        Font mark = FineSigns.WHO;
        write(gc, "K_", left + 20 - width("K_", mark) / 2, TOP, WELL, mark);
        write(gc, version, left + 54, TOP - 8, TEXT, FineSigns.WHO);
        String site = Gemmie.shown(Gemmie.KUBO_SITE);
        double wide = width(site, FineSigns.SAID);
        boolean hot = on(left + 50, TOP, wide + 8, 20, () -> Gemmie.open(Gemmie.KUBO_SITE));
        write(gc, site, left + 54, TOP + 10, hot ? Color.WHITE : MapSigns.CYAN, FineSigns.SAID);
    }

    private void studio(GraphicsContext gc) {
        double top = TOP - SQUARE / 2;
        gc.setFill(GemmieMark.GROUND);
        gc.fillRect(4, top, SQUARE, SQUARE);
        gc.setStroke(GemmieMark.EDGE);
        gc.setLineWidth(1.6);
        gc.strokeRect(4.5, top + 0.5, SQUARE - 1, SQUARE - 1);
        Font large = GemmieMark.font(26);
        double g = width("G/", large);
        double x = 4 + (SQUARE - g) / 2;
        x += write(gc, "G", x, TOP, GemmieMark.INK, large);
        write(gc, "/", x, TOP, GemmieMark.SLASH, large);
        double name = 82;
        name += write(gc, "GEMMIE", name, TOP, GemmieMark.INK, large);
        write(gc, "/", name, TOP, GemmieMark.SLASH, large);
        double y = 2 * TOP + 20;
        for (String line : wrapped(t("The studio is me."), Font.font("Consolas", FontWeight.NORMAL, 13.5), STUDIO - 30, 2)) {
            write(gc, line, 4, y, MapSigns.DIM, Font.font("Consolas", FontWeight.NORMAL, 13.5));
            y += 18;
        }
        y += 12;
        y = fact(gc, Glyph.Kind.WRENCH, t("studio"), List.of(t("digital architecture studio")), false, y);
        y = fact(gc, Glyph.Kind.USER, t("run by"), List.of(t("one developer, in Kigali")), false, y);
        y = fact(gc, Glyph.Kind.TERMINAL, t("builds"), List.of(t("web and mobile apps, APIs, Linux servers, AI").split(", ")), true, y);
        y = fact(gc, Glyph.Kind.BOX, Words.context("studio", "made"), List.of("Kubo"), false, y);
        fact(gc, Glyph.Kind.CLOCK, t("answers"), List.of(t("within 24 hours")), false, y);
    }

    private static double fact(GraphicsContext gc, Glyph.Kind sign, String key, List<String> said, boolean chips, double y) {
        FineSigns.sign(gc, 4, y + 14, 28, 26, sign, FineSigns.VIOLET, true);
        write(gc, key, 46, y + 6, MUTED, FineSigns.SAID);
        if (!chips) {
            write(gc, said.get(0), 46, y + 23, TEXT, FineSigns.PLAIN);
            return y + 46;
        }
        double x = 46;
        double line = y + 26;
        for (String one : said) {
            double wide = FineSigns.chip(one);
            if (x + wide > STUDIO - 20 && x > 46) {
                x = 46;
                line += 26;
            }
            FineSigns.chip(gc, x, line, wide, 21, one, MapSigns.CYAN, false);
            x += wide + 8;
        }
        return line + 22;
    }

    /** How tall the studio's side is, so nothing stands on it. */
    static double studioTall() {
        return 2 * TOP + 290;
    }
}
