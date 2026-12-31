package com.kubo.ui.home;

import com.kubo.health.Finding.Severity;
import com.kubo.i18n.Words;
import com.kubo.ui.ClickMap;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.hardware.MachineArt;
import com.kubo.ui.look.Brush;
import com.kubo.ui.look.Dress;
import com.kubo.ui.look.Signs;
import com.kubo.ui.look.Style;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

import java.util.List;

import static com.kubo.i18n.Words.t;

/** The two panes at the left of the home: the machine as its figures give it, and what there is to do on it. */
final class Cards {

    /** Gives back whether the pointer is there. */
    interface Hands {
        boolean on(Runnable act, double x, double y, double wide, double tall);
    }

    /** What a click does. */
    interface Acts {
        void open(String key);

        void pick(Health.Line line);

        void checkAgain();
    }

    static final double PAD = 16;
    /** From the middle of a figure to the next where one stands beside another. */
    private static final double RING = 44;

    private Cards() {
    }

    // The machine

    static void machine(Brush gc, HomePlan.Area at, Machine its, Style style, double lit, double time) {
        Dress.noticed(gc, style, at.x(), at.y(), at.wide(), at.tall(), lit);
        Font head = style.bold(14);
        Font small = style.plain(10.5);
        double left = at.x() + PAD;
        double end = at.right() - PAD;
        double y = at.y() + 21;
        if (its.shape() != null) {
            gc.save();
            gc.translate(end - 25, at.y() + 31);
            gc.scale(0.62, 0.62);
            MachineArt.draw(gc, its.shape(), 0, 0, style.soft());
            gc.restore();
            end -= 60;
        }
        for (double size = 13.5; size > 10 && Flow.width(its.name(), head) > end - left; size -= 0.5) {
            head = style.bold(size);
        }
        FineSigns.text(gc, Flow.fit(its.name(), head, end - left), left, y, style.text(), head);
        y += 17;
        for (String fact : its.facts()) {
            FineSigns.text(gc, Flow.fit(fact, small, end - left), left, y, style.quiet(), small);
            y += style.line(10.5);
        }
        figures(gc, at, its, style, time);
    }

    /** Side by side, as the hours of a forecast: what fills up, then what comes in and goes out. */
    private static void figures(Brush gc, HomePlan.Area at, Machine its, Style style, double time) {
        double left = at.x() + PAD;
        double right = at.right() - PAD;
        double y = at.bottom() - 48;
        double foot = at.bottom() - 16;
        Font small = style.plain(10.5);
        if (its.gauges().isEmpty()) {
            for (int i = 0; i < 3; i++) {
                Dress.ring(gc, style, left + 22 + i * 68, y, -1, style.ink(), time);
            }
            return;
        }
        String network = t("network");
        double all = its.gauges().stream().mapToDouble(one -> Math.max(RING, Flow.width(one.name(), small))).sum();
        double traffic = 0;
        double gap = 0;
        Font said = small;
        for (double size : new double[]{11.5, 10.5}) {
            said = style.plain(size);
            traffic = its.down().isEmpty() ? 0 : Math.max(Flow.width(network, small), 13 + Math.max(Flow.width(its.down(), said), Flow.width(its.up(), said)));
            gap = (right - left - all - traffic) / Math.max(1, its.gauges().size() - (traffic == 0 ? 1 : 0));
            if (gap >= 11) {
                break;
            }
        }
        double x = left;
        for (Machine.Gauge one : its.gauges()) {
            double wide = Math.max(RING, Flow.width(one.name(), small));
            double middle = x + wide / 2;
            double figure = Dress.ring(gc, style, middle, y, one.share(), style.tint(one.share()), time);
            if (one.share() >= 0) {
                String much = String.valueOf(Math.round(one.share() * 100));
                FineSigns.text(gc, much, middle - Flow.width(much, style.bold(13)) / 2, figure, style.text(), style.bold(13));
            }
            FineSigns.text(gc, one.name(), middle - Flow.width(one.name(), small) / 2, foot, style.quiet(), small);
            x += wide + gap;
        }
        if (traffic > 0) {
            double from = right - traffic;
            arrow(gc, from, y - 9, true, style.ink());
            FineSigns.text(gc, its.down(), from + 13, y - 9, style.text(), said);
            arrow(gc, from, y + 9, false, style.quiet());
            FineSigns.text(gc, its.up(), from + 13, y + 9, style.text(), said);
            FineSigns.text(gc, network, from, foot, style.quiet(), small);
        }
    }

    /** What comes in points down, what goes out points up. The letters of some looks have none. */
    static void arrow(Brush gc, double left, double y, boolean down, Color colour) {
        gc.setFill(colour);
        double x = Math.round(left);
        double top = Math.round(y - 4);
        for (int i = 0; i < 4; i++) {
            gc.fillRect(x + i, top + (down ? 4 + i : 3 - i), 7 - 2 * i, 1);
        }
        gc.fillRect(x + 3, top, 1, 8);
    }

    // What there is to do

    /** How many of its lines the pane of what there is to do holds, whole. */
    static int held(HomePlan.Area at, Health its, Style style) {
        double room = at.tall() - HEAD - FOOT;
        int many = 0;
        for (Said one : lines(its, style, at.wide() - 2 * PAD - MARK)) {
            room -= one.tall(style);
            if (room < -4) {
                break;
            }
            many++;
        }
        return many;
    }

    private static final double HEAD = 50;
    private static final double FOOT = 28;
    static final double MARK = 17;

    /** What a line says, broken where the pane ends. */
    record Said(List<String> words, double size) {

        double line(Style style) {
            return style.line(size + 0.5);
        }

        double tall(Style style) {
            return words.size() * line(style) + 9;
        }
    }

    /** All in smaller letters when one of them does not hold in two lines of the usual ones; over more lines when it still does not. */
    static List<Said> lines(Health its, Style style, double room) {
        List<Said> all = List.of();
        for (double[] way : new double[][]{{11.5, 2}, {10.5, 2}, {10.5, 4}}) {
            all = its.lines().stream().map(one -> new Said(ClickMap.wrapped(one.words(), style.plain(way[0]), room, (int) way[1], " "), way[0])).toList();
            if (all.stream().noneMatch(one -> one.words().get(one.words().size() - 1).endsWith("\u2026"))) {
                break;
            }
        }
        return all;
    }

    static void todo(Brush gc, HomePlan.Area at, Health its, Style style, double lit, Hands hands, Acts acts, double time) {
        Dress.noticed(gc, style, at.x(), at.y(), at.wide(), at.tall(), lit);
        double left = at.x() + PAD;
        double right = at.right() - PAD;
        int many = its.fix() + its.look();
        boolean waits = its.checking() && many == 0;
        Color tone = its.fix() > 0 ? style.fix() : its.look() > 0 ? style.look() : its.fine() ? style.good() : style.quiet();
        double y = at.y() + 26;
        if (waits) {
            Dress.running(gc, style, left + 13, y, 9, style.ink(), time);
        } else {
            gc.save();
            gc.translate(left, y - 14);
            Signs.page(gc, style.inked(tone), "todo", 28, true, 1);
            gc.restore();
        }
        String title = many > 0 ? t("to do") : waits ? t("checking") : its.fine() ? t("all good") : Words.context("home", "health");
        FineSigns.text(gc, title, left + 39, y, style.text(), style.named(14, true));
        if (many > 0) {
            Font large = style.named(24, true);
            String count = String.valueOf(many);
            FineSigns.text(gc, count, right - Flow.width(count, large), y, tone, large);
        }
        double top = at.y() + HEAD;
        List<Said> all = lines(its, style, right - left - MARK);
        int held = held(at, its, style);
        for (int i = 0; i < held; i++) {
            top += line(gc, its.lines().get(i), all.get(i), left, right, top, true, style, hands, acts);
        }
        foot(gc, its, held, left, right, at.bottom() - 15, style, hands, acts);
    }

    /** One thing there is to do, under a thin line when it is {@code ruled}. Gives back how tall it is. */
    static double line(Brush gc, Health.Line its, Said said, double left, double right, double top, boolean ruled, Style style, Hands hands, Acts acts) {
        double tall = said.tall(style);
        if (ruled) {
            rule(gc, style, left, right, top);
        }
        boolean hot = its.finding() != null && hands.on(() -> acts.pick(its), left - 8, top, right - left + 16, tall);
        if (hot) {
            Dress.behind(gc, style, left - 8, top + 1, right - left + 16, tall - 1, 1);
        }
        double y = top + 4.5 + said.line(style) / 2;
        Dress.mark(gc, style, left + 4, y, HomeArt.of(style, its.severity()));
        for (String one : said.words()) {
            FineSigns.text(gc, one, left + MARK, y, its.severity() == Severity.FINE || its.severity() == Severity.UNSEEN ? style.soft() : style.text(), style.plain(said.size()));
            y += said.line(style);
        }
        return tall;
    }

    static void rule(Brush gc, Style style, double left, double right, double y) {
        gc.setFill(style.text().deriveColor(0, 1, 1, 0.13));
        gc.fillRect(left, Math.round(y), right - left, 1);
    }

    /** How many more there are, and when all of it was looked at: a click there looks again. */
    private static void foot(Brush gc, Health its, int held, double left, double right, double y, Style style, Hands hands, Acts acts) {
        Font small = style.plain(10.5);
        if (its.lines().size() > held) {
            FineSigns.text(gc, t("and {0} more", its.lines().size() - held), left, y, style.soft(), small);
        }
        if (its.checking()) {
            String now = t("checking…");
            if (its.fix() + its.look() > 0) {
                FineSigns.text(gc, now, right - Flow.width(now, small), y, style.quiet(), small);
            }
            return;
        }
        double from = right - 15 - Math.max(Flow.width(its.when(), small), Flow.width(t("check again"), small));
        boolean hot = hands.on(acts::checkAgain, from - 6, y - 11, right - from + 10, 22);
        String words = hot ? t("check again") : its.when();
        Color colour = hot ? style.text() : style.quiet();
        FineSigns.text(gc, words, right - 16 - Flow.width(words, small), y, colour, small);
        Glyph.drawThin(gc, Glyph.Kind.RESTART, Math.round(right - 11), Math.round(y - 6), 11, colour);
    }
}
