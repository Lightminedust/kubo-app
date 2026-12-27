package com.kubo.ui.databases.redis;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.redis.Family;
import com.kubo.databases.redis.Key;
import com.kubo.i18n.Words;
import com.kubo.ui.ClickMap;
import com.kubo.ui.Figures;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.databases.DataSigns;
import com.kubo.ui.databases.DataWords;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/** The keys that are called alike: when they go, how big each is, and since when nobody asked for it. */
final class FamilyMap extends ClickMap {

    private enum Order { SIZE, SOON, ASLEEP, NAME }

    private static final double AXIS = 150;
    private static final double PILE = 74;
    private static final double LIST = AXIS + 48;
    private static final double ROW = 25;
    private static final double GAP = 30;
    /** Where each part of the time to come ends, in seconds; the last is for those that stay. */
    private static final long[] ENDS = {60, 600, 3600, 21_600, 86_400, 604_800, 2_592_000, Long.MAX_VALUE};

    private Family family;
    private List<Key> keys = List.of();
    private Order order = Order.SIZE;
    /** The only part of the time that is shown, -1 for all of it. */
    private int part = -1;
    private Consumer<Key> onKey;
    private Runnable onCreate;

    FamilyMap() {
        super(true);
    }

    @Override
    protected double beyond() {
        return 8;
    }

    void setOnKey(Consumer<Key> onKey) {
        this.onKey = onKey;
    }

    void setOnCreate(Runnable onCreate) {
        this.onCreate = onCreate;
    }

    void show(Family family) {
        boolean other = this.family == null || !this.family.pattern().equals(family.pattern());
        this.family = family;
        if (other) {
            part = -1;
            scrollTo(0);
        }
        sort();
        paint();
    }

    private static int part(Key key) {
        if (key.stays()) {
            return ENDS.length;
        }
        int at = 0;
        while (key.left() / 1000 >= ENDS[at]) {
            at++;
        }
        return at;
    }

    private void sort() {
        keys = family.keys().stream().filter(key -> part < 0 || part(key) == part).sorted(switch (order) {
            case SIZE -> Comparator.comparingLong(Key::bytes).reversed();
            case SOON -> Comparator.comparingLong((Key key) -> key.stays() ? Long.MAX_VALUE : key.left());
            case ASLEEP -> Comparator.comparingLong(Key::idle).reversed();
            case NAME -> Comparator.comparing(Key::name);
        }).toList();
    }

    private int columns(double w) {
        int longest = keys.stream().limit(400).mapToInt(key -> key.name().length()).max().orElse(0);
        return w > 620 && longest < 30 ? 2 : 1;
    }

    @Override
    protected double content(double width) {
        return family == null ? 0 : LIST + 22 + Math.ceil((double) keys.size() / columns(width)) * ROW + 6;
    }

    @Override
    protected double head() {
        return LIST + 14;
    }

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        if (family == null) {
            return;
        }
        Color colour = DataSigns.colour(family.kind());
        DataSigns.type(gc, family.kind(), 2, 12, colour);
        String size = Figures.bytes(family.bytes());
        double end = w - writeTo(gc, size, w, 12, TEXT, FineSigns.STRONG) - 14;
        String many = DataWords.keys(family.keys().size());
        end -= writeTo(gc, many, end, 12, MUTED, FineSigns.LINE) + 14;
        StickMap.name(gc, family.pattern(), 42, 12, end - 42, TEXT, colour);
        axis(gc, w, colour);
        orders(gc, w);
        clipUnderHead(gc, w, h);
        rows(gc, w, h, colour);
        gc.restore();
    }

    /** From now on the left to never on the right, how many go in each part of the time. */
    private void axis(GraphicsContext gc, double w, Color colour) {
        int[] many = new int[ENDS.length + 1];
        family.keys().forEach(key -> many[part(key)]++);
        int most = Math.max(1, java.util.Arrays.stream(many).max().orElse(1));
        double each = (w - 40) / many.length;
        double base = AXIS - 28;
        String[] names = {t("1 min"), t("10 min"), t("1 h"), t("6 h"), t("1 day"), t("7 days"), t("30 days"), t("later"), t("never")};
        for (int i = 0; i < many.length; i++) {
            boolean stay = i == many.length - 1;
            double x = i * each + (stay ? 40 : 0);
            int its = i;
            boolean hot = many[i] > 0 && hit(x, base - PILE - 16, each - 6, PILE + 44, () -> {
                part = part == its ? -1 : its;
                sort();
                scrollTo(0);
                paint();
            });
            boolean dim = part >= 0 && part != i;
            Color ink = stay ? MapSigns.HOUSE : i < 3 ? MapSigns.AMBER : colour;
            int levels = 12;
            int full = many[i] == 0 ? 0 : (int) Math.max(1, Math.round((double) many[i] / most * levels));
            for (int j = 0; j < levels; j++) {
                gc.setFill(j < full ? MapSigns.faded(ink, dim ? 0.25 : hot ? 1 : 0.8) : Color.rgb(255, 255, 255, 0.035));
                gc.fillRect(x, base - 4 - j * (PILE / levels), each - 6, PILE / levels - 2.2);
            }
            if (many[i] > 0) {
                String said = DataWords.brief(many[i]);
                write(gc, said, x + (each - 6 - width(said, FineSigns.LINE)) / 2, base - PILE - 6, dim ? QUIET : hot ? Color.WHITE : TEXT,
                        FineSigns.LINE);
            }
            if (stay) {
                write(gc, names[i], x + (each - 6 - width(names[i], FineSigns.SAID)) / 2, base + 14, dim ? QUIET : MUTED, FineSigns.SAID);
            } else {
                // The hour is where one part ends and the next begins.
                double end = x + each - 3;
                line(gc, end, base + 2, end, base + 7, i < ENDS.length - 1 ? MUTED : Color.TRANSPARENT);
                writeTo(gc, names[i], i == ENDS.length - 1 ? x + each - 6 : end + width(names[i], FineSigns.SAID) / 2, base + 14, dim ? QUIET : MUTED,
                        FineSigns.SAID);
            }
        }
        line(gc, 0, base + 2, (many.length - 1) * each - 6, base + 2, MUTED);
        write(gc, t("now"), 0, base + 14, MUTED, FineSigns.SAID);
        line(gc, (many.length - 1) * each + 40, base + 2, w - 6, base + 2, MUTED);
    }

    private void orders(GraphicsContext gc, double w) {
        double y = LIST;
        double x = write(gc, part < 0 ? Words.context("redis", "all of them") : t("{0} of them", DataWords.brief(keys.size())), 0, y,
                FineSigns.VIOLET, NAME) + 14;
        if (part >= 0) {
            x += verb(gc, Words.context("redis", "all of them"), x, y, Color.WHITE, () -> {
                part = -1;
                sort();
                paint();
            }) + 14;
        }
        verb(gc, t("new key"), x, y, Color.WHITE, onCreate);
        double right = w;
        for (Order one : List.of(Order.NAME, Order.ASLEEP, Order.SOON, Order.SIZE)) {
            String word = switch (one) {
                case SIZE -> t("biggest");
                case SOON -> t("end first");
                case ASLEEP -> t("least used");
                case NAME -> t("by name");
            };
            double wide = width(word, FineSigns.SAID);
            right -= wide;
            boolean hot = hit(right - 5, y - 10, wide + 10, 20, () -> {
                order = one;
                sort();
                scrollTo(0);
                paint();
            });
            write(gc, word, right, y, one == order ? Color.WHITE : hot ? TEXT : QUIET, FineSigns.SAID);
            if (one == order) {
                line(gc, right, y + 9, right + wide, y + 9, FineSigns.VIOLET);
            }
            right -= 16;
        }
        line(gc, 0, y + 14, w, y + 14, FineSigns.HAIR);
    }

    private void rows(GraphicsContext gc, double w, double h, Color colour) {
        int columns = columns(w);
        int lines = (int) Math.ceil((double) keys.size() / columns);
        double wide = (w - (columns - 1) * GAP) / columns;
        double top = LIST + 22 - offset();
        long most = keys.stream().mapToLong(Key::bytes).max().orElse(1);
        int first = Math.max(0, (int) ((head() - top) / ROW));
        int last = Math.min(lines, (int) ((h - top) / ROW) + 1);
        String[] fixed = family.alone() ? new String[]{family.pattern()} : family.pattern().split("\\*", -1);
        for (int line = first; line < last; line++) {
            for (int column = 0; column < columns; column++) {
                int at = column * lines + line;
                if (at < keys.size()) {
                    key(gc, keys.get(at), fixed, column * (wide + GAP), Math.round(top + line * ROW), wide, most, colour);
                }
            }
        }
    }

    private void key(GraphicsContext gc, Key key, String[] fixed, double x, double y, double wide, long most, Color colour) {
        double middle = y + ROW / 2;
        boolean hot = onKey != null && middle > head() && hit(x, y, wide, ROW, () -> onKey.accept(key));
        if (hot) {
            gc.setFill(PICKED);
            gc.fillRect(x, y + 1, wide, ROW - 2);
        }
        double end = x + wide - 4;
        String time = key.stays() ? key.idle() > 604_800 ? t("not read in {0}", DataWords.lasts(key.idle())) : ""
                : DataWords.lasts(key.left() / 1000);
        writeTo(gc, time, end, middle, key.stays() ? QUIET : key.left() < 3_600_000 ? MapSigns.AMBER : MUTED, FineSigns.SAID);
        double sizes = end - 108;
        writeTo(gc, Figures.bytes(key.bytes()), sizes, middle, MapSigns.DIM, FineSigns.SAID);
        double bar = sizes - 116;
        gc.setFill(Color.rgb(255, 255, 255, 0.05));
        gc.fillRect(bar, middle - 3, 50, 6);
        gc.setFill(MapSigns.faded(colour, 0.85));
        gc.fillRect(bar, middle - 3, Math.max(2, 50.0 * key.bytes() / Math.max(1, most)), 6);
        name(gc, key.name(), fixed, x + 6, middle, bar - x - 18, hot);
    }

    /** What they all have in their name is told in a lower voice than what sets one apart. */
    private static void name(GraphicsContext gc, String name, String[] fixed, double x, double y, double room, boolean hot) {
        String its = fit(name, FineSigns.LINE, room);
        int at = 0;
        for (int i = 0; i < fixed.length && at < its.length(); i++) {
            int found = fixed.length == 1 ? 0 : i == 0 ? 0 : fixed[i].isEmpty() ? its.length() : its.indexOf(fixed[i], at);
            if (found < 0) {
                break;
            }
            x += write(gc, its.substring(at, found), x, y, hot ? Color.WHITE : TEXT, FineSigns.LINE);
            int end = Math.min(its.length(), found + fixed[i].length());
            x += write(gc, its.substring(found, end), x, y, fixed.length == 1 ? TEXT : MUTED, FineSigns.LINE);
            at = end;
        }
        write(gc, its.substring(Math.min(at, its.length())), x, y, hot ? Color.WHITE : TEXT, FineSigns.LINE);
    }
}
