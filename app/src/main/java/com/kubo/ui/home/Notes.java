package com.kubo.ui.home;

import com.kubo.health.Gauge.Tone;
import com.kubo.ui.ClickMap;
import com.kubo.ui.Face;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.ProgramSign;
import com.kubo.ui.look.Brush;
import com.kubo.ui.look.Dress;
import com.kubo.ui.look.Signs;
import com.kubo.ui.look.Style;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

import java.util.List;

import static com.kubo.i18n.Words.t;

/** What a thing of the home tells beyond what is always seen of it: on a pane that comes beside it while it is pointed at. */
final class Notes {

    static final double WIDE = 276;
    private static final double PAD = 18;
    /** How many accounts, clones or programs a note names; the rest are counted. */
    private static final int MOST = 7;

    /** What a note is made of. It is asked for how tall that is before it is drawn. */
    interface Content {
        void on(Pen pen);
    }

    /** Goes down a note, line after line. Without a brush it only measures. */
    static final class Pen {
        private final Brush gc;
        private final Style style;
        private final double left;
        private final double right;
        private final Cards.Hands hands;
        private final Cards.Acts acts;
        private double y;

        private Pen(Brush gc, Style style, double x, double y, Cards.Hands hands, Cards.Acts acts) {
            this.gc = gc;
            this.style = style;
            this.left = x + PAD;
            this.right = x + WIDE - PAD;
            this.hands = hands;
            this.acts = acts;
            this.y = y + PAD - 2;
        }

        private double room() {
            return right - left;
        }

        private void gap(double more) {
            y += more;
        }

        /** Between words from that far on, in as many lines as it takes up to {@code most}. */
        private void words(String words, double from, double size, Color colour, int most) {
            Font font = style.plain(size);
            double line = style.line(size);
            for (String one : ClickMap.wrapped(words, font, room() - from, most, " ")) {
                if (gc != null) {
                    FineSigns.text(gc, one, left + from, y + line / 2, colour, font);
                }
                y += line;
            }
        }

        private void rule() {
            if (gc != null) {
                Cards.rule(gc, style, left, right, y);
            }
            y += 1;
        }

        /** A line that opens something, or nothing when its key is empty. Gives back whether the pointer is on it. */
        private boolean hot(String key, double tall) {
            boolean hot = gc != null && !key.isEmpty() && hands.on(() -> acts.open(key), left - 8, y, room() + 16, tall);
            if (hot) {
                Dress.behind(gc, style, left - 8, y, room() + 16, tall, 1);
            }
            return hot;
        }
    }

    private Notes() {
    }

    static double tall(Content its, Style style) {
        Pen pen = new Pen(null, style, 0, 0, null, null);
        its.on(pen);
        return pen.y + PAD - 2;
    }

    static void draw(Brush gc, Content its, Style style, double x, double y, Cards.Hands hands, Cards.Acts acts) {
        its.on(new Pen(gc, style, x, y, hands, acts));
    }

    // A screen

    /** What was read of what a screen shows. */
    static Content screen(Place place, String name, Sight sight, List<Info> infos) {
        return pen -> {
            Style style = pen.style;
            Font head = style.named(13, true);
            if (pen.gc != null) {
                Signs.beside(pen.gc, style, place.screen(), pen.left, pen.y + 8, style.text());
                FineSigns.text(pen.gc, Flow.fit(name, head, pen.room() - 22), pen.left + 21, pen.y + 8, style.text(), head);
            }
            pen.gap(24);
            if (sight.state() != Sight.State.KNOWN) {
                pen.words(sight.state() == Sight.State.ABSENT ? sight.count() : t("reading…"), 0, 11.5, style.quiet(), 2);
                return;
            }
            infos.forEach(one -> info(pen, one));
        };
    }

    private static void info(Pen pen, Info its) {
        Style style = pen.style;
        pen.gap(5);
        Color tone = HomeArt.of(style, its.tone(), style.text());
        boolean wrong = its.tone() == Tone.BAD || its.tone() == Tone.WARN;
        String all = its.figure().isEmpty() ? its.words() : its.figure() + " " + its.words();
        Font large = style.bold(15);
        double figure = its.figure().isEmpty() ? 0 : Flow.width(its.figure(), large) + 8;
        if (wrong && its.share() < 0) {
            if (pen.gc != null) {
                Dress.mark(pen.gc, style, pen.left + 4, pen.y + style.line(12) / 2, tone);
            }
            pen.words(all, Cards.MARK, 12, tone, 3);
        } else if (figure > 0 && figure + Flow.width(its.words(), style.plain(12)) <= pen.room()) {
            double line = style.line(15);
            if (pen.gc != null) {
                FineSigns.text(pen.gc, its.figure(), pen.left, pen.y + line / 2, tone, large);
                FineSigns.text(pen.gc, its.words(), pen.left + figure, pen.y + line / 2 + 1, style.soft(), style.plain(12));
            }
            pen.gap(line);
        } else {
            pen.words(all, 0, 12, tone == style.text() ? style.soft() : tone, 3);
        }
        if (its.share() >= 0) {
            if (pen.gc != null) {
                Dress.bar(pen.gc, style, pen.left, pen.y + 7, pen.room(), its.share(), HomeArt.of(style, its.tone(), style.ink()));
            }
            pen.gap(15);
        }
        if (!its.more().isEmpty()) {
            pen.words(its.more(), wrong && its.share() < 0 ? Cards.MARK : 0, 10.5, style.quiet(), 1);
        }
        pen.gap(its.share() >= 0 ? 8 : 3);
    }

    // The accounts

    static Content people(Sight sight) {
        return pen -> {
            trouble(pen, sight);
            List<Item> all = sight.items();
            for (Item one : all.subList(0, Math.min(MOST, all.size()))) {
                boolean hot = pen.hot(one.opens(), 26);
                if (pen.gc != null) {
                    face(pen.gc, pen.style, one.name(), pen.left, pen.y + 5, 16);
                    FineSigns.text(pen.gc, Flow.fit(one.name(), pen.style.plain(12), pen.room() - 28), pen.left + 27, pen.y + 13, hot ? pen.style.text() : pen.style.soft(), pen.style.plain(12));
                }
                pen.gap(26);
            }
            rest(pen, all.size());
        };
    }

    static Content clones(Sight sight) {
        return pen -> {
            trouble(pen, sight);
            Style style = pen.style;
            List<Item> all = sight.items();
            for (Item one : all.subList(0, Math.min(MOST - 1, all.size()))) {
                Font said = style.plain(11);
                double state = Flow.width(one.said(), said);
                double tall = 10 + style.line(12) + (one.more().isEmpty() ? 0 : style.line(10.5));
                boolean hot = pen.hot(one.opens(), tall);
                if (pen.gc != null) {
                    double y = pen.y + 5 + style.line(12) / 2;
                    FineSigns.text(pen.gc, Flow.fit(one.name(), style.plain(12), pen.room() - state - 12), pen.left, y, hot ? style.text() : style.soft(), style.plain(12));
                    FineSigns.text(pen.gc, one.said(), pen.right - state, y, one.tone() == Tone.GOOD ? one.said().equals(t("up to date")) ? style.quiet() : style.text()
                            : HomeArt.of(style, one.tone(), style.text()), said);
                    FineSigns.text(pen.gc, Flow.fit(one.more(), style.plain(10.5), pen.room()), pen.left, y + style.line(12) / 2 + style.line(10.5) / 2, style.quiet(), style.plain(10.5));
                }
                pen.gap(tall);
            }
            rest(pen, all.size() - (MOST - 1) + MOST);
        };
    }

    private static void trouble(Pen pen, Sight sight) {
        if (sight.trouble() == null) {
            return;
        }
        Color tone = HomeArt.of(pen.style, sight.trouble().tone(), pen.style.text());
        if (pen.gc != null) {
            Dress.mark(pen.gc, pen.style, pen.left + 4, pen.y + pen.style.line(12) / 2, tone);
        }
        pen.words(sight.trouble().words(), Cards.MARK, 12, tone, 2);
        pen.gap(8);
    }

    private static void rest(Pen pen, int all) {
        if (all > MOST) {
            pen.gap(5);
            pen.words(t("and {0} more", all - MOST), 0, 10.5, pen.style.quiet(), 1);
        }
    }

    /** The face of an account on its little square. */
    static void face(Brush gc, Style style, String name, double left, double top, double size) {
        Face.draw(gc, name, left, top, size, Face.Look.AWAKE, -1);
    }

    // The machine

    static Content loaded(Machine its) {
        return pen -> {
            Style style = pen.style;
            Font said = style.plain(11.5);
            for (Machine.Gauge one : its.gauges()) {
                pair(pen, one.name(), one.said(), said);
                if (pen.gc != null) {
                    Dress.bar(pen.gc, style, pen.left, pen.y + 6, pen.room(), one.share(), style.tint(one.share()));
                }
                pen.gap(18);
            }
            if (its.takers().isEmpty()) {
                return;
            }
            pen.gap(4);
            pen.rule();
            pen.gap(6);
            Font small = style.plain(10.5);
            for (Machine.Taker one : its.takers()) {
                boolean hot = pen.hot(one.opens(), 21);
                if (pen.gc != null) {
                    double y = pen.y + 10.5;
                    FineSigns.text(pen.gc, one.memory(), pen.right - Flow.width(one.memory(), small), y, style.quiet(), small);
                    FineSigns.text(pen.gc, one.cpu(), pen.right - 58 - Flow.width(one.cpu(), small), y, style.text(), small);
                    ProgramSign.draw(pen.gc, one.sign(), pen.left, y, one.opens().isEmpty() ? style.soft() : Signs.ink(style, one.opens().replaceFirst(":.*", "")));
                    FineSigns.text(pen.gc, Flow.fit(one.name(), small, pen.room() - 96 - ProgramSign.WIDE), pen.left + ProgramSign.WIDE, y, hot ? style.text() : style.soft(), small);
                }
                pen.gap(21);
            }
        };
    }

    private static void pair(Pen pen, String name, String said, Font font) {
        double line = pen.style.line(12);
        if (pen.gc != null) {
            FineSigns.text(pen.gc, name, pen.left, pen.y + line / 2, pen.style.soft(), font);
            FineSigns.text(pen.gc, said, pen.right - Flow.width(said, font), pen.y + line / 2, pen.style.text(), font);
        }
        pen.gap(line);
    }

    // What there is to do

    /** @param from the first of them that is not on its pane */
    static Content more(Health its, int from) {
        return pen -> {
            List<Cards.Said> all = Cards.lines(its, pen.style, pen.room() - Cards.MARK);
            // Its first line needs none over it.
            pen.y -= 5;
            for (int i = from; i < Math.min(all.size(), from + 8); i++) {
                pen.y += pen.gc == null ? all.get(i).tall(pen.style)
                        : Cards.line(pen.gc, its.lines().get(i), all.get(i), pen.left, pen.right, pen.y, i > from, pen.style, pen.hands, pen.acts);
            }
            pen.y -= 4;
        };
    }
}
