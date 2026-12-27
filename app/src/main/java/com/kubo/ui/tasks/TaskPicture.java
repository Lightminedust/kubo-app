package com.kubo.ui.tasks;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.model.tasks.Doing;
import com.kubo.model.tasks.Doing.Fact;
import com.kubo.model.tasks.Doing.Step;
import com.kubo.model.tasks.Doing.Thing;
import com.kubo.model.tasks.Doing.Verb;
import com.kubo.model.tasks.Run;
import com.kubo.model.tasks.Task;
import com.kubo.model.tasks.TasksReport;
import com.kubo.model.tasks.Trouble;
import com.kubo.tasks.TaskWords;
import com.kubo.ui.ClickMap;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.shape.ArcType;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Supplier;

/**
 * One task: its clock, the script the clock starts, and each thing this script does with what it does it to. What is said
 * of a file is what the server has now: its size, when it was written, how many there are. A cross is where it breaks: on
 * the line that leaves the clock when nothing starts it, on the line to what is missing when that is where it stops.
 */
final class TaskPicture extends ClickMap {

    /** What sets something right: the word on the screen, and what it does. */
    record Cure(String words, Runnable act) {
    }

    /** What the picture can ask for. */
    interface Hands {

        /** A look at a file or at a folder of the server. */
        void look(String path, boolean folder);

        /** What sets this right, none when it takes more than Kubo can do. */
        List<Cure> cures(Trouble trouble);
    }

    private record Row(Step step, String verb, String name, String fact, Color late, String path, boolean broken, boolean folder) {
    }

    private static final double RADIUS = 60;
    private static final double DIAL = 80;
    private static final double EACH = 26;
    private static final double TROUBLE = 23;
    private static final int MOST = 6;
    private static final int TROUBLES = 2;

    private TasksReport report = TasksReport.EMPTY;
    private Task task;
    private Supplier<Instant> clock = Instant::now;
    private Hands hands;
    private List<Row> rows = List.of();
    private int more;
    private boolean brief;
    /** Where the cabinet of the script stands and how wide it is, and where the things it works on begin. */
    private double cabinet;
    private double wide;
    private double things;

    TaskPicture() {
        super(true);
    }

    /** Without its clock, where there is no room for it: when it runs is said beside the picture. */
    TaskPicture brief() {
        brief = true;
        return this;
    }

    /** Closer to one another in a small window, so that the names keep their room. */
    private void fit(double w) {
        double ease = Math.clamp(brief ? (w - 330) / 120 : (w - 560) / 220, 0.0, 1.0);
        wide = 164 + 36 * ease;
        cabinet = brief ? 0 : 184 + 34 * ease;
        things = cabinet + wide + (brief ? 24 + 10 * ease : 26 + 26 * ease);
    }

    /** @param hands what may be asked for, null in a picture nobody acts on */
    void show(TasksReport read, Task task, Supplier<Instant> clock, Hands hands) {
        this.report = read;
        this.task = task;
        this.clock = clock;
        this.hands = hands;
        rows = rows();
        paint();
    }

    /** The same, at another moment. */
    void tick() {
        paint();
    }

    /** How tall the whole picture is. */
    double needed() {
        if (task == null) {
            return 0;
        }
        return troubles().size() * TROUBLE + (troubles().isEmpty() ? 0 : 6) + middle();
    }

    @Override
    protected double content(double width) {
        return needed();
    }

    /** The clock with its words on one side, the script with what it does on the other. */
    private double middle() {
        double script = 14 + 12 + shown() * EACH + 6 + 4;
        return brief ? script : Math.max(2 * Dial.reach(RADIUS) + 12 + 14 * words().size(), script);
    }

    private int shown() {
        return Math.max(1, rows.size() + (more > 0 ? 1 : 0));
    }

    private List<Trouble> troubles() {
        // Several of one kind, such as programs cron does not see, are cured one after the other.
        return task.off() ? List.of() : task.troubles().subList(0, Math.min(TROUBLES, task.troubles().size()));
    }

    private List<String> words() {
        // Between two words, never inside an hour, nor after the small word that leads to it.
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : TaskWords.when(task, report).split("(?<!(?:^| )\\S{1,2}) ")) {
            if (!line.isEmpty() && width(line + " " + word, SMALL) > 2 * DIAL && lines.size() < 2) {
                lines.add(line.toString());
                line.setLength(0);
            }
            line.append(line.isEmpty() ? "" : " ").append(word);
        }
        lines.add(cut(line.toString(), SMALL, 2 * DIAL));
        return lines;
    }

    // What it does

    /** What matters of it, in the order it is done: what is saved, sent and removed before what only helps it. */
    private List<Row> rows() {
        more = 0;
        if (task == null) {
            return List.of();
        }
        List<Row> all = new ArrayList<>();
        TasksReport.Folder folder = task.cron() == null ? null : report.folder(task.cron().shell());
        if (folder != null) {
            folder.scripts().stream().sorted(Comparator.comparing((TasksReport.Script script) -> script.runs()))
                    .forEach(script -> all.add(new Row(null, script.runs() ? Words.context("step", "runs") : Words.context("step", "left out"),
                    script.name(),
                            script.runs() ? "" : script.executable() ? t("a dot in its name") : t("not executable"),
                            script.runs() ? null : MapSigns.AMBER, folder.path() + "/" + script.name(), !script.runs(), false)));
        } else {
            List<String> lost = task.off() ? List.of() : task.troubles().stream().filter(trouble -> trouble.kind() == Trouble.Kind.CALLS
                    || trouble.weight() == Trouble.Weight.BROKEN).map(Trouble::what).toList();
            for (Step step : task.doing().steps()) {
                all.add(row(step, lost.contains(step.program()) || step.thing() == Thing.SCRIPT && !step.name().isEmpty()
                        && lost.stream().anyMatch(one -> base(one).equals(base(step.name())))));
            }
        }
        if (all.size() <= MOST) {
            return List.copyOf(all);
        }
        List<Row> kept = all.stream().sorted(Comparator.comparingInt(row -> -weight(row))).limit(MOST - 1).toList();
        more = all.size() - kept.size();
        return all.stream().filter(kept::contains).toList();
    }

    private Row row(Step step, boolean lost) {
        Fact fact = task.doing().fact(step);
        boolean file = step.thing() == Thing.FILE || step.thing() == Thing.SCRIPT;
        boolean there = fact != null && (fact.kind() == Fact.Kind.FILE || fact.kind() == Fact.Kind.FOLDER);
        String written = TaskWords.thing(step);
        String name = !file ? written : step.verb() == Verb.DELETES && !step.more().isEmpty() ? base(step.name()) + "/" + step.more()
                : there && !fact.path().isEmpty() ? base(fact.path()) : base(step.pattern() != null ? step.pattern()
                : step.name().isEmpty() ? step.program() : step.name());
        name += step.thing() == Thing.SCRIPT && !step.more().isEmpty() ? " " + step.more() : "";
        String path = !file ? null : there ? fact.path() : plain(step.name()) ? step.name() : null;
        boolean gone = fact != null && fact.kind() == Fact.Kind.MISSING && step.verb() != Verb.WRITES && step.verb() != Verb.LOGS
                && step.verb() != Verb.DELETES;
        // It ran since, and did not write it.
        Run last = task.last();
        boolean old = there && step.verb() == Verb.WRITES && last != null && last.end() != null && fact.at() != null
                && fact.at().isBefore(last.at().minusSeconds(60));
        return new Row(step, TaskWords.verb(step), name, lost ? "" : TaskWords.fact(step, fact, clock.get(), report.zone()),
                old || gone ? MapSigns.AMBER : null, path, lost, there && fact.kind() == Fact.Kind.FOLDER);
    }

    private static int weight(Row row) {
        if (row.broken()) {
            return 200;
        }
        Step step = row.step();
        if (step == null) {
            return 50;
        }
        return switch (step.verb()) {
            case READS -> step.thing() == Thing.DATABASE ? 100 : 10;
            case WRITES -> step.thing() == Thing.DATABASE ? 98 : 90;
            case SENDS -> 88;
            case CLEANS, RENEWS, UPDATES, REBOOTS -> 85;
            case DELETES -> 80;
            case RESTARTS, RELOADS, STOPS, STARTS -> 70;
            case FETCHES -> 62;
            case CALLS -> 60;
            case USES -> 55;
            case RUNS -> step.thing() == Thing.SCRIPT ? 50 : 20;
            case LOGS -> 40;
        };
    }

    private static String base(String path) {
        String whole = path.length() > 1 && path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
        return whole.lastIndexOf('/') == 0 ? whole : whole.substring(whole.lastIndexOf('/') + 1);
    }

    private static boolean plain(String path) {
        return path.startsWith("/") && !path.contains("$") && !path.contains("*") && !path.contains("`");
    }

    // Drawing

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        if (task == null) {
            return;
        }
        fit(w);
        Instant now = clock.get();
        double y = -offset();
        for (Trouble trouble : troubles()) {
            trouble(gc, trouble, y + TROUBLE / 2, w, now);
            y += TROUBLE;
        }
        y += troubles().isEmpty() ? 0 : 6;
        if (!brief) {
            clock(gc, y, now);
        }
        script(gc, y, w, t);
    }

    /** What is wrong, in words, and beside it what sets it right. */
    private void trouble(GraphicsContext gc, Trouble trouble, double y, double w, Instant now) {
        Color ink = TaskInk.of(trouble);
        gc.setFill(ink);
        gc.fillRect(0, Math.round(y) - 6, 3, 12);
        List<Cure> cures = hands == null ? List.of() : hands.cures(trouble);
        double taken = cures.stream().mapToDouble(cure -> width(cure.words(), SMALL) + 18).sum();
        String said = TaskWords.trouble(trouble, task, now, report.zone());
        String when = trouble.kind() == Trouble.Kind.FAILED ? failed(now) : "";
        double x = 11;
        x += write(gc, cut(said, SMALL, w - x - taken - (when.isEmpty() ? 0 : width(when, SMALL) + 12)), x, y, ink, SMALL);
        if (!when.isEmpty()) {
            x += 10 + write(gc, when, x + 10, y, MUTED, SMALL);
        }
        for (Cure cure : cures) {
            x += 18;
            x += verb(gc, cure.words(), x, y, MapSigns.CYAN, cure.act());
        }
    }

    /** When it last failed and with what, beside the last thing it said. */
    private String failed(Instant now) {
        Run last = null;
        for (Run run : task.runs()) {
            last = run.result() == Run.Result.FAILED ? run : last;
        }
        if (last == null) {
            return "";
        }
        String when = TaskWords.moment(last.at(), now, report.zone());
        return last.reason().isEmpty() ? when : TaskWords.result(last) + " · " + when;
    }

    private boolean stopped() {
        return task.off() || barred();
    }

    /** Whether it does not get past the line that leaves the clock: nothing starts it, or its script cannot be run at all. */
    private boolean barred() {
        return task.state() == Task.State.NEVER || !task.off() && task.troubles().stream().anyMatch(trouble ->
                trouble.weight() == Trouble.Weight.BROKEN) && rows.stream().noneMatch(Row::broken);
    }

    private void clock(GraphicsContext gc, double top, Instant now) {
        double cy = top + Dial.reach(RADIUS) + 2;
        Dial.draw(gc, DIAL, cy, RADIUS, face(task, report, now));
        double y = cy + Dial.reach(RADIUS) + 12;
        for (String line : words()) {
            write(gc, line, DIAL - width(line, SMALL) / 2, y, task.schedule() == null && task.timer() == null ? MapSigns.ALERT
                    : TEXT, SMALL);
            y += 14;
        }
    }

    /** What the clock says of a task: how long until the next, how long it has been running, or why it does not. */
    static Dial.Face face(Task task, TasksReport report, Instant now) {
        ZoneId zone = report.zone();
        ZoneId own = task.zone(report);
        String above = "";
        String big;
        String below = "";
        Color ink = TEXT;
        boolean still = task.off() || task.state() == Task.State.NEVER;
        if (task.off()) {
            big = t("paused");
            ink = MUTED;
        } else if (still) {
            big = t("never");
            ink = MapSigns.ALERT;
        } else if (task.state() == Task.State.RUNNING && task.last() != null) {
            above = Words.context("task", "running");
            big = TaskWords.left(Duration.between(task.last().at(), now));
            ink = MapSigns.CYAN;
        } else if (task.schedule() != null && task.schedule().atReboot()) {
            big = t("at boot");
        } else if (task.next() == null) {
            big = "…";
            below = t("next not known");
            ink = MUTED;
        } else {
            Duration away = Duration.between(now, task.next());
            above = Words.context("next", "in");
            big = TaskWords.left(away.isNegative() ? Duration.ZERO : away);
            String day = TaskWords.day(task.next(), now, zone);
            String hour = TaskWords.clock(task.next(), zone);
            below = day.equals(t("today")) ? t("at {0}", hour) : day.equals(t("tomorrow")) ? day + " " + hour : day;
        }
        return new Dial.Face(own == null ? null : task.schedule(), own, now, zone, still ? null : task.next(), task.runs(), above, big,
                below, ink, still);
    }

    /** The cabinet of its script, a line in it for each thing it does, and what it does it to on the other side. */
    private void script(GraphicsContext gc, double top, double w, double t) {
        boolean running = task.state() == Task.State.RUNNING;
        boolean never = task.state() == Task.State.NEVER;
        boolean failed = task.state() == Task.State.FAILED;
        double y = Math.round(top + 14);
        double high = 12 + shown() * EACH + 6;
        Color edge = never || failed ? MapSigns.ALERT : running ? MapSigns.CYAN : task.off() ? MapSigns.MUTED : MapSigns.DIM;

        if (!brief) {
            started(gc, top, y + Math.min(high / 2, 60), t);
        }
        MapSigns.cabinet(gc, cabinet, y, wide, high, edge, running ? 0.06 : 0.025, never || failed || running ? 0.75 : 0.34);
        String user = task.user();
        double named = user.isEmpty() ? 0 : width(user, SMALL) + 26;
        Doing doing = task.doing();
        boolean known = doing.reading() == Doing.Reading.READ && !doing.script().isEmpty();
        String title = task.cron() != null && report.folder(task.cron().shell()) != null ? base(doing.folder()) : known
                ? base(doing.script()) : task.timer() != null ? task.timer().unit().replaceAll("\\.service$", "") : t("its command");
        MapSigns.onEdge(gc, cut(title, HEADING, wide - named - 22), cabinet + 12, y, TEXT, HEADING);
        if (!user.isEmpty()) {
            MapSigns.onEdge(gc, user, cabinet + wide - width(user, SMALL) - 12, y, MUTED, SMALL);
        }
        double at = y + 12 + EACH / 2;
        if (rows.isEmpty()) {
            boolean waiting = doing.reading() == Doing.Reading.WAITING && !report.found().read();
            write(gc, waiting ? t("reading…") : t("nothing Kubo can name"), cabinet + 12, at, MUTED, SMALL);
            return;
        }
        Row above = null;
        for (Row row : rows) {
            // What it does to several things is said once, on the first of them.
            boolean said = above != null && row.step() == null && above.verb().equals(row.verb());
            row(gc, row, said ? "" : row.verb(), at, w, running, t);
            above = row;
            at += EACH;
        }
        if (more > 0) {
            String words = more == 1 ? t("1 more step") : t("{0} more steps", more);
            if (hands != null && !doing.script().isEmpty()) {
                verb(gc, words, cabinet + 12, at, MapSigns.CYAN, () -> hands.look(doing.script(), false));
            } else {
                write(gc, words, cabinet + 12, at, MUTED, SMALL);
            }
        }
    }

    /** The clock starts it, unless something is in the way. */
    private void started(GraphicsContext gc, double top, double middle, double t) {
        boolean running = task.state() == Task.State.RUNNING;
        boolean barred = barred();
        double from = DIAL + Dial.reach(RADIUS) + 8;
        double cy = top + Dial.reach(RADIUS) + 2;
        Strand line = Strand.cubic(from, cy, (from + cabinet) / 2, cy, (from + cabinet) / 2, middle, cabinet - 7, middle);
        if (task.off()) {
            MapSigns.dashed(gc, line, MapSigns.MUTED, false);
        } else {
            fibre(gc, line, barred ? MapSigns.ALERT : running ? MapSigns.CYAN : MapSigns.DIM, running, t, 0);
            if (barred) {
                double[] half = line.middle();
                gc.setFill(WELL);
                gc.fillOval(half[0] - 8, half[1] - 8, 16, 16);
                stop(gc, half[0], half[1], MapSigns.ALERT);
            }
        }
        MapSigns.arrow(gc, cabinet - 3, middle, 1, barred ? MapSigns.ALERT : running ? MapSigns.CYAN : MapSigns.MUTED);
    }

    private void row(GraphicsContext gc, Row row, String verb, double y, double w, boolean running, double t) {
        boolean lit = !stopped() && !row.broken();
        Color ink = row.broken() ? row.step() == null ? MapSigns.AMBER : MapSigns.ALERT : lit ? TEXT : MUTED;
        double said = write(gc, verb, cabinet + 12, y, ink, SMALL);
        String program = row.step() == null || (row.name() + " ").startsWith(row.step().program() + " ")
                || row.step().program().equals(">") ? "" : row.step().program();
        double room = wide - 24 - said - 10;
        if (!program.isEmpty() && width(program, SMALL) <= room) {
            writeTo(gc, program, cabinet + wide - 12, y, QUIET, SMALL);
        }

        Strand line = Strand.line(cabinet + wide + 1, y, things - 6, y);
        fibre(gc, line, row.broken() ? ink : running ? MapSigns.CYAN : MapSigns.DIM, running && lit, t, y / 190);
        if (row.broken()) {
            double x = (cabinet + wide + things) / 2;
            gc.setFill(WELL);
            gc.fillOval(x - 7, y - 7, 14, 14);
            stop(gc, x, y, ink);
        }
        double x = things + 24;
        double end = w - 4;
        boolean opens = hands != null && row.path() != null && !row.broken();
        String name = cut(row.name(), NAME, end - x);
        double span = width(name, NAME);
        String fact = fitting(row.fact(), end - x - span - 14);
        boolean hot = opens && hit(things - 2, y - 12, 24 + span + 6, 24, () -> hands.look(row.path(), row.folder()));
        Color colour = hot ? MapSigns.CYAN : row.broken() ? ink : lit ? MapSigns.DIM : MUTED;
        sign(gc, row, things, y, colour);
        write(gc, name, x, y, hot ? MapSigns.CYAN : lit ? TEXT : MUTED, NAME);
        if (hot) {
            line(gc, x, y + 9, x + span, y + 9, MapSigns.CYAN);
        }
        if (!fact.isEmpty()) {
            write(gc, fact, x + span + 14, y, row.late() != null ? row.late() : MUTED, SMALL);
        }
    }

    /** As much of what is known as there is room for, the first of it first, and never half a word. */
    private static String fitting(String fact, double room) {
        String said = fact;
        while (!said.isEmpty() && width(said, SMALL) > room) {
            said = said.contains(" · ") ? said.substring(0, said.lastIndexOf(" · ")) : "";
        }
        return said;
    }

    private static void sign(GraphicsContext gc, Row row, double x, double y, Color colour) {
        Step step = row.step();
        Thing thing = step == null ? Thing.SCRIPT : step.thing();
        if (thing == Thing.DATABASE) {
            cylinder(gc, x + 2, y - 7, 13, 14, colour);
            return;
        }
        Glyph.Kind kind = step != null && step.verb() == Verb.DELETES ? Glyph.Kind.TRASH : switch (thing) {
            case FILE -> row.folder() ? Glyph.Kind.FOLDER : step.verb() == Verb.LOGS ? Glyph.Kind.LOG : Glyph.Kind.FILE;
            case CONTAINER -> Glyph.Kind.BOX;
            case SERVICE -> Glyph.Kind.PULSE;
            case SITE -> Glyph.Kind.GLOBE;
            case SERVER -> Glyph.Kind.SERVER;
            case MAIL -> Glyph.Kind.MAIL;
            case CERTIFICATES -> Glyph.Kind.SHIELD_CHECK;
            case PACKAGES -> Glyph.Kind.PACKAGE;
            case UNUSED -> Glyph.Kind.TRASH;
            case MACHINE -> Glyph.Kind.POWER;
            default -> Glyph.Kind.TERMINAL;
        };
        sign(gc, kind, x, y - 8, 16, colour);
    }

    /** A database, the way every drawing of one has it. */
    private static void cylinder(GraphicsContext gc, double x, double y, double w, double h, Color colour) {
        gc.setLineDashes();
        gc.setStroke(colour);
        gc.setLineWidth(1.1);
        gc.strokeOval(x, y, w, 5);
        gc.strokeLine(x, y + 2.5, x, y + h - 2.5);
        gc.strokeLine(x + w, y + 2.5, x + w, y + h - 2.5);
        gc.strokeArc(x, y + h - 5, w, 5, 180, 180, ArcType.OPEN);
        gc.strokeArc(x, y + h / 2 - 2.5, w, 5, 180, 180, ArcType.OPEN);
    }
}
