package com.kubo.ui.databases;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.Calls.Caller;
import com.kubo.databases.Calls.Who;
import com.kubo.databases.Flaw;
import com.kubo.databases.Held;
import com.kubo.databases.Held.Part;
import com.kubo.databases.Held.State;
import com.kubo.databases.Store;
import com.kubo.databases.redis.RedisFacts;
import com.kubo.ui.Figures;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import com.kubo.ui.docker.BoxSigns;
import com.kubo.ui.drawn.DrawnMap;
import java.util.ArrayList;
import java.util.List;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/**
 * Every database on one map: who calls it, the port it answers on, what it keeps its data in, what is in it, and where that is on
 * the disk. Those that are not on the server stand outside its wall.
 */
final class DataMap extends DrawnMap {

    private static final double CALLERS = 56;
    private static final double TURN = 236;
    private static final double PORT = 258;
    private static final double ENGINE = 344;
    private static final double ENGINE_WIDE = 88;
    private static final double SAID_AT = 452;
    private static final double KEPT = 146;
    private static final double FULL = 100;
    private static final double SHORT = 66;
    private static final double AWAY = 62;
    private static final double CALLER = 26;
    /** What the place of one more takes under the others. */
    private static final double NEXT = 52;

    private Data data = Data.EMPTY;
    private DataHands hands;
    private boolean making;

    void setHands(DataHands hands) {
        this.hands = hands;
    }

    /** Whether a new one is on its way. */
    void setMaking(boolean its) {
        making = its;
    }

    void show(Data data) {
        this.data = data;
        paint();
    }

    // How much room there is

    private int across(int width) {
        return Math.max(1, (int) ((width - RIGHT) / 196));
    }

    /** How much further down the wall is, for the databases there are outside of it. */
    private double outside(double w) {
        int many = data.away().size() + 1;
        int lines = (many + across((int) w) - 1) / across((int) w);
        return Math.max(0, lines - 1) * AWAY;
    }

    private double row(double w, double h) {
        double room = h - TOP - outside(w) - NEXT;
        return data.here().size() * FULL <= room ? FULL : SHORT;
    }

    @Override
    protected double content(double width) {
        return TOP + outside(width) + data.here().size() * row(width, getHeight()) + 8 + (data.here().isEmpty() ? 0 : NEXT);
    }

    // Drawing

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        double up = -Math.round(offset());
        List<Held> open = data.here().stream().filter(one -> data.open(one.store()) != null).toList();
        double more = outside(w);
        world(gc, up, t, !open.isEmpty(), open.isEmpty() ? t("no way in") : open.size() == 1 ? t("1 database open")
                : t("{0} databases open", open.size()));
        if (more > 0 && !open.isEmpty()) {
            line(gc, TRUNK + 0.5, up + WALL, TRUNK + 0.5, up + WALL + more, MapSigns.faded(MapSigns.MAGENTA, 0.8));
        }
        away(gc, w, up);
        double wall = up + WALL + more;
        String many = data.here().isEmpty() ? "" : data.here().size() == 1 ? t("1 database") : t("{0} databases", data.here().size());
        boolean refused = data.refused() && !data.here().isEmpty();
        // Those that Docker runs are not known: the map would look whole without them.
        wall(gc, w, wall, data.server(), refused ? many + "  \u00b7  " + t("docker answers only root") : many, refused ? t("turn root on") : "",
                refused && hands != null ? hands::root : null, !open.isEmpty(), 0);
        double top = wall + TOP - WALL;
        double row = row(w, h);
        if (data.here().isEmpty()) {
            none(gc, w, top);
            return;
        }
        double last = 0;
        for (int i = 0; i < data.here().size(); i++) {
            if (open.contains(data.here().get(i))) {
                last = top + i * row;
            }
        }
        if (last > 0) {
            gc.setStroke(MapSigns.faded(MapSigns.MAGENTA, 0.7));
            gc.setLineWidth(1.3);
            gc.strokeLine(TRUNK + 0.5, wall + 4, TRUNK + 0.5, last - 1);
        }
        for (int i = 0; i < data.here().size(); i++) {
            double y = top + i * row;
            if (y < h && y + row > 0) {
                one(gc, data.here().get(i), w, y, row);
            }
        }
        double next = top + data.here().size() * row + 2;
        if (data.read() && next < h) {
            ghost(gc, ENGINE, next, 300, 40, making ? t("a new one, on its way") : t("a new database"), hands == null ? null : hands::make);
        }
    }

    private void none(GraphicsContext gc, double w, double y) {
        if (!data.read()) {
            return;
        }
        DataSigns.engine(gc, Store.Kind.REDIS, 60, y + 32, 76, 34, 0, false, true);
        DataSigns.engine(gc, Store.Kind.POSTGRES, 150, y + 32, 60, 40, 0, false, true);
        DataSigns.engine(gc, Store.Kind.MONGO, 224, y + 32, 60, 40, 0, false, true);
        double x = 310;
        write(gc, t("no database on this server"), x, y + 22, TEXT, FineSigns.WHO);
        if (data.refused()) {
            x += write(gc, t("docker answers only root"), x, y + 44, QUIET, FineSigns.LINE) + 14;
        }
        if (data.refused()) {
            verb(gc, t("turn root on"), x, y + 44, Color.WHITE, hands == null ? null : hands::root);
        }
        ghost(gc, 60, y + 74, 300, 44, making ? t("a new one, on its way") : t("a new database"), hands == null ? null : hands::make);
    }

    // Those that are not on the server

    private void away(GraphicsContext gc, double w, double up) {
        int across = across((int) w);
        double wide = (w - RIGHT - (across - 1) * 12) / across;
        for (int i = 0; i <= data.away().size(); i++) {
            double x = RIGHT + i % across * (wide + 12);
            double y = up + 6 + i / across * AWAY;
            if (i == data.away().size()) {
                ghost(gc, x, y, wide, 48, t("a database elsewhere"), t("one elsewhere"), hands == null ? null : () -> hands.add(null));
                return;
            }
            Held held = data.away().get(i);
            Store store = held.store();
            boolean hot = hands != null && hit(x, y, wide, 48, () -> hands.open(held));
            boolean known = held.state() != State.READING;
            FineSigns.box(gc, x, y, wide, 48, DataSigns.colour(store.kind()), hot ? 0.1 : 0.03,
                    MapSigns.faded(DataSigns.colour(store.kind()), hot ? 0.9 : 0.35), 1);
            DataSigns.engine(gc, store.kind(), x + 9, y + 24, 38, 24, share(held), hot, !known);
            double at = x + 57;
            write(gc, cut(DataWords.name(store.called(), FineSigns.STRONG, x + wide - at - 6), FineSigns.STRONG, x + wide - at - 6), at, y + 16,
                    hot ? Color.WHITE : TEXT, FineSigns.STRONG);
            write(gc, cut(under(held, x + wide - at - 6), FineSigns.SAID, x + wide - at - 6), at, y + 33,
                    held.state() == State.LOCKED ? MapSigns.AMBER : held.state() == State.SILENT
                    ? FineSigns.FAULT : QUIET, FineSigns.SAID);
        }
    }

    /** What is said of one that is elsewhere: as much of it as there is room for. */
    private String under(Held held, double room) {
        Store store = held.store();
        if (held.state() == State.LOCKED || held.state() == State.SILENT) {
            return held.state() == State.LOCKED ? t("password wanted") : t("does not answer");
        }
        boolean alike = data.away().stream().filter(one -> one.store().called().equals(store.called())).count() > 1;
        List<String> all = new ArrayList<>();
        if (held.redis().known()) {
            all.addAll(List.of(Figures.bytes(held.bytes()), DataWords.keys(held.redis().keys())));
        } else if (!held.parts().isEmpty()) {
            all.add(held.parts().size() + held.more() > 1 ? t("{0} databases", held.parts().size() + held.more()) : held.parts().get(0).name());
            all.add(Figures.bytes(held.bytes()));
        } else {
            all.add(store.kind().word() + (held.said().isEmpty() ? "" : "  " + held.said()));
            alike |= held.said().isEmpty();
        }
        if (alike) {
            all.add(0, String.valueOf(store.port()));
        }
        while (all.size() > 1 && width(String.join("  ·  ", all), FineSigns.SAID) > room) {
            all.remove(all.size() - 1);
        }
        return String.join("  ·  ", all);
    }

    // One of the server

    private static double share(Held held) {
        RedisFacts facts = held.redis();
        return facts.known() && facts.most() > 0 ? (double) facts.used() / facts.most() : facts.known() ? Math.max(0.08, facts.room() == 0 ? 0.3
                : (double) facts.used() / facts.room()) : held.state() == State.READ ? 1 : 0;
    }

    private void one(GraphicsContext gc, Held held, double w, double top, double row) {
        Store store = held.store();
        double y = Math.round(top + (row == FULL ? 38 : 30));
        Color colour = DataSigns.colour(store.kind());
        boolean off = !store.runs();
        boolean hot = hands != null && hit(ENGINE - 6, top, w - ENGINE - KEPT, row - 6, () -> hands.open(held));
        if (hot) {
            gc.setFill(HOVER);
            gc.fillRect(ENGINE - 12, top, w - ENGINE + 12, row - 8);
        }
        port(gc, held, y, top);
        callers(gc, held, y, row);
        DataSigns.engine(gc, store.kind(), ENGINE, y, ENGINE_WIDE, 40, share(held), hot, off);
        said(gc, held, w, y, row, hot);
        kept(gc, held, w, y, row);
    }

    private void port(GraphicsContext gc, Held held, double y, double top) {
        Store store = held.store();
        Flaw open = data.open(store);
        Store.Door here = store.doors().stream().filter(Store.Door::here).findFirst().orElse(null);
        Store.Door wide = store.wide();
        Color ink = open != null ? DataWords.ink(open) : !store.runs() ? BoxSigns.OFF : wide != null || here != null ? MapSigns.GREEN
                : MapSigns.MUTED;
        String words = String.valueOf(wide != null ? wide.port() : here != null ? here.port() : store.port());
        double chip = FineSigns.chip(words);
        if (open != null) {
            // From the world straight to its port.
            double over = top - 1;
            FineSigns.cable(gc, Strand.bent(FineSigns.ROUND, TRUNK + 0.5, over - 12, TRUNK + 0.5, over, PORT + chip / 2, over, PORT + chip / 2,
                    y - 12),
                    MapSigns.faded(ink, 0.9), 1.5);
            MapSigns.arrow(gc, PORT + chip / 2 - 14, over, 1, ink);
        }
        line(gc, PORT + chip, y, ENGINE, y, MapSigns.faded(ink, 0.8));
        boolean hot = hands != null && hit(PORT - 2, y - 12, chip + 4, 24, () -> hands.port(store));
        FineSigns.chip(gc, PORT, y, chip, 21, words, ink, hot);
        String whom = !store.runs() ? "" : open != null ? t("everyone") : wide != null ? t("the firewall") : here != null || !store.docker()
                ? t("the server") : t("inside");
        write(gc, whom, PORT + Math.max(0, (chip - width(whom, FineSigns.SMALLEST)) / 2), y + 20, open != null ? ink : QUIET, FineSigns.SMALLEST);
    }

    private void callers(GraphicsContext gc, Held held, double y, double row) {
        List<Caller> all = held.callers();
        int room = row == FULL ? 3 : 2;
        int shown = all.size() > room ? room - 1 : all.size();
        int lines = all.size() > room ? room : all.size();
        double first = y - (lines - 1) * CALLER / 2;
        for (int i = 0; i < lines; i++) {
            double at = Math.round(first + i * CALLER);
            if (i == shown) {
                int rest = all.size() - shown;
                int count = all.subList(shown, all.size()).stream().mapToInt(Caller::count).sum();
                double x = CALLERS;
                for (int j = 0; j < Math.min(3, rest); j++) {
                    BoxSigns.tiny(gc, x + j * 8, at, MapSigns.AMBER, 0.5, BoxSigns.Look.PLAIN);
                }
                write(gc, t("{0} more", rest) + "  " + count, CALLERS + 42, at, MUTED, FineSigns.LINE);
                cable(gc, CALLERS + 46 + width(t("{0} more", rest) + "  " + count, FineSigns.LINE), at, y, MapSigns.AMBER, count, false);
                return;
            }
            Caller caller = all.get(i);
            Color ink = caller.who() == Who.CONTAINER ? MapSigns.AMBER : caller.who() == Who.AWAY ? MapSigns.MAGENTA : MapSigns.CYAN;
            double end = caller(gc, caller, held.store().project(), at, ink);
            cable(gc, end + 6, at, y, ink, caller.count(), hands != null && over(CALLERS, at - 11, end - CALLERS, 22));
        }
    }

    private double caller(GraphicsContext gc, Caller caller, String project, double y, Color ink) {
        String count = String.valueOf(caller.count());
        double most = TURN - 16 - CALLERS - 38 - width(count, FineSigns.LINE) - 8;
        String its = DataWords.who(caller);
        // Whose it is, when it is not one of the same stack.
        String whole = !caller.project().isEmpty() && !caller.project().equals(project) && !its.startsWith(caller.project()) ? caller.project()
                + "-" + its : its;
        // Two short lines rather than half a name.
        boolean fits = width(whole, FineSigns.LINE) <= most;
        List<String> lines = fits ? List.of(whole) : wrapped(whole, FineSigns.SMALLEST, most, 2, "-_./");
        javafx.scene.text.Font font = fits ? FineSigns.LINE : FineSigns.SMALLEST;
        double named = lines.stream().mapToDouble(line -> width(line, font)).max().orElse(0);
        double wide = 38 + named + 8 + width(count, FineSigns.LINE);
        boolean hot = hands != null && hit(CALLERS - 3, y - 11, wide + 6, 22, () -> hands.caller(caller));
        switch (caller.who()) {
            case CONTAINER -> BoxSigns.small(gc, CALLERS, y, ink, 0.5, hot ? BoxSigns.Look.LIT : BoxSigns.Look.PLAIN);
            case PROGRAM -> FineSigns.sign(gc, CALLERS, y, 30, 20, Glyph.Kind.TERMINAL, ink, true);
            case AWAY -> FineSigns.sign(gc, CALLERS, y, 30, 20, Glyph.Kind.GLOBE, ink, true);
        }
        double x = CALLERS + 38;
        for (int i = 0; i < lines.size(); i++) {
            write(gc, lines.get(i), x, y + (i - (lines.size() - 1) / 2.0) * 11, hot ? Color.WHITE : MapSigns.DIM, font);
        }
        x += named + 8;
        x += write(gc, count, x, y, QUIET, FineSigns.LINE);
        return x;
    }

    private void cable(GraphicsContext gc, double from, double y, double to, Color ink, int count, boolean lit) {
        double thick = Math.min(3, 1 + Math.log10(Math.max(1, count)));
        FineSigns.cable(gc, FineSigns.bend(from, y, TURN, PORT - 1, to), MapSigns.faded(ink, lit ? 1 : 0.55), thick);
    }

    private void said(GraphicsContext gc, Held held, double w, double y, double row, boolean hot) {
        Store store = held.store();
        double end = w - KEPT - 14;
        double x = SAID_AT;
        String kind = DataWords.kind(held);
        if (!store.full().equals(store.called())) {
            double room = end - x - width(store.called(), FineSigns.WHO) - width(kind, FineSigns.LINE) - 20;
            x += write(gc, fit(store.project(), FineSigns.WHO, Math.max(90, room)), x, y - 18, MUTED, FineSigns.WHO) + 8;
        }
        String name = fit(store.called(), FineSigns.WHO, end - x - width(kind, FineSigns.LINE) - 12);
        x += write(gc, name, x, y - 18, hot ? Color.WHITE : TEXT, FineSigns.WHO) + 10;
        write(gc, kind, x, y - 18, DataSigns.colour(store.kind()), FineSigns.LINE);
        x = SAID_AT;
        double line = y + 1;
        switch (held.state()) {
            case STOPPED -> {
                x += write(gc, t("stopped"), x, line, FineSigns.FAULT, FineSigns.LINE) + 14;
                verb(gc, t("start"), x, line, Color.WHITE, hands == null ? null : () -> hands.start(store));
            }
            case LOCKED -> {
                cure(gc, t("password wanted"), MapSigns.AMBER, t("give it"), line, end, () -> hands.password(held));
            }
            case CLOSED -> {
                cure(gc, t("only root is told"), QUIET, t("turn root on"), line, end, () -> hands.root());
            }
            case SILENT -> {
                double at = line;
                for (String one : wrapped(held.said().isEmpty() ? t("does not answer") : held.said(), FineSigns.LINE, end - x, 2)) {
                    write(gc, one, x, at, FineSigns.FAULT, FineSigns.LINE);
                    at += 15;
                }
            }
            case READING -> write(gc, t("reading"), x, line, QUIET, FineSigns.LINE);
            case READ -> {
                state(gc, held, x, line, end);
                parts(gc, held, x, y + (row == FULL ? 15 : 13), end - x, row == FULL);
            }
        }
    }

    /** What keeps it from being read, and what lets it: under it where both do not fit. */
    private void cure(GraphicsContext gc, String why, Color ink, String cure, double y, double end, Runnable act) {
        double wide = write(gc, why, SAID_AT, y, ink, FineSigns.LINE) + 14;
        boolean fits = SAID_AT + wide + width(cure, FineSigns.LINE) <= end;
        verb(gc, cure, fits ? SAID_AT + wide : SAID_AT, fits ? y : y + 18, Color.WHITE, hands == null ? null : act);
    }

    private void state(GraphicsContext gc, Held held, double x, double y, double end) {
        List<String> words = new ArrayList<>();
        RedisFacts facts = held.redis();
        if (facts.known()) {
            words.add(facts.most() > 0 ? t("{0} of {1}", Figures.bytes(facts.used()), Figures.bytes(facts.most())) : Figures.bytes(facts.used()));
            words.add(DataWords.keys(facts.keys()));
            words.add(t("{0} a second", DataWords.brief(facts.rate())));
        } else if (held.bytes() >= 0) {
            words.add(Figures.bytes(held.bytes()));
        }
        if (held.store().runs() && held.lines() == 0) {
            words.add(t("nobody connected"));
        }
        double at = x;
        for (String word : words) {
            if (at + width(word, FineSigns.LINE) > end) {
                break;
            }
            at += write(gc, word, at, y, MUTED, FineSigns.LINE) + 16;
        }
    }

    /** What is in it, each with its share. */
    private void parts(GraphicsContext gc, Held held, double x, double y, double wide, boolean named) {
        if (held.parts().isEmpty()) {
            return;
        }
        Color colour = DataSigns.colour(held.store().kind());
        long all = held.parts().stream().mapToLong(Part::bytes).sum();
        List<BoxSigns.Part> parts = new ArrayList<>();
        double[] light = {1, 0.72, 0.5, 0.34};
        double from = 0;
        for (int i = 0; i < held.parts().size(); i++) {
            Part one = held.parts().get(i);
            String name = held.store().kind().sql() ? one.name() + " " + Figures.bytes(one.bytes()) : one.name();
            // What would go past the end is not begun.
            name = from + width(name, FineSigns.SMALLEST) > wide + 8 ? "" : name;
            from += (double) one.bytes() / Math.max(1, all) * wide;
            parts.add(new BoxSigns.Part(one.bytes(), colour, light[Math.min(3, i)], named ? name : "", i == 0 ? MapSigns.DIM : MUTED, false));
        }
        gc.setTextAlign(javafx.scene.text.TextAlignment.LEFT);
        gc.setTextBaseline(javafx.geometry.VPos.CENTER);
        BoxSigns.ribs(gc, x, y, wide, 9, parts, Math.max(1, all), 6);
    }

    /** Where what it holds is on the disk. */
    private void kept(GraphicsContext gc, Held held, double w, double y, double row) {
        Store store = held.store();
        double x = w - KEPT;
        if (store.keeps().isEmpty() && store.volume().isEmpty()) {
            if (store.docker()) {
                Color ink = data.flaws(store).stream().anyMatch(one -> one.kind() == Flaw.Kind.LOOSE) ? MapSigns.AMBER : QUIET;
                BoxSigns.disc(gc, x, y - 4, 20, 22, ink, true);
                write(gc, t("no volume"), x + 30, y - 10, ink, FineSigns.LINE);
                write(gc, t("in the container"), x + 30, y + 6, QUIET, FineSigns.SMALLEST);
            }
            return;
        }
        Color colour = DataSigns.colour(store.kind());
        boolean hot = hands != null && hit(x - 6, y - 26, KEPT + 6, 48, () -> hands.folder(store));
        line(gc, x - 14, y - 4, x - 4, y - 4, MapSigns.faded(colour, 0.5));
        BoxSigns.disc(gc, x, y - 4, 20, 22, hot ? Color.WHITE : colour, false);
        String name = store.volume().isEmpty() ? store.keeps() : store.volume().startsWith(store.project() + "_") && !store.project().isEmpty()
                ? store.volume().substring(store.project().length() + 1) : store.volume();
        if (name.matches("[0-9a-f]{32,}")) {
            name = t("nameless volume");
        }
        List<String> lines = wrapped(name, FineSigns.LINE, KEPT - 30, 3, "/-_.");
        double at = y - 10 - (lines.size() - 1) * 7;
        for (String part : lines) {
            write(gc, part, x + 30, at, hot ? Color.WHITE : MapSigns.DIM, FineSigns.LINE);
            at += 14;
        }
        String size = held.disk() >= 0 ? Figures.bytes(held.disk()) : "";
        write(gc, size, x + 30, at + 1, QUIET, FineSigns.SAID);
        RedisFacts facts = held.redis();
        if (facts.known() && row == FULL) {
            boolean bad = facts.saveFailed() || facts.journalFailed();
            List<String> said = wrapped(bad ? t("the last copy failed") : DataWords.kept(facts, data.now()), FineSigns.SMALLEST, KEPT - 30, 2, " ");
            at += size.isEmpty() ? 2 : 16;
            for (String part : said) {
                write(gc, part, x + 30, at, bad ? FineSigns.FAULT : QUIET, FineSigns.SMALLEST);
                at += 12;
            }
        }
    }
}
