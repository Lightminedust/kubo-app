package com.kubo.ui.services;

import static com.kubo.i18n.Words.t;

import com.kubo.model.apps.AppLife;
import com.kubo.model.apps.AppLife.Kind;
import com.kubo.model.apps.AppLife.Moment;
import com.kubo.model.services.Action;
import com.kubo.model.services.BootState;
import com.kubo.model.services.Door;
import com.kubo.model.services.Fault;
import com.kubo.model.services.Host;
import com.kubo.model.services.Lifeline;
import com.kubo.model.services.ServiceKind;
import com.kubo.model.services.ServiceUnit;
import com.kubo.model.services.ServicesReport;
import com.kubo.model.services.Standing;
import com.kubo.model.services.Starter;
import com.kubo.model.services.UnitFacts;
import com.kubo.services.ServiceHistory;
import com.kubo.services.ServiceReading.Look;
import com.kubo.services.ServiceSettings;
import com.kubo.ui.Figures;
import com.kubo.ui.LifeLine;
import com.kubo.ui.LifeLine.Fate;
import com.kubo.ui.LifeLine.Sign;
import com.kubo.ui.MapSigns;
import com.kubo.ui.network.AppRoad;
import com.kubo.ui.network.AppRoad.Stop;
import com.kubo.ui.network.RoadPicture;
import javafx.geometry.Point2D;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * A service where it stands: who comes to it and what starts it, what it calls and does not run without. In its cabinet
 * what it takes, or why it does not run with what to do about it; under it, its life.
 */
final class ServicePicture extends RoadPicture {

    /** What a word of the picture does. */
    interface Hands {
        /** Whether this account may change anything: where it may not, only what shows something is offered. */
        boolean may();

        /** Does this to the service, once it is agreed to where that is asked. */
        void act(Action action);

        /** Starts another service, which this one needs. */
        void start(String unit);

        /** Goes to another service. */
        void pick(String unit);

        /** Goes to an application of PM2. */
        void app(String key);

        /** Goes to the task of this timer. */
        void task(String timer);

        void open(String url);

        void limits();

        /** Shows the signals there are to send, here on the screen. */
        void signals(double x, double y);

        /** What systemd does with it: whether it starts it again, and after how long. */
        void settings();

        /** The file systemd starts it with. */
        void unitFile();

        /** Shows this file or this folder where it is. */
        void show(String path, boolean folder);

        /** Opens this file to be changed, at this line. */
        void edit(String path, int line);

        void makeExecutable(String path);

        void toUnixLines(String path);

        /** Reads as root what the account may not see, or null when that would say nothing more. */
        default Runnable root() {
            return null;
        }
    }

    /** One thing said in its cabinet, under the one before. */
    private record Block(double tall, Draw draw) {

        private interface Draw {
            void at(GraphicsContext gc, double left, double right, double y);
        }
    }

    /** Something to do about what is wrong. */
    private record Cure(String words, Runnable act) {
    }

    private static final double LINE = 15;
    private static final double VERBS = 24;

    private ServicesReport report = ServicesReport.EMPTY;
    private ServiceUnit unit;
    private Look look;
    private Fault fault;
    private Stop holder;
    private ServiceHistory history = new ServiceHistory();
    private Hands hands;

    /**
     * @param look    what was read of it alone, null before that
     * @param fault   why it does not run, null for one that does or that nobody expects to
     * @param holder  who has the port it was to answer on, null when that is not known
     * @param road    the way to it, null while the network is not read
     * @param reading true while it is being read, or about to be
     * @param acts    what the words do, null to only look
     */
    void show(ServicesReport read, ServiceUnit chosen, Look look, Fault fault, Stop holder, AppRoad road, boolean reading,
              ServiceHistory history, Hands acts) {
        report = read;
        unit = chosen;
        this.look = look;
        this.fault = fault;
        this.holder = holder;
        this.history = history;
        hands = acts;
        road(road, reading);
        paint();
    }

    private UnitFacts facts() {
        return report.facts(unit.name());
    }

    private boolean may() {
        return hands != null && hands.may();
    }

    /** It is there, and may be started. */
    private boolean real() {
        return !unit.load().equals("not-found");
    }

    private boolean masked() {
        return unit.boot() == BootState.MASKED || unit.load().equals("masked");
    }

    // Where it stands

    @Override
    protected boolean here() {
        return unit != null;
    }

    @Override
    protected List<Integer> held() {
        return report.doors(unit.name()).stream().map(Door::port).distinct().toList();
    }

    @Override
    protected int given() {
        return fault != null && fault.kind() == Fault.Kind.PORT_TAKEN ? fault.code() : 0;
    }

    @Override
    protected boolean silent() {
        return answers() && report.knowsPorts();
    }

    @Override
    protected boolean hidden() {
        return answers() && !report.knowsPorts();
    }

    /** It runs, and no port of it is known. What the system runs for itself is not expected to answer on one. */
    private boolean answers() {
        return unit.running() && report.doors(unit.name()).isEmpty() && (ServiceKind.of(unit.name()) != ServiceKind.SYSTEM
                || facts().written(unit.name()));
    }

    @Override
    protected String beside(int port) {
        List<Door> its = report.doors(unit.name()).stream().filter(door -> door.port() == port).toList();
        return !its.isEmpty() && its.stream().allMatch(Door::udp) ? "udp" : "";
    }

    @Override
    protected Color ink() {
        Color ink = ServiceWords.ink(unit, report);
        return ink.equals(MapSigns.GREEN) ? MapSigns.DIM : ink;
    }

    @Override
    protected double edge() {
        return unit.failed() || report.falling(unit) || unit.standing() == Standing.NOT_RUNNING ? 0.9 : 0.5;
    }

    @Override
    protected Runnable to(Stop stop) {
        if (hands == null || stop.key().isEmpty()) {
            return null;
        }
        String timer = ServiceRoad.timer(stop);
        String other = AppRoad.service(stop);
        if (!timer.isEmpty()) {
            return () -> hands.task(timer);
        }
        if (other.isEmpty()) {
            return () -> hands.app(stop.key());
        }
        return !other.equals(unit.name()) && report.unit(other) != null ? () -> hands.pick(other) : null;
    }

    @Override
    protected Consumer<String> opens() {
        return hands == null ? null : hands::open;
    }

    @Override
    protected Runnable root() {
        return hands == null ? null : hands.root();
    }

    // Its cabinet

    @Override
    protected void title(GraphicsContext gc, double x, double y, double wide) {
        String name = unit.shortName();
        Font type = Stream.of(TITLE, NAME, SMALL).filter(font -> width(name, font) <= wide - 32).findFirst().orElse(SMALL);
        String title = cut(name, type, wide - 32);
        gc.setFill(WELL);
        gc.fillRect(x + 10, y - 9, width(title, type) + 12, 19);
        write(gc, title, x + 16, y, ink().equals(MapSigns.DIM) ? TEXT : ink(), type);
    }

    @Override
    protected double inside(double wide) {
        return blocks(room(wide)).stream().mapToDouble(Block::tall).sum();
    }

    @Override
    protected void inside(GraphicsContext gc, double left, double right, double y, double wide) {
        double at = y;
        for (Block block : blocks(right - left)) {
            block.draw().at(gc, left, right, at);
            at += block.tall();
        }
    }

    /** All there is to say of it, from the top, in this much room. */
    private List<Block> blocks(double room) {
        UnitFacts facts = facts();
        List<Block> blocks = new ArrayList<>();
        if (!unit.running() || report.falling(unit)) {
            Color ink = ServiceWords.ink(unit, report);
            blocks.add(new Block(NEXT - 4, (gc, left, right, y) -> write(gc, ServiceWords.state(unit, report), left, y + 9, ink,
                    HEADING)));
        }
        if (fault != null) {
            words(blocks, ServiceWords.whole(fault, facts, holder == null ? "" : holder.name()), room, 4, MapSigns.DIM);
        }
        cures(blocks, room);
        double cores = history.cores(unit.name());
        if (unit.running() && (facts.memory() >= 0 || cores >= 0)) {
            blocks.add(new Block(2 * NEXT, (gc, left, right, y) -> figures(gc, facts, cores, left, right, y)));
        }
        if (unit.active() && facts.pid() > 0) {
            process(blocks, facts, room);
        }
        if (unit.running() && !facts.says().isEmpty()) {
            words(blocks, facts.says(), room, 2, MUTED);
        }
        return blocks;
    }

    private static void words(List<Block> blocks, String words, double room, int most, Color ink) {
        List<String> lines = wrapped(words, SMALL, room, most);
        blocks.add(new Block(lines.size() * LINE + 4, (gc, left, right, y) -> {
            for (int i = 0; i < lines.size(); i++) {
                write(gc, lines.get(i), left, y + LINE * i + 8, ink, SMALL);
            }
        }));
    }

    /** What it takes, of what it may take when that was limited. */
    private void figures(GraphicsContext gc, UnitFacts facts, double cores, double left, double right, double y) {
        long limit = facts.memoryLimit();
        long total = limit > 0 ? limit : report.host().memory();
        long memory = Math.max(0, facts.memory());
        double share = total <= 0 ? 0 : memory / (double) total;
        double most = facts.coresLimit();
        takes(gc, left, right, y, history.past(unit.name()), cores < 0 ? "…" : Figures.percent(cores * 100), most > 0
                ? t("at most {0}", Figures.percent(most * 100)) : t("of one core"), share, limit > 0 && share >= ServiceWords.NEAR
                ? MapSigns.AMBER : MapSigns.CYAN, facts.memory() < 0 ? "" : Figures.bytes(memory), total <= 0 ? "" : limit > 0
                ? t("at most {0}", Figures.bytes(limit)) : t("of {0}", Figures.bytes(total)));
    }

    /** Its process and who it runs as, with what is done to them. */
    private void process(List<Block> blocks, UnitFacts facts, double room) {
        String number = t("process {0}", String.valueOf(facts.pid()));
        String whole = number + " · " + facts.account();
        boolean may = may();
        double verbs = !may ? 0 : width(t("limits"), SMALL) + 14 + width(t("signal"), SMALL);
        boolean beside = width(whole, SMALL) + 18 + verbs <= room;
        blocks.add(new Block(beside ? 25 : 25 + 18, (gc, left, right, y) -> {
            write(gc, cut(whole, SMALL, right - left), left, y + 12, MUTED, SMALL);
            if (!may) {
                return;
            }
            double at = beside ? right - verbs : left;
            double line = beside ? y + 12 : y + 12 + 18;
            double next = at + verb(gc, t("limits"), at, line, MapSigns.CYAN, hands::limits) + 14;
            verb(gc, t("signal"), next, line, MapSigns.CYAN, () -> {
                Point2D here = localToScreen(next, line + 11);
                hands.signals(here.getX(), here.getY());
            });
        }));
    }

    // What to do about it

    private void cures(List<Block> blocks, double room) {
        List<Cure> cures = hands == null ? List.of() : cures();
        if (cures.isEmpty()) {
            return;
        }
        List<List<Cure>> lines = new ArrayList<>(List.of(new ArrayList<>()));
        double at = 0;
        for (Cure cure : cures) {
            double wide = width(cure.words(), SMALL);
            if (at > 0 && at + wide > room) {
                lines.add(new ArrayList<>());
                at = 0;
            }
            lines.get(lines.size() - 1).add(cure);
            at += wide + 16;
        }
        blocks.add(new Block(lines.size() * VERBS, (gc, left, right, y) -> {
            for (int i = 0; i < lines.size(); i++) {
                double x = left;
                for (Cure cure : lines.get(i)) {
                    x += verb(gc, cut(cure.words(), SMALL, right - x), x, y + 9 + i * VERBS, MapSigns.CYAN, cure.act()) + 16;
                }
            }
        }));
    }

    private List<Cure> cures() {
        if (masked()) {
            return may() ? List.of(new Cure(t("allow it to start"), () -> hands.act(Action.UNMASK))) : List.of();
        }
        if (fault == null) {
            return List.of();
        }
        List<Cure> cures = cures(fault);
        return may() ? cures : cures.stream().filter(cure -> cure.words().equals(t("show it")) || !changes(fault)).toList();
    }

    /** Whether what is to be done about it changes something on the server. */
    private static boolean changes(Fault fault) {
        return switch (fault.kind()) {
            case NO_INTERPRETER, NOT_A_PROGRAM, NOT_ALLOWED, FOLDER_CLOSED, PORT_TAKEN, SETTINGS -> false;
            default -> true;
        };
    }

    private List<Cure> cures(Fault fault) {
        return switch (fault.kind()) {
            case NOT_EXECUTABLE -> List.of(new Cure(t("make it executable"), () -> hands.makeExecutable(fault.about())));
            case WINDOWS_LINES -> List.of(new Cure(t("convert its line endings"), () -> hands.toUnixLines(fault.about())));
            case NO_INTERPRETER, NOT_A_PROGRAM, NOT_ALLOWED -> List.of(new Cure(t("show the file"), () -> hands.show(fault.about(),
                    false)));
            case FOLDER_CLOSED -> List.of(new Cure(t("show the folder"), () -> hands.show(fault.about(), true)));
            case SETTINGS -> {
                ServiceSettings.Place place = ServiceSettings.place(fault.about());
                yield place == null ? List.of() : List.of(new Cure(t("open the file"), () -> hands.edit(place.path(),
                        place.line())));
            }
            case PORT_TAKEN -> holder == null || to(holder) == null ? List.of() : List.of(new Cure(t("see {0}", holder.name()),
                    to(holder)));
            case NEEDS -> List.of(new Cure(t("start {0}", ServiceWords.name(fault.about())), () -> hands.start(fault.about())),
                    new Cure(t("show it"), () -> hands.pick(fault.about())));
            case TOO_BIG -> List.of(new Cure(t("limits"), hands::limits));
            case TOO_SLOW, SILENT -> List.of(new Cure(t("settings"), hands::settings));
            case NO_PROGRAM, NOT_STARTED, NO_FOLDER, NO_ACCOUNT, NO_GROUP, NO_LOG, BEFORE, NOT_AS_SAID, NOT_PREPARED ->
                    List.of(new Cure(t("its service file"), hands::unitFile));
            // What it wrote is under the picture, and says more than anything here.
            case CODE, SIGNAL, GAVE_UP -> List.of();
        };
    }

    // Its life

    /** What happened to it, with its last start or stop when the journal has nothing of it. */
    private AppLife told(int most) {
        AppLife life = look == null ? AppLife.NONE : look.life();
        UnitFacts facts = facts();
        Instant at = unit.active() ? facts.since() : facts.stopped();
        Host host = report.host();
        if (never() && life.moments().isEmpty() && reboot(facts) != null && host.now() != null && host.up() > 0) {
            // Nothing else is known of it.
            LocalDateTime up = ServiceWords.local(host.now().minusMillis(host.up()), host.zone());
            return new AppLife(List.of(new Moment(Kind.REBOOTED, up, up, 1, 1, 0, "", false)), false);
        }
        if (at == null) {
            return life.told(most);
        }
        LocalDateTime then = ServiceWords.local(at, report.host().zone());
        Moment last = life.moments().isEmpty() ? null : life.moments().get(life.moments().size() - 1);
        if (last != null && !last.last().isBefore(then.minusMinutes(1))) {
            return life.told(most);
        }
        List<Moment> all = new ArrayList<>(life.moments());
        Kind kind = unit.oneShot() && !unit.failed() ? Kind.ENDED : unit.active() ? Kind.STARTED : unit.failed() ? Kind.FELL
                : Kind.STOPPED;
        all.add(new Moment(kind, then, then, 1, 1, unit.failed() && !facts.killed() ? facts.status() : 0, "", unit.active()));
        return new AppLife(all, life.cut()).told(most);
    }

    private LifeLine.Life life(int most) {
        LocalDateTime now = ServiceWords.clock(report);
        AppLife told = told(most);
        // Where the journal is closed to the account, what is told is only the end of it.
        boolean closed = look != null && look.closed();
        List<Moment> all = told.moments();
        List<LifeLine.Mark> marks = new ArrayList<>();
        for (int i = 0; i < all.size(); i++) {
            Moment moment = all.get(i);
            boolean last = all.subList(i + 1, all.size()).stream().noneMatch(one -> one.kind() == Kind.FELL);
            int falls = moment.kind() == Kind.FELL && last && report.falling(unit) ? facts().restarts() : 0;
            // systemd counts every fall, the journal only tells the last ones.
            marks.add(falls > moment.count() ? ServiceWords.mark(moment.times(falls), false, unit.oneShot(), now)
                    : ServiceWords.mark(moment, told.cut() && i == 0, unit.oneShot(), now));
        }
        return new LifeLine.Life(marks, told.cut() || closed, since(), ServiceWords.ink(unit, report), unit.active(), fates());
    }

    /** It did not run since the server started. */
    private boolean never() {
        return !unit.active() && facts().since() == null && facts().stopped() == null;
    }

    /** For how long it has been as it is. Its cabinet says how that is, and what starts it when that will be: not again here. */
    private String since() {
        UnitFacts facts = facts();
        String time = ServiceWords.ago(unit.active() ? facts.since() : facts.stopped(), report);
        if (time.isEmpty() || report.falling(unit)) {
            return never() ? t("not started since") : "";
        }
        if (unit.running()) {
            return t("running for {0}", time);
        }
        if (unit.failed() || unit.standing() == Standing.NOT_RUNNING) {
            return t("down for {0}", time);
        }
        return ServiceWords.next(unit, report).words().isEmpty() ? t("for {0}", time) : "";
    }

    private List<Fate> fates() {
        List<Fate> fates = new ArrayList<>();
        UnitFacts facts = facts();
        if (unit.running() && !facts.policy().isEmpty() && !unit.oneShot()) {
            fates.add(falls(facts));
        }
        Fate reboot = reboot(facts);
        if (reboot != null) {
            fates.add(reboot);
        }
        return fates;
    }

    /** What systemd does if its program ends by itself. */
    private Fate falls(UnitFacts facts) {
        Duration pause = facts.pause();
        String back = pause == null || pause.toMillis() < 1000 ? t("comes back") : t("comes back after {0}", Figures.took(pause));
        String change = may() ? t("change") : "";
        Runnable act = may() ? hands::settings : null;
        return switch (facts.policy()) {
            case "always", "on-failure" -> new Fate(t("if it falls"), Sign.FULL, MapSigns.GREEN, back, "", change, act);
            case "on-abnormal", "on-abort", "on-watchdog" -> new Fate(t("if it falls"), Sign.UNKNOWN, MapSigns.DIM,
                    t("comes back only after a crash"), "", change, act);
            default -> new Fate(t("if it falls"), Sign.SQUARE, MapSigns.AMBER, t("stays down"), "", change, act);
        };
    }

    /** What becomes of it when the server restarts, null for one that may not run here: its cabinet says so. */
    private Fate reboot(UnitFacts facts) {
        if (!real() || masked() || unit.spared() == ServiceUnit.Spared.UNMET) {
            return null;
        }
        String when = t("if the server restarts");
        List<Starter> starters = report.starters(unit.name()).stream().filter(one -> one.boot() == BootState.ENABLED).toList();
        boolean held = Lifeline.refusal(Action.DISABLE, unit.name()) != null;
        if (unit.boot() == BootState.ENABLED && unit.spared() != ServiceUnit.Spared.CALLED) {
            String off = !may() || held ? "" : t("turn off");
            boolean wrong = unit.failed() || report.falling(unit);
            return new Fate(when, wrong ? Sign.RING : Sign.FULL, wrong ? MapSigns.AMBER : MapSigns.GREEN, wrong ? t("tries again")
                    : unit.oneShot() ? t("runs again") : unit.running() ? t("comes back") : t("starts again"), "", off,
                    off.isEmpty() ? null : () -> hands.act(Action.DISABLE));
        }
        if (!starters.isEmpty()) {
            return new Fate(when, Sign.FULL, MapSigns.GREEN, switch (starters.get(0).kind()) {
                case TIMER -> t("starts at its hour");
                case SOCKET -> t("starts when it is called");
                case PATH -> t("starts when a file changes");
            }, "", "", null);
        }
        return switch (unit.boot()) {
            case DISABLED -> new Fate(when, Sign.SQUARE, unit.running() ? MapSigns.AMBER : MUTED, unit.running()
                    ? t("does not come back") : t("stays stopped"), "", may() ? t("turn on") : "", may() ? () -> hands
                    .act(Action.ENABLE) : null);
            case STATIC, INDIRECT -> new Fate(when, Sign.RING, MapSigns.DIM, t("starts if something needs it"), "", "", null);
            case GENERATED -> new Fate(when, Sign.FULL, MapSigns.GREEN, t("comes back"), "", "", null);
            case TRANSIENT -> new Fate(when, Sign.CROSS, MUTED, t("does not come back"), "", "", null);
            case ENABLED, MASKED, UNKNOWN -> null;
        };
    }

    /** False for one that may not run here and never did: there is nothing to tell. */
    private boolean lives() {
        return real() && !(fates().isEmpty() && told(1).moments().isEmpty());
    }

    @Override
    protected double under() {
        return lives() ? LifeLine.tall(life(LifeLine.MOST)) : 0;
    }

    @Override
    protected void under(GraphicsContext gc, double left, double right, double top, double t) {
        if (lives()) {
            LifeLine.draw(this, gc, this::life, left, right, top, t);
        }
    }
}
