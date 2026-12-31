package com.kubo.ui.home;

import com.kubo.health.Finding.Severity;
import com.kubo.health.Gauge.Tone;
import com.kubo.i18n.Words;
import com.kubo.ui.ClickMap;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.look.BigClock;
import com.kubo.ui.look.Brush;
import com.kubo.ui.look.Dress;
import com.kubo.ui.look.Signs;
import com.kubo.ui.look.Style;
import com.kubo.ui.look.Style.Frame;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

import static com.kubo.i18n.Words.t;

/** Draws what stands on the home straight on its picture: what time it is, the sign of each screen; and the pane of the accounts. */
final class HomeArt {

    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");
    /** How many faces stand beside the accounts. */
    private static final int FACES = 3;
    /** Where the dark rim of what is written on the picture goes. */
    private static final double[][] RIM = {{0, 1.4}, {1, 0.6}, {-1, 0.6}, {0, -0.8}};
    /** The same on a picture as light as the sky: a soft shadow under it. */
    private static final double[][] SHADOW = {{0, 1}, {0.8, 1}, {-0.8, 1}, {0, 2}, {1.6, 2}, {-1.6, 2}, {0, 3}};

    /**
     * How the sign of a screen stands now.
     *
     * @param lit     whether it is pointed at, from 0 to 1
     * @param window  whether its screen is open
     * @param opening whether it was clicked and its screen is still to come
     */
    record Look(double lit, boolean pressed, boolean window, boolean opening) {
    }

    private HomeArt() {
    }

    static int rank(Tone tone) {
        return switch (tone) {
            case BAD -> 3;
            case WARN -> 2;
            case UNKNOWN -> 1;
            case GOOD -> 0;
        };
    }

    static Color of(Style style, Tone tone, Color fine) {
        return switch (tone) {
            case BAD -> style.fix();
            case WARN -> style.look();
            case UNKNOWN -> style.quiet();
            case GOOD -> fine;
        };
    }

    static Color of(Style style, Severity severity) {
        return switch (severity) {
            case FIX -> style.fix();
            case LOOK, SILENT -> style.look();
            case UNSEEN -> style.quiet();
            case FINE -> style.good();
        };
    }

    /** Straight on the picture, in the middle of what it goes with: a dark rim keeps it readable whatever is behind. */
    private static void label(Brush gc, Style style, String words, double x, double y, Color colour, Font font) {
        double left = x - Flow.width(words, font) / 2;
        boolean soft = style.frame() == Frame.ROUNDED;
        Color rim = soft ? Color.web("#04102e", 0.13) : style.ground().deriveColor(0, 1, 1, 0.42);
        for (double[] one : soft ? SHADOW : RIM) {
            FineSigns.text(gc, words, left + one[0], y + one[1], rim, font);
        }
        FineSigns.text(gc, words, left, y, colour, font);
    }

    // What time it is

    /** @param there what time it is on the server, null when it is the same */
    static void clock(Brush gc, HomePlan.Area at, LocalDateTime now, LocalDateTime there, Style style) {
        Locale locale = Words.french() ? Locale.FRENCH : Locale.ENGLISH;
        label(gc, style, now.format(DateTimeFormatter.ofPattern(Words.french() ? "EEEE d MMMM" : "EEEE, d MMMM", locale)), at.centre(), at.y() + 8, style.text(), style.plain(14));
        double tall = Math.round((at.tall() - 26) * 0.72);
        BigClock.draw(gc, style, now.format(CLOCK), at.centre(), at.y() + 28 + tall / 2, tall);
        if (there != null) {
            boolean light = style.frame() == Frame.ROUNDED;
            label(gc, style, t("{0} on the server", there.format(CLOCK)), at.centre(), at.bottom() - 3, light ? style.text() : style.soft(), style.plain(11.5));
        }
    }

    // The screens

    /** @param side how large the sign is */
    static void icon(Brush gc, HomePlan.Box box, double side, String name, Sight sight, Look look, Style style, double time) {
        String screen = box.place().screen();
        boolean absent = sight.state() == Sight.State.ABSENT;
        double x = box.centre();
        double top = box.y() + 4;
        double middle = top + side / 2;
        sign(gc, style, screen, x - side / 2, top, side, look, false, absent ? 0.38 + 0.4 * look.lit() : 1);
        if (look.opening()) {
            Dress.running(gc, style, x, middle, side / 2 + 5, style.text(), time * 1.7);
        }
        if (sight.known() && rank(sight.tone()) > 1) {
            badge(gc, style, x + side / 2 - 2, top + Signs.head(style) * side + 2, of(style, sight.tone(), style.ink()));
        }
        if (look.window()) {
            Dress.open(gc, style, x + 7, top + side + 6);
        }
        Font font = style.frame() == Frame.ROUNDED ? style.bold(11.5) : style.named(12, false);
        List<String> lines = ClickMap.wrapped(name, font, box.wide() - 4, 2, " ");
        double y = top + side + 8 + style.line(12) / 2;
        for (String line : lines) {
            label(gc, style, line, x, y, absent ? style.quiet() : style.text(), font);
            y += style.line(12) - 1;
        }
    }

    /** On its square, which is full when it is pointed at, or {@code full} always. */
    private static void sign(Brush gc, Style style, String screen, double x, double y, double side, Look look, boolean full, double much) {
        // What is made of dots, of lines or of characters is only sharp at its own size: it goes up instead of growing.
        boolean grows = style.frame() != Frame.DOTS && style.frame() != Frame.LETTERS && style.frame() != Frame.SHELL;
        double more = grows ? 1 + 0.07 * look.lit() - (look.pressed() ? 0.09 : 0) : 1;
        gc.save();
        gc.translate(x + side / 2, y + side / 2 - (grows ? 0 : Math.round(3 * look.lit()) - (look.pressed() ? 2 : 0)));
        gc.scale(more, more);
        gc.translate(-side / 2, -side / 2);
        double lit = full ? 1 : look.lit();
        if (lit < 1) {
            gc.setGlobalAlpha(much * (1 - lit));
            Signs.page(gc, style, screen, side, false, 1);
        }
        if (lit > 0) {
            gc.setGlobalAlpha(much * lit);
            Signs.page(gc, style, screen, side, true, 1);
        }
        gc.restore();
        gc.setGlobalAlpha(1);
    }

    /** What says how a screen is, at the corner of its sign. */
    private static void badge(Brush gc, Style style, double x, double y, Color colour) {
        Dress.badge(gc, style, x, y, colour);
    }

    // The accounts

    /** What is said under the name of the accounts: what is wrong, else what there is. */
    private static String said(Sight sight, List<Info> infos) {
        if (sight.state() == Sight.State.ABSENT) {
            return sight.count();
        }
        if (sight.trouble() != null) {
            return sight.trouble().words();
        }
        return infos.stream().limit(2).map(one -> one.figure().isEmpty() ? one.words() : one.figure() + " " + one.words()).collect(Collectors.joining("  \u00b7  "));
    }

    /** One of them, as what is being played: its cover, its name, and what there is to say of it. */
    static void account(Brush gc, HomePlan.Box box, String name, Sight sight, List<Info> infos, Look look, Style style, Cards.Hands hands, Cards.Acts acts, double time) {
        String screen = box.place().screen();
        boolean absent = sight.state() == Sight.State.ABSENT;
        if (look.lit() > 0) {
            Dress.behind(gc, style, box.x() + 3, box.y() + 3, box.wide() - 6, box.tall() - 6, look.lit());
        }
        double cover = Math.min(48, box.tall() - 20);
        double left = box.x() + 14;
        double top = Math.round(box.middle() - cover / 2);
        sign(gc, style, screen, left, top, cover, look, true, absent ? 0.38 + 0.4 * look.lit() : 1);
        if (look.opening()) {
            Dress.running(gc, style, left + cover / 2, top + cover / 2, cover / 2 + 4, style.text(), time * 1.7);
        }
        if (look.window()) {
            Dress.open(gc, style, left + cover / 2 + 7, top + cover + 6);
        }
        double x = left + cover + 14;
        double right = box.right() - 14;
        double faces = box.place() == Place.USERS ? faces(sight, style) : 0;
        String said = sight.state() == Sight.State.READING ? "" : said(sight, infos);
        Font font = style.plain(Flow.width(said, style.plain(11.5)) > right - faces - x ? 10.5 : 11.5);
        // What does not hold beside the faces is told whole under them.
        boolean beside = Flow.width(said, font) <= right - faces - x;
        List<String> lines = beside ? List.of(said) : ClickMap.wrapped(said, font, right - x, 2, " ");
        double step = style.line(10.5);
        double y = box.middle() - 9 - (lines.size() - 1) * step / 2;
        Font head = style.named(13.5, true);
        FineSigns.text(gc, Flow.fit(name, head, right - faces - x), x, y, absent ? style.quiet() : style.text(), head);
        if (faces > 0) {
            faces(gc, sight, right, beside ? box.middle() : y, style, hands, acts);
        }
        y += lines.size() > 1 ? 18 : 19;
        if (sight.state() == Sight.State.READING) {
            Dress.running(gc, style, x + 5, y, 4.5, style.ink(), time);
            FineSigns.text(gc, t("reading\u2026"), x + 17, y, style.quiet(), style.plain(11.5));
            return;
        }
        boolean wrong = sight.trouble() != null;
        for (String line : lines) {
            FineSigns.text(gc, line, x, y, absent ? style.quiet() : wrong ? of(style, sight.tone(), style.soft()) : style.soft(), font);
            y += step;
        }
    }

    /** How many accounts there are beside those whose face is shown; nothing when these are all. */
    private static String others(Sight sight) {
        return sight.items().size() > FACES ? "+" + (sight.items().size() - FACES) : "";
    }

    /** How wide the faces of some of the accounts are, with what keeps them apart from the words. */
    private static double faces(Sight sight, Style style) {
        String others = others(sight);
        int shown = Math.min(FACES, sight.items().size());
        return shown == 0 ? 0 : shown * 24 + 2 + (others.isEmpty() ? 0 : Flow.width(others, style.plain(10.5)) + 6);
    }

    /** Some of the accounts by their faces, each opening its own. */
    private static void faces(Brush gc, Sight sight, double right, double y, Style style, Cards.Hands hands, Cards.Acts acts) {
        String others = others(sight);
        double x = right - faces(sight, style) + 10;
        for (Item one : sight.items().subList(0, Math.min(FACES, sight.items().size()))) {
            boolean hot = hands.on(() -> acts.open(one.opens()), x - 4, y - 12, 24, 24);
            Notes.face(gc, style, one.name(), x, y - 8 - (hot ? 2 : 0), 16);
            x += 24;
        }
        if (!others.isEmpty()) {
            FineSigns.text(gc, others, x - 2, y, style.quiet(), style.plain(10.5));
        }
    }

    /** Between the accounts of the server and those of the code. */
    static void between(Brush gc, HomePlan.Area at, Style style) {
        Cards.rule(gc, style, at.x() + 14, at.right() - 14, at.middle());
    }
}
