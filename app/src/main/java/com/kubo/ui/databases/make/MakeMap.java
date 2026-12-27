package com.kubo.ui.databases.make;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.make.Asked;
import com.kubo.databases.make.Asked.Reach;
import com.kubo.databases.make.Flavour.Extra;
import com.kubo.databases.make.Making;
import com.kubo.databases.make.NewStore;
import com.kubo.databases.make.Part;
import com.kubo.ui.ClickMap;
import com.kubo.ui.Figures;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow.Strand;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import com.kubo.ui.databases.DataSigns;
import com.kubo.ui.docker.BoxSigns;
import com.kubo.ui.Earth;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/** What is being made: who will reach it and by which port, what it is, what it may take, and where its data will be. */
final class MakeMap extends ClickMap {

    static final double TALL = 206;
    private static final double MIDDLE = 122;
    private static final double WHO = 16;
    private static final double OUT = 226;
    private static final double IN = 312;
    private static final double ENGINE = 388;
    private static final double WIDE = 104;
    private static final double SAID = 512;
    private static final double KEPT = 168;

    private final Consumer<Part> onPart;
    private Making its;
    private NewStore store;
    private long memory;
    /** Whether it is there: until then its ways are only drawn. */
    private boolean made;
    private boolean working;

    MakeMap(Consumer<Part> onPart) {
        super(true);
        this.onPart = onPart;
        setMinHeight(TALL);
        setPrefHeight(TALL);
        setMaxHeight(TALL);
    }

    /** @param memory what the server has, 0 when it is not known */
    void show(Making its, long memory, boolean working, boolean made) {
        this.its = its;
        store = its.store();
        this.memory = memory;
        this.working = working;
        this.made = made;
        paint();
    }

    private boolean at(double x, double y, double wide, double tall, Part part) {
        return !working && !made && hit(x, y, wide, tall, () -> onPart.accept(part));
    }

    private void way(GraphicsContext gc, Strand strand, Color colour, double t, double shift) {
        if (made) {
            FineSigns.cable(gc, strand, MapSigns.faded(colour, 0.85), 1.5);
        } else {
            FineSigns.dashed(gc, strand, MapSigns.faded(colour, 0.7), 1.3);
        }
    }

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        if (store == null) {
            return;
        }
        Asked its = store.asked();
        Color colour = DataSigns.colour(its.flavour().kind());
        reach(gc, its, t);
        boolean hot = at(ENGINE - 6, MIDDLE - 46, WIDE + 12, 86, Part.ENGINE);
        line(gc, IN + FineSigns.chip(String.valueOf(its.flavour().port())), MIDDLE, ENGINE, MIDDLE, MapSigns.faded(colour, 0.7));
        DataSigns.engine(gc, its.flavour().kind(), ENGINE, MIDDLE, WIDE, 66, 1, hot || made, false);
        image(gc, its, colour);
        said(gc, its, w, colour);
        limit(gc, its);
        kept(gc, its, w, colour);
    }

    // Who reaches it

    private void reach(GraphicsContext gc, Asked its, double t) {
        boolean all = its.reach() == Reach.EVERYBODY;
        boolean here = its.reach() != Reach.PROJECT;
        String port = String.valueOf(its.port());
        String inside = String.valueOf(its.flavour().port());
        double chip = FineSigns.chip(port);
        boolean hot = at(WHO - 6, 8, OUT + chip - WHO + 12, MIDDLE - 2 + 16 - 8, Part.REACH);
        Color world = all ? MapSigns.MAGENTA : FineSigns.DEAD;
        Earth.draw(gc, WHO + 20, 34, 19, t, world);
        write(gc, t("internet"), WHO + 50, 28, all ? MapSigns.MAGENTA : QUIET, FineSigns.HEAD);
        write(gc, all ? t("comes in") : t("stays out"), WHO + 50, 44, QUIET, FineSigns.SAID);
        Color server = here ? MapSigns.CYAN : FineSigns.DEAD;
        FineSigns.sign(gc, WHO + 5, MIDDLE, 30, 20, Glyph.Kind.SERVER, server, here);
        double end = WHO + 46 + write(gc, t("this server"), WHO + 46, MIDDLE, here ? MapSigns.DIM : QUIET, FineSigns.LINE);
        if (all) {
            way(gc, Strand.bent(FineSigns.ROUND, WHO + 20.5, 56, WHO + 20.5, 78, OUT + chip / 2, 78, OUT + chip / 2, MIDDLE - 13), MapSigns.MAGENTA,
                    t, 0);
            MapSigns.arrow(gc, OUT + chip / 2 - 16, 78, 1, MapSigns.MAGENTA);
        }
        if (here) {
            way(gc, Strand.line(end + 10, MIDDLE, OUT - 2, MIDDLE), MapSigns.CYAN, t, 0.3);
            way(gc, Strand.line(OUT + chip, MIDDLE, IN - 2, MIDDLE), all ? MapSigns.MAGENTA : MapSigns.GREEN, t, 0.5);
            FineSigns.chip(gc, OUT, MIDDLE, chip, 22, port, all ? MapSigns.MAGENTA : MapSigns.GREEN, hot);
        } else {
            FineSigns.dashed(gc, Strand.line(end + 10, MIDDLE, OUT, MIDDLE), FineSigns.UNDER, 1.2);
            BoxSigns.cross(gc, OUT + 8, MIDDLE, 5, FineSigns.DEAD);
        }
        List<String> users = its.users();
        double y = MIDDLE + 34;
        for (int i = 0; i < Math.min(2, users.size()); i++) {
            boolean more = i == 1 && users.size() > 2;
            BoxSigns.small(gc, WHO + 5, y, MapSigns.AMBER, 0.5, BoxSigns.Look.PLAIN);
            double at = WHO + 46 + write(gc, more ? t("{0} more", users.size() - 1) : cut(users.get(i), FineSigns.LINE, 130), WHO + 46, y,
                    MapSigns.DIM, FineSigns.LINE);
            way(gc, FineSigns.bend(at + 10, y, IN - 26, IN - 2, MIDDLE), MapSigns.AMBER, t, 0.2);
            y += 28;
        }
        if (users.isEmpty() && !store.home().own()) {
            BoxSigns.small(gc, WHO + 5, y, FineSigns.DEAD, 0.5, BoxSigns.Look.OFF);
            write(gc, t("who needs it"), WHO + 46, y, QUIET, FineSigns.LINE);
            at(WHO, y - 12, 180, 24, Part.USERS);
        }
        FineSigns.chip(gc, IN, MIDDLE, FineSigns.chip(inside), 22, inside, DataSigns.colour(its.flavour().kind()), made);
    }

    // What it is

    private void image(GraphicsContext gc, Asked its, Color colour) {
        double x = ENGINE + WIDE / 2;
        BoxSigns.layers(gc, x, 36, 44, 4, made ? 4 : 0, FineSigns.VIOLET);
        way(gc, Strand.line(x, 48, x, MIDDLE - 42), FineSigns.VIOLET, 0, 0);
        String image = (its.extra() == Extra.NONE ? its.flavour().ready().image() : its.extra().image()) + ":" + its.tag();
        boolean hot = at(ENGINE, 10, 300, 42, Part.VERSION);
        write(gc, image, x + 32, 27, hot ? Color.WHITE : FineSigns.VIOLET, FineSigns.LINE);
    }

    private void said(GraphicsContext gc, Asked its, double w, Color colour) {
        double room = w - KEPT - 20 - SAID;
        String name = its.flavour().named() ? its.base() : store.home().own() ? this.its.project() : its.service();
        boolean hot = at(SAID - 6, MIDDLE - 42, room, 24, its.flavour().named() ? Part.BASE : Part.NAME);
        write(gc, name.isEmpty() ? "?" : cut(name, FineSigns.TITLE, room), SAID, MIDDLE - 30, hot ? Color.WHITE : TEXT, FineSigns.TITLE);
        write(gc, its.flavour().called() + " " + version(its.tag()), SAID, MIDDLE - 9, colour, FineSigns.LINE);
        if (its.flavour().named()) {
            Glyph.drawThin(gc, Glyph.Kind.USER, SAID, MIDDLE + 5, 14, MapSigns.CYAN);
            hot = at(SAID - 6, MIDDLE + 2, room, 20, Part.USER);
            write(gc, cut(its.user(), FineSigns.LINE, room - 22), SAID + 21, MIDDLE + 12, hot ? Color.WHITE : MapSigns.DIM, FineSigns.LINE);
        }
        Glyph.drawThin(gc, Glyph.Kind.FILE, SAID, MIDDLE + 26, 14, MapSigns.CYAN);
        hot = at(SAID - 6, MIDDLE + 23, room, 20, store.home().own() ? Part.FOLDER : Part.PROJECT);
        write(gc, cut(store.home().stack().folder(), FineSigns.LINE, room - 22), SAID + 21, MIDDLE + 33, hot ? Color.WHITE : MUTED, FineSigns.LINE);
    }

    static String version(String tag) {
        return tag.replaceFirst("^pg", "").replaceFirst("-(alpine|bookworm|trixie|jammy|noble).*$", "").replaceFirst("^(\\d+)-[\\d.]+$", "$1");
    }

    /** "2 GB", when that is what it is. */
    static String whole(long bytes) {
        return Figures.bytes(bytes).replaceFirst("[.,]0 ", " ");
    }

    /** What it may take of the memory of the server. */
    private void limit(GraphicsContext gc, Asked its) {
        boolean hot = at(ENGINE - 6, MIDDLE + 44, WIDE + 12, 38, Part.MEMORY);
        int ribs = 16;
        double share = its.memory() == 0 ? 1 : memory > 0 ? (double) its.memory() / memory : 0.4;
        int full = (int) Math.max(1, Math.round(Math.min(1, share) * ribs));
        for (int i = 0; i < ribs; i++) {
            gc.setFill(MapSigns.faded(its.memory() == 0 ? MapSigns.MUTED : MapSigns.CYAN, i < full ? hot ? 1 : 0.85 : 0.2));
            gc.fillRect(ENGINE + i * WIDE / ribs, MIDDLE + 48, WIDE / ribs - 2, 8);
        }
        String said = its.memory() == 0 ? t("no limit") : memory > 0 ? t("{0} of {1}", whole(its.memory()), whole(memory)) : whole(its.memory());
        write(gc, said, ENGINE + Math.max(0, (WIDE - width(said, FineSigns.SAID)) / 2), MIDDLE + 68, hot ? TEXT : QUIET, FineSigns.SAID);
    }

    private void kept(GraphicsContext gc, Asked its, double w, Color colour) {
        double x = w - KEPT;
        boolean hot = at(x - 6, MIDDLE - 26, KEPT, 54, Part.DATA);
        way(gc, Strand.line(x - 18, MIDDLE, x - 4, MIDDLE), colour, 0, 0);
        BoxSigns.disc(gc, x, MIDDLE, 24, 28, hot ? Color.WHITE : colour, !made);
        String volume = store.volume();
        String name = volume.isEmpty() ? its.folder() : volume.substring(store.home().stack().name().length() + 1);
        List<String> lines = new ArrayList<>(wrapped(name, FineSigns.LINE, KEPT - 38, 2, "/-_."));
        double y = MIDDLE - 7 - (lines.size() - 1) * 7;
        for (String one : lines) {
            write(gc, one, x + 34, y, hot ? Color.WHITE : MapSigns.DIM, FineSigns.LINE);
            y += 14;
        }
        write(gc, volume.isEmpty() ? t("a folder of the server") : t("a volume of docker"), x + 34, y + 1, QUIET, FineSigns.SMALLEST);
    }
}
