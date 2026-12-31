package com.kubo.ui.server;

import com.kubo.command.CommandEntry;
import com.kubo.command.OnlyReading;
import com.kubo.command.Pace;
import com.kubo.command.RemoteRunner;
import com.kubo.connection.Visits;
import com.kubo.hardware.Hardware;
import com.kubo.hardware.HardwareWords;
import com.kubo.health.Finding;
import com.kubo.health.Finding.Fix;
import com.kubo.health.Finding.Severity;
import com.kubo.health.Gauge;
import com.kubo.health.HealthCheck;
import com.kubo.health.HealthService;
import com.kubo.health.Moment;
import com.kubo.health.Space;
import com.kubo.model.server.DiskPartition;
import com.kubo.model.server.Server;
import com.kubo.model.server.ServerMetrics;
import com.kubo.monitor.Pulse;
import com.kubo.monitor.Serving;
import com.kubo.monitor.Usage;
import com.kubo.monitor.UseWatch;
import com.kubo.ui.ActionPreview;
import com.kubo.ui.Glyph;
import com.kubo.ui.CureBar;
import com.kubo.ui.Figures;
import com.kubo.ui.Flow;
import com.kubo.ui.Parts;
import com.kubo.ui.Tile;
import com.kubo.ui.scope.Format;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import static com.kubo.i18n.Words.t;

/**
 * The server at a glance: on the left how it is, from every screen at once, the worst first, and what is new since the last
 * visit; on the right what is taken of the machine, and under it by whom. What repairs the finding that is picked comes between
 * the two, and the shell in the place of the programs.
 *
 * <p>The checks run one after the other, and the page fills as each one answers.
 */
public final class ServerPage extends StackPane {

    /** What the page asks of the window it is in. */
    public interface Hands {

        /** Opens a screen on a thing: the area of a finding, and its focus. */
        void open(String area, String focus);

        /** Opens the screen that looks after a program. */
        void openProgram(Usage.What what, String key);

        /** Asks for root, the way the header does. */
        void askRoot();

        /** Reads the figures of the machine now rather than at the next tick. */
        void readNow();

        /** Whether the window has a page for the machine under the server, where its disks are drawn. */
        boolean hardware();
    }

    private static final System.Logger LOG = System.getLogger(ServerPage.class.getName());
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");
    /** What each took of the processors takes two readings: the second one comes soon after the first. */
    private static final long SECOND = 1_000_000_000L;
    private static final long EVERY = 6_000_000_000L;
    /** What the programs answer on hardly changes. */
    private static final long DOORS_EVERY = 180_000_000_000L;
    private static final long DOORS_AGAIN = 30_000_000_000L;
    private static final long NOTED_EVERY = 300_000_000_000L;
    private static final long PULSE_EVERY = 15_000_000_000L;
    private static final double GAP = 18;
    /** What is kept for the programs under what repairs a finding. */
    private static final double PROGRAMS = 190;
    /** A disk that has longer than that before it is full, in days, is nobody's worry. */
    private static final double SOON = 60;
    private static final Duration LATELY = Duration.ofMinutes(3);

    private final Hands hands;
    private HealthService service;
    private RemoteRunner runner;
    private BooleanSupplier awake = () -> false;
    private Pace pace = new Pace();
    private Visits visits;
    private String name = "";

    private final ExecutorService worker = alone("kubo-health");
    private final ExecutorService looker = alone("kubo-use");
    private final ExecutorService hand = alone("kubo-repair");
    private final Timeline poll = new Timeline(new KeyFrame(javafx.util.Duration.seconds(1), event -> tick()));

    private final StateList state = new StateList();
    private final MachinePicture machine = new MachinePicture();
    private final UsePicture use = new UsePicture();
    private final FindingPicture remedy = new FindingPicture();
    private final HBox line = new HBox(16);
    private final CureBar bar = new CureBar();
    private final Button recheck = action(t("check again"));
    private final Tile stateTile;
    private final Tile machineTile;
    private final Tile useTile;
    private final Tile remedyTile;
    private final Tiles tiles = new Tiles();
    private Node shell;

    private final Map<String, List<Finding>> found = new LinkedHashMap<>();
    private final Map<String, Gauge> gauges = new LinkedHashMap<>();
    private final Map<String, List<Moment>> moments = new LinkedHashMap<>();
    private final Map<String, HealthService.Aside> asides = new LinkedHashMap<>();
    private final Map<String, Boolean> reading = new LinkedHashMap<>();
    private Runnable onRecheck = () -> { };
    private Runnable onRead = () -> { };
    private BooleanSupplier wanted = () -> false;
    private Consumer<Pulse> onPulse = pulse -> { };
    private long pulseAt;
    private List<Moment> news = List.of();
    private boolean running;
    /** Asked again while the checks were running: some had already answered as they were before. */
    private boolean again;
    private boolean rootPossible;
    /** When the checks last ended, in words. */
    private String checked = "";

    private Server server;
    private Hardware.Sensor heat;
    /** What the machine is, the most telling first: as much of it as there is room for is on the edge of its picture. */
    private List<String> facts = List.of();
    /** How busy it was in the last minutes. */
    private final Deque<ServerMetrics> past = new ArrayDeque<>();
    private final UseWatch watch = new UseWatch();
    private Map<String, String> containers = Map.of();
    private Map<String, String> images = Map.of();
    private Map<String, Serving.Kept> kept = Map.of();
    /** What answers on the ports of the server, by its name; null until it was read. */
    private Map<String, Serving.Program> served;
    /** Whether Docker said which containers run, when that was read. */
    private boolean dockerTold;
    private boolean asking;
    private long askedAt;
    private long doorsAt;
    private Visits.Visit before;
    private long notedAt;
    /** The address this session comes from, as the server sees it, and the ones the visits came from. */
    private String here = "";
    private Set<String> mine = Set.of();

    private Finding picked;
    private String disk;
    private List<Space.Room> rooms;
    private boolean roomsReading;
    private Space.Room going;
    /** What is being repaired, null when nothing is. */
    private Finding repairing;
    private boolean closed;

    public ServerPage(Hands hands) {
        this.hands = Objects.requireNonNull(hands, "hands");
        getStyleClass().addAll("home-body", "tiles");
        setMinSize(0, 0);
        state.setMinSize(0, 0);
        state.setOnPick(finding -> pick(finding == picked ? null : finding));
        state.setOnOpen(this::open);
        state.setOnRoot(hands::askRoot);
        state.setOnAgain(this::askSilent);
        state.setOnNews(moment -> hands.open(moment.area(), moment.focus()));
        machine.setMinSize(0, 0);
        machine.setPrefHeight(MachinePicture.TALL);
        machine.setOnDisk(this::pickDisk);
        use.setMinSize(0, 0);
        use.setOnOpen(share -> hands.openProgram(share.what(), share.key()));
        remedy.setMinSize(0, 0);
        remedy.setOnItem(item -> hands.open(picked.area(), item.focus()));
        remedy.setOnRoom(this::askToFree);
        recheck.setOnAction(event -> recheck());
        stateTile = new Tile(com.kubo.i18n.Words.context("home", "health"), state).accent("tile-green");
        recheck.getStyleClass().add("tile-corner");
        stateTile.corner(recheck);
        machineTile = new Tile(t("server"), machine).accent("tile-violet");
        useTile = new Tile(t("programs"), use).accent("tile-cyan");
        line.setAlignment(Pos.CENTER_LEFT);
        line.setMinHeight(26);
        VBox.setVgrow(remedy, Priority.ALWAYS);
        VBox cure = new VBox(4, line, bar, remedy);
        cure.setMinHeight(0);
        remedyTile = new Tile("", cure).accent("tile-amber");
        for (HealthService.Check check : HealthService.CHECKS) {
            reading.put(check.area(), true);
        }
        getChildren().add(tiles);
        poll.setCycleCount(Timeline.INDEFINITE);
        draw();
        low();
    }

    private static ExecutorService alone(String name) {
        return Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, name);
            thread.setDaemon(true);
            return thread;
        });
    }

    /**
     * Starts reading, once it is known how far this session may read.
     *
     * @param awake false while nobody looks at the page
     * @param visits when the servers were looked at, and {@code name} what this one is called there
     */
    public void attach(HealthService service, RemoteRunner runner, BooleanSupplier awake, Pace pace, Visits visits, String name) {
        this.service = service;
        this.runner = runner;
        this.awake = awake;
        this.pace = pace;
        this.visits = visits;
        this.name = name;
        rootPossible = runner.rootPossible();
        hand.execute(() -> {
            Visits.Visit last = visits.before(name, System.currentTimeMillis());
            Set<String> from = visits.from(name);
            Platform.runLater(() -> {
                before = last;
                mine = from;
                relate();
            });
        });
        check();
        poll.play();
    }

    /** What reads as root may read more, or no longer does. */
    public void rootChanged() {
        rooms = null;
        doorsAt = 0;
        check();
        if (disk != null) {
            readRooms();
        }
        if (picked != null) {
            low();
        }
    }

    /** Told when the checks are asked for again, for the lines read elsewhere. */
    public void setOnRecheck(Runnable onRecheck) {
        this.onRecheck = onRecheck;
    }

    /**
     * What has been read of the server so far, for whoever shows it another way.
     *
     * @param found   by the area of the check, null for one that has not answered yet
     * @param served  what answers on its ports, by its name; null until it was read
     * @param images   what each container that runs is made of, by its name, and {@code kept} what Docker knows it by
     * @param docker   whether Docker said which ones run
     * @param shares   what each program takes, the greediest first, and {@code paced} whether that counts the processors yet
     * @param server   as its figures last gave it, null until they did
     * @param checked  when the checks last ended, in words; empty until they did
     * @param checking whether some of them have not answered yet
     */
    public record Known(Map<String, List<Finding>> found, Map<String, Gauge> gauges, Map<String, HealthService.Aside> asides,
                        Map<String, Serving.Program> served, Map<String, String> images, Map<String, Serving.Kept> kept, boolean docker,
                        List<Usage.Share> shares, boolean paced, Server server, String checked, boolean checking) {

        public List<DiskPartition> disks() {
            return server == null ? List.of() : server.disks();
        }
    }

    public Known known() {
        return new Known(Map.copyOf(found), Map.copyOf(gauges), Map.copyOf(asides), served == null ? null : Map.copyOf(served), Map.copyOf(images),
                Map.copyOf(kept), dockerTold, watch.shares(), watch.busy() >= 0, server, checked, reading.containsValue(true));
    }

    /** Told each time more is known. */
    public void setOnRead(Runnable onRead) {
        this.onRead = onRead;
    }

    /**
     * What can go wrong from one moment to the next is read every few seconds too.
     *
     * @param wanted while it is
     */
    public void setOnPulse(BooleanSupplier wanted, Consumer<Pulse> onPulse) {
        this.wanted = wanted;
        this.onPulse = onPulse;
    }

    /** What happened since the last visit, at most so many: who came and what stopped before what was updated. */
    public List<Moment> news(int most) {
        return ServerNews.told(news, most);
    }

    /** Puts the way back on the edge of the page, for the one it is opened from. */
    public void setOnBack(Runnable onBack) {
        stateTile.before(Tile.back(onBack));
    }

    /** Shows what repairs this finding; null for none. */
    public void cure(Finding finding) {
        if (finding != picked) {
            pick(finding);
        }
    }

    /** Every check again, and what is read elsewhere. */
    public void recheck() {
        check();
        onRecheck.run();
    }

    private boolean doorsStale() {
        return doorsAt == 0 || System.nanoTime() - doorsAt > DOORS_EVERY;
    }

    /** Reads these areas again: something was done in their screens. */
    public void readAgain(Set<String> areas) {
        areas.forEach(this::rerun);
        if (areas.contains("docker") || areas.contains("databases") || areas.contains("services")) {
            doorsAt = 0;
        }
    }

    /** The shell, in the place of the programs; null to put it away. */
    public void setShell(Node shell) {
        this.shell = shell;
        low();
    }

    /** Safe to call more than once: the visit is noted the first time. */
    public void shutdown() {
        if (closed) {
            return;
        }
        closed = true;
        poll.stop();
        note();
        worker.shutdownNow();
        looker.shutdownNow();
        hand.shutdown();
    }

    // The machine

    /** The figures of the machine, every two seconds. */
    public void figures(Server read) {
        server = read;
        machineTile.setTitle(read.identity().hostname());
        String up = read.metrics().map(one -> t("up {0}", Parts.duration(one.uptimeSeconds()))).orElse("");
        facts = List.of(up, read.identity().osRelease(), read.identity().kernelVersion(), read.identity().cpuModel()).stream()
                .filter(one -> !one.isBlank()).toList();
        read.metrics().ifPresent(metrics -> {
            past(metrics);
            machine.show(machine(read, metrics));
        });
        if (System.nanoTime() - notedAt > NOTED_EVERY && !read.disks().isEmpty()) {
            notedAt = System.nanoTime();
            note();
        }
        relate();
        disks(read.disks());
        if (disk != null) {
            showDisks();
        }
        onRead.run();
    }

    /** The disks come with the figures: what is said of them goes by those, and not by the last check. */
    private void disks(List<DiskPartition> disks) {
        List<Finding> said = found.get("disk");
        if (disks.isEmpty() || said == null || reading.getOrDefault("disk", false) || picked != null && picked.area().equals("disk")) {
            return;
        }
        List<Finding> now = HealthCheck.disks(disks);
        if (!now.stream().map(Finding::title).toList().equals(said.stream().map(Finding::title).toList())) {
            tell("disk", now, HealthCheck.diskGauge(disks));
        }
    }

    /** Figures from before this page was there. */
    public void past(ServerMetrics metrics) {
        past.addLast(metrics);
        while (past.peekFirst().timestamp().isBefore(metrics.timestamp().minus(LATELY))) {
            past.removeFirst();
        }
    }

    /** How hot the processor runs, null when the server does not say. */
    public void heat(Hardware.Sensor heat) {
        this.heat = heat;
    }

    private MachinePicture.Machine machine(Server read, ServerMetrics metrics) {
        int cores = read.identity().cores();
        List<String> facts = new ArrayList<>();
        facts.add(cores == 1 ? t("1 core") : t("{0} cores", cores));
        if (metrics.loadAverage().told()) {
            facts.add(t("load {0}", String.format(com.kubo.i18n.Words.french() ? Locale.FRENCH : Locale.ROOT, "%.2f",
                    metrics.loadAverage().oneMin())));
        }
        if (heat != null) {
            facts.add(HardwareWords.degrees(heat.celsius()));
        } else if (metrics.stealPercent() >= 1) {
            // A rented server shares its processors: what the others take is neither used here nor free.
            facts.add(t("{0} taken by its host", Figures.percent(metrics.stealPercent())));
        }
        ServerMetrics.MemoryMetrics memory = metrics.memory();
        List<String> held = new ArrayList<>();
        held.add(t("of {0}", Figures.bytes(memory.totalBytes())));
        if (memory.usedSwapBytes() > 0) {
            held.add(t("swap {0}", Figures.bytes(memory.usedSwapBytes())));
        }
        double peak = past.stream().mapToDouble(ServerMetrics::cpuPercent).max().orElse(0) / 100;
        return new MachinePicture.Machine(metrics.cpuPercent() / 100, peak, facts, memory.usedBytes(), memory.totalBytes(), held, fullest(),
                Format.rate(metrics.network().rxBytesPerSec()), Format.rate(metrics.network().txBytesPerSec()));
    }

    /** The disk that is the fullest, or the one that is full first when that is soon. */
    private MachinePicture.Disk fullest() {
        Filling filling = filling(Instant.now());
        boolean soon = filling != null && filling.days() < SOON;
        List<DiskPartition> large = server.disks().stream().filter(one -> one.totalBytes() >= 1L << 30).toList();
        DiskPartition one = (large.isEmpty() ? server.disks() : large).stream().max(Comparator.comparingDouble((DiskPartition disk) ->
                soon && disk.mountPoint().equals(filling.mount()) ? 1000 : disk.usedPercentage())).orElse(null);
        long days = soon ? Math.max(1, Math.round(filling.days())) : 0;
        return one == null ? null : new MachinePicture.Disk(one.mountPoint(), one.usedPercentage() / 100, one.availableBytes(),
                !soon ? "" : days == 1 ? t("full in 1 day") : t("full in {0} days", days));
    }

    /** Keeps when this server was looked at, and how full its disks were. */
    private void note() {
        if (visits == null || server == null || server.disks().isEmpty()) {
            return;
        }
        Map<String, Long> used = new HashMap<>();
        Map<String, Long> sizes = new HashMap<>();
        server.disks().forEach(one -> {
            used.put(one.mountPoint(), one.usedBytes());
            sizes.put(one.mountPoint(), one.totalBytes());
        });
        // Counted only once every check has answered: half of them would pass for all there is.
        Integer faults = running || found.isEmpty() || reading.containsValue(true) ? null
                : (int) found.values().stream().flatMap(List::stream).filter(one -> one.severity() == Severity.FIX).count();
        Visits.Visit now = new Visits.Visit(System.currentTimeMillis(), used, sizes, faults, server.identity().osRelease());
        String from = here;
        hand.execute(() -> {
            try {
                visits.note(name, now, from);
            } catch (IOException e) {
                LOG.log(System.Logger.Level.WARNING, "The visit could not be kept", e);
            }
        });
    }

    // Who uses it

    private void tick() {
        long now = System.nanoTime();
        if (closed || asking || runner == null || !awake.getAsBoolean() || !pace.rested()
                || now - askedAt < (watch.busy() < 0 ? SECOND : EVERY)) {
            return;
        }
        asking = true;
        askedAt = now;
        boolean doors = doorsStale();
        if (doors) {
            doorsAt = now;
        }
        boolean feels = wanted.getAsBoolean() && (pulseAt == 0 || now - pulseAt > PULSE_EVERY);
        if (feels) {
            pulseAt = now;
        }
        pace.begins();
        looker.execute(() -> {
            Usage read = null;
            String serving = null;
            Pulse pulse = null;
            try {
                CommandEntry entry = OnlyReading.of(() -> runner.unrecorded(Usage.MARK, Usage.SCRIPT, false, Duration.ofSeconds(15)));
                read = entry.ran() ? Usage.parse(entry.output()) : null;
                if (doors) {
                    CommandEntry said = OnlyReading.of(() -> runner.unrecorded(Serving.MARK, Serving.SCRIPT, runner.elevated(),
                            Duration.ofSeconds(20)));
                    serving = said.ran() ? said.output() : null;
                }
                if (feels) {
                    CommandEntry said = OnlyReading.of(() -> runner.unrecorded(Pulse.MARK, Pulse.SCRIPT, runner.elevated(), Duration.ofSeconds(15)));
                    pulse = said.ran() ? Pulse.parse(said.output()) : null;
                }
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.DEBUG, "Who uses the server could not be read", e);
            }
            Usage used = read;
            String answered = serving;
            Pulse felt = pulse;
            Platform.runLater(() -> {
                asking = false;
                pace.ends();
                if (closed) {
                    return;
                }
                if (answered != null) {
                    serving(answered);
                }
                if (used != null) {
                    used(used);
                }
                if (felt != null) {
                    onPulse.accept(felt);
                }
            });
        });
    }

    private void serving(String answer) {
        try {
            Map<String, Serving.Program> all = new HashMap<>();
            Serving.parse(answer).programs().forEach(one -> all.merge(one.name(), one, (some, more) -> {
                List<Serving.Port> both = new ArrayList<>(some.ports());
                both.addAll(more.ports());
                return new Serving.Program(some.name(), some.container(), both, some.kind());
            }));
            served = all;
            containers = Serving.containers(answer);
            images = Serving.images(answer);
            kept = Serving.kept(answer);
            dockerTold = Serving.dockerTold(answer);
            onRead.run();
        } catch (IllegalArgumentException cutShort) {
            // Asked again with the next ones.
            doorsAt = 0;
        }
    }

    private void used(Usage read) {
        watch.read(read, containers);
        use.show(watch, served == null ? Map.of() : served, images);
        useTile.setTag(String.valueOf(watch.shares().size()));
        if (!read.here().equals(here)) {
            here = read.here();
            relate();
            note();
        }
        if (read.strangers(containers) && System.nanoTime() - doorsAt > DOORS_AGAIN) {
            // A container that was not there when they were named.
            doorsAt = 0;
        }
        onRead.run();
    }

    // How it is

    /**
     * Runs every check, one after the other, the page filling as each answers. Asked for while they run, as when root comes
     * on, they are run once more after the last one.
     */
    public void check() {
        if (service == null || closed) {
            return;
        }
        if (running) {
            again = true;
            return;
        }
        running = true;
        recheck.setDisable(true);
        recheck.setText(t("checking…"));
        HealthService.CHECKS.forEach(check -> reading.put(check.area(), true));
        draw();
        for (HealthService.Check check : HealthService.CHECKS) {
            worker.execute(() -> {
                HealthService.Answer read = answer(check.area());
                Platform.runLater(() -> {
                    if (closed) {
                        return;
                    }
                    take(check.area(), read);
                    if (reading.values().stream().noneMatch(Boolean::booleanValue)) {
                        running = false;
                        recheck.setDisable(false);
                        recheck.setText(t("check again"));
                        checked = t("checked at {0}", LocalTime.now().format(CLOCK));
                        stateTile.setTag(checked);
                        onRead.run();
                        if (again) {
                            again = false;
                            check();
                        }
                    }
                });
            });
        }
    }

    private HealthService.Answer answer(String area) {
        try {
            return service.check(area);
        } catch (RuntimeException e) {
            LOG.log(System.Logger.Level.WARNING, "A health check failed: " + area, e);
            return new HealthService.Answer(List.of(new Finding(Severity.LOOK, area, t("{0} could not be read", StateList.words(area)),
                    e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(), "", Fix.NONE)), null);
        }
    }

    private void take(String area, HealthService.Answer read) {
        found.put(area, read.findings());
        gauges.put(area, read.gauge());
        moments.put(area, read.moments());
        asides.put(area, read.aside());
        reading.put(area, false);
        keepPicked();
        relate();
        draw();
    }

    /** A line read elsewhere: what was found, and what it measured. */
    public void tell(String area, List<Finding> findings, Gauge gauge) {
        found.put(area, findings);
        gauges.put(area, gauge);
        keepPicked();
        draw();
    }

    /** The line to the server is back: what had no answer is read again. */
    public void lineBack() {
        pace.lineBack();
        askSilent();
    }

    private void askSilent() {
        List.copyOf(found.keySet()).stream().filter(area -> found.get(area).stream()
                .anyMatch(one -> one.severity() == Severity.SILENT)).forEach(this::rerun);
    }

    /** One check again: after a repair, or because it had no answer. */
    private void rerun(String area) {
        if (service == null || closed || reading.getOrDefault(area, false)
                || HealthService.CHECKS.stream().noneMatch(one -> one.area().equals(area))) {
            return;
        }
        reading.put(area, true);
        found.computeIfPresent(area, (key, some) -> some.stream().anyMatch(one -> one.severity() == Severity.SILENT) ? null : some);
        draw();
        worker.execute(() -> {
            HealthService.Answer read = answer(area);
            Platform.runLater(() -> {
                if (!closed) {
                    take(area, read);
                }
            });
        });
    }

    /** What is picked is shown as the last reading found it, or no longer when it is over. */
    private void keepPicked() {
        if (picked == null) {
            return;
        }
        Finding was = picked;
        Finding now = found.values().stream().flatMap(List::stream).filter(was::same).findFirst().orElse(null);
        if (now != was) {
            if (repairing == was) {
                repairing = null;
            }
            pick(now);
        }
    }

    private void draw() {
        state.show(found, reading, rootPossible && !(service != null && service.elevated()));
        onRead.run();
    }

    /** What is new since the last visit, from all that is known now. */
    private void relate() {
        Duration up = server == null ? null : server.metrics().map(one -> Duration.ofSeconds(one.uptimeSeconds())).orElse(null);
        Set<String> own = new HashSet<>(mine);
        own.add(here);
        news = ServerNews.of(moments.values().stream().flatMap(List::stream).toList(), before, up, Instant.now(), own);
        state.tell(news, before == null ? "" : when(before));
    }

    private static String when(Visits.Visit visit) {
        return Figures.when(LocalDateTime.ofInstant(Instant.ofEpochMilli(visit.at()), ZoneId.systemDefault()), LocalDateTime.now());
    }

    /**
     * What a disk will be, at the pace it filled since the last visit.
     *
     * @param days how many are left until it is full
     */
    private record Filling(String mount, double days) {
    }

    /** The disk that is full first, null when none fills. */
    private Filling filling(Instant now) {
        double days = before == null ? 0 : Duration.between(Instant.ofEpochMilli(before.at()), now).toMinutes() / 1440.0;
        if (days < 1 || server == null) {
            return null;
        }
        Filling first = null;
        for (DiskPartition one : server.disks()) {
            long more = one.usedBytes() - before.disks().getOrDefault(one.mountPoint(), one.usedBytes());
            double left = more <= 50L << 20 ? Double.MAX_VALUE : one.availableBytes() / (more / days);
            if (left < (first == null ? Double.MAX_VALUE : first.days())) {
                first = new Filling(one.mountPoint(), left);
            }
        }
        return first;
    }

    // What is picked

    private void open(Finding finding) {
        // Several containers are seen together on their map, one is opened.
        hands.open(finding.area(), finding.area().equals("docker") && finding.items().size() > 1 ? "" : finding.focus());
    }

    private void pick(Finding finding) {
        picked = finding;
        disk = finding == null || !finding.area().equals("disk") ? null : finding.focus();
        state.choose(finding);
        bar.clear();
        if (disk != null) {
            readRooms();
        }
        low();
    }

    /** What a disk could be rid of, whether it is nearly full or not. */
    private void pickDisk(String mount) {
        List<Finding> its = found.getOrDefault("disk", List.of());
        pick(its.stream().filter(one -> one.focus().equals(mount)).findFirst().orElse(its.isEmpty() ? null : its.get(0)));
        if (disk != null) {
            disk = mount;
            showDisks();
        }
    }

    /** The last minutes, the finding that is picked, or the shell. */
    private void low() {
        if (picked != null) {
            remedyTile.setTitle(picked.title());
            remedyTile.setTag(StateList.words(picked.area()));
            remedyTile.getStyleClass().removeAll("tile-amber", "tile-green", "tile-red");
            remedyTile.getStyleClass().add(picked.severity() == Severity.FIX ? "tile-red" : picked.severity() == Severity.FINE
                    ? "tile-green" : "tile-amber");
            hands();
            if (disk != null) {
                showDisks();
            } else {
                remedy.show(picked, gauges.get(picked.area()));
            }
        }
        tiles.requestLayout();
    }

    /** What can be done about it. */
    private void hands() {
        Finding finding = picked;
        // The names are drawn under it, with what is known of each.
        boolean said = !finding.items().isEmpty() && finding.detail().startsWith(finding.items().get(0).name());
        Label detail = new Label(said ? "" : finding.detail());
        detail.getStyleClass().add("home-muted");
        detail.setMinWidth(0);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        line.getChildren().setAll(detail, gap);
        boolean silent = finding.severity() == Severity.SILENT;
        boolean elevated = service != null && service.elevated();
        boolean docker = finding.fix() == Fix.CONTAINERS_AT_BOOT;
        if (silent) {
            line.getChildren().add(lit(t("ask again"), "apps-lit", this::askSilent));
        } else if (finding.severity() == Severity.UNSEEN || finding.fix() != Fix.NONE && !elevated && !docker && finding.fix() != Fix.PM2_SAVE) {
            if (rootPossible && !elevated) {
                line.getChildren().add(lit(t("become root"), "apps-warn", hands::askRoot));
            }
        } else if (finding.fix() != Fix.NONE) {
            Button cure = lit(verb(finding), "apps-lit", () -> repair(finding));
            if (repairing != null) {
                cure.setDisable(true);
                cure.setText(t("working…"));
            } else if (finding.fix().lostAtRestart()) {
                ActionPreview.on(cure, () -> atBoot(finding));
            }
            line.getChildren().add(cure);
        }
        String screen = screen(finding);
        if (!screen.isEmpty()) {
            Button open = action(t("open {0}", screen));
            open.setOnAction(event -> open(finding));
            line.getChildren().add(open);
        }
        Button close = action(t("close"));
        close.setOnAction(event -> pick(null));
        line.getChildren().add(close);
    }

    /** What starts with the server once it is repaired. */
    private static ActionPreview.Scene atBoot(Finding finding) {
        List<String> names = finding.items().stream().map(Finding.Item::name).toList();
        return ActionPreview.Scene.of(ActionPreview.Verb.BOOT_ON, names.size() == 1 ? names.get(0) : String.join(", ", names),
                finding.area().equals("docker") ? Glyph.Kind.BOX : Glyph.Kind.PULSE).running(true);
    }

    private static String verb(Finding finding) {
        return switch (finding.fix()) {
            case PM2_SAVE -> t("save the list");
            case SERVICES_AT_BOOT, CONTAINERS_AT_BOOT -> finding.items().size() == 1 ? com.kubo.i18n.Words.context("service", "start it at boot")
                    : t("start them at boot");
            case PM2_AT_BOOT -> t("start pm2 at boot");
            case CLOCK -> t("let a time server set it");
            case NONE -> "";
        };
    }

    /** The screen a finding opens, as it is called in the header; empty when it has none. */
    private String screen(Finding finding) {
        return switch (finding.area()) {
            case "services" -> t("services");
            case "apps" -> t("apps");
            case "tasks" -> t("tasks");
            case "users" -> t("users");
            case "network" -> t("network");
            case "packages" -> t("packages");
            case "hardware" -> t("hardware");
            case "docker" -> "docker";
            case "disk" -> hands.hardware() ? t("hardware") : t("files");
            case "machine" -> finding.focus().isEmpty() ? "" : t("files");
            default -> "";
        };
    }

    /** What is repaired from here; then what found it reads again. */
    private void repair(Finding finding) {
        if (service == null || repairing != null) {
            return;
        }
        repairing = finding;
        hands();
        String area = found.entrySet().stream().filter(one -> one.getValue().contains(finding)).map(Map.Entry::getKey).findFirst()
                .orElse(finding.area());
        hand.execute(() -> {
            String wrong = wrong(() -> service.repair(finding));
            Platform.runLater(() -> {
                repairing = null;
                if (closed) {
                    return;
                }
                if (wrong != null) {
                    bar.say(wrong, null, null);
                } else {
                    rerun(area);
                }
                if (picked != null) {
                    hands();
                }
            });
        });
    }

    /** What the server said against it; null when it is done. */
    private static String wrong(java.util.function.Supplier<CommandEntry> work) {
        try {
            CommandEntry entry = work.get();
            String said = entry.error().isBlank() ? entry.output() : entry.error();
            return entry.success() ? null : said.isBlank() ? t("the server did not answer") : said.strip().lines().reduce((a, b) -> b)
                    .orElse("");
        } catch (RuntimeException e) {
            return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        }
    }

    // What a disk could be rid of

    private void showDisks() {
        List<DiskPartition> all = server == null ? List.of() : server.disks();
        String mount = disk.isEmpty() ? all.stream().max(java.util.Comparator.comparingDouble(DiskPartition::usedPercentage))
                .map(DiskPartition::mountPoint).orElse("") : disk;
        Map<String, Long> more = new HashMap<>();
        if (before != null) {
            all.forEach(one -> more.put(one.mountPoint(), one.usedBytes() - before.disks().getOrDefault(one.mountPoint(), one.usedBytes())));
        }
        String since = before == null ? "" : when(before);
        remedy.show(new FindingPicture.Disks(all, mount, more, since, rooms == null ? null : rooms.stream()
                .filter(one -> one.mount().equals(mount)).toList(), roomsReading, going));
    }

    private void readRooms() {
        if (service == null || rooms != null || roomsReading) {
            return;
        }
        roomsReading = true;
        hand.execute(() -> {
            List<Space.Room> read = null;
            try {
                read = service.room();
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.WARNING, "What the disks could be rid of was not read", e);
            }
            List<Space.Room> all = read;
            Platform.runLater(() -> {
                roomsReading = false;
                rooms = all;
                going = null;
                if (disk != null) {
                    if (all == null) {
                        bar.unread(t("the server did not answer"), this::readRooms);
                    }
                    showDisks();
                }
            });
        });
    }

    private void askToFree(Space.Room room) {
        if (service != null && !service.elevated() && !room.what().equals("docker")) {
            hands.askRoot();
            return;
        }
        bar.say(room.kind().words() + "  ·  " + room.kind().lost(), t("remove {0}", Figures.bytes(room.bytes())), () -> free(room));
        bar.also(t("cancel"), bar::clear);
    }

    private void free(Space.Room room) {
        bar.clear();
        if (service == null || going != null) {
            return;
        }
        going = room;
        showDisks();
        hand.execute(() -> {
            String wrong = wrong(() -> service.free(room));
            Platform.runLater(() -> {
                if (closed) {
                    return;
                }
                if (wrong != null) {
                    going = null;
                    bar.say(wrong, null, null);
                    showDisks();
                    return;
                }
                rooms = null;
                readRooms();
                hands.readNow();
                rerun("disk");
            });
        });
    }

    // Building

    private static Button action(String text) {
        Button button = new Button(text);
        button.getStyleClass().add("ghost-button");
        button.setFocusTraversable(false);
        button.setMinWidth(Region.USE_PREF_SIZE);
        return button;
    }

    private static Button lit(String text, String style, Runnable act) {
        Button button = action(text);
        button.getStyleClass().add(style);
        button.setOnAction(event -> act.run());
        return button;
    }

    /** The state has the whole height; under what is taken of the machine is by whom, or what repairs, or the shell. */
    private final class Tiles extends Region {

        @Override
        protected void layoutChildren() {
            List<Node> all = shell != null ? List.of(stateTile, machineTile, shell) : picked != null ? List.of(stateTile, machineTile,
                    remedyTile, useTile) : List.of(stateTile, machineTile, useTile);
            if (!getChildren().equals(all)) {
                getChildren().setAll(all);
            }
            Insets around = getInsets();
            double x = around.getLeft();
            double y = around.getTop() + 10;
            double w = getWidth() - x - around.getRight();
            double h = getHeight() - y - around.getBottom();
            double side = Math.round(Math.max(330, Math.min(460, w * 0.335)));
            double wide = w - side - GAP;
            machineTile.setTag(fitting(wide - 90 - Flow.width(server == null ? "" : server.identity().hostname(), Flow.LABEL)));
            double top = Math.round(machineTile.prefHeight(wide));
            stateTile.resizeRelocate(x, y, side, h);
            machineTile.resizeRelocate(x + side + GAP, y, wide, top);
            double under = y + top + GAP;
            double rest = h - top - GAP;
            if (all.contains(remedyTile)) {
                remedy.setPrefHeight(remedy.needs(wide));
                double tall = Math.round(Math.min(remedyTile.prefHeight(wide), rest - GAP - PROGRAMS));
                remedyTile.resizeRelocate(x + side + GAP, under, wide, tall);
                under += tall + GAP;
                rest -= tall + GAP;
            }
            (shell != null ? shell : useTile).resizeRelocate(x + side + GAP, under, wide, rest);
        }
    }

    private String fitting(double room) {
        String said = "";
        for (String fact : facts) {
            String longer = said.isEmpty() ? fact : said + "  ·  " + fact;
            if (Flow.width(longer, Flow.LABEL) > room) {
                break;
            }
            said = longer;
        }
        return said;
    }

    // Previews

    /** Only for the previews: as if the checks and the readings had answered. */
    void showForPreview(Map<String, HealthService.Answer> answers, UseWatch who, Map<String, Serving.Program> doors,
                        Visits.Visit last, List<Space.Room> room, boolean root) {
        rootPossible = root;
        before = last;
        rooms = room;
        served = doors;
        answers.forEach((area, answer) -> {
            found.put(area, answer.findings());
            gauges.put(area, answer.gauge());
            moments.put(area, answer.moments());
        });
        reading.replaceAll((area, now) -> !answers.containsKey(area));
        stateTile.setTag(reading.containsValue(true) ? "" : t("checked at {0}", "14:32"));
        use.freeze(1.4);
        state.freeze(1.4);
        remedy.freeze(1.4);
        if (who != null) {
            use.show(who, doors, Map.of("shop-search", "getmeili/meilisearch:v1.11", "shop-cache", "redis:7"));
            useTile.setTag(String.valueOf(who.shares().size()));
        }
        relate();
        draw();
        tiles.requestLayout();
    }

    /** Only for the previews. */
    void pickForPreview(String area, int which) {
        pick(found.get(area).get(which));
    }
}
