package com.kubo.ui.databases.sql;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.Db;
import com.kubo.databases.sql.SqlPeople;
import com.kubo.databases.sql.SqlPeople.Right;
import com.kubo.databases.sql.SqlTalk.Person;
import com.kubo.i18n.Words;
import com.kubo.ui.ClickMap;
import com.kubo.ui.Figures;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import com.kubo.ui.databases.DataSigns;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/** Who the server lets in, and what leads each of them to the databases: reading, writing, or everything. */
public final class PeopleMap extends ClickMap {

    public interface Hands {
        void person(Person its);

        void base(String name);

        void add();
    }

    private static final double TOP = 46;
    private static final double ROW = 42;

    private SqlRoom room;
    private List<Person> people;
    private Person picked;
    private Hands hands;
    private String over = "";

    public PeopleMap() {
        super(true);
        setOnBlank(() -> pick(null));
    }

    public void setHands(Hands hands) {
        this.hands = hands;
    }

    @Override
    protected double beyond() {
        return 8;
    }

    /** @param people null while they are read */
    public void show(SqlRoom room, List<Person> people, Person picked) {
        this.room = room;
        this.people = people;
        this.picked = picked;
        paint();
    }

    private void pick(Person its) {
        if (hands != null) {
            hands.person(its);
        }
    }

    private List<Db.Database> bases() {
        return room.bases().stream().filter(one -> !one.system()).toList();
    }

    @Override
    protected double content(double width) {
        return people == null ? 0 : TOP + Math.max(people.size(), bases().size()) * ROW + 10;
    }

    public static Color ink(Right right) {
        return switch (right) {
            case NOTHING -> FineSigns.DEAD;
            case READ -> MapSigns.CYAN;
            case WRITE -> MapSigns.AMBER;
            case ALL -> FineSigns.VIOLET;
        };
    }

    public static String said(Right right) {
        return switch (right) {
            case NOTHING -> t("nothing");
            case READ -> Words.context("sql", "reads");
            case WRITE -> t("reads and writes");
            case ALL -> t("everything");
        };
    }

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        if (room == null || people == null) {
            return;
        }
        double up = -Math.round(offset());
        double left = Math.min(330, w * 0.42);
        double right = Math.max(left + 150, w * 0.68);
        double y = up + 14;
        double x = write(gc, t("who gets in"), 0, y, MapSigns.AMBER, NAME) + 12;
        x += write(gc, String.valueOf(people.size()), x, y, QUIET, FineSigns.LINE) + 18;
        String more = "+  " + t("a person");
        double chip = FineSigns.chip(more);
        boolean hot = hit(x, y - 12, chip, 24, () -> hands.add());
        FineSigns.chip(gc, x, y, chip, 22, more, MapSigns.GREEN, hot);
        write(gc, t("its databases"), right, y, MapSigns.CYAN, NAME);
        List<Db.Database> bases = bases();
        List<double[]> ends = new ArrayList<>();
        for (int i = 0; i < people.size(); i++) {
            Person one = people.get(i);
            double from = up + TOP + 12 + i * ROW;
            for (int j = 0; j < bases.size() && !one.all(); j++) {
                Right its = SqlPeople.of(one, bases.get(j).name());
                if (its == Right.NOTHING) {
                    continue;
                }
                double to = up + TOP + 12 + j * ROW;
                boolean dim = picked != null && !same(picked, one) || !over.isEmpty() && !over.equals(bases.get(j).name());
                gc.setStroke(MapSigns.faded(ink(its), dim ? 0.12 : 0.8));
                gc.setLineWidth(its == Right.ALL ? 1.8 : 1.3);
                gc.beginPath();
                gc.moveTo(left, from);
                gc.bezierCurveTo((left + right) / 2, from, (left + right) / 2, to, right - 10, to);
                gc.stroke();
                if (its != Right.READ) {
                    MapSigns.arrow(gc, right - 6, to, 1, MapSigns.faded(ink(its), dim ? 0.12 : 0.9));
                }
                ends.add(new double[]{from, to});
            }
        }
        for (int i = 0; i < people.size(); i++) {
            person(gc, people.get(i), left, up + TOP + 12 + i * ROW);
        }
        String was = over;
        over = "";
        for (int j = 0; j < bases.size(); j++) {
            base(gc, bases.get(j), right, w, up + TOP + 12 + j * ROW);
        }
        if (!was.equals(over)) {
            javafx.application.Platform.runLater(this::paint);
        }
    }

    public static boolean same(Person one, Person other) {
        return one != null && other != null && one.name().equals(other.name()) && one.from().equals(other.from());
    }

    private void person(GraphicsContext gc, Person one, double end, double y) {
        boolean on = same(one, picked);
        boolean hot = hit(0, y - 17, end - 6, 36, () -> pick(on ? null : one));
        boolean lit = on || hot;
        Color ink = one.all() ? FineSigns.VIOLET : one.enters() ? MapSigns.AMBER : FineSigns.DEAD;
        if (on) {
            gc.setFill(PICKED);
            gc.fillRect(0, y - 18, end - 8, 37);
        }
        FineSigns.sign(gc, 6, y, 24, 24, Glyph.Kind.USER, ink, lit);
        long in = room.overview() == null ? 0 : room.overview().sessions().stream().filter(its -> its.user().equals(one.name())).count();
        double right = end - 14;
        if (in > 0) {
            right -= writeTo(gc, in == 1 ? t("1 connected") : t("{0} connected", in), right, y - 6, MapSigns.GREEN, FineSigns.SAID) + 10;
        }
        write(gc, cut(one.name() + (one.from().isEmpty() ? "" : "@" + one.from()), FineSigns.STRONG, right - 40), 40, y - 6,
                lit ? Color.WHITE : one.enters() ? TEXT : MUTED,
                FineSigns.STRONG);
        String said = one.all() ? t("everything, everywhere") : String.join("  \u00b7  ",
                List.of(one.enters() ? "" : t("does not sign in"), one.makes()
                ? t("makes databases") : "", one.until().isEmpty() ? "" : t("until {0}", one.until().split(" ")[0])).stream()
                .filter(its -> !its.isEmpty()).toList());
        write(gc, cut(said, FineSigns.SAID, end - 54), 40, y + 9, one.all() ? FineSigns.VIOLET : QUIET, FineSigns.SAID);
    }

    private void base(GraphicsContext gc, Db.Database one, double x, double w, double y) {
        boolean hot = hit(x - 20, y - 16, w - x + 20, 34, () -> hands.base(one.name()));
        if (hot) {
            over = one.name();
        }
        boolean on = one.name().equals(room.base());
        DataSigns.engine(gc, room.held().store().kind(), x, y, 28, 24, 0, on || hot, false);
        write(gc, cut(one.name(), FineSigns.STRONG, w - x - 38), x + 38, y - 6, on || hot ? Color.WHITE : TEXT, FineSigns.STRONG);
        // What the one that is picked may do there, else what it weighs.
        Right its = picked == null ? null : SqlPeople.of(picked, one.name());
        write(gc, its == null ? Figures.bytes(one.bytes()) : said(its), x + 38, y + 9, its == null ? QUIET : ink(its), FineSigns.SAID);
    }

    /** For whoever goes from one to the next by the keyboard. */
    void next(int way, Consumer<Person> then) {
        if (people == null || people.isEmpty()) {
            return;
        }
        int at = -1;
        for (int i = 0; i < people.size(); i++) {
            at = same(people.get(i), picked) ? i : at;
        }
        then.accept(people.get(Math.max(0, Math.min(people.size() - 1, at + way))));
    }
}
