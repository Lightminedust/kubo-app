package com.kubo.ui.users;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.model.users.Group;
import com.kubo.model.users.Memberships;
import com.kubo.model.users.Memberships.State;
import com.kubo.model.users.UsersReport;
import com.kubo.ui.Face;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.MapSigns;
import com.kubo.ui.StillMap;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The groups, by what being in one gives: who is in each, and what that opens. Those the system keeps for itself wait at the end. */
final class GroupsMap extends StillMap {

    interface Hands {
        void open(Group group);

        /** Makes a new one, or null when that cannot be done from here. */
        Runnable create();
    }

    /** One group with those in it, and what is not settled about one of them. */
    private record Row(Group group, List<Person> people, String note) {
    }

    /** The columns: where the people of a group end, its name, and what it opens. */
    private record Columns(double chip, double wide, double to, double root) {
    }

    private static final double NODE = 26;
    private static final double FROM = 48;
    private static final double TOP = 22;
    private static final double ROW = 38;
    private static final double TITLE = 32;
    private static final double AFTER = 20;
    private static final double SMALL = 32;
    private static final double PITCH = 38;

    private UsersReport report = UsersReport.EMPTY;
    private final Map<Group.Kind, List<Row>> kinds = new LinkedHashMap<>();
    private List<Group> others = List.of();
    private Memberships all = Memberships.of(UsersReport.EMPTY);
    private boolean whole;
    private Hands hands;

    void setHands(Hands hands) {
        this.hands = hands;
    }

    void show(UsersReport read) {
        report = read;
        all = Memberships.of(read);
        kinds.clear();
        List<Group> rest = new ArrayList<>();
        for (Group.Kind kind : Memberships.KINDS) {
            // What the system keeps for itself says nothing of who can do what.
            if (kind == Group.Kind.SYSTEM) {
                rest.addAll(all.occupied(kind));
                rest.addAll(all.empty(kind));
                continue;
            }
            List<Group> shown = new ArrayList<>(all.occupied(kind));
            // A project with nobody in it yet was made to be filled.
            (kind == Group.Kind.PROJECT ? shown : rest).addAll(all.empty(kind));
            if (!shown.isEmpty() || kind == Group.Kind.PROJECT) {
                kinds.put(kind, shown.stream().map(this::row).toList());
            }
        }
        others = rest;
        paint();
    }

    private Row row(Group group) {
        List<Memberships.Link> links = all.of(group);
        String note = links.stream().filter(link -> link.state() == State.WAITS || link.state() == State.LINGERING).findFirst().map(link ->
                t("{0}: {1}", link.account().name(), link.state() == State.WAITS ? t("from its next sign in") : t("taken out, still active")))
                .orElse("");
        return new Row(group, links.stream().map(link -> Person.of(report, link.account())).toList(), note);
    }

    int count() {
        return report.groups().size();
    }

    void showAll(boolean every) {
        whole = every;
        paint();
    }

    static Color colour(Group.Kind kind) {
        return switch (kind) {
            case ROOT -> MapSigns.AMBER;
            case ACCESS -> FineSigns.BLUE;
            case PROJECT -> MapSigns.GREEN;
            default -> Flow.MUTED;
        };
    }

    private static String title(Group.Kind kind) {
        return switch (kind) {
            case ROOT -> Words.context("groups", "as strong as root");
            case ACCESS -> Words.context("groups", "open a part of the system");
            case PROJECT -> Words.context("groups", "made to share");
            case PRIVATE -> Words.context("groups", "of one account");
            case SYSTEM -> "";
        };
    }

    // Where everything is

    private static int cells(double width) {
        return Math.max(1, (int) Math.floor((width - FROM) / 150));
    }

    /** With the one that is asked for at its end. */
    private int rows(Group.Kind kind) {
        return kinds.get(kind).size() + (kind == Group.Kind.PROJECT && create() != null ? 1 : 0);
    }

    private Runnable create() {
        return hands == null ? null : hands.create();
    }

    @Override
    protected double content(double width) {
        double tall = TOP;
        for (Group.Kind kind : kinds.keySet()) {
            tall += rows(kind) == 0 ? 0 : TITLE + rows(kind) * ROW + AFTER;
        }
        int left = others.size();
        return left == 0 ? tall : tall + (whole ? TITLE + (left + cells(width) - 1) / cells(width) * SMALL : TITLE);
    }

    private Columns columns(double w) {
        double wide = 96;
        for (List<Row> rows : kinds.values()) {
            for (Row row : rows) {
                wide = Math.max(wide, FineSigns.chip(row.group().name()));
            }
        }
        wide = Math.min(wide, 170);
        double chip = Math.round(Math.max(FROM + 5 * PITCH, w * 0.44));
        return new Columns(chip, wide, chip + wide + 40, w - 58);
    }

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        Columns its = columns(w);
        List<String> awake = new ArrayList<>();
        double y = TOP - offset();
        for (Group.Kind kind : kinds.keySet()) {
            if (rows(kind) > 0) {
                kind(gc, kind, its, w, h, y, t, awake);
                y += TITLE + rows(kind) * ROW + AFTER;
            }
        }
        if (!others.isEmpty()) {
            others(gc, w, y);
        }
        blinking(awake, t);
    }

    private void kind(GraphicsContext gc, Group.Kind kind, Columns its, double w, double h, double y, double t, List<String> awake) {
        List<Row> rows = kinds.get(kind);
        Color colour = colour(kind);
        double first = y + TITLE + 6;
        double last = first + (rows.size() - 1) * ROW;
        double middle = Math.round((first + last) / 2);
        for (int i = rows.size() - 1; i >= 0; i--) {
            FineSigns.hook(gc, NODE, y + 6, first + i * ROW, FROM - 2, MapSigns.faded(colour, 0.7), 1.3);
        }
        FineSigns.node(gc, NODE, y, colour, true);
        double end = NODE + 14 + write(gc, title(kind), NODE + 14, y, colour, FineSigns.HEAD);
        write(gc, String.valueOf(rows.size()), end + 10, y, MUTED, FineSigns.LINE);
        for (int i = 0; i < rows.size(); i++) {
            double at = first + i * ROW;
            if (at > -60 && at < h + 60) {
                row(gc, rows.get(i), kind, its, w, at, middle, t, awake);
            }
        }
        if (kind == Group.Kind.ROOT) {
            PeopleSigns.root(gc, its.root(), middle, 21, colour, true);
        }
        if (kind == Group.Kind.PROJECT && create() != null) {
            create(gc, its, first + rows.size() * ROW, first - TITLE - 6 + 6);
        }
    }

    private void row(GraphicsContext gc, Row row, Group.Kind kind, Columns its, double w, double y, double middle, double t,
                     List<String> awake) {
        Color colour = colour(kind);
        boolean hot = hands != null && hit(FROM - 6, y - ROW / 2 + 1, w - FROM - 8, ROW - 2, () -> hands.open(row.group()));
        if (hot) {
            gc.setFill(HOVER);
            gc.fillRoundRect(FROM - 6, y - ROW / 2 + 1, w - FROM - 8, ROW - 2, 6, 6);
        }
        double x = people(gc, row, its, y, t, awake);
        Color line = row.people().isEmpty() ? FineSigns.DEAD : colour;
        Flow.Strand in = Flow.Strand.line(x + 8, y, its.chip() - 2, y);
        if (row.people().isEmpty()) {
            FineSigns.dashed(gc, in, line, 1.2);
        } else {
            FineSigns.cable(gc, in, MapSigns.faded(line, 0.8), 1.4);
            FineSigns.dot(gc, x + 8, y, FineSigns.START, 2.4);
        }
        double wide = Math.min(its.wide(), FineSigns.chip(row.group().name()));
        FineSigns.chip(gc, its.chip(), y, wide, 24, cut(row.group().name(), hot ? FineSigns.STRONG : FineSigns.LINE, wide - 14), line, hot);
        opens(gc, row, kind, its, w, y, its.chip() + wide, middle);
    }

    /** Their faces, then their names as far as there is room. Gives back where that ends. */
    private double people(GraphicsContext gc, Row row, Columns its, double y, double t, List<String> awake) {
        List<Person> people = row.people();
        double room = its.chip() - 34 - FROM;
        if (people.isEmpty()) {
            return FROM + write(gc, t("nobody"), FROM, y, QUIET, FineSigns.LINE);
        }
        int most = Math.min(people.size(), (int) Math.floor((room - 30) / PITCH));
        double x = FROM;
        for (int i = 0; i < most; i++) {
            Person one = people.get(i);
            PeopleSigns.small(gc, x, y, one.name(), one.look(), PeopleMap.colour(one.power()), false, t);
            if (one.look() == Face.Look.AWAKE) {
                awake.add(one.name());
            }
            x += PITCH;
        }
        if (people.size() > most) {
            return x + 2 + write(gc, "+" + (people.size() - most), x + 2, y, MUTED, FineSigns.LINE);
        }
        double left = room - (x - FROM) - 6;
        String names = String.join(", ", people.stream().map(Person::name).toList());
        if (Flow.width(names, FineSigns.LINE) > left) {
            // Cut after a whole name, or not said at all: their faces are there.
            String some = people.get(0).name() + (people.size() > 1 ? " +" + (people.size() - 1) : "");
            names = Flow.width(some, FineSigns.LINE) <= left ? some : "";
        }
        boolean noted = !row.note().isEmpty() && Flow.width(row.note(), FineSigns.SMALLEST) <= left;
        double wide = names.isEmpty() ? 0 : write(gc, names, x + 4, noted ? y - 7 : y, TEXT, FineSigns.LINE);
        if (noted) {
            wide = Math.max(wide, write(gc, row.note(), x + 4, names.isEmpty() ? y : y + 8, MapSigns.AMBER, FineSigns.SMALLEST));
        }
        return wide == 0 ? x - 6 : x + 4 + wide;
    }

    /** What being in it gives: root for the first ones, a part of the system, the folders that are shared. */
    private void opens(GraphicsContext gc, Row row, Group.Kind kind, Columns its, double w, double y, double from, double middle) {
        boolean empty = row.people().isEmpty();
        Color colour = empty ? FineSigns.DEAD : colour(kind);
        String words = kind == Group.Kind.ROOT ? row.group().sudoGroup() ? t("sudo, its password") : t("nothing is asked") : kind
                == Group.Kind.PROJECT ? t("its folders") : AccountWords.gives(report, row.group());
        if (kind == Group.Kind.PRIVATE) {
            write(gc, cut(words, FineSigns.SAID, w - its.to() - 12), its.to(), y, QUIET, FineSigns.SAID);
            return;
        }
        if (kind == Group.Kind.ROOT) {
            boolean asked = row.group().sudoGroup();
            Color ink = asked || empty ? colour : FineSigns.FAULT;
            double turn = its.root() - 62;
            Flow.Strand strand = FineSigns.bend(from + 3, y, turn, its.root() - 30, middle);
            if (empty) {
                FineSigns.dashed(gc, strand, ink, 1.2);
            } else {
                FineSigns.cable(gc, strand, ink, 1.5);
            }
            write(gc, cut(words, FineSigns.SAID, turn - its.to() - 10), its.to(), y - 9, asked || empty ? MUTED : FineSigns.FAULT, FineSigns.SAID);
            return;
        }
        double to = its.to() - 8;
        if (empty) {
            FineSigns.dashed(gc, Flow.Strand.line(from + 3, y, to, y), colour, 1.2);
        } else {
            FineSigns.cable(gc, Flow.Strand.line(from + 3, y, to - 4, y), MapSigns.faded(colour, 0.8), 1.4);
            MapSigns.arrow(gc, to, y, 1, colour);
        }
        double x = its.to() + 4;
        if (kind == Group.Kind.PROJECT) {
            FineSigns.folder(gc, x, y, colour);
            x += 22;
        }
        write(gc, cut(words, FineSigns.LINE, w - x - 12), x, y, empty ? MUTED : TEXT, FineSigns.LINE);
    }

    /** A place for the next one. */
    private void create(GraphicsContext gc, Columns its, double y, double from) {
        String words = t("new group");
        double wide = FineSigns.chip(words) + 16;
        boolean hot = hit(its.chip(), y - 13, wide, 26, create());
        FineSigns.hook(gc, NODE, from, y, FROM - 2, FineSigns.UNDER, 1.2);
        FineSigns.dashed(gc, Flow.Strand.line(FROM, y, its.chip() - 4, y), FineSigns.UNDER, 1.2);
        gc.setStroke(hot ? MapSigns.GREEN : FineSigns.DEAD);
        gc.setLineWidth(1.1);
        gc.setLineDashes(3, 3);
        gc.strokeRoundRect(its.chip() + 0.5, Math.round(y - 12) + 0.5, wide - 1, 23, 7, 7);
        gc.setLineDashes();
        FineSigns.plus(gc, its.chip() + 15, Math.round(y) + 0.5, hot ? MapSigns.GREEN : MUTED);
        write(gc, words, its.chip() + 27, y, hot ? TEXT : MUTED, FineSigns.LINE);
    }

    private void others(GraphicsContext gc, double w, double y) {
        FineSigns.node(gc, NODE, y, FineSigns.DEAD, false);
        String said = others.size() == 1 ? t("1 other group") : t("{0} other groups", others.size());
        double wide = width(said, FineSigns.LINE);
        boolean hot = hit(NODE + 8, y - 12, wide + 14, 24, () -> showAll(!whole));
        write(gc, said, NODE + 14, y, hot ? TEXT : MUTED, FineSigns.LINE);
        line(gc, NODE + 14, Math.round(y + 9), NODE + 14 + wide, Math.round(y + 9), hot ? MUTED : FineSigns.UNDER);
        if (!whole) {
            return;
        }
        int across = cells(w);
        double cell = Math.floor((w - FROM) / across);
        for (int i = 0; i < others.size(); i++) {
            Group group = others.get(i);
            int in = all.of(group).size();
            double x = FROM + i % across * cell;
            double at = y + TITLE + i / across * SMALL;
            boolean lit = hands != null && hit(x, at - 12, cell - 10, 24, () -> hands.open(group));
            FineSigns.chip(gc, x, at, cell - 10, 22, "", lit ? MapSigns.CYAN : FineSigns.DEAD, false);
            String count = in == 0 ? "" : String.valueOf(in);
            double taken = count.isEmpty() ? 0 : writeTo(gc, count, x + cell - 19, at, MapSigns.CYAN, FineSigns.SAID) + 8;
            write(gc, cut(group.name(), FineSigns.SAID, cell - 30 - taken), x + 10, at, lit ? TEXT : MUTED, FineSigns.SAID);
        }
    }
}
