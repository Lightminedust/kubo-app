package com.kubo.ui.secrets;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.model.secrets.Secrets;
import com.kubo.model.secrets.Secrets.Kind;
import com.kubo.model.secrets.Secrets.Secret;
import com.kubo.model.secrets.Secrets.Tone;
import com.kubo.ui.ClickMap;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Every key and token of a server on its own wire: who holds it, who may read its file, what else protects it, and the place it
 * opens at the end. What is open on the way is drawn open, in the colour of how bad that is.
 */
final class KeysMap extends ClickMap {

    /** What the figures on top choose. */
    enum Only { ALL, BAD, WARN, OK, GITHUB }

    interface Hands {
        void pick(Secret secret);

        void only(Only which);

        /** Reads again as root what the account may not open. */
        void root();
    }

    /** Where each part of a wire starts. */
    private record Columns(double readers, double guard, double place) {
    }

    private static final double HEAD = 96;
    private static final double TRUNK = 17;
    private static final double SIGN = 46;
    private static final double NAME_X = 90;
    private static final double ROW = 42;
    private static final double HOLDER = 34;
    private static final double SPACE = 12;
    private static final double FOLD = 26;
    /** More rows than that, and what is well kept is folded under whose it is. */
    private static final int MANY = 14;
    private static final int KEPT = 2;
    private static final double DIM = 0.3;

    private final Hands hands;
    private Secrets read;
    private List<Secret> base = List.of();
    private List<Secret> shown = List.of();
    private final Map<String, List<Secret>> holders = new LinkedHashMap<>();
    private final Set<String> unfolded = new HashSet<>();
    private Secret picked;
    private Only only = Only.ALL;
    private boolean filtered;
    private boolean hub;
    private String server = "";
    private String none = "";
    private Instant now = Instant.now();

    KeysMap(Hands hands) {
        super(false);
        this.hands = hands;
        setOnBlank(() -> hands.pick(null));
    }

    void setServer(String server) {
        this.server = server == null ? "" : server;
    }

    String server() {
        return server;
    }

    /** For the previews: the day it is. */
    void setNow(Instant now) {
        this.now = now;
    }

    /**
     * @param all   all there are
     * @param some  the ones to draw
     * @param cut   whether some were left out by somebody
     * @param hub   whether all of them are about GitHub already
     */
    void show(Secrets read, List<Secret> all, List<Secret> some, Only only, boolean cut, boolean hub, String none) {
        this.read = read;
        this.base = all;
        this.shown = some;
        this.only = only;
        this.filtered = cut;
        this.hub = hub;
        this.none = none;
        holders.clear();
        some.forEach(secret -> holders.computeIfAbsent(KeysWords.holder(secret), who -> new ArrayList<>()).add(secret));
        paint();
    }

    void pick(Secret secret) {
        picked = secret;
        if (secret != null) {
            unfolded.add(KeysWords.holder(secret));
            follow();
        }
        paint();
    }

    /** The one that was picked, as it was read again: nothing moves. */
    void still(Secret secret) {
        picked = secret;
    }

    private boolean folds(String holder) {
        return !filtered && shown.size() > MANY && !unfolded.contains(holder) && hidden(holder) > 1;
    }

    private int hidden(String holder) {
        return Math.max(0, (int) holders.get(holder).stream().filter(one -> one.tone() == Tone.OK).count() - KEPT);
    }

    /** The rows of one of them, without what is folded. */
    private List<Secret> rows(String holder) {
        List<Secret> all = holders.get(holder);
        if (!folds(holder)) {
            return all;
        }
        List<Secret> rows = new ArrayList<>();
        int kept = 0;
        for (Secret one : all) {
            if (one.tone() != Tone.OK || kept++ < KEPT) {
                rows.add(one);
            }
        }
        return rows;
    }

    private boolean foot(String holder) {
        return folds(holder) || !filtered && shown.size() > MANY && unfolded.contains(holder) && hidden(holder) > 1;
    }

    private double tall(String holder) {
        return HOLDER + rows(holder).size() * ROW + (foot(holder) ? FOLD : 0) + SPACE;
    }

    private int unread() {
        return read == null || filtered ? 0 : Math.min(6, read.closed().size());
    }

    @Override
    protected double head() {
        return HEAD;
    }

    @Override
    protected double content(double width) {
        double all = HEAD + 6;
        for (String holder : holders.keySet()) {
            all += tall(holder);
        }
        return all + (unread() == 0 ? 0 : HOLDER + unread() * FOLD + SPACE);
    }

    @Override
    protected double[] picked() {
        double y = HEAD + 6;
        for (String holder : holders.keySet()) {
            int at = rows(holder).indexOf(picked);
            if (at >= 0) {
                return new double[]{y + HOLDER + at * ROW - 8, y + HOLDER + (at + 1) * ROW + 8};
            }
            y += tall(holder);
        }
        return null;
    }

    private static Columns columns(double w) {
        double name = Math.max(164, Math.min(268, w * 0.30));
        double left = w - NAME_X - name;
        double readers = Math.max(104, Math.min(170, left * 0.32));
        double guard = Math.max(104, Math.min(170, left * 0.31));
        return new Columns(NAME_X + name, NAME_X + name + readers, NAME_X + name + readers + guard);
    }

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        if (read == null) {
            return;
        }
        Columns at = columns(w);
        top(gc, w, at);
        clipUnderHead(gc, w, h);
        double y = HEAD + 6 - Math.round(offset());
        if (shown.isEmpty()) {
            Glyph.drawThin(gc, Glyph.Kind.KEY, w / 2 - 14, HEAD + 60, 28, FineSigns.DEAD);
            double wide = width(none, FineSigns.PLAIN);
            write(gc, none, (w - wide) / 2, HEAD + 110, MUTED, FineSigns.PLAIN);
        }
        int left = holders.size() + (unread() == 0 ? 0 : 1);
        double before = HEAD - 30;
        for (Map.Entry<String, List<Secret>> holder : holders.entrySet()) {
            double tall = tall(holder.getKey());
            if (y + tall > HEAD && y < h) {
                holder(gc, holder.getKey(), holder.getValue().size(), w, y, at);
            }
            left--;
            if (left > 0) {
                // From one to the next: they are all of the same server.
                line(gc, TRUNK, y + 27, TRUNK, y + tall + 5, FineSigns.WALL);
            }
            y += tall;
            before = y;
        }
        if (unread() > 0) {
            closed(gc, w, y);
        }
        gc.restore();
    }

    /** The server, how well it keeps them, and what each part of the wires is. */
    private void top(GraphicsContext gc, double w, Columns at) {
        MapSigns.rack(gc, 0, 21, 34, 30, MapSigns.GREEN, true, false);
        double x = 48;
        double name = write(gc, cut(server.isEmpty() ? t("this server") : server, FineSigns.HEAD, 190), x, 12, TEXT, FineSigns.HEAD);
        write(gc, KeysWords.who(read), x, 30, QUIET, FineSigns.SAID);
        double from = Math.max(x + Math.max(name, width(KeysWords.who(read), FineSigns.SAID)) + 34, Math.min(250, w * 0.3));
        x = from;
        x = figure(gc, x, count(base, Only.BAD), t("at risk"), FineSigns.FAULT, Only.BAD);
        x = figure(gc, x, count(base, Only.WARN), t("to look at"), MapSigns.AMBER, Only.WARN);
        x = figure(gc, x, count(base, Only.OK), t("well kept"), MapSigns.GREEN, Only.OK);
        if (!hub) {
            figure(gc, x, count(base, Only.GITHUB), "github", FineSigns.VIOLET, Only.GITHUB);
        }
        if (filtered) {
            writeAll(gc, w);
        }
        // One rib for each, the worst first.
        double each = base.isEmpty() ? 0 : Math.min(14, (w - from) / base.size());
        for (int i = 0; i < base.size(); i++) {
            Secret one = base.get(i);
            boolean lit = shown.contains(one);
            gc.setFill(faded(KeysWords.ink(one.tone()), one == picked ? 1 : lit ? 0.72 : 0.16));
            gc.fillRect(from + i * each, one == picked ? 32 : 34, Math.max(1, each - 2.5), one == picked ? 13 : 9);
            if (each >= 5) {
                hit(from + i * each, 30, each, 17, () -> hands.pick(one));
            }
        }
        double y = HEAD - 26;
        line(gc, 0, y + 14, w, y + 14, FineSigns.HAIR);
        write(gc, t("held by"), 0, y, QUIET, FineSigns.SMALLEST);
        write(gc, t("read by"), at.readers(), y, QUIET, FineSigns.SMALLEST);
        write(gc, t("protected by"), at.guard(), y, QUIET, FineSigns.SMALLEST);
        write(gc, Words.context("key", "opens"), at.place(), y, QUIET, FineSigns.SMALLEST);
    }

    private void writeAll(GraphicsContext gc, double w) {
        String words = "\u2039 " + t("all of them");
        double wide = width(words, FineSigns.SAID);
        boolean hot = hit(w - wide - 6, 2, wide + 12, 20, () -> hands.only(Only.ALL));
        write(gc, words, w - wide, 12, hot ? Color.WHITE : MUTED, FineSigns.SAID);
        line(gc, w - wide, 21, w, 21, hot ? MUTED : FineSigns.UNDER);
    }

    static boolean in(Secret secret, Only only) {
        return switch (only) {
            case ALL -> true;
            case BAD -> secret.tone() == Tone.BAD;
            case WARN -> secret.tone() == Tone.WARN;
            case OK -> secret.tone() == Tone.OK;
            case GITHUB -> secret.github();
        };
    }

    private static int count(List<Secret> all, Only only) {
        return (int) all.stream().filter(one -> in(one, only)).count();
    }

    private double figure(GraphicsContext gc, double x, int count, String words, Color ink, Only which) {
        double number = width(String.valueOf(count), FineSigns.WHO);
        double wide = number + 7 + width(words, FineSigns.LINE);
        boolean on = only == which;
        boolean hot = count > 0 && hit(x - 6, 1, wide + 12, 23, () -> hands.only(on ? Only.ALL : which));
        Color its = count == 0 ? FineSigns.DEAD : ink;
        write(gc, String.valueOf(count), x, 12, its, FineSigns.WHO);
        write(gc, words, x + number + 7, 12, on ? Color.WHITE : hot ? TEXT : MUTED, FineSigns.LINE);
        if (count > 0) {
            line(gc, x, 23, x + wide, 23, on ? its : hot ? MUTED : FineSigns.UNDER);
        }
        return x + wide + 26;
    }

    private void holder(GraphicsContext gc, String who, int many, double w, double y, Columns at) {
        double middle = y + 15;
        boolean itself = who.isEmpty();
        Color ink = itself ? MapSigns.GREEN : who.equals("root") ? MapSigns.MAGENTA : MapSigns.CYAN;
        List<Secret> rows = rows(who);
        double end = middle + HOLDER + (rows.size() - 1) * ROW + 4;
        Color wire = faded(ink, 0.45);
        for (int i = 0; i < rows.size(); i++) {
            FineSigns.hook(gc, TRUNK, middle + 12, y + HOLDER + i * ROW + ROW / 2 - 2, SIGN - 1, wire, 1.1);
        }
        gc.setFill(WELL);
        gc.fillRect(TRUNK - 14, middle - 14, 28, 28);
        FineSigns.sign(gc, TRUNK - 14, middle, 28, 24, itself ? Glyph.Kind.SERVER : Glyph.Kind.USER, ink, true);
        double x = SIGN + 4;
        x += write(gc, itself ? t("the server itself") : who.equals("*") ? t("everyone") : who, x, middle, TEXT, FineSigns.HEAD) + 10;
        String home = itself ? "" : read.homes().getOrDefault(who, "");
        x += home.isEmpty() ? 0 : write(gc, home, x, middle, QUIET, FineSigns.SAID) + 10;
        double said = writeTo(gc, many == 1 ? t("1 secret") : t("{0} secrets", many), w - 8, middle, QUIET, FineSigns.SAID);
        line(gc, x, middle, w - 8 - said - 10, middle, FineSigns.HAIR);
        for (int i = 0; i < rows.size(); i++) {
            row(gc, rows.get(i), w, y + HOLDER + i * ROW, at);
        }
        if (foot(who)) {
            boolean folded = folds(who);
            String words = folded ? t("{0} more, well kept", hidden(who)) : t("fewer");
            double foot = y + HOLDER + rows.size() * ROW + FOLD / 2 - 2;
            double wide = width(words, FineSigns.SAID);
            boolean hot = hit(NAME_X - 6, foot - 11, wide + 12, 22, () -> {
                if (!unfolded.remove(who)) {
                    unfolded.add(who);
                }
                paint();
            });
            write(gc, words, NAME_X, foot, hot ? Color.WHITE : MUTED, FineSigns.SAID);
            line(gc, NAME_X, foot + 9, NAME_X + wide, foot + 9, hot ? MUTED : FineSigns.UNDER);
        }
        line(gc, TRUNK, end, TRUNK, end, wire);
    }

    /** One of them, from its name to what it opens. */
    private void row(GraphicsContext gc, Secret one, double w, double y, Columns at) {
        double middle = y + ROW / 2 - 2;
        boolean lit = one == picked;
        boolean hot = hit(SIGN - 4, y, w - SIGN + 4, ROW - 4, () -> hands.pick(lit ? null : one));
        if (lit || hot) {
            gc.setFill(lit ? PICKED : HOVER);
            gc.fillRoundRect(SIGN - 6, y, w - SIGN + 4, ROW - 4, 6, 6);
        }
        gc.save();
        gc.setGlobalAlpha(picked == null || lit ? 1 : hot ? 0.8 : DIM);
        Color ink = KeysWords.ink(one.tone());
        Color wire = faded(ink, lit ? 0.95 : 0.6);
        FineSigns.sign(gc, SIGN, middle, 32, 24, KeysWords.sign(one.kind()), ink, true);

        double room = at.readers() - NAME_X - 14;
        String name = Shorter.path(one.name(), NAME, room);
        double end = write(gc, name, NAME_X, middle - 8, TEXT, NAME);
        String what = KeysWords.what(one, now);
        what = width(what, FineSigns.SMALLEST) <= room || !what.contains("  \u00b7  ") ? what : what.substring(0, what.lastIndexOf("  \u00b7  "));
        end = NAME_X + Math.max(end, write(gc, cut(what, FineSigns.SMALLEST, room), NAME_X, middle + 9, MUTED, FineSigns.SMALLEST));

        KeysWords.Guard readers = KeysWords.readers(one);
        double width = lit ? 1.6 : 1.1;
        cable(gc, end + 9, at.readers() - 3, middle, wire, width);
        end = station(gc, readers, at.readers(), middle, at.guard() - 12, null);
        KeysWords.Guard guard = KeysWords.guard(one);
        cable(gc, end + 7, at.guard() - 3, middle, readers.sign() == Glyph.Kind.LOCK ? faded(MapSigns.GREEN, 0.5) : wire, width);
        end = station(gc, guard, at.guard(), middle, at.place() - 14, one.kind() == Kind.CERTIFICATE ? one : null);
        place(gc, one, end + 7, at.place(), w, middle, wire, width);
        gc.restore();
    }

    private static void cable(GraphicsContext gc, double from, double to, double y, Color ink, double wide) {
        if (to - from > 3) {
            FineSigns.cable(gc, Strand.line(from, y, to, y), ink, wide);
        }
    }

    /** Something on the way: closed by a lock, or open. Gives back where its words end. */
    private double station(GraphicsContext gc, KeysWords.Guard its, double x, double y, double to, Secret certificate) {
        boolean shut = its.sign() == Glyph.Kind.LOCK;
        FineSigns.box(gc, x, y - 9, 20, 18, its.ink(), shut ? 0.13 : 0.03, faded(its.ink(), shut ? 0.95 : 0.6), 1);
        Glyph.drawThin(gc, its.sign(), Math.round(x + 4), Math.round(y - 6), 12, its.ink());
        double from = x + 27;
        if (certificate != null && KeysWords.left(certificate) >= 0) {
            // Ninety days is what most of them last.
            int left = Math.min(9, (KeysWords.left(certificate) + 9) / 10);
            for (int i = 0; i < 9; i++) {
                gc.setFill(i < left ? faded(its.ink(), 0.85) : Color.rgb(255, 255, 255, 0.08));
                gc.fillRect(from + i * 5, y - 5, 3, 10);
            }
            from += 9 * 5 + 5;
        }
        List<String> lines = wrapped(its.words(), FineSigns.SAID, to - from, 2);
        double end = from;
        for (int i = 0; i < lines.size(); i++) {
            end = Math.max(end, from + write(gc, cut(lines.get(i), FineSigns.SAID, to - from), from, y + (lines.size() == 1 ? 0 : i * 14 - 7),
                    shut ? MapSigns.DIM : its.ink() == MUTED ? MUTED : its.ink(), FineSigns.SAID));
        }
        return end;
    }

    /** The place at the end of the wire, or a wire that ends nowhere when it is not known. */
    private void place(GraphicsContext gc, Secret one, double from, double x, double w, double y, Color wire, double wide) {
        List<String> places = one.places();
        if (places.isEmpty()) {
            FineSigns.dashed(gc, Strand.line(from, y, x - 8, y), faded(QUIET, 0.7), 1);
            write(gc, "?", x, y, QUIET, FineSigns.LINE);
            return;
        }
        cable(gc, from, x - 9, y, wire, wide);
        MapSigns.arrow(gc, x - 4, y, 1, wire);
        double room = w - x - 24;
        boolean two = places.size() > 1;
        for (int i = 0; i < Math.min(2, places.size()); i++) {
            String place = i == 1 && places.size() > 2 ? "+" + (places.size() - 1) : KeysWords.place(places.get(i));
            double line = y + (two ? i * 15 - 7.5 : 0);
            Glyph.drawThin(gc, KeysWords.placeSign(places.get(i)), Math.round(x + 2), Math.round(line - 6), 12, KeysWords.placeInk(places.get(i)));
            List<String> lines = two ? List.of(cut(place, FineSigns.LINE, room)) : wrapped(place, FineSigns.LINE, room, 2);
            for (int j = 0; j < lines.size(); j++) {
                write(gc, cut(lines.get(j), FineSigns.LINE, room), x + 20, line + (lines.size() == 1 ? 0 : j * 14 - 7), TEXT, FineSigns.LINE);
            }
        }
    }

    /** What the account may not open: unknown, and not empty. */
    private void closed(GraphicsContext gc, double w, double y) {
        double middle = y + 15;
        FineSigns.sign(gc, TRUNK - 14, middle, 28, 24, Glyph.Kind.LOCK, MapSigns.AMBER, false);
        double x = SIGN + 4 + write(gc, t("not read"), SIGN + 4, middle, MapSigns.AMBER, FineSigns.HEAD) + 10;
        double end = w - 8;
        if (!read.me().equals("root")) {
            String words = t("read as root");
            double wide = width(words, FineSigns.SAID);
            boolean hot = hit(end - wide - 6, middle - 11, wide + 12, 22, hands::root);
            write(gc, words, end - wide, middle, hot ? Color.WHITE : MapSigns.DIM, FineSigns.SAID);
            line(gc, end - wide, middle + 9, end, middle + 9, hot ? MUTED : FineSigns.UNDER);
            end -= wide + 10;
        }
        line(gc, x, middle, end, middle, FineSigns.HAIR);
        int many = read.closed().size();
        for (int i = 0; i < unread(); i++) {
            double line = y + HOLDER + i * FOLD + 8;
            boolean last = i == 5 && many > 6;
            write(gc, last ? t("{0} more", many - 5) : Shorter.path(read.closed().get(i), FineSigns.LINE, w - SIGN - 20), SIGN + 4, line, MUTED,
                    FineSigns.LINE);
        }
    }

    /** Paths made shorter by their middle. */
    static final class Shorter {
        private Shorter() {
        }

        static String path(String path, Font font, double room) {
            if (width(path, font) <= room) {
                return path;
            }
            int low = 0;
            int high = path.length() / 2;
            while (low < high) {
                int each = (low + high + 1) >>> 1;
                if (width(path.substring(0, each) + "\u2026" + path.substring(path.length() - each), font) <= room) {
                    low = each;
                } else {
                    high = each - 1;
                }
            }
            return path.substring(0, low) + "\u2026" + path.substring(path.length() - low);
        }
    }
}
