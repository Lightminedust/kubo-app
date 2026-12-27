package com.kubo.ui.databases.redis;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.Store;
import com.kubo.databases.redis.RedisFacts;
import com.kubo.databases.redis.RedisWish;
import com.kubo.ui.Figures;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import com.kubo.ui.databases.DataSigns;
import com.kubo.ui.databases.DataWords;
import com.kubo.ui.docker.BoxSigns;
import com.kubo.ui.drawn.DrawnMap;
import java.util.List;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/** What the settings of a Redis come to: who gets in, how much of the server it may take, what goes once it is full, what is on the disk. */
final class SetMap extends DrawnMap {

    private static final double WHO = 40;
    private static final double MEMORY = 168;
    private static final double DISK = 360;

    private Room room;
    private RedisWish wish;
    private boolean locked;
    private java.util.function.Consumer<SetSide.Part> onPart;

    void setOnPart(java.util.function.Consumer<SetSide.Part> onPart) {
        this.onPart = onPart;
    }

    /** @param locked whether it will ask for a password */
    void show(Room room, RedisWish wish, boolean locked) {
        this.room = room;
        this.wish = wish;
        this.locked = locked;
        paint();
    }

    @Override
    protected double content(double width) {
        return DISK + 150;
    }

    private boolean part(double y, double tall, double w, SetSide.Part part) {
        return onPart != null && hit(0, y, w, tall, () -> onPart.accept(part));
    }

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        if (room == null) {
            return;
        }
        double up = -Math.round(offset());
        people(gc, w, up);
        memory(gc, w, up + MEMORY);
        disk(gc, w, up + DISK);
    }

    private static Color ink(boolean changed, Color colour) {
        return changed ? MapSigns.CYAN : colour;
    }

    // Who gets in

    private void people(GraphicsContext gc, double w, double up) {
        boolean hot = part(up, 104, w, SetSide.Part.PASSWORD);
        heading(gc, t("who gets in"), hot ? Color.WHITE : MapSigns.AMBER, "", 0, w, up + 10);
        double y = up + WHO + 18;
        Store store = room.held().store();
        boolean open = room.flaws().stream().anyMatch(one -> one.kind() == com.kubo.databases.Flaw.Kind.OPEN
                || one.kind() == com.kubo.databases.Flaw.Kind.KNOCKED);
        double x = 0;
        if (open) {
            FineSigns.sign(gc, x, y, 30, 20, Glyph.Kind.GLOBE, MapSigns.MAGENTA, true);
            x += 38 + write(gc, t("everyone"), x + 38, y, MapSigns.MAGENTA, FineSigns.LINE) + 18;
        }
        for (com.kubo.databases.Calls.Caller one : room.callers()) {
            String name = DataWords.who(one);
            if (x + 60 + width(name, FineSigns.LINE) > w * 0.5) {
                x += write(gc, "…", x, y, QUIET, FineSigns.LINE) + 12;
                break;
            }
            BoxSigns.small(gc, x, y, MapSigns.AMBER, 0.5, BoxSigns.Look.PLAIN);
            x += 38 + write(gc, name, x + 38, y, MapSigns.DIM, FineSigns.LINE) + 18;
        }
        double gate = w * 0.62;
        boolean changed = wish.changed("requirepass");
        Color ink = ink(changed, locked ? MapSigns.GREEN : open ? FineSigns.FAULT : MapSigns.MUTED);
        line(gc, x, y, gate - 10, y, MapSigns.faded(ink, 0.7));
        FineSigns.sign(gc, gate - 10, y, 34, 26, locked ? Glyph.Kind.LOCK : Glyph.Kind.KEY, ink, locked);
        line(gc, gate + 24, y, w - 96, y, MapSigns.faded(ink, 0.7));
        DataSigns.engine(gc, Store.Kind.REDIS, w - 94, y + 2, 88, 38, 0.4, false, false);
        String said = locked ? t("a password") : t("no password");
        write(gc, said, gate + 7 - width(said, FineSigns.SAID) / 2, y + 26, ink, FineSigns.SAID);
        write(gc, t("{0} at most", DataWords.many(wish.figure("maxclients"))), 0, y + 26, QUIET, FineSigns.SAID);
        if (store.doors().isEmpty() && store.docker()) {
            String net = t("only from its network");
            writeTo(gc, net, w - 4, y + 32, QUIET, FineSigns.SMALLEST);
        }
    }

    // What it may take

    private void memory(GraphicsContext gc, double w, double y) {
        RedisFacts facts = room.facts();
        long server = Math.max(1, facts.figure("total_system_memory"));
        long most = wish.figure("maxmemory");
        boolean hot = part(y, 170, w, SetSide.Part.LIMIT);
        heading(gc, t("its memory"), hot ? Color.WHITE : FineSigns.VIOLET, "", 0, w, y + 10);
        // The whole of the server, and in it what it may take: near its own size, or it could not be seen.
        double top = y + 62;
        long scale = most > 0 && most * 3 < server ? most * 3 : server;
        double wide = w - 2;
        int all = (int) (wide / 6);
        int used = (int) Math.max(1, Math.round((double) facts.used() / scale * all));
        int limit = most <= 0 ? all : (int) Math.max(used, Math.min(all, Math.round((double) most / scale * all)));
        boolean changed = wish.changed("maxmemory");
        for (int i = 0; i < all; i++) {
            gc.setFill(i < used ? FineSigns.VIOLET : i < limit ? MapSigns.faded(FineSigns.VIOLET, 0.24) : Color.rgb(255, 255, 255, 0.05));
            gc.fillRect(i * 6, top, 3.6, 34);
        }
        String now = Figures.bytes(facts.used());
        write(gc, now, 0, top + 48, TEXT, FineSigns.STRONG);
        Color ink = ink(changed, most > 0 ? MapSigns.GREEN : MapSigns.AMBER);
        if (most > 0) {
            double at = limit * 6 - 1.5;
            gc.setStroke(ink);
            gc.setLineWidth(1.8);
            gc.strokeLine(at, top - 8, at, top + 40);
            String said = Figures.bytes(most);
            write(gc, said, Math.max(0, Math.min(at - width(said, FineSigns.STRONG) / 2, w - width(said, FineSigns.STRONG))), top - 17, ink,
                    FineSigns.STRONG);
            // What happens there.
            String policy = wish.get("maxmemory-policy");
            boolean refuses = policy.equals("noeviction");
            boolean other = wish.changed("maxmemory-policy");
            String then = DataWords.full(policy);
            Color colour = ink(other, refuses ? MapSigns.AMBER : MapSigns.DIM);
            double from = Math.min(at, w - width(then, FineSigns.LINE) - 34);
            if (refuses) {
                BoxSigns.cross(gc, from + 6, top + 48, 4, colour);
            } else {
                MapSigns.arrow(gc, from + 8, top + 48, 1, colour);
            }
            write(gc, then, from + 20, top + 48, colour, FineSigns.LINE);
        } else {
            String said = t("no limit");
            writeTo(gc, said, w, top - 17, ink, FineSigns.STRONG);
        }
        String size = scale == server ? t("all the memory of the server: {0}", Figures.bytes(server))
                : t("the server has {0}", Figures.bytes(server));
        write(gc, size, 0, top + 68, QUIET, FineSigns.SAID);
    }

    // What is on the disk

    private void disk(GraphicsContext gc, double w, double y) {
        boolean hot = part(y, 140, w, SetSide.Part.COPIES);
        heading(gc, t("on the disk"), hot ? Color.WHITE : MapSigns.GREEN, "", 0, w, y + 10);
        double middle = y + 62;
        boolean copies = wish.changed("save");
        boolean journal = wish.changed("appendonly");
        if (wish.forgetful()) {
            BoxSigns.disc(gc, 2, middle, 24, 26, MapSigns.AMBER, true);
            write(gc, t("nothing is kept: all of it is lost at the next restart"), 42, middle, ink(copies || journal, MapSigns.AMBER),
                    FineSigns.LINE);
            return;
        }
        List<RedisWish.Rhythm> all = wish.rhythm().stream().sorted(java.util.Comparator.comparingLong(RedisWish.Rhythm::seconds)).toList();
        double x = 0;
        Color ink = ink(copies, FineSigns.VIOLET);
        if (!all.isEmpty()) {
            line(gc, 0, middle, w * (wish.journal() ? 0.56 : 0.9), middle, MapSigns.faded(ink, 0.5));
            double each = w * (wish.journal() ? 0.56 : 0.9) / all.size();
            for (RedisWish.Rhythm one : all) {
                x += each;
                BoxSigns.disc(gc, x - 24, middle, 20, 22, ink, false);
                String when = t("after {0}", DataWords.lasts(one.seconds()));
                writeTo(gc, when, x, middle - 22, TEXT, FineSigns.LINE);
                writeTo(gc, one.changes() == 1 ? t("if 1 change") : t("if {0} changes", DataWords.brief(one.changes())), x, middle + 24, MUTED,
                        FineSigns.SAID);
            }
        }
        if (wish.journal()) {
            double from = all.isEmpty() ? 0 : w * 0.62;
            Color colour = ink(journal, MapSigns.GREEN);
            for (int i = 0; i < 7; i++) {
                gc.setFill(MapSigns.faded(colour, 0.9 - i * 0.1));
                gc.fillRect(from, middle - 12 + i * 4, i % 3 == 0 ? 60 : i % 3 == 1 ? 44 : 52, 1.8);
            }
            write(gc, t("each change written down"), from + 72, middle - 8, colour, FineSigns.LINE);
            String often = switch (wish.get("appendfsync")) {
                case "always" -> t("at once");
                case "no" -> t("when the server wants");
                default -> t("every second");
            };
            write(gc, often, from + 72, middle + 9, MUTED, FineSigns.SAID);
        }
    }
}
