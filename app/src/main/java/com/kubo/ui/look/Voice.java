package com.kubo.ui.look;

import com.kubo.ui.ClickMap;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.look.Saying.Mood;
import com.kubo.ui.look.Style.Frame;
import javafx.geometry.Rectangle2D;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

import java.util.List;

/**
 * Where a picture says something, and how: each has a voice of its own.
 *
 * @param x     the room it has, with {@code y}, {@code wide} and {@code tall}
 * @param fromX who says it, where there is someone, and {@code fromY}
 */
record Voice(Kind kind, double x, double y, double wide, double tall, double fromX, double fromY) {

    enum Kind {
        /** Typed there, from the left. */
        TYPED,
        /** Typed in the middle. */
        CENTRED,
        /** On a strip of glass, at the foot of the room. */
        STRIP,
        /** In a bubble over the head of someone. */
        BUBBLE,
        /** In a terminal. */
        PROMPT,
        /** In the box of an old game. */
        DIALOG,
        /** On the lit panel of a house. */
        PANEL,
        /** In a notification, at the top of the room. */
        BANNER,
        /** On a slip of paper that comes out from the left. */
        SLIP
    }

    private static final Color LAMP = Color.web("#ffcf7d");

    static Voice of(Kind kind, double x, double y, double wide, double tall) {
        return new Voice(kind, x, y, wide, tall, 0, 0);
    }

    /**
     * What is said now.
     *
     * @param letters how many of its letters are typed
     * @param since   how long it has been said, in seconds
     * @param pointed whether the pointer is on it
     */
    record Now(Saying its, int letters, double since, boolean pointed) {

        boolean typed() {
            return letters > its.words().length() + its.more().length();
        }
    }

    /** What is left to be typed, line after line. */
    private static final class Typing {
        private int left;

        Typing(int letters) {
            left = letters;
        }

        String of(String line) {
            String its = line.substring(0, Math.max(0, Math.min(line.length(), left)));
            // The space the line was broken at counts too.
            left -= line.length() + 1;
            return its;
        }
    }

    /** Its lines, as they go into a room this wide. */
    private record Lines(List<String> words, List<String> more, Font font, Font small, double line, double under) {

        /** The last ones that were worked out: they are asked for with every letter that comes. */
        private static List<Object> asked = List.of();
        private static Lines last;

        static Lines of(Saying its, Style style, double room, int most) {
            List<Object> now = List.of(its.words(), its.more(), style.letters(), room, most);
            if (!now.equals(asked)) {
                Font font = style.plain(14.5);
                Font small = style.plain(11);
                last = new Lines(broken(its.words(), font, room, most), its.more().isEmpty() ? List.of() : broken(its.more(), small, room, 2), font, small,
                        style.line(14.5) + 2, style.line(11) + 2);
                asked = now;
            }
            return last;
        }

        /** Its lines are as long as each other: no word is left alone on the last one. */
        private static List<String> broken(String words, Font font, double room, int most) {
            List<String> lines = ClickMap.wrapped(words, font, room, most, " ");
            double least = lines.size() < 2 ? room : room * 0.4;
            double enough = room;
            while (enough - least > 4) {
                double half = (least + enough) / 2;
                List<String> its = ClickMap.wrapped(words, font, half, most, " ");
                if (its.size() == lines.size() && String.join(" ", its).equals(words)) {
                    enough = half;
                    lines = its;
                } else {
                    least = half;
                }
            }
            return lines;
        }

        double wide() {
            return Math.max(words.stream().mapToDouble(one -> Flow.width(one, font)).max().orElse(0), more.stream().mapToDouble(one -> Flow.width(one, small)).max().orElse(0));
        }

        double tall() {
            return words.size() * line + (more.isEmpty() ? 0 : 3 + more.size() * under);
        }
    }

    /** Draws it, and gives back where it is. */
    Rectangle2D draw(Brush gc, Style style, Now now) {
        return switch (kind) {
            case TYPED, CENTRED -> typed(gc, style, now);
            case STRIP -> strip(gc, style, now);
            case BUBBLE -> bubble(gc, style, now);
            case PROMPT -> prompt(gc, style, now);
            case DIALOG, PANEL -> box(gc, style, now);
            case BANNER -> banner(gc, style, now);
            case SLIP -> slip(gc, style, now);
        };
    }

    private static Color colour(Style style, Mood mood) {
        return mood.presses() ? mood.ink(style) : style.text();
    }

    /**
     * Its lines from there on.
     *
     * @param middle whether each stands in the middle of the room, which is {@code room} wide
     * @param rim    a dark line around the letters, for a picture that is not calm behind them; null for none
     */
    private static void lines(Brush gc, Lines its, Now now, double x, double y, double room, boolean middle, Color words, Color more, Color rim, Color cursor) {
        Typing typing = new Typing(now.letters());
        double top = y + its.line() / 2;
        double endX = middle ? x + room / 2 : x;
        double endY = top;
        double tall = its.font().getSize();
        for (int i = 0; i < its.words().size(); i++) {
            String said = typing.of(its.words().get(i));
            double left = middle ? x + (room - Flow.width(its.words().get(i), its.font())) / 2 : x;
            write(gc, said, left, top, words, its.font(), rim);
            if (!said.isEmpty()) {
                endX = left + Flow.width(said, its.font());
                endY = top;
                if (now.pointed()) {
                    gc.setFill(words.deriveColor(0, 1, 1, 0.75));
                    gc.fillRect(left, Math.round(top + its.line() / 2 - 2), Flow.width(said, its.font()), 1);
                }
            }
            top += its.line();
        }
        top += 3 - its.line() / 2 + its.under() / 2;
        for (String line : its.more()) {
            String said = typing.of(line);
            double left = middle ? x + (room - Flow.width(line, its.small())) / 2 : x;
            write(gc, said, left, top, more, its.small(), rim);
            if (!said.isEmpty()) {
                endX = left + Flow.width(said, its.small());
                endY = top;
                tall = its.small().getSize();
            }
            top += its.under();
        }
        if (!now.typed()) {
            gc.setFill(cursor);
            gc.fillRect(Math.round(endX + 3), Math.round(endY - tall * 0.42), Math.max(5, Math.round(tall * 0.45)), Math.round(tall * 0.84));
        }
    }

    private static void write(Brush gc, String words, double x, double y, Color colour, Font font, Color rim) {
        if (words.isEmpty()) {
            return;
        }
        if (rim != null) {
            for (int i = -1; i <= 1; i++) {
                for (int j = -1; j <= 1; j++) {
                    if (i != 0 || j != 0) {
                        FineSigns.text(gc, words, x + 2 * i, y + 2 * j, rim, font);
                    }
                }
            }
        }
        FineSigns.text(gc, words, x, y, colour, font);
    }

    private Rectangle2D typed(Brush gc, Style style, Now now) {
        Saying its = now.its();
        boolean middle = kind == Kind.CENTRED;
        double lead = its.mood() == Mood.CALM ? 0 : 18;
        Lines lines = Lines.of(its, style, wide - lead, 3);
        double all = lines.wide() + lead;
        double left = Math.round(middle ? x + (wide - all) / 2 : x);
        if (lead > 0) {
            Dress.mark(gc, style, left + 4, y + lines.line() / 2, its.mood().ink(style));
        }
        lines(gc, lines, now, left + lead, y, lines.wide(), middle && lead == 0, colour(style, its.mood()), style.soft(), style.frame() == Frame.DOTS ? style.ground() : null,
                its.mood().ink(style));
        return new Rectangle2D(left, y, all, lines.tall());
    }

    private Rectangle2D strip(Brush gc, Style style, Now now) {
        Lines lines = Lines.of(now.its(), style, wide - 58, 3);
        double all = lines.wide() + 50;
        double high = lines.tall() + 22;
        double left = Math.round(x + (wide - all) / 2);
        double top = Math.round(y + tall - high);
        Dress.pane(gc, style, style.bar().deriveColor(0, 1, 1, 0.80), left, top, all, high);
        Dress.mark(gc, style, left + 18, top + 11 + lines.line() / 2, now.its().mood().ink(style));
        lines(gc, lines, now, left + 32, top + 11, lines.wide(), false, colour(style, now.its().mood()), style.soft(), null, now.its().mood().ink(style));
        return new Rectangle2D(left, top, all, high);
    }

    /** Dark while it is only a thought, white once there is something to say. */
    private Rectangle2D bubble(Brush gc, Style style, Now now) {
        Mood mood = now.its().mood();
        boolean thinks = mood == Mood.CALM;
        Lines lines = Lines.of(now.its(), style, Math.min(330, wide) - 36, 3);
        double all = Math.max(84, lines.wide() + 32);
        double high = lines.tall() + 20;
        double foot = y + tall;
        double left = Math.round(Math.max(x, Math.min(x + wide - all, fromX - all * 0.45)));
        double top = Math.round(Math.max(y, foot - high));
        foot = top + high;
        Style on = thinks ? style : style.turned();
        Color paper = thinks ? style.pane() : style.frame() == Frame.SNOW ? Color.web("#f7faff") : style.text();
        Color edge = thinks ? style.edge() : mood.presses() ? mood.ink(style) : paper;
        double tail = Math.max(left + 22, Math.min(left + all - 30, fromX - 6));
        if (thinks) {
            for (int i = 0; i < 3; i++) {
                double at = (i + 0.7) / 3.2;
                double r = 6.5 - i * 1.9;
                double cx = tail + (fromX - tail) * at;
                double cy = foot + (fromY - foot) * at;
                gc.setFill(paper);
                gc.fillOval(cx - r, cy - r, 2 * r, 2 * r);
                gc.setStroke(edge);
                gc.setLineWidth(style.frame() == Frame.STICKER ? 2 : 1);
                gc.strokeOval(cx - r, cy - r, 2 * r, 2 * r);
            }
        }
        gc.setFill(paper);
        gc.fillRect(left, top, all, high);
        gc.setStroke(edge);
        gc.setLineWidth(style.frame() == Frame.STICKER || !thinks ? 2 : 1);
        double half = gc.getLineWidth() / 2;
        gc.strokeRect(left + half, top + half, all - 2 * half, high - 2 * half);
        if (!thinks) {
            // The tail, over the line of the bubble.
            double tip = Math.min(fromY, foot + 34);
            double tipX = tail + 8 + (fromX - tail - 8) * Math.min(1, (tip - foot) / Math.max(1, fromY - foot));
            gc.setFill(edge);
            gc.fillPolygon(new double[]{tail - 2, tail + 18, tipX}, new double[]{foot - 1, foot - 1, tip + 2}, 3);
            gc.setFill(paper);
            gc.fillPolygon(new double[]{tail + 1, tail + 15, tipX}, new double[]{foot - 2.5, foot - 2.5, tip - 3}, 3);
        }
        lines(gc, lines, now, left + 16, top + 10, lines.wide(), false, thinks ? style.text() : mood.presses() ? mood == Mood.FIX ? on.fix() : on.look() : on.text(), on.soft(), null,
                thinks ? style.text() : on.text());
        return new Rectangle2D(left, top, all, high);
    }

    private Rectangle2D prompt(Brush gc, Style style, Now now) {
        Lines lines = Lines.of(now.its(), style, wide - 20, 2);
        Color ink = now.its().mood().ink(style);
        FineSigns.text(gc, ">", x, y + lines.line() / 2, ink, lines.font());
        lines(gc, lines, now, x + 2 * Flow.width(">", lines.font()), y, lines.wide(), false, colour(style, now.its().mood()), style.quiet(), null, ink);
        return new Rectangle2D(x, y, lines.wide() + 20, lines.tall());
    }

    /** Cut out of the black paper, so that it is read on the red one too. */
    private Rectangle2D slip(Brush gc, Style style, Now now) {
        Mood mood = now.its().mood();
        double lead = mood == Mood.CALM ? 0 : 18;
        Lines lines = Lines.of(now.its(), style, wide - lead - 40, 3);
        double high = lines.tall() + 20;
        double open = 1 - Math.pow(1 - Math.min(1, now.since() / 0.35), 3);
        double all = Math.round(48 + (lines.wide() + lead - 8) * open);
        double left = Math.round(x);
        double top = Math.round(y);
        gc.setFill(Color.gray(0, 0.40));
        Dress.fill(gc, style, left + 3, top + 5, all, high);
        gc.setFill(Dress.glass(style));
        Dress.fill(gc, style, left, top, all, high);
        Dress.knife(gc, left, top, all, high, now.pointed() ? style.text() : style.edge(), mood.presses() ? mood.ink(style) : style.accent(), now.pointed() ? 3 : 0);
        if (lead > 0) {
            Dress.mark(gc, style, left + 18, top + 10 + lines.line() / 2, mood.ink(style));
        }
        lines(gc, lines, now, left + 14 + lead, top + 10, lines.wide(), false, style.text(), style.soft(), null, style.text());
        return new Rectangle2D(left, top, all, high);
    }

    /** Next to the logo of Kubo, whose cursor says how things are. All of it is there at once. */
    private Rectangle2D banner(Brush gc, Style style, Now now) {
        double icon = 38;
        double most = Math.min(wide, 380);
        Lines lines = Lines.of(now.its(), style, most - icon - 40, 3);
        double all = Math.max(Math.min(most, 268), lines.wide() + icon + 40);
        double high = Math.max(icon, lines.tall()) + 24;
        double left = Math.round(x + (wide - all) / 2);
        double top = Math.round(y);
        double r = 18;
        for (int i = 6; i > 0; i--) {
            gc.setFill(Color.gray(0, 0.045));
            gc.fillRoundRect(left - i, top - i + 5, all + 2 * i, high + 2 * i, 2 * (r + i), 2 * (r + i));
        }
        gc.setFill(style.bar().deriveColor(0, 1, 1, 0.74));
        gc.fillRoundRect(left, top, all, high, 2 * r, 2 * r);
        gc.setStroke(Color.gray(1, now.pointed() ? 0.42 : 0.17));
        gc.setLineWidth(1);
        gc.strokeRoundRect(left + 0.5, top + 0.5, all - 1, high - 1, 2 * r - 1, 2 * r - 1);
        double iconX = left + 12;
        double iconY = Math.round(top + (high - icon) / 2);
        gc.setFill(Dress.ice(Color.web("#33333a"), Color.web("#121216")));
        gc.fillRoundRect(iconX, iconY, icon, icon, icon * 0.46, icon * 0.46);
        double k = icon * 0.58 / Mark.WIDE;
        Mark.At at = new Mark.At(iconX + icon * 0.21, iconY + icon / 2 + Mark.TALL * k / 2, k);
        Mark.letter(gc, at, Color.WHITE);
        Mark.cursor(gc, at, now.its().mood().ink(style));
        Now whole = new Now(now.its(), Integer.MAX_VALUE, now.since(), now.pointed());
        lines(gc, lines, whole, iconX + icon + 12, top + (high - lines.tall()) / 2, lines.wide(), false, style.text(), style.soft(), null, style.text());
        return new Rectangle2D(left, top, all, high);
    }

    private Rectangle2D box(Brush gc, Style style, Now now) {
        boolean panel = kind == Kind.PANEL;
        Mood mood = now.its().mood();
        double pad = panel ? 12 : 18;
        Lines lines = Lines.of(now.its(), style, wide - 2 * pad - 6, panel ? 3 : 2);
        double high = Math.max(panel ? 0 : 62, lines.tall() + 2 * pad - 6);
        // It opens in a few steps, as they did.
        double open = Math.min(1, Math.ceil(now.since() / 0.05 + 1) / 4);
        double top = Math.round(panel ? y : y + tall - high);
        double now0 = Math.max(4 * Dress.DOT, Math.round(high * open / Dress.DOT) * Dress.DOT);
        double from = Math.round(top + (high - now0) / 2);
        Dress.pane(gc, style.edged(mood.presses() ? mood.ink(style) : panel ? style.edge() : style.text()), style.bar().deriveColor(0, 1, 1, 0.96), x, from, wide, now0);
        if (open >= 1) {
            Color words = mood.presses() ? mood.ink(style) : panel ? LAMP : style.text();
            lines(gc, lines, now, x + pad, top + (high - lines.tall()) / 2, lines.wide(), false, words, style.soft(), null, words);
            if (!panel && now.typed() && now.since() % 1.1 < 0.7) {
                // There is more behind it.
                double d = Dress.DOT;
                double right = x + wide - 7 * d;
                double foot = top + high - 5 * d;
                gc.setFill(words);
                gc.fillRect(right - 2 * d, foot, 5 * d, d);
                gc.fillRect(right - d, foot + d, 3 * d, d);
                gc.fillRect(right, foot + 2 * d, d, d);
            }
        }
        return new Rectangle2D(x, top, wide, high);
    }
}
