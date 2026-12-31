package com.kubo.ui.look;

import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import javafx.geometry.Rectangle2D;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** A shell at work: it types what Kubo is asked, and answers with what was read of the machine. */
final class ShellDrop implements Backdrop {

    private static final String[] LOGO = {
            "##...##.........", "##..##..........", "##.##...........", "####............", "###.............", "####............", "##.##...........",
            "##..##..#######.", "##...##.#######."};
    private static final int COLUMNS = 54;
    /** Where what stands beside the logo begins. */
    private static final int BESIDE = 21;
    private static final double KEY = 0.13;
    private static final double SECOND = 15;
    private static final double AGAIN = 30;

    /** One line of what it answers: what stands at its head, how full that is, and what is said of it. */
    private record Line(String head, double share, String said) {
    }

    private final Supplier<Facts> facts;

    ShellDrop(Supplier<Facts> facts) {
        this.facts = facts;
    }

    @Override
    public void still(Brush gc, Ground ground) {
        Color night = Color.web("#0a0c0d").interpolate(ground.ink(), 0.035);
        gc.setFill(night);
        gc.fillRect(0, 0, ground.w(), ground.h());
        Light.round(gc, ground.x(), 0, ground.w() * 0.55, ground.ink(), 0.12);
        Light.round(gc, ground.w() * 0.9, ground.h(), ground.w() * 0.45, ground.ink(), 0.07);
        Light.grain(gc, ground);
    }

    @Override
    public double pace() {
        return 10;
    }

    @Override
    public Rectangle2D where(Ground ground) {
        return new Rectangle2D(ground.x(), ground.y(), ground.wide(), ground.tall());
    }

    /** Where its lines go. The last two are for what the server says. */
    private record Sheet(Font font, double cell, double line, double left, double top, int rows) {

        static Sheet of(Ground ground, Facts its) {
            double size = Math.min(18, ground.wide() * 0.94 / COLUMNS / 0.55);
            Font font = Letters.CODE.plain(size);
            double cell = Flow.width("MMMMMMMMMM", font) / 10;
            double line = Math.round(size * 1.42);
            int rows = 2 + Math.max(first(its).size(), (int) Math.ceil(LOGO.length * cell / line)) + 2 + its.takers().size() + 2 + 2;
            return new Sheet(font, cell, line, Math.round(ground.cx() - COLUMNS * cell / 2), Math.round(ground.cy() - rows * line / 2), rows);
        }
    }

    @Override
    public void far(Brush gc, Ground ground) {
        still(gc, ground);
    }

    @Override
    public Voice voice(Ground ground) {
        Sheet sheet = Sheet.of(ground, facts.get());
        double y = sheet.top() + (sheet.rows() - 1.6) * sheet.line();
        return Voice.of(Voice.Kind.PROMPT, sheet.left(), y, COLUMNS * sheet.cell(), 2 * sheet.line());
    }

    @Override
    public void live(Brush gc, Ground ground, double time) {
        Facts its = facts.get();
        List<Line> first = first(its);
        Sheet sheet = Sheet.of(ground, its);
        Font font = sheet.font();
        double cell = sheet.cell();
        double line = sheet.line();
        double left = sheet.left();
        double y = sheet.top() + line / 2;
        double at = ground.small() ? SECOND - 1 : time % (AGAIN + 2);
        if (at > AGAIN) {
            prompt(gc, left, y, cell, line, "", ground.ink(), font, time);
            return;
        }
        y = typed(gc, left, y, cell, line, "kubo", at - 0.8, ground.ink(), font, time);
        double done = at - 0.8 - 5 * KEY;
        if (done < 0) {
            return;
        }
        int shown = (int) (done / 0.07);
        double dot = cell * 0.98;
        for (int row = 0; row < LOGO.length && row < shown * 2; row++) {
            for (int i = 0; i < LOGO[row].length(); i++) {
                if (LOGO[row].charAt(i) == '#') {
                    gc.setFill(i > 7 ? ground.lit() : Color.web("#f4f4f6"));
                    gc.fillRect(Math.round(left + i * dot), Math.round(y - line * 0.3 + row * dot), Math.ceil(dot), Math.ceil(dot));
                }
            }
        }
        for (int i = 0; i < Math.min(first.size(), shown); i++) {
            told(gc, first.get(i), left + BESIDE * cell, y + i * line, cell, ground.ink(), font, i == 0);
        }
        y += Math.max(first.size(), Math.ceil(LOGO.length * dot / line)) * line + line * 0.6;
        if (done < Math.max(first.size(), 5) * 0.07) {
            return;
        }
        if (its.takers().isEmpty()) {
            prompt(gc, left, y, cell, line, "", ground.ink(), font, time);
            return;
        }
        y = typed(gc, left, y, cell, line, "kubo top", at - SECOND, ground.ink(), font, time);
        done = at - SECOND - 9 * KEY;
        if (done < 0) {
            return;
        }
        for (int i = 0; i < Math.min(its.takers().size(), (int) (done / 0.09)); i++) {
            Facts.Taker one = its.takers().get(i);
            text(gc, Flow.fit(one.name(), font, cell * 30), left, y, Color.web("#d5d8dc"), font);
            text(gc, one.cpu(), left + 41 * cell - Flow.width(one.cpu(), font), y, ground.ink(), font);
            text(gc, one.memory(), left + 54 * cell - Flow.width(one.memory(), font), y, Color.web("#8b9096"), font);
            y += line;
        }
        if (done > its.takers().size() * 0.09 + 0.1) {
            prompt(gc, left, y + line * 0.4, cell, line, "", ground.ink(), font, time);
        }
    }

    private static List<Line> first(Facts its) {
        List<Line> all = new ArrayList<>();
        all.add(new Line(its.name().isEmpty() ? "kubo" : its.name(), -1, ""));
        its.lines().forEach(one -> all.add(new Line(one, -1, "")));
        its.gauges().stream().filter(one -> one.share() >= 0).forEach(one -> all.add(new Line(one.name(), one.share(), one.said())));
        return all;
    }

    private static void told(Brush gc, Line one, double x, double y, double cell, Color ink, Font font, boolean title) {
        double room = (COLUMNS - BESIDE) * cell;
        if (one.share() < 0) {
            text(gc, Flow.fit(one.head(), font, room), x, y, title ? ink : Color.web("#d5d8dc"), font);
            return;
        }
        text(gc, Flow.fit(one.head(), font, 12 * cell), x, y, Color.web("#8b9096"), font);
        int full = (int) Math.round(Math.min(1, one.share()) * 12);
        double tall = Math.round(font.getSize() * 0.62);
        for (int i = 0; i < 12; i++) {
            gc.setFill(i < full ? Facts.tint(one.share(), ink) : Color.gray(1, 0.13));
            gc.fillRect(Math.round(x + (13 + i) * cell), Math.round(y - tall / 2), Math.ceil(cell) - 2, tall);
        }
        String said = Math.round(one.share() * 100) + " %";
        text(gc, said, x + 32 * cell - Flow.width(said, font), y, Color.web("#f4f4f6"), font);
    }

    private static double typed(Brush gc, double x, double y, double cell, double line, String words, double since, Color ink, Font font, double time) {
        int count = (int) Math.max(0, Math.min(words.length(), since / KEY));
        if (since > (words.length() + 1) * KEY) {
            text(gc, "$", x, y, ink, font);
            text(gc, words, x + 2 * cell, y, Color.web("#f4f4f6"), font);
        } else {
            prompt(gc, x, y, cell, line, words.substring(0, count), ink, font, since > 0 ? 0 : time);
        }
        return y + line * 1.7;
    }

    /** @param time for the cursor, which does not blink while something is typed */
    private static void prompt(Brush gc, double x, double y, double cell, double line, String words, Color ink, Font font, double time) {
        text(gc, "$", x, y, ink, font);
        text(gc, words, x + 2 * cell, y, Color.web("#f4f4f6"), font);
        if (time % 1.2 < 0.75) {
            gc.setFill(ink);
            gc.fillRect(Math.round(x + (2 + words.length()) * cell), Math.round(y - line * 0.36), Math.ceil(cell), Math.round(line * 0.72));
        }
    }

    private static void text(Brush gc, String words, double x, double y, Color ink, Font font) {
        FineSigns.text(gc, words, x, y, ink, font);
    }
}
