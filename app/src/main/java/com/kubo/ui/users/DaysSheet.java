package com.kubo.ui.users;

import static com.kubo.i18n.Words.t;

import com.kubo.ui.Face;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Glyph;
import com.kubo.ui.Sheet;
import com.kubo.ui.StillMap;
import com.kubo.ui.users.PersonDays.Line;
import com.kubo.ui.users.PersonDays.View;
import com.kubo.ui.users.PersonRows.Verb;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;

/** All that one did, or everybody, day by day: when they came in, what they asked of root, what runs as them now. */
final class DaysSheet extends Sheet {

    /** Its lines, as they are when it is asked. */
    interface Source {
        /** @param flip tells what was done with Kubo too, or no longer */
        List<Line> of(View view, boolean kubos, Runnable flip);
    }

    private static final double TALL = 430;

    private final Lines lines = new Lines();
    private final Segments<View> views;
    private final Source source;
    private boolean kubos;

    /** @param programs whether what runs is one of the sides of it */
    DaysSheet(String title, boolean programs, View first, Source source, Runnable onLook, Runnable onClose) {
        super(title, onClose);
        this.source = source;
        setPrefWidth(860);
        List<Cell<View>> cells = new ArrayList<>(List.of(new Cell<>(View.ALL, t("all")), new Cell<>(View.SIGN_INS, t("sign ins")), new Cell<>(View
                .ROOT, t("as root"))));
        if (programs) {
            cells.add(new Cell<>(View.PROGRAMS, t("programs")));
        }
        views = new Segments<>(cells, first, picked -> {
            lines.first();
            draw();
            onLook.run();
        });
        lines.setMinHeight(TALL);
        lines.setPrefHeight(TALL);
        VBox.setVgrow(lines, Priority.ALWAYS);
        add(views);
        add(lines);
        draw();
    }

    View view() {
        return views.chosen();
    }

    /** Shows one side of it. */
    void look(View which) {
        views.choose(which);
        lines.first();
        draw();
    }

    /** Also after a reading, or a measure of what runs. */
    void draw() {
        lines.show(source.of(views.chosen(), kubos, () -> {
            kubos = !kubos;
            draw();
        }));
    }

    /** The lines, that scroll by themselves under the choice of what they tell. */
    private static final class Lines extends StillMap {

        private static final double LINE = 30;
        private static final double CELL = 74;
        private static final double BETWEEN = 18;

        private List<Line> all = List.of();
        /** How many are drawn; the others are asked for. */
        private int most = PersonDays.PAGE;

        void first() {
            most = PersonDays.PAGE;
            scrollTo(0);
        }

        void show(List<Line> lines) {
            all = lines;
            paint();
        }

        @Override
        protected double content(double width) {
            return Math.min(all.size(), most) * LINE + (all.size() > most ? LINE : 0) + 6;
        }

        @Override
        protected void draw(GraphicsContext gc, double w, double h, double t) {
            // What runs as it has no hour: no empty column before it.
            double hours = all.stream().mapToDouble(line -> width(line.hour(), FineSigns.SAID)).max().orElse(0);
            hours = hours == 0 ? 0 : hours + 16;
            double names = all.stream().mapToDouble(line -> width(line.who(), FineSigns.LINE)).max().orElse(0);
            names = names == 0 ? 0 : Math.min(130, names) + 40;
            double right = w - (content(w) > h ? 14 : 0);
            // Figures are in columns, whatever may be done with each line.
            double figures = right - all.stream().filter(line -> !line.cells().isEmpty()).mapToDouble(line -> wide(line.verbs())).max().orElse(0);
            double y = LINE / 2 - Math.round(offset());
            int shown = Math.min(all.size(), most);
            for (int i = 0; i < shown; i++) {
                if (y > -LINE && y < h + LINE) {
                    Line line = all.get(i);
                    if (!line.heading().isEmpty()) {
                        double from = write(gc, line.heading(), 0, y + 4, QUIET, FineSigns.SAID) + 12;
                        line(gc, from, y + 5, right, y + 5, FineSigns.HAIR);
                    } else if (line.sign() == null && line.cells().isEmpty()) {
                        note(gc, line, y);
                    } else {
                        line(gc, line, right, y, hours, names, figures, t);
                    }
                }
                y += LINE;
            }
            if (shown < all.size()) {
                word(gc, t("{0} more", all.size() - shown), hours, y, new Verb("", () -> {
                    most += PersonDays.PAGE * 3;
                    paint();
                }));
            }
        }

        private static double wide(List<Verb> verbs) {
            return verbs.stream().mapToDouble(verb -> width(verb.words(), FineSigns.SAID) + BETWEEN).sum();
        }

        private double word(GraphicsContext gc, String words, double x, double y, Verb verb) {
            double wide = width(words, FineSigns.SAID);
            boolean hot = hit(x - 7, y - 12, wide + 14, 24, verb.act());
            write(gc, words, x, y, hot ? TEXT : verb.ink(), FineSigns.SAID);
            line(gc, x, y + 9, x + wide, y + 9, hot ? MUTED : FineSigns.UNDER);
            return wide;
        }

        private void line(GraphicsContext gc, Line line, double right, double y, double hours, double names, double figures, double t) {
            double end = right;
            for (int i = line.verbs().size() - 1; i >= 0; i--) {
                Verb verb = line.verbs().get(i);
                end -= width(verb.words(), FineSigns.SAID);
                word(gc, verb.words(), end, y, verb);
                end -= BETWEEN;
            }
            if (!line.cells().isEmpty()) {
                end = figures;
            }
            if (!line.beside().isEmpty()) {
                end -= writeTo(gc, line.beside(), end, y, line.besideInk(), FineSigns.SAID) + 16;
            }
            for (int i = line.cells().size() - 1; i >= 0; i--) {
                writeTo(gc, line.cells().get(i), end, y, MUTED, FineSigns.SAID);
                end -= CELL;
            }
            write(gc, line.hour(), 0, y, QUIET, FineSigns.SAID);
            double x = hours;
            if (!line.who().isEmpty()) {
                Face.draw(gc, line.who(), x, Math.round(y - 8), 16, Face.Look.ASLEEP, t);
                write(gc, cut(line.who(), FineSigns.LINE, names - 38), x + 26, y, MUTED, FineSigns.LINE);
            }
            x += names;
            if (line.sign() != null) {
                Glyph.drawThin(gc, line.sign(), x, Math.round(y - 7), 14, line.signInk());
                x += 26;
            }
            double said = width(line.said(), FineSigns.SAID);
            double room = end - x - (said == 0 ? 0 : Math.min(said, (end - x) * 0.45) + 16);
            x += write(gc, cut(line.words(), FineSigns.PLAIN, room), x, y, line.ink(), FineSigns.PLAIN) + 16;
            write(gc, cut(line.said(), FineSigns.SAID, end - x), x, y, QUIET, FineSigns.SAID);
        }

        /** Why there is nothing, or what is left out, and right after it the word that changes that. */
        private void note(GraphicsContext gc, Line line, double y) {
            double x = write(gc, line.words(), 0, y, line.ink(), FineSigns.LINE) + BETWEEN;
            for (Verb verb : line.verbs()) {
                x += word(gc, verb.words(), x, y, verb) + BETWEEN;
            }
        }
    }
}
