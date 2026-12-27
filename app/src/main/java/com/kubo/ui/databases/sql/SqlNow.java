package com.kubo.ui.databases.sql;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.Db;
import com.kubo.databases.Flaw;
import com.kubo.databases.sql.Scheme;
import com.kubo.databases.sql.SqlFlaw;
import com.kubo.i18n.Words;
import com.kubo.ui.Figures;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.databases.DataWords;
import com.kubo.ui.docker.BoxSigns;
import com.kubo.ui.drawn.SidePane;
import java.util.Comparator;
import java.util.List;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/** A server that speaks SQL now: what to put right, what can be done with the database that is open, what it is asked. */
final class SqlNow extends SidePane {

    interface Hands {
        void cure(Flaw flaw);

        void cure(SqlFlaw flaw);

        void save();

        void bring();

        void rename();

        void drop();

        void live();
    }

    private static final double FLAW = 36;
    private static final double LINE = 21;
    private static final int MOST = 7;

    private SqlRoom room;
    private List<Flaw> doors = List.of();
    private Hands hands;
    private boolean every;
    private boolean live;

    void setHands(Hands hands) {
        this.hands = hands;
    }

    /** @param live who is connected is shown beside: it is not told twice */
    void show(SqlRoom room, List<Flaw> doors, boolean live) {
        this.room = room;
        this.live = live;
        this.doors = doors;
        paint();
    }

    private int flaws() {
        return doors.size() + (every || room.flaws().size() <= MOST ? room.flaws().size() : MOST);
    }

    private List<Db.Session> working() {
        return room.overview() == null ? List.of() : room.overview().sessions().stream().filter(one -> one.active() || one.blocked() || one.stuck())
                .sorted(Comparator.comparing(Db.Session::blocked).reversed().thenComparing(Comparator.comparingLong(Db.Session::since).reversed()))
                .limit(5)
                .toList();
    }

    private List<Db.Slow> slow() {
        return room.overview() == null ? List.of() : room.overview().slow().stream().filter(one -> one.database().isEmpty()
                || one.database().equals(room.base())).limit(4).toList();
    }

    @Override
    protected double content(double width) {
        if (room == null) {
            return 0;
        }
        return 6 + TITLE + Math.max(0.5, flaws()) * FLAW + (room.flaws().size() > MOST ? LINE : 0) + (room.base().isEmpty() ? 0 : 12 + TITLE + 58)
                + (live ? 0 : 12
                + TITLE + 34 + Math.max(1, working().size()) * LINE + (slow().isEmpty() ? 0 : 12 + TITLE + slow().size() * 40)) + 8;
    }

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        if (room == null) {
            return;
        }
        double y = 6 - Math.round(offset());
        y = faults(gc, w, y);
        if (!room.base().isEmpty()) {
            y = base(gc, w, y + 12);
        }
        if (!live) {
            y = busy(gc, w, y + 12);
            slow(gc, w, y + 12);
        }
    }

    private double faults(GraphicsContext gc, double w, double y) {
        List<SqlFlaw> flaws = room.flaws();
        int all = doors.size() + flaws.size();
        boolean grave = doors.stream().anyMatch(Flaw::grave) || flaws.stream().anyMatch(SqlFlaw::grave);
        boolean known = room.overview() != null && (room.base().isEmpty() || room.weights() != null);
        head(gc, all > 0 ? t("to fix") : known ? t("nothing to fix") : t("reading"), all > 0 ? grave ? FineSigns.FAULT : MapSigns.AMBER
                : known ? MapSigns.GREEN : MUTED, all == 0 ? "" : String.valueOf(all), w, y);
        y += TITLE;
        for (Flaw flaw : doors) {
            fault(gc, w, y, DataWords.ink(flaw), DataWords.said(flaw), DataWords.detail(flaw), DataWords.cure(flaw), () -> hands.cure(flaw));
            y += FLAW;
        }
        for (SqlFlaw flaw : every || flaws.size() <= MOST ? flaws : flaws.subList(0, MOST)) {
            fault(gc, w, y, SqlWords.ink(flaw), SqlWords.said(flaw), SqlWords.detail(flaw), SqlWords.cure(flaw), () -> hands.cure(flaw));
            y += FLAW;
        }
        if (flaws.size() > MOST) {
            word(gc, every ? t("less") : t("{0} more", flaws.size() - MOST), 18, y - 8, MUTED, FineSigns.SAID, () -> {
                every = !every;
                paint();
            });
            y += LINE;
        }
        return y + (all == 0 ? FLAW * 0.5 : 0);
    }

    private void fault(GraphicsContext gc, double w, double y, Color ink, String said, String detail, String cure, Runnable act) {
        FineSigns.dot(gc, 5, y - 7, ink, 3);
        double end = w - wordTo(gc, cure, w, y - 7, MapSigns.DIM, hands == null ? null : act) - 12;
        write(gc, cut(said, FineSigns.LINE, end - 18), 18, y - 7, ink, FineSigns.LINE);
        write(gc, cut(detail, FineSigns.SAID, w - 18), 18, y + 8, QUIET, FineSigns.SAID);
    }

    private double base(GraphicsContext gc, double w, double y) {
        Scheme scheme = room.scheme();
        head(gc, room.base(), FineSigns.VIOLET, scheme.bytes() <= 0 ? "" : Figures.bytes(scheme.bytes()), w, y);
        y += TITLE;
        // What takes its room: the largest tables, then all the others together.
        List<Scheme.Table> large = scheme.tables().stream().filter(one -> one.bytes() > 0)
                .sorted(Comparator.comparingLong(Scheme.Table::bytes).reversed())
                .limit(3).toList();
        if (!large.isEmpty()) {
            Color[] inks = {MapSigns.CYAN, FineSigns.BLUE, FineSigns.VIOLET};
            BoxSigns.ribs(gc, 0, y - 10, w, 10, java.util.stream.IntStream.range(0, large.size())
                    .mapToObj(i -> new BoxSigns.Part(large.get(i).bytes(),
                    inks[i], 0.9, large.get(i).name(), inks[i], false)).toList(), Math.max(1, scheme.bytes()), 6);
        }
        y += 30;
        double x = 0;
        x += word(gc, t("save a copy"), x, y, MapSigns.DIM, FineSigns.SAID, hands == null ? null : hands::save) + 16;
        x += word(gc, t("import"), x, y, MapSigns.DIM, FineSigns.SAID, hands == null ? null : hands::bring) + 16;
        if (room.held().store().kind() == com.kubo.databases.Store.Kind.POSTGRES) {
            x += word(gc, t("rename"), x, y, MapSigns.DIM, FineSigns.SAID, hands == null ? null : hands::rename) + 16;
        }
        word(gc, t("delete"), x, y, MUTED, FineSigns.SAID, hands == null ? null : hands::drop);
        return y + 28;
    }

    private double busy(GraphicsContext gc, double w, double y) {
        Db.Overview its = room.overview();
        List<Db.Session> working = working();
        long active = its == null ? 0 : its.sessions().stream().filter(Db.Session::active).count();
        head(gc, t("what it does"), MapSigns.CYAN, its == null ? "" : active == 0 ? t("nothing asked") : active == 1 ? t("1 query")
                : t("{0} queries", active), w, y);
        wordTo(gc, t("see it"), w, y, MUTED, hands == null ? null : hands::live);
        y += TITLE;
        if (its != null && its.cacheHit() >= 0) {
            Color ink = its.cacheHit() < 0.9 ? MapSigns.AMBER : MapSigns.GREEN;
            double said = write(gc, t("{0} % read from memory", Math.round(its.cacheHit() * 100)), 0, y, ink, FineSigns.LINE) + 14;
            BoxSigns.ribs(gc, said, y - 4, w - said, 8, List.of(new BoxSigns.Part(its.cacheHit(), ink, 0.85, "", ink, false)), 1, 6);
        }
        y += 26;
        if (working.isEmpty()) {
            write(gc, its == null ? "" : t("nobody asks anything"), 0, y, QUIET, FineSigns.LINE);
            return y + LINE;
        }
        for (Db.Session one : working) {
            Color ink = one.blocked() || one.stuck() ? FineSigns.FAULT : MapSigns.GREEN;
            FineSigns.dot(gc, 5, y, ink, 2.6);
            double end = w - writeTo(gc, DataWords.lasts(one.since()), w, y, one.blocked() || one.stuck() ? ink : MUTED, FineSigns.LINE) - 10;
            double x = 16 + write(gc, fit(SqlWords.who(one), FineSigns.LINE, 110), 16, y, MapSigns.DIM, FineSigns.LINE) + 10;
            write(gc, cut(one.query(), FineSigns.SAID, end - Math.max(x, 128)), Math.max(x, 128), y, QUIET, FineSigns.SAID);
            y += LINE;
        }
        return y;
    }

    private void slow(GraphicsContext gc, double w, double y) {
        List<Db.Slow> slow = slow();
        if (slow.isEmpty()) {
            return;
        }
        head(gc, Words.context("sql", "what takes its time"), MapSigns.AMBER, "", w, y);
        y += TITLE;
        long all = Math.max(1, room.overview().slow().stream().mapToLong(Db.Slow::totalMs).sum());
        for (Db.Slow one : slow) {
            write(gc, cut(one.query(), FineSigns.SAID, w), 0, y - 6, MapSigns.DIM, FineSigns.SAID);
            double share = (double) one.totalMs() / all;
            BoxSigns.ribs(gc, 0, y + 5, 120, 7, List.of(new BoxSigns.Part(share, MapSigns.AMBER, 0.85, "", MapSigns.AMBER, false)), 1, 6);
            write(gc, Math.round(share * 100) + " %", 128, y + 9, MapSigns.AMBER, FineSigns.SMALLEST);
            writeTo(gc, t("{0} ms each, {1} times", one.meanMs() < 10 ? String.format(java.util.Locale.ROOT, "%.1f", one.meanMs())
                    : String.valueOf(Math.round(one.meanMs())), DataWords.brief(one.calls())), w, y + 9, QUIET, FineSigns.SMALLEST);
            y += 40;
        }
    }
}
