package com.kubo.ui.machines;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.i18n.Words;
import com.kubo.machines.Vm;
import com.kubo.machines.VmCommands;
import com.kubo.machines.VmService;
import com.kubo.ui.ActionPreview;
import com.kubo.ui.ConfirmCard;
import com.kubo.ui.Glyph;
import com.kubo.ui.Heart;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Parts;
import com.kubo.ui.ScreenFrame;
import com.kubo.ui.Tile;
import com.kubo.ui.docker.DockerScope;
import com.kubo.ui.scope.Format;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The virtual machines a server runs, under Proxmox or KVM: what each was given of its host and what it uses of it,
 * and starting, stopping and keeping a state of them to come back to. It shows in the containers window.
 *
 * <p>Shutting down asks the machine politely and waits; forcing it off is the power cord, and asks for its name to
 * be typed first.
 */
public final class MachinesScope extends ScreenFrame {

    /** The window it shares with docker: whether someone looks at it. */
    public static final String ATTENTION = DockerScope.ATTENTION;

    private final VmService service;
    private final ExecutorService worker = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "kubo-machines");
        thread.setDaemon(true);
        return thread;
    });
    private final Timeline poll = new Timeline(new KeyFrame(Duration.seconds(8), event -> quietRead()));

    private final HBox tabs = new HBox(18);
    private final Region tabsRule = separator();
    private final TextField search = new TextField();
    private final MachineShelf shelf = new MachineShelf(one -> pick(one.id(), ""), one -> pick("", one.name()));
    private final StackPane board = new StackPane();
    private final Tile boardTile = new Tile(t("machines"), board).accent("tile-cyan");
    private final VBox detail = new VBox(8);
    private final Tile detailTile = new Tile(t("picked"), Parts.scroll(detail)).accent("tile-violet");
    private final StackPane emptyBox = new StackPane();
    private final HBox tiles;

    private List<Vm.Platform> platforms = List.of();
    private Vm.Platform platform;
    private boolean searched;
    private Vm.Inventory inventory;
    private String problem;
    private String machineId = "";
    private String hostName = "";
    private Vm.Detail known;
    /** Of which machine what is known is, and in which state it was then. */
    private String knownOf = "";
    private boolean reading;
    private final com.kubo.command.Pace pace = com.kubo.ui.Attentive.pace(this);
    private boolean acting;
    private boolean closed;
    private boolean shown = true;
    private Consumer<String> onFirstRead = trouble -> { };
    /** Opens a session on a machine at an address; null where nothing can. */
    private Consumer<String> onSession;

    public MachinesScope(VmService service, String who) {
        super(t("machines"));
        this.service = service;
        setWho(who);
        tabs.setAlignment(Pos.CENTER_LEFT);
        search.getStyleClass().add("kfind");
        search.setPromptText(t("a name"));
        search.setPrefColumnCount(16);
        search.setMinWidth(160);
        search.textProperty().addListener((observable, before, text) -> drawBoard());
        addActions(tabs, tabsRule, search, separator(), action(t("re-read"), this::again));
        boardTile.setMinWidth(480);
        HBox.setHgrow(boardTile, Priority.ALWAYS);
        detail.setMinWidth(0);
        detailTile.setMinWidth(380);
        detailTile.setPrefWidth(470);
        detailTile.setMaxWidth(540);
        tiles = new HBox(18, boardTile, detailTile);
        VBox.setVgrow(tiles, Priority.ALWAYS);
        VBox.setVgrow(emptyBox, Priority.SOMETIMES);
        VBox page = new VBox(16, emptyBox, tiles);
        page.getStyleClass().addAll("home-body", "tiles");
        setBody(page);
        poll.setCycleCount(Timeline.INDEFINITE);
        drawTabs();
        draw();
    }

    // Its life in the window

    /** Told once what is asked first is answered, with what went wrong or null. */
    public void setOnFirstRead(Consumer<String> onFirstRead) {
        this.onFirstRead = onFirstRead;
    }

    /** Told the address of a machine somebody wants a session on. */
    public void setOnSession(Consumer<String> onSession) {
        this.onSession = onSession;
    }

    /** Whether it is on screen, or something else of the same window in its place. The first time, it looks. */
    public void shown(boolean on) {
        shown = on;
        if (on && !searched) {
            start();
        } else if (on) {
            read(inventory != null);
        }
    }

    /** Back in front: reads once now rather than at the next turn. */
    public void resume() {
        if (shown && inventory != null) {
            read(true);
        }
    }

    public void start() {
        if (service == null || closed) {
            return;
        }
        problem = null;
        draw();
        begin(t("searching"));
        worker.execute(() -> {
            List<Vm.Platform> answer;
            try {
                answer = service.detect();
            } catch (RuntimeException failed) {
                String why = failed.getMessage() == null ? failed.getClass().getSimpleName() : failed.getMessage();
                Platform.runLater(() -> {
                    end();
                    // Nothing is known of this server's machines, which is not having none.
                    problem = why;
                    draw();
                    onFirstRead.accept(why);
                    com.kubo.ui.Missed.in(this, this::again);
                });
                return;
            }
            Platform.runLater(() -> {
                end();
                searched = true;
                platforms = answer;
                if (platform == null || !platforms.contains(platform)) {
                    platform = platforms.isEmpty() ? null : platforms.get(0);
                }
                drawTabs();
                read(false);
                poll.play();
            });
        });
    }

    public void rootChanged() {
        if (service != null) {
            service.forgetRoot();
        }
        if (searched) {
            read(false);
        }
    }

    public void shutdown() {
        closed = true;
        poll.stop();
        dispose();
        worker.shutdownNow();
    }

    // Reading

    private void quietRead() {
        if (shown && !busy() && !acting && inventory != null && getScene() != null
                && getScene().getWindow() != null && com.kubo.command.Attention.holds(ATTENTION) && pace.rested()) {
            read(true);
        }
    }

    /** Asked by hand: as the account first again, whose rights may have changed. */
    private void again() {
        if (service != null && !reading) {
            service.forgetRoot();
        }
        if (searched) {
            read(false);
        } else if (!busy()) {
            start();
        }
    }

    private void read(boolean quiet) {
        if (platform == null || reading || closed || service == null) {
            draw();
            if (searched && platform == null) {
                onFirstRead.accept(null);
            }
            return;
        }
        if (service.needsRoot(platform)) {
            inventory = null;
            problem = null;
            draw();
            onFirstRead.accept(null);
            return;
        }
        reading = true;
        pace.begins();
        Vm.Platform asked = platform;
        if (!quiet) {
            begin(t("asking {0}", asked.word()));
        }
        worker.execute(() -> {
            Vm.Inventory read = null;
            String trouble = null;
            try {
                read = service.read(asked);
            } catch (RuntimeException failed) {
                trouble = failed.getMessage();
            }
            Vm.Inventory answer = read;
            String said = trouble;
            Platform.runLater(() -> {
                reading = false;
                pace.ends();
                if (!quiet) {
                    end();
                }
                if (closed || asked != platform) {
                    return;
                }
                if (answer != null) {
                    apply(answer);
                } else {
                    problem = said;
                    com.kubo.ui.Missed.in(this, () -> read(inventory != null));
                }
                draw();
                onFirstRead.accept(said);
            });
        });
    }

    private void apply(Vm.Inventory answer) {
        inventory = answer;
        problem = null;
        if (machine() == null) {
            machineId = "";
            if (hostName.isEmpty()) {
                // Nothing picked: the largest that runs, or the first there is.
                machineId = answer.machines().stream().filter(one -> !one.template())
                        .max(java.util.Comparator.comparing((Vm.Machine one) -> one.state() == Vm.State.RUNNING)
                                .thenComparingLong(Vm.Machine::maxMemory)).map(Vm.Machine::id).orElse("");
            }
        }
        readDetail(false);
    }

    /** What only the machine picked is asked: again when it changes state, or when something was done to it. */
    private void readDetail(boolean again) {
        Vm.Machine one = machine();
        if (one == null || service == null) {
            return;
        }
        String of = one.id() + "/" + one.state();
        if (of.equals(knownOf) && !again) {
            return;
        }
        if (!one.id().equals(knownOf.replaceFirst("/[^/]*$", ""))) {
            known = null;
        }
        knownOf = of;
        Vm.Platform on = platform;
        worker.execute(() -> {
            Vm.Detail read;
            try {
                read = service.detail(on, one);
            } catch (RuntimeException unread) {
                read = null;
            }
            Vm.Detail answer = read;
            Platform.runLater(() -> {
                if (of.equals(knownOf)) {
                    known = answer;
                    drawDetail();
                }
            });
        });
    }

    // Picking

    private Vm.Machine machine() {
        return inventory == null ? null : inventory.machines().stream().filter(one -> one.id().equals(machineId))
                .findFirst().orElse(null);
    }

    private Vm.Host host() {
        return inventory == null ? null : inventory.hosts().stream().filter(one -> one.name().equals(hostName))
                .findFirst().orElse(null);
    }

    private void pick(String machine, String host) {
        machineId = machine;
        hostName = host;
        readDetail(false);
        drawBoard();
        drawDetail();
    }

    // Drawing

    private void drawTabs() {
        tabs.getChildren().clear();
        if (platforms.size() > 1) {
            for (Vm.Platform one : platforms) {
                Button tab = action(one.word(), () -> {
                    platform = one;
                    inventory = null;
                    machineId = "";
                    hostName = "";
                    drawTabs();
                    draw();
                    read(false);
                });
                Parts.lit(tab, one == platform);
                tabs.getChildren().add(tab);
            }
        }
        Parts.show(tabs, platforms.size() > 1);
        Parts.show(tabsRule, platforms.size() > 1);
    }

    private void draw() {
        boolean none = searched && platforms.isEmpty();
        boolean locked = platform != null && service != null && service.needsRoot(platform);
        boolean failed = inventory == null && problem != null && !locked;
        VBox empty = none ? Parts.empty(Glyph.Kind.SERVER, KuboCard.GREY, t("no virtual machines on this server"), "")
                : locked ? Parts.empty(Glyph.Kind.LOCK, KuboCard.AMBER, t("{0} needs root", platform.word()), "",
                askRoot()) : failed ? Parts.empty(Glyph.Kind.CROSS, KuboCard.RED, platform == null ? t("not read")
                : t("{0} did not answer", platform.word()), Parts.lower(problem),
                KuboCard.small(t("re-read"), this::again)) : null;
        emptyBox.getChildren().clear();
        if (empty != null) {
            empty.setMaxSize(560, Region.USE_PREF_SIZE);
            emptyBox.getChildren().add(empty);
        }
        Parts.show(emptyBox, empty != null);
        Parts.show(tiles, empty == null);
        search.setDisable(empty != null);
        drawBoard();
        drawDetail();
        if (problem != null) {
            unread(Parts.lower(problem));
        } else {
            answered();
        }
        if (inventory != null) {
            setWho(platform.word() + "  ·  " + (inventory.hosts().size() == 1 ? inventory.hosts().get(0).name()
                    : t("{0} hosts", inventory.hosts().size())));
            Vm.Host over = inventory.hosts().stream().filter(MachinesScope.this::over).findFirst().orElse(null);
            if (problem == null) {
                notice(over == null ? t("every machine fits in memory")
                        : t("{0} gives more memory than it has", over.name()), over != null);
            }
            setFacts(platform.word());
        }
    }

    private boolean over(Vm.Host host) {
        return host.maxMemory() > 0 && given(host) > host.maxMemory();
    }

    /** What its machines hold of its memory, one that is paused included. */
    private long given(Vm.Host host) {
        return inventory.on(host).stream().filter(one -> !MachineShelf.off(one)).mapToLong(Vm.Machine::maxMemory)
                .sum();
    }

    private void drawBoard() {
        if (inventory == null) {
            boolean waits = problem == null && (platform != null || !searched);
            if (waits) {
                com.kubo.ui.Pulse pulse = new com.kubo.ui.Pulse();
                pulse.setText(t("reading"));
                pulse.setRunning(true);
                pulse.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
                board.getChildren().setAll(pulse);
            } else {
                board.getChildren().clear();
            }
            return;
        }
        shelf.show(inventory, search.getText(), machineId, hostName);
        if (board.getChildren().size() != 1 || board.getChildren().get(0) != shelf) {
            board.getChildren().setAll(shelf);
        }
    }

    private void drawDetail() {
        if (com.kubo.ui.Steady.waits(this::drawDetail, detail)) {
            return;
        }
        detail.getChildren().clear();
        Vm.Machine machine = machine();
        Vm.Host host = host();
        if (machine != null) {
            detailTile.setTitle(machine.kind() == Vm.Kind.CONTAINER ? t("container") : t("machine"));
            detailTile.setTag(platform == Vm.Platform.PROXMOX ? machine.id() : "");
            drawMachine(machine);
        } else if (host != null) {
            detailTile.setTitle(t("host"));
            detailTile.setTag("");
            drawHost(host);
        } else {
            detailTile.setTitle(t("picked"));
            detailTile.setTag("");
            detail.getChildren().add(Parts.muted(inventory == null ? "" : t("nothing picked")));
        }
    }

    private void drawMachine(Vm.Machine one) {
        String name = one.label();
        boolean runs = one.state() == Vm.State.RUNNING;
        detail.getChildren().add(Parts.head(colour(one), name, state(one)));
        List<Node> verbs = new ArrayList<>();
        if (one.state() == Vm.State.STOPPED && !one.template()) {
            verbs.add(verb(t("start"), VmCommands.Verb.START, one, () -> act(t("starting {0}", name), () ->
                    service.act(platform, one, VmCommands.Verb.START), t("{0} is starting", name))));
        } else if (one.state() == Vm.State.PAUSED) {
            verbs.add(verb(t("resume"), () -> act(t("resuming {0}", name), () -> service.act(platform, one,
                    VmCommands.Verb.RESUME), t("{0} runs again", name))));
        } else if (runs) {
            verbs.add(verb(t("shut down"), VmCommands.Verb.SHUTDOWN, one, () -> confirm(one,
                    VmCommands.Verb.SHUTDOWN)));
            verbs.add(verb(t("reboot"), VmCommands.Verb.REBOOT, one, () -> confirm(one, VmCommands.Verb.REBOOT)));
            if (one.kind() == Vm.Kind.VM) {
                verbs.add(verb(t("pause"), () -> act(t("pausing {0}", name), () -> service.act(platform, one,
                        VmCommands.Verb.PAUSE), t("{0} is paused", name))));
            }
        }
        if (runs || one.state() == Vm.State.PAUSED || one.state() == Vm.State.OTHER) {
            Button force = verb(t("force off"), VmCommands.Verb.STOP, one, () -> confirm(one, VmCommands.Verb.STOP));
            force.getStyleClass().add("port-danger");
            verbs.add(force);
        }
        if (!verbs.isEmpty()) {
            detail.getChildren().add(verbs(verbs));
        }
        if (runs && one.memory() >= 0 && one.maxMemory() > 0) {
            double share = one.memory() / (double) one.maxMemory();
            detail.getChildren().add(Parts.fact(t("memory"), t("{0} used of {1}", Format.bytes(one.memory()),
                    Format.bytes(one.maxMemory())), share >= 0.85 ? KuboCard.AMBER : null,
                    Parts.bar(share, share >= 0.95 ? KuboCard.RED : share >= 0.85 ? KuboCard.AMBER : KuboCard.GREEN,
                            60)));
        } else if (runs && platform == Vm.Platform.LIBVIRT) {
            Button measure = KuboCard.small(t("measure it"), () -> act(t("asking {0}", name), () -> service.measure(one),
                    t("{0} says what it uses", name)));
            measure.setDisable(acting);
            detail.getChildren().add(Parts.fact(t("memory"), Format.bytes(one.maxMemory()) + "  ·  "
                    + t("use not measured"), null, measure));
        } else {
            detail.getChildren().add(Parts.fact(t("memory"), Format.bytes(one.maxMemory()), null));
        }
        detail.getChildren().add(Parts.fact(t("processors"), one.cpus() + (runs && one.cpu() >= 0 ? "  ·  "
                + t("{0} busy", Math.round(one.cpu() * 100) + " %") : ""), null));
        if (one.maxDisk() > 0) {
            detail.getChildren().add(Parts.fact(t("disk"), one.disk() > 0 ? t("{0} used of {1}",
                    Format.bytes(one.disk()), Format.bytes(one.maxDisk())) : Format.bytes(one.maxDisk()), null));
        }
        if (runs && one.uptime() > 0) {
            detail.getChildren().add(Parts.fact(t("running for"), Parts.duration(one.uptime()), null));
        }
        if (inventory.hosts().size() > 1) {
            detail.getChildren().add(Parts.fact(t("host"), one.node(), null, KuboCard.small(t("see"),
                    () -> pick("", one.node()))));
        }
        if (known != null) {
            drawKnown(one);
        }
    }

    /** What was asked of this machine only: how to reach it, whether it starts by itself, and its kept states. */
    private void drawKnown(Vm.Machine one) {
        for (String address : known.addresses()) {
            HBox fact = Parts.fact(t("address"), address, Heart.ICE);
            if (onSession != null && one.state() == Vm.State.RUNNING && !address.contains(":")) {
                boolean here = com.kubo.session.Servers.at(address) != null;
                fact.getChildren().add(KuboCard.small(here ? t("open") : t("link it"), () -> onSession.accept(address)));
            }
            fact.getChildren().add(KuboCard.small(t("copy"), () -> copy(address)));
            detail.getChildren().add(fact);
        }
        if (known.starts() != null && !one.template()) {
            boolean starts = known.starts();
            Button flip = KuboCard.small(starts ? t("leave it off") : t("start it with its host"), () -> act(t("changing {0}",
                    one.label()), () -> service.boot(platform, one, !starts), starts
                    ? t("{0} stays off when its host starts", one.label())
                    : t("{0} starts with its host", one.label())));
            flip.setDisable(acting);
            ActionPreview.on(flip, () -> ActionPreview.Scene.of(starts ? ActionPreview.Verb.BOOT_OFF
                    : ActionPreview.Verb.BOOT_ON, one.label(), Glyph.Kind.SERVER).host(t("its host restarts"))
                    .says(t("nothing changes before its host restarts")).running(one.state() == Vm.State.RUNNING));
            detail.getChildren().add(Parts.fact(t("at boot"), starts ? t("starts with its host") : t("stays off"), null,
                    flip));
        }
        for (Vm.Disk disk : known.disks()) {
            if (!disk.source().isEmpty()) {
                detail.getChildren().add(Parts.fact(disk.name(), disk.source().replaceFirst(",.*$", ""), null));
            }
        }
        if (one.template()) {
            return;
        }
        Button keep = KuboCard.small(t("keep this state"), () -> keep(one));
        keep.setDisable(acting);
        HBox head = section(t("kept states"), known.snapshots().isEmpty() ? Words.context("snapshots", "none") : "");
        head.getChildren().add(keep);
        detail.getChildren().add(head);
        for (Vm.Snapshot snapshot : known.snapshots()) {
            Button back = KuboCard.small(t("go back"), () -> confirmBack(one, snapshot));
            Button forget = KuboCard.smallQuiet(t("delete"), () -> confirmForget(one, snapshot));
            back.setDisable(acting);
            forget.setDisable(acting);
            HBox row = new HBox(10, Parts.words(snapshot.name(), snapshot.at() == null ? ""
                    : Parts.ago(snapshot.at()), "fetch-value"), back, forget);
            row.setAlignment(Pos.CENTER_LEFT);
            detail.getChildren().add(row);
        }
    }

    private void drawHost(Vm.Host host) {
        List<Vm.Machine> machines = inventory.on(host);
        long up = machines.stream().filter(one -> one.state() == Vm.State.RUNNING).count();
        detail.getChildren().add(Parts.head(host.online() ? KuboCard.GREEN : KuboCard.RED, host.name(),
                host.online() ? up == 1 ? t("1 machine runs") : t("{0} machines run", up) : Words.context("host", "off")));
        if (host.memory() >= 0 && host.maxMemory() > 0) {
            bar(t("memory"), host.memory(), host.maxMemory());
        }
        detail.getChildren().add(Parts.fact(t("given"), Format.bytes(given(host)) + "  /  "
                + Format.bytes(host.maxMemory()), over(host) ? KuboCard.RED : null));
        if (host.cpu() >= 0) {
            detail.getChildren().add(Parts.fact(t("processor"), host.cpus() + "  ·  " + t("{0} busy",
                    Math.round(host.cpu() * 100) + " %"), null, Parts.bar(host.cpu(), level(host.cpu()), 60)));
        } else {
            detail.getChildren().add(Parts.fact(t("processors"), String.valueOf(host.cpus()), null));
        }
        if (host.maxDisk() > 0 && host.disk() >= 0) {
            bar(t("disk"), host.disk(), host.maxDisk());
        }
        List<Vm.Storage> storages = inventory.storages().stream().filter(one -> one.node().equals(host.name()))
                .toList();
        if (!storages.isEmpty()) {
            detail.getChildren().add(section(t("storage"), ""));
            storages.forEach(one -> bar(one.name(), one.used(), one.size()));
        }
    }

    private void bar(String name, long used, long all) {
        double share = used / (double) all;
        detail.getChildren().add(Parts.fact(name, t("{0} used of {1}", Format.bytes(used), Format.bytes(all)),
                share >= 0.85 ? level(share) : null, Parts.bar(share, level(share), 60)));
    }

    private static Color level(double share) {
        return share >= 0.95 ? KuboCard.RED : share >= 0.85 ? KuboCard.AMBER : KuboCard.GREEN;
    }

    // Doing

    private void act(String doing, Supplier<CommandEntry> action, String done) {
        work(doing, action, done, trouble -> { });
    }

    /** @param after told null once it is done, or what went wrong */
    private void work(String doing, Supplier<CommandEntry> action, String done, Consumer<String> after) {
        if (acting || service == null) {
            return;
        }
        acting = true;
        begin(doing);
        drawDetail();
        worker.execute(() -> {
            String trouble;
            try {
                CommandEntry entry = action.get();
                String said = Vm.problem(entry.output() + "\n" + entry.error());
                trouble = entry.success() ? null : !said.isEmpty() ? said : entry.output().isBlank()
                        ? t("it refused (code {0})", entry.exitCode()) : entry.output().strip().lines()
                        .reduce((first, second) -> second).orElse("");
            } catch (RuntimeException failed) {
                trouble = failed.getMessage();
            }
            String said = trouble;
            Platform.runLater(() -> {
                end();
                acting = false;
                after.accept(said);
                read(true);
                readDetail(true);
                drawDetail();
                notice(said == null ? done : Parts.lower(said), said != null);
            });
        });
    }

    private Consumer<String> closing(Consumer<String> card) {
        return ConfirmCard.closing(card, this::hideOverlay);
    }

    private void confirm(Vm.Machine one, VmCommands.Verb verb) {
        String name = one.label();
        boolean force = verb == VmCommands.Verb.STOP;
        boolean reboot = verb == VmCommands.Verb.REBOOT;
        ConfirmCard card = new ConfirmCard(Glyph.Kind.POWER, force ? t("force {0} off?", name) : reboot
                ? t("reboot {0}?", name) : t("shut {0} down?", name), "",
                force ? name : null, force ? t("force off") : reboot ? t("reboot") : t("shut down"), force,
                done -> work(force ? t("forcing {0} off", name) : reboot ? t("rebooting {0}", name)
                        : t("shutting {0} down", name), () -> service.act(platform, one, verb), force
                        ? t("{0} is off", name) : reboot ? t("{0} is rebooting", name)
                        : t("{0} is shutting down", name), closing(done)), this::hideOverlay);
        card.picture(ActionPreview.picture(scene(one, verb)));
        showOverlay(card);
    }

    /** Keeps the state the machine is in: the name is proposed, and may be changed. */
    private void keep(Vm.Machine one) {
        KuboCard card = new KuboCard(Glyph.Kind.DOWNLOAD, KuboCard.CYAN, t("keep the state of {0}", one.label()), "",
                this::hideOverlay);
        card.setMark(t("state"));
        card.setPrefWidth(500);
        KuboCard.Field name = KuboCard.Field.text(t("name"), "", "kubo-"
                + java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm")));
        card.add(name);
        card.secondary(t("cancel"), this::hideOverlay);
        Button go = card.primary(t("keep it"), () -> { });
        go.setOnAction(event -> {
            card.say(KuboCard.Tone.WORKING, t("keeping"));
            work(t("keeping the state of {0}", one.label()), () -> service.keep(platform, one, name.text().strip()),
                    t("{0} can come back to {1}", one.label(), name.text().strip()), closing(trouble ->
                            card.say(KuboCard.Tone.PROBLEM, Parts.lower(trouble))));
        });
        name.input().textProperty().addListener((observable, before, text) -> {
            boolean good = VmCommands.named(text.strip());
            go.setDisable(!good);
            name.say(good ? "" : t("letters, digits, - and _"), good);
        });
        showOverlay(card);
    }

    private void confirmBack(Vm.Machine one, Vm.Snapshot snapshot) {
        ConfirmCard card = new ConfirmCard(Glyph.Kind.PULSE, t("{0} back to {1}?", one.label(), snapshot.name()),
                snapshot.at() == null ? t("what changed since is lost") : t("what changed since {0} is lost",
                        Parts.ago(snapshot.at())), one.label(), t("go back"), true, done -> work(t("going back"),
                () -> service.back(platform, one, snapshot.name()), t("{0} is back to {1}", one.label(),
                        snapshot.name()), closing(done)), this::hideOverlay);
        card.setMark(t("state"));
        showOverlay(card);
    }

    private void confirmForget(Vm.Machine one, Vm.Snapshot snapshot) {
        showOverlay(new ConfirmCard(t("delete the state {0}?", snapshot.name()), t("{0} stays as it is", one.label()),
                null, t("delete"), true, done -> work(t("deleting"), () -> service.forget(platform, one,
                snapshot.name()), t("{0} is deleted", snapshot.name()), closing(done)), this::hideOverlay));
    }

    /**
     * What a power action does to a machine: a shutdown asks the system inside and waits for it, forcing it off
     * cuts it at once, a reboot goes down and comes back.
     */
    private ActionPreview.Scene scene(Vm.Machine one, VmCommands.Verb verb) {
        ActionPreview.Verb shown = switch (verb) {
            case START -> ActionPreview.Verb.START;
            case REBOOT -> ActionPreview.Verb.REBOOT;
            case STOP -> ActionPreview.Verb.FORCE_OFF;
            default -> ActionPreview.Verb.SHUT_DOWN;
        };
        Boolean starts = known == null || !knownOf.startsWith(one.id() + "/") ? null : known.starts();
        ActionPreview.Scene scene = ActionPreview.Scene.of(shown, one.label(), Glyph.Kind.SERVER)
                .running(one.state() == Vm.State.RUNNING).back(starts).host(t("its host restarts"));
        return shown == ActionPreview.Verb.START && starts != null ? scene.says(starts ? t("starts now, and with its host")
                : t("runs until its host restarts")) : scene;
    }

    private void copy(String text) {
        ClipboardContent content = new ClipboardContent();
        content.putString(text);
        Clipboard.getSystemClipboard().setContent(content);
        notice(t("copied"), false);
    }

    // Words and pieces

    /** What one of this screen's commands asks, in a few words, or null for one not worth a line. */
    public static String asked(String command) {
        return MachinesWindow.words(command);
    }

    static Color colour(Vm.Machine one) {
        if (one.template()) {
            return KuboCard.GREY;
        }
        return switch (one.state()) {
            case RUNNING -> KuboCard.GREEN;
            case PAUSED -> KuboCard.AMBER;
            case STOPPED -> KuboCard.GREY;
            case OTHER -> KuboCard.CYAN;
        };
    }

    static String state(Vm.Machine one) {
        return one.template() ? t("template") : switch (one.state()) {
            case RUNNING -> Words.context("machine", "runs");
            case STOPPED -> Words.context("machine", "off");
            case PAUSED -> t("paused");
            case OTHER -> t("changing");
        };
    }

    private Button verb(String words, Runnable act) {
        Button button = action(words, act);
        button.setDisable(acting);
        return button;
    }

    private Button verb(String words, VmCommands.Verb verb, Vm.Machine one, Runnable act) {
        Button button = verb(words, act);
        ActionPreview.on(button, () -> scene(one, verb));
        return button;
    }

    private static Node verbs(List<Node> buttons) {
        FlowPane row = new FlowPane(16, 6, buttons.toArray(Node[]::new));
        row.setPadding(new Insets(0, 0, 6, 0));
        return row;
    }

    private static HBox section(String name, String after) {
        Label title = new Label(name);
        title.getStyleClass().add("db-section");
        Region rule = Parts.rule();
        HBox.setHgrow(rule, Priority.ALWAYS);
        rule.setMaxWidth(Double.MAX_VALUE);
        HBox row = new HBox(10, title, Parts.quiet(after), rule);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(6, 0, 0, 0));
        return row;
    }

    // Previews

    /** Only for the previews: machines read, one of them or a host picked. */
    public void showForPreview(List<Vm.Platform> found, Vm.Inventory read, String machine, String host,
                               Vm.Detail detail) {
        searched = true;
        platforms = found;
        platform = read.platform();
        machineId = machine;
        hostName = host;
        known = detail;
        apply(read);
        drawTabs();
        draw();
    }

    public void showMissingForPreview() {
        searched = true;
        platforms = List.of();
        drawTabs();
        draw();
    }
}
