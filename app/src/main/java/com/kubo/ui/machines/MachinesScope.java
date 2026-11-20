package com.kubo.ui.machines;

import com.kubo.machines.Vm;
import com.kubo.machines.VmCommands;
import com.kubo.machines.VmService;
import com.kubo.ui.ConfirmCard;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Parts;
import com.kubo.ui.ScreenFrame;
import com.kubo.ui.Stat;
import com.kubo.ui.Tile;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.util.Duration;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The virtual machines a server runs, under Proxmox or KVM: each one with what it uses of what it was given, the
 * hosts under them, and starting, stopping and restarting them.
 *
 * <p>Shutting down asks the machine politely and waits; forcing it off is the power cord, and asks for its name to
 * be typed first.
 */
public final class MachinesScope extends ScreenFrame {

    public static final String ATTENTION = "MACHINES";

    private enum Only { ALL, RUNNING, STOPPED }

    private final VmService service;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-machines");
        thread.setDaemon(true);
        return thread;
    });
    private final Timeline poll = new Timeline(new KeyFrame(Duration.seconds(10), event -> quietRead()));

    private final HBox tabs = new HBox(18);
    private final TextField search = new TextField();
    private final Stat allStat = new Stat("machines", KuboCard.CYAN, () -> only(Only.ALL));
    private final Stat runningStat = new Stat("running", KuboCard.GREEN, () -> only(Only.RUNNING));
    private final Stat stoppedStat = new Stat("stopped", KuboCard.GREY, () -> only(Only.STOPPED));
    private final Stat memoryStat = new Stat("memory given", KuboCard.VIOLET, () -> { });
    private final Stat cpuStat = new Stat("processors given", KuboCard.AMBER, () -> { });
    private final VBox machinesBox = new VBox(2);
    private final VBox detail = new VBox(8);
    private final VBox hostsBox = new VBox(2);
    private final VBox emptyBox = new VBox(12);
    private final HBox tiles;
    private HBox stats;
    private final Tile machinesTile;
    private final Tile detailTile;
    private final Tile hostsTile;

    private List<Vm.Platform> platforms = List.of();
    private Vm.Platform platform;
    private boolean searched;
    private Vm.Inventory inventory;
    private String problem;
    private Vm.Machine picked;
    private Only only = Only.ALL;
    private boolean reading;
    private boolean acting;
    private boolean closed;

    public MachinesScope(VmService service, String who) {
        super("machines");
        this.service = service;
        setWho(who);
        tabs.setAlignment(Pos.CENTER_LEFT);
        search.getStyleClass().add("kfind");
        search.setPromptText("a name, an id or a node");
        search.setPrefColumnCount(18);
        search.setMinWidth(210);
        search.textProperty().addListener((observable, before, text) -> drawMachines());
        addActions(tabs, separator(), search, action("re-read", () -> read(false)),
                action("?", () -> showOverlay(help())));

        allStat.setTip("every virtual machine and container: click to show them all");
        runningStat.setTip("running now: click to show only them");
        stoppedStat.setTip("stopped: click to show only them");
        memoryStat.setTip("the memory the running machines use, of what they were given");
        cpuStat.setTip("processors given to the running machines, against the host's");
        stats = new HBox(10, allStat, runningStat, stoppedStat, memoryStat, cpuStat);

        machinesTile = new Tile("machines", Parts.column(machinesBox, null)).accent("tile-cyan");
        machinesTile.setMinWidth(520);
        HBox.setHgrow(machinesTile, Priority.ALWAYS);
        detail.setMinWidth(0);
        detail.setMinHeight(Region.USE_PREF_SIZE);
        detailTile = new Tile("picked", detail).accent("tile-violet");
        detailTile.setMinHeight(Region.USE_PREF_SIZE);
        hostsTile = new Tile("hosts", Parts.column(hostsBox, null)).accent("tile-amber");
        hostsTile.setMinHeight(160);
        VBox.setVgrow(hostsTile, Priority.ALWAYS);
        VBox right = new VBox(18, detailTile, hostsTile);
        right.setMinWidth(400);
        right.setPrefWidth(500);
        right.setMaxWidth(580);
        tiles = new HBox(18, machinesTile, right);
        VBox.setVgrow(tiles, Priority.ALWAYS);
        emptyBox.setMinHeight(Region.USE_PREF_SIZE);
        VBox page = new VBox(16, stats, emptyBox, tiles);
        page.getStyleClass().addAll("home-body", "tiles");
        setBody(page);
        poll.setCycleCount(Timeline.INDEFINITE);
        draw();
    }

    // Reading

    public void start() {
        if (service == null || closed) {
            return;
        }
        begin("looking for proxmox and libvirt");
        worker.execute(() -> {
            List<Vm.Platform> found;
            try {
                found = service.detect();
            } catch (RuntimeException failed) {
                found = List.of();
            }
            List<Vm.Platform> answer = found;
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
        read(false);
    }

    public void shutdown() {
        closed = true;
        poll.stop();
        dispose();
        worker.shutdownNow();
    }

    private void quietRead() {
        if (!busy() && !acting && inventory != null && getScene() != null && getScene().getWindow() != null
                && getScene().getWindow().isFocused()) {
            read(true);
        }
    }

    private void read(boolean quiet) {
        if (platform == null || reading || closed) {
            draw();
            return;
        }
        if (service.needsRoot(platform)) {
            inventory = null;
            problem = null;
            draw();
            return;
        }
        reading = true;
        Vm.Platform asked = platform;
        if (!quiet) {
            begin("asking " + asked.word());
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
                if (!quiet) {
                    end();
                }
                if (closed || asked != platform) {
                    return;
                }
                if (answer != null) {
                    inventory = answer;
                    problem = null;
                    if (picked != null) {
                        String id = picked.id();
                        picked = answer.machines().stream().filter(one -> one.id().equals(id)).findFirst()
                                .orElse(null);
                    }
                } else if (!quiet || inventory == null) {
                    problem = said;
                    troubled(said);
                }
                draw();
            });
        });
    }

    private void act(Vm.Machine machine, VmCommands.Verb verb, String doing, String done) {
        if (acting) {
            return;
        }
        acting = true;
        begin(doing);
        drawDetail();
        Vm.Platform on = platform;
        worker.execute(() -> {
            String trouble;
            try {
                var entry = service.act(on, machine, verb);
                trouble = entry.success() ? null : Vm.problem(entry.output() + "\n" + entry.error()).isEmpty()
                        ? "it said no (exit " + entry.exitCode() + ")"
                        : Vm.problem(entry.output() + "\n" + entry.error());
            } catch (RuntimeException failed) {
                trouble = failed.getMessage();
            }
            String said = trouble;
            Platform.runLater(() -> {
                end();
                acting = false;
                notice(said == null ? done : Parts.lower(said), said != null);
                read(true);
                drawDetail();
            });
        });
    }

    // Drawing

    private void drawTabs() {
        tabs.getChildren().clear();
        for (Vm.Platform one : platforms) {
            Button tab = action(one.word(), () -> {
                platform = one;
                inventory = null;
                picked = null;
                drawTabs();
                read(false);
            });
            if (one == platform) {
                tab.getStyleClass().add("tab-on");
            }
            tabs.getChildren().add(tab);
        }
    }

    private void draw() {
        emptyBox.getChildren().clear();
        boolean none = searched && platforms.isEmpty();
        boolean locked = platform != null && service != null && service.needsRoot(platform);
        boolean failed = inventory == null && problem != null;
        Parts.show(emptyBox, none || locked || failed);
        Parts.show(tiles, !none && !locked && !failed);
        Parts.show(stats, !none && !locked && !failed);
        if (none) {
            emptyBox.getChildren().add(Parts.empty(Glyph.Kind.SERVER, KuboCard.CYAN, "no virtual machines here",
                    "kubo looked for proxmox and for kvm through libvirt on this server and found neither."));
        } else if (locked) {
            emptyBox.getChildren().add(Parts.empty(Glyph.Kind.LOCK, KuboCard.AMBER, "proxmox answers to root only",
                    "turn root on with the button at the top right and kubo reads every node of the cluster."));
        } else if (failed) {
            emptyBox.getChildren().add(Parts.empty(Glyph.Kind.CROSS, KuboCard.RED, platform.word()
                    + " did not answer", Parts.lower(problem)));
        }
        drawStats();
        drawMachines();
        drawDetail();
        drawHosts();
        if (inventory != null) {
            setFacts(platform.word(), inventory.hosts().size() == 1 ? "1 host" : inventory.hosts().size()
                    + " hosts");
            setTally(inventory.machines().size() + " machines");
        }
    }

    private void drawStats() {
        if (inventory == null) {
            for (Stat stat : new Stat[]{allStat, runningStat, stoppedStat, memoryStat, cpuStat}) {
                stat.set("—", true);
            }
            return;
        }
        List<Vm.Machine> machines = inventory.machines().stream().filter(one -> !one.template()).toList();
        List<Vm.Machine> running = machines.stream().filter(one -> one.state() == Vm.State.RUNNING).toList();
        allStat.set(machines.size());
        runningStat.set(running.size());
        stoppedStat.set(machines.stream().filter(one -> one.state() == Vm.State.STOPPED).count());
        long used = running.stream().mapToLong(one -> Math.max(0, one.memory())).sum();
        long given = running.stream().mapToLong(Vm.Machine::maxMemory).sum();
        memoryStat.set(Parts.bytes(used) + " / " + Parts.bytes(given), false);
        int cpus = running.stream().mapToInt(Vm.Machine::cpus).sum();
        int host = inventory.hosts().stream().mapToInt(Vm.Host::cpus).sum();
        cpuStat.set(cpus + (host > 0 ? " / " + host : ""), false);
        cpuStat.setWords(host > 0 && cpus > host ? "processors given · more than the host has" : "processors given");
        allStat.setLit(only == Only.ALL);
        runningStat.setLit(only == Only.RUNNING);
        stoppedStat.setLit(only == Only.STOPPED);
    }

    private void only(Only which) {
        only = only == which && which != Only.ALL ? Only.ALL : which;
        drawStats();
        drawMachines();
    }

    private void drawMachines() {
        machinesBox.getChildren().clear();
        if (inventory == null) {
            machinesTile.setTag("");
            return;
        }
        String text = search.getText() == null ? "" : search.getText().strip().toLowerCase(Locale.ROOT);
        List<Vm.Machine> shown = inventory.machines().stream()
                .filter(one -> only == Only.ALL || only == Only.RUNNING && one.state() == Vm.State.RUNNING
                        || only == Only.STOPPED && one.state() == Vm.State.STOPPED)
                .filter(one -> text.isEmpty() || (one.id() + " " + one.name() + " " + one.node())
                        .toLowerCase(Locale.ROOT).contains(text))
                .sorted(Comparator.comparing((Vm.Machine one) -> one.template())
                        .thenComparing(one -> one.state() != Vm.State.RUNNING)
                        .thenComparing(one -> one.name().toLowerCase(Locale.ROOT)))
                .toList();
        machinesTile.setTag(String.valueOf(shown.size()));
        for (Vm.Machine one : shown) {
            machinesBox.getChildren().add(machineRow(one));
        }
        if (shown.isEmpty()) {
            machinesBox.getChildren().add(Parts.muted("no machine matches"));
        }
    }

    private Node machineRow(Vm.Machine one) {
        Color colour = colour(one);
        String line = (platform == Vm.Platform.PROXMOX ? one.id() + "  ·  " : "")
                + (one.kind() == Vm.Kind.CONTAINER ? "container" : "vm") + "  ·  "
                + (one.template() ? "template" : one.state().word())
                + (inventory.hosts().size() > 1 ? "  ·  " + one.node() : "")
                + (one.uptime() > 0 && one.state() == Vm.State.RUNNING ? "  ·  up " + Parts.duration(one.uptime())
                : "");
        VBox words = Parts.words(one.name().isEmpty() ? one.id() : one.name(), line, "kaddress");
        VBox meters = new VBox(4, meter("cpu", one.cpu(), one.cpu() < 0 ? one.cpus() + " cpu"
                        : Math.round(one.cpu() * 100) + "% of " + one.cpus(), one.state() == Vm.State.RUNNING),
                meter("ram", one.memory() < 0 || one.maxMemory() <= 0 ? -1 : one.memory() / (double) one.maxMemory(),
                        (one.memory() < 0 ? "" : Parts.bytes(one.memory()) + " / ") + Parts.bytes(one.maxMemory()),
                        one.state() == Vm.State.RUNNING));
        meters.setMinWidth(Region.USE_PREF_SIZE);
        HBox row = Parts.row(Glyph.of(one.kind() == Vm.Kind.CONTAINER ? Glyph.Kind.BOX : Glyph.Kind.SERVER, 16,
                KuboCard.terminal(colour)), words, meters);
        if (picked != null && one.id().equals(picked.id())) {
            Parts.picked(row, colour);
        }
        row.setOnMouseClicked(event -> {
            picked = picked != null && one.id().equals(picked.id()) ? null : one;
            drawMachines();
            drawDetail();
        });
        return row;
    }

    private static Node meter(String name, double share, String words, boolean lit) {
        Label key = Parts.quiet(name);
        key.setMinWidth(24);
        Color colour = !lit ? KuboCard.GREY : share >= 0.9 ? KuboCard.RED : share >= 0.7 ? KuboCard.AMBER
                : KuboCard.CYAN;
        Label value = Parts.quiet(words);
        value.setMinWidth(120);
        HBox row = new HBox(8, key, Parts.bar(share < 0 ? 0 : share, colour, 90), value);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private void drawDetail() {
        detail.getChildren().clear();
        if (picked == null) {
            detailTile.setTitle("picked");
            detailTile.setTag("");
            detail.getChildren().add(Parts.muted(inventory == null ? "" : "pick a machine"));
            return;
        }
        Vm.Machine one = picked;
        Color colour = colour(one);
        detailTile.setTitle(one.kind() == Vm.Kind.CONTAINER ? "container" : "virtual machine");
        detailTile.setTag(platform.word());
        detail.getChildren().add(Parts.head(colour, one.name().isEmpty() ? one.id() : one.name(),
                one.template() ? "template" : one.state().word()));
        if (platform == Vm.Platform.PROXMOX) {
            detail.getChildren().add(Parts.fact("id", one.id(), null));
        }
        detail.getChildren().add(Parts.fact("on", one.node(), null));
        detail.getChildren().add(Parts.fact("processors", one.cpus() + (one.cpu() >= 0 && one.state()
                == Vm.State.RUNNING ? "  ·  " + Math.round(one.cpu() * 100) + "% in use" : ""), null));
        detail.getChildren().add(Parts.fact("memory", (one.memory() >= 0 ? Parts.bytes(one.memory()) + " of " : "")
                + Parts.bytes(one.maxMemory()), null));
        if (one.maxDisk() > 0) {
            detail.getChildren().add(Parts.fact("disk", (one.disk() > 0 ? Parts.bytes(one.disk()) + " of " : "")
                    + Parts.bytes(one.maxDisk()), null));
        }
        if (one.uptime() > 0 && one.state() == Vm.State.RUNNING) {
            detail.getChildren().add(Parts.fact("up for", Parts.duration(one.uptime()), null));
        }
        detail.getChildren().add(Parts.rule());
        HBox actions = new HBox(14);
        actions.setAlignment(Pos.CENTER_LEFT);
        String name = one.name().isEmpty() ? one.id() : one.name();
        if (one.template()) {
            actions.getChildren().add(Parts.muted("a template is cloned, never started"));
        } else if (one.state() == Vm.State.STOPPED) {
            Button start = action("start", () -> act(one, VmCommands.Verb.START, "starting " + name,
                    name + " is starting"));
            start.getStyleClass().add("apps-lit");
            actions.getChildren().add(start);
        } else if (one.state() == Vm.State.PAUSED) {
            actions.getChildren().add(action("resume", () -> act(one, VmCommands.Verb.RESUME, "resuming " + name,
                    name + " runs again")));
        } else {
            actions.getChildren().add(action("shut down", () -> confirm(one, VmCommands.Verb.SHUTDOWN)));
            actions.getChildren().add(action("reboot", () -> confirm(one, VmCommands.Verb.REBOOT)));
            if (platform == Vm.Platform.LIBVIRT || one.kind() == Vm.Kind.VM) {
                actions.getChildren().add(action("pause", () -> act(one, VmCommands.Verb.PAUSE, "pausing " + name,
                        name + " is paused")));
            }
            Button force = action("force off", () -> confirm(one, VmCommands.Verb.STOP));
            force.getStyleClass().add("port-danger");
            actions.getChildren().add(force);
        }
        actions.getChildren().forEach(node -> node.setDisable(acting));
        detail.getChildren().add(actions);
    }

    private void confirm(Vm.Machine one, VmCommands.Verb verb) {
        String name = one.name().isEmpty() ? one.id() : one.name();
        boolean force = verb == VmCommands.Verb.STOP;
        String question = switch (verb) {
            case SHUTDOWN -> "shut " + name + " down?";
            case REBOOT -> "reboot " + name + "?";
            default -> "force " + name + " off?";
        };
        String consequence = switch (verb) {
            case SHUTDOWN -> "it is asked to shut down on its own, the way pressing the power button asks: what it "
                    + "runs stops cleanly.";
            case REBOOT -> "it shuts down cleanly, then starts again.";
            default -> "the power cord: it stops at once, without saving anything, the way a crash does. use it "
                    + "only when shutting down does not work.";
        };
        showOverlay(new ConfirmCard(question, consequence, force ? name : null, force ? "force it off"
                : verb == VmCommands.Verb.REBOOT ? "reboot" : "shut down", force, done -> {
                    hideOverlay();
                    act(one, verb, (force ? "forcing " : verb == VmCommands.Verb.REBOOT ? "rebooting "
                            : "shutting down ") + name, name + (force ? " is off" : verb == VmCommands.Verb.REBOOT
                            ? " is rebooting" : " is shutting down"));
                    done.accept(null);
                }, this::hideOverlay));
    }

    private void drawHosts() {
        hostsBox.getChildren().clear();
        if (inventory == null) {
            hostsTile.setTag("");
            return;
        }
        hostsTile.setTag(String.valueOf(inventory.hosts().size()));
        for (Vm.Host host : inventory.hosts()) {
            Color colour = host.online() ? KuboCard.GREEN : KuboCard.RED;
            long count = inventory.machines().stream().filter(one -> one.node().equals(host.name())
                    && one.state() == Vm.State.RUNNING).count();
            VBox words = Parts.words(host.name(), (host.online() ? "online" : "offline") + "  ·  " + count
                    + " running", "kaddress");
            VBox meters = new VBox(4,
                    meter("cpu", host.cpu(), host.cpu() < 0 ? host.cpus() + " cpu" : Math.round(host.cpu() * 100)
                            + "% of " + host.cpus(), host.online()),
                    meter("ram", host.memory() < 0 || host.maxMemory() <= 0 ? -1 : host.memory()
                            / (double) host.maxMemory(), (host.memory() < 0 ? "" : Parts.bytes(host.memory())
                            + " / ") + Parts.bytes(host.maxMemory()), host.online()));
            if (host.maxDisk() > 0) {
                meters.getChildren().add(meter("disk", host.disk() / (double) host.maxDisk(),
                        Parts.bytes(host.disk()) + " / " + Parts.bytes(host.maxDisk()), host.online()));
            }
            meters.setMinWidth(Region.USE_PREF_SIZE);
            hostsBox.getChildren().add(Parts.row(Glyph.of(Glyph.Kind.SERVER, 16, KuboCard.terminal(colour)), words, meters));
        }
    }

    private static Color colour(Vm.Machine one) {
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

    private KuboCard help() {
        KuboCard card = new KuboCard(Glyph.Kind.SERVER, KuboCard.CYAN, "reading the machines",
                "what kubo asks, and how", this::hideOverlay);
        card.setPrefWidth(600);
        card.section("where it reads", null, KuboCard.line("proxmox through pvesh, its own api, which answers root "
                + "only and reaches every node of a cluster. kvm through virsh on the system connection, as this "
                + "account when it is in the libvirt group, through root otherwise."));
        card.section("stopping", null, KuboCard.line("shut down asks the machine to stop on its own, the way the "
                + "power button asks. force off pulls the cord, and wants the machine's name typed first."));
        card.primary("close", this::hideOverlay);
        return card;
    }

    // Previews

    public void showForPreview(List<Vm.Platform> found, Vm.Inventory read, String pickedId) {
        searched = true;
        platforms = found;
        platform = read.platform();
        inventory = read;
        picked = read.machines().stream().filter(one -> one.id().equals(pickedId)).findFirst().orElse(null);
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
