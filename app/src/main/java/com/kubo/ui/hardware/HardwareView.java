package com.kubo.ui.hardware;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.hardware.Hardware;
import com.kubo.hardware.HardwareWords;
import com.kubo.hardware.Smart;
import com.kubo.health.Finding;
import com.kubo.health.HealthCheck;
import com.kubo.i18n.Words;
import com.kubo.ui.ConfirmCard;
import com.kubo.ui.Glyph;
import com.kubo.ui.Heart;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Parts;
import com.kubo.ui.Pulse;
import com.kubo.ui.ScreenFrame;
import com.kubo.ui.Tile;
import com.kubo.ui.look.Worn;
import com.kubo.ui.scope.Format;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * The machine itself, for a server that has one of its own: opened up on the left, and what is picked in it on the
 * right with what can be done about it. It is a page of the main window, there only when the server is a real
 * machine, or keeps real disks or an array.
 */
public final class HardwareView extends BorderPane {

    /** What the page asks of the window around it. */
    public interface Hands {
        void openFolder(String path);

        void openContainers();

        void openMachines();

        void openService(String name);

        void askRoot();

        /** Installs smartctl. Blocks: called off the JavaFX thread, each line printed handed over. */
        CommandEntry installSmart(Consumer<String> onLine);

        void show(Region card);

        void hide();
    }

    private final HardwareWatch watch;
    private final Hands hands;
    private final DiskMap map = new DiskMap(this::pick);
    private final StackPane board = new StackPane();
    private final Tile boardTile = new Tile(t("hardware"), board).accent("tile-cyan");
    private final VBox detail = new VBox(8);
    private final Tile detailTile = new Tile(t("machine"), Parts.scroll(detail)).accent("tile-violet");
    private final Label verdict = new Label();
    private final Label besides = new Label();
    private final Pulse pulse = new Pulse();
    private final Button again = ScreenFrame.action(t("re-read"), this::reread);
    private DiskMap.Pick picked = DiskMap.Pick.MACHINE;
    private String doing = "";
    private String trouble = "";

    public HardwareView(HardwareWatch watch, Hands hands) {
        this.watch = watch;
        this.hands = hands;
        getStyleClass().addAll("home-body", "tiles");
        Worn.style(verdict, "-fx-font-family: Consolas; -fx-font-size: 18px; -fx-font-weight: bold;");
        besides.getStyleClass().add("home-muted");
        besides.setMinWidth(0);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        pulse.setMaxHeight(Region.USE_PREF_SIZE);
        HBox head = new HBox(16, verdict, besides, gap, pulse, again);
        head.setAlignment(Pos.CENTER_LEFT);
        head.setMinHeight(28);
        head.setPadding(new Insets(0, 0, 6, 2));
        VBox left = new VBox(8, head, map);
        VBox.setVgrow(map, Priority.ALWAYS);
        board.getChildren().setAll(left);
        boardTile.setMinWidth(480);
        HBox.setHgrow(boardTile, Priority.ALWAYS);
        detail.setMinWidth(0);
        detailTile.setMinWidth(300);
        detailTile.prefWidthProperty().bind(widthProperty().multiply(0.27));
        detailTile.setMaxWidth(390);
        setCenter(new HBox(18, boardTile, detailTile));
        watch.listen(this::draw);
        draw();
    }

    /** Opens on one thing: disk:sda, pool:md0, folder:/srv; empty for the machine. */
    public void focus(String key) {
        if (key == null || key.isEmpty() || key.indexOf(':') < 0) {
            return;
        }
        String id = key.substring(key.indexOf(':') + 1);
        pick(new DiskMap.Pick(switch (key.substring(0, key.indexOf(':'))) {
            case "disk" -> DiskPlan.Column.DISKS;
            case "pool" -> DiskPlan.Column.POOLS;
            default -> DiskPlan.Column.FOLDERS;
        }, id, 0));
    }

    private void reread() {
        trouble = "";
        watch.read();
    }

    private void pick(DiskMap.Pick pick) {
        picked = pick.equals(picked) ? DiskMap.Pick.MACHINE : pick;
        trouble = "";
        draw();
    }

    // Drawing

    private void draw() {
        Hardware machine = watch.machine();
        boolean busy = watch.reading() || !doing.isEmpty();
        pulse.setText(doing.isEmpty() ? t("reading") : doing);
        pulse.setRunning(busy);
        Parts.show(pulse, busy);
        again.setDisable(busy);
        if (machine == null) {
            verdict.setText("");
            besides.setText(watch.problem());
            return;
        }
        // The mains first when they are cut: the rest can wait days, that is counted in minutes.
        List<Finding> found = HealthCheck.hardware(machine, watch.health()).stream()
                .sorted(java.util.Comparator.comparing((Finding one) -> !one.focus().equals(HealthCheck.MAINS))
                        .thenComparing(Finding::severity)).toList();
        Finding worst = found.get(0);
        // Root is on and the disks are being asked: nothing is missing, and nothing is well either yet.
        boolean asking = watch.elevated() && watch.health() == null
                && worst.severity().compareTo(Finding.Severity.LOOK) > 0;
        Color colour = asking ? KuboCard.GREY : switch (worst.severity()) {
            case FIX -> KuboCard.RED;
            case LOOK -> KuboCard.AMBER;
            case SILENT, UNSEEN -> KuboCard.GREY;
            case FINE -> KuboCard.GREEN;
        };
        verdict.setText(asking ? t("asking the disks") : worst.title());
        Worn.style(verdict, "-fx-font-family: Consolas; -fx-font-size: 18px; -fx-font-weight: bold; -fx-text-fill: "
                + KuboCard.hex(KuboCard.terminal(colour)) + ";");
        long others = found.stream().skip(1).filter(one -> one.severity() == Finding.Severity.FIX
                || one.severity() == Finding.Severity.LOOK).count();
        besides.setText(asking ? "" : others == 0 ? worst.detail() : (others == 1 ? t("1 more to look at")
                : t("{0} more to look at", others)));
        map.show(machine, watch.uses(), watch.health(), watch.paces(), watch.elevated(), picked);
        drawDetail(machine, found);
    }

    private void drawDetail(Hardware machine, List<Finding> found) {
        if (com.kubo.ui.Steady.waits(() -> drawDetail(machine, found), detail)) {
            return;
        }
        detail.getChildren().clear();
        detailTile.setTag("");
        Hardware.Disk disk = picked.column() == DiskPlan.Column.DISKS ? machine.disk(picked.id()) : null;
        Hardware.Pool pool = picked.column() == DiskPlan.Column.POOLS ? machine.pool(picked.id()) : null;
        Hardware.Mount folder = picked.column() == DiskPlan.Column.FOLDERS ? machine.mount(picked.id()) : null;
        List<Hardware.Use> users = picked.column() == DiskPlan.Column.USERS && watch.uses() != null
                ? watch.uses().of(picked.id()) : List.of();
        if (disk != null) {
            detailTile.setTitle(t("disk"));
            drawDisk(machine, disk);
        } else if (pool != null) {
            detailTile.setTitle(t("disks together"));
            drawPool(machine, pool);
        } else if (folder != null) {
            detailTile.setTitle(t("folder"));
            drawFolder(machine, folder);
        } else if (picked.index() < users.size()) {
            detailTile.setTitle(switch (users.get(picked.index()).who()) {
                case CONTAINER, DOCKER -> t("container");
                case MACHINE -> t("virtual machine");
                case SERVICE -> t("service");
                case PROGRAM -> t("program");
            });
            drawUser(users.get(picked.index()));
        } else {
            detailTile.setTitle(t("machine"));
            drawMachine(machine, found);
        }
        if (!trouble.isEmpty()) {
            Label said = KuboCard.line(Parts.lower(trouble));
            Worn.style(said, "-fx-text-fill: " + KuboCard.hex(KuboCard.terminal(KuboCard.RED)) + ";");
            said.setMinHeight(Region.USE_PREF_SIZE);
            detail.getChildren().add(said);
        }
    }

    // The machine

    private void drawMachine(Hardware machine, List<Finding> found) {
        detail.getChildren().add(Parts.head(Heart.ROSE, machine.board().name().isEmpty() ? t("this machine")
                : machine.board().name(), machine.board().real() ? t("real") : t("virtual")));
        for (Finding one : found) {
            if (one.severity() != Finding.Severity.FIX && one.severity() != Finding.Severity.LOOK) {
                continue;
            }
            Color colour = one.severity() == Finding.Severity.FIX ? KuboCard.RED : KuboCard.AMBER;
            HBox row = Parts.row(Parts.dot(colour), Parts.words(one.title(), one.detail(), "fetch-value"));
            row.setOnMouseClicked(event -> focus(one.focus()));
            detail.getChildren().add(row);
        }
        askForHealth(machine);
        if (!machine.sensors().isEmpty()) {
            detail.getChildren().add(section(t("heat")));
            for (Hardware.Sensor one : machine.sensors()) {
                Color level = one.level() == Hardware.Level.HOT ? KuboCard.RED : one.level() == Hardware.Level.WARM
                        ? KuboCard.AMBER : null;
                String name = one.part() == Hardware.Part.DISK && !one.disk().isEmpty() ? one.disk()
                        : one.label().isEmpty() ? DiskMap.word(one.part()) : one.label().toLowerCase(java.util.Locale.ROOT);
                detail.getChildren().add(Parts.fact(name, DiskMap.degrees(one.celsius()) + (one.limit() > 0 ? "  ·  "
                        + t("{0} at most", DiskMap.degrees(one.limit())) : ""), level,
                        Parts.bar(one.celsius() / one.scale(), level == null ? KuboCard.CYAN : level, 60)));
            }
        }
        for (Hardware.Fan fan : machine.fans()) {
            detail.getChildren().add(Parts.fact(fan.label().isEmpty() ? t("fan")
                    : fan.label().toLowerCase(java.util.Locale.ROOT), t("{0} rpm", Format.count(fan.rpm())), null));
        }
        for (Hardware.Power power : machine.powers()) {
            detail.getChildren().add(section(power.ups() ? t("ups") : t("battery")));
            detail.getChildren().add(Parts.fact(t("name"), power.name(), null));
            if (power.charge() >= 0) {
                detail.getChildren().add(Parts.fact(Words.context(power.ups() ? "ups" : "battery", "charge"),
                        t("{0} %", power.charge()), power.low() ? KuboCard.RED : null,
                        Parts.bar(power.charge() / 100.0, PowerLine.colour(power), 60)));
            }
            if (power.seconds() >= 0) {
                detail.getChildren().add(Parts.fact(t("holds for"), Parts.duration(power.seconds()), null));
            }
            if (power.load() >= 0) {
                detail.getChildren().add(Parts.fact(t("load"), t("{0} %", power.load()), null));
            }
            if (power.worn() >= 0) {
                detail.getChildren().add(Parts.fact(t("keeps"), t("{0} % of what it held new", power.worn()),
                        power.worn() < 60 ? KuboCard.AMBER : null));
            }
        }
    }

    /** Only root can ask a disk how it is, and only smartctl knows how to: said once, with what to do. */
    private void askForHealth(Hardware machine) {
        if (machine.disks().stream().allMatch(one -> one.kind() == Hardware.Kind.VIRTUAL)) {
            return;
        }
        if (!watch.elevated()) {
            detail.getChildren().add(Parts.fact(Words.context("disk", "health"), t("needs root"), null, KuboCard.small(t("become root"),
                    hands::askRoot)));
        } else if (watch.health() != null && !watch.health().answered()) {
            detail.getChildren().add(Parts.fact(Words.context("disk", "health"), t("no answer"), null, readAgain()));
        } else if (watch.health() != null && !watch.health().tool()) {
            Button install = KuboCard.small(t("install {0}", "smartctl"), this::install);
            install.setDisable(!doing.isEmpty());
            detail.getChildren().add(Parts.fact(Words.context("disk", "health"), "?", KuboCard.AMBER, install));
        }
    }

    private Button readAgain() {
        Button ask = KuboCard.small(t("read again"), this::reread);
        ask.setDisable(watch.reading() || !doing.isEmpty());
        return ask;
    }

    private void install() {
        doing = t("installing smartmontools");
        trouble = "";
        draw();
        watch.act(() -> hands.installSmart(line -> { }), said -> {
            doing = "";
            trouble = said == null ? "" : said;
            draw();
            watch.askHealth();
        });
    }

    // A disk

    private void drawDisk(Hardware machine, Hardware.Disk disk) {
        Smart smart = watch.health() == null ? null : watch.health().disks().get(disk.name());
        DiskMap.Said said = DiskMap.said(disk, watch.health(), watch.elevated());
        detail.getChildren().add(Parts.head(said.colour(), disk.name(), said.words()));
        if (smart != null) {
            for (Smart.Sign sign : smart.signs()) {
                boolean grave = sign.clue() == Smart.Clue.SAYS_SO || sign.clue() == Smart.Clue.LOCKED
                        || sign.clue() == Smart.Clue.SPARE;
                boolean cable = sign.clue() == Smart.Clue.CABLE && sign.count() < DiskArt.Life.CABLE;
                HBox row = new HBox(8, Parts.dot(grave ? KuboCard.RED : cable ? KuboCard.GREY : KuboCard.AMBER),
                        Parts.muted(HardwareWords.sign(sign)));
                row.setAlignment(Pos.CENTER_LEFT);
                detail.getChildren().add(row);
            }
        }
        askForHealth(machine);
        if (!disk.model().isEmpty()) {
            detail.getChildren().add(Parts.fact(t("model"), disk.model(), null));
        }
        detail.getChildren().add(Parts.fact(t("kind"), DiskMap.word(disk.kind()) + (disk.bus().isEmpty()
                || disk.bus().equals("nvme") ? "" : "  ·  " + disk.bus()) + "  ·  " + Format.bytes(disk.size()), null));
        if (!disk.serial().isEmpty()) {
            detail.getChildren().add(Parts.fact(t("serial"), disk.serial(), null));
        }
        Hardware.Sensor heat = machine.heat(disk.name());
        double degrees = heat != null ? heat.celsius() : smart == null ? -1 : smart.celsius();
        if (degrees > 0) {
            Hardware.Level level = DiskMap.level(disk, heat, degrees);
            detail.getChildren().add(Parts.fact(t("heat"), DiskMap.degrees(degrees) + (heat != null && heat.limit() > 0
                    ? "  ·  " + t("{0} at most", DiskMap.degrees(heat.limit())) : ""), level == Hardware.Level.HOT
                    ? KuboCard.RED : level == Hardware.Level.WARM ? KuboCard.AMBER : null));
        }
        if (smart != null && smart.hours() >= 0) {
            detail.getChildren().add(Parts.fact(t("on for"), HardwareWords.life(smart.hours()), null));
        }
        if (smart != null && smart.worn() >= 0) {
            detail.getChildren().add(Parts.fact(t("life used"), t("{0} %", smart.worn()), smart.worn() >= 90
                    ? KuboCard.AMBER : null, Parts.bar(smart.worn() / 100.0, smart.worn() >= 90 ? KuboCard.AMBER
                    : KuboCard.CYAN, 60)));
        }
        if (smart != null && smart.written() > 0) {
            detail.getChildren().add(Parts.fact(t("written"), t("{0} in its life", Format.bytes(smart.written())),
                    null));
        }
        Hardware.Pace pace = watch.paces().get(disk.name());
        if (pace != null) {
            detail.getChildren().add(Parts.fact(t("now"), t("reads {0}/s", Format.bytes((long) pace.read())) + "  ·  "
                    + t("writes {0}/s", Format.bytes((long) pace.written())), pace.busy() >= 0.9 ? KuboCard.AMBER
                    : null));
        }
        if (smart != null && smart.testable() && smart.verdict() != Smart.Verdict.ASLEEP
                && smart.verdict() != Smart.Verdict.SILENT) {
            drawTests(disk, smart);
        }
        List<Hardware.Mount> on = machine.mounts().stream().filter(one -> one.disks().contains(disk.name())).toList();
        if (!on.isEmpty()) {
            detail.getChildren().add(section(t("folders")));
            on.forEach(one -> detail.getChildren().add(folderRow(one)));
        } else if (machine.idle(disk)) {
            detail.getChildren().add(Parts.fact(t("folders"), disk.formats().isEmpty() ? t("nothing on it")
                    : t("{0}, mounted nowhere", String.join(", ", disk.formats())), null));
        }
    }

    private void drawTests(Hardware.Disk disk, Smart smart) {
        detail.getChildren().add(section(t("its own tests")));
        if (smart.test() >= 0) {
            Button stop = KuboCard.smallQuiet(t("stop it"), () -> act(t("stopping the test"), () -> watch.service()
                    .stopTest(disk.name(), smart.type())));
            stop.setDisable(!doing.isEmpty());
            detail.getChildren().add(Parts.fact(t("running"), t("{0} %", smart.test()), Heart.ICE,
                    Parts.bar(smart.test() / 100.0, KuboCard.CYAN, 60), stop));
            return;
        }
        if (smart.last() != null) {
            Smart.Test last = smart.last();
            long ago = smart.hours() >= 0 && last.atHours() >= 0 ? smart.hours() - last.atHours() : -1;
            detail.getChildren().add(Parts.fact(t("last one"), (last.passed() ? Words.context("test", "passed")
                    : Words.context("test", "failed")) + (last.whole() ? "  ·  " + t("whole disk") : "")
                    + (ago < 0 ? "" : "  ·  " + t("{0} ago", HardwareWords.life(ago))),
                    last.passed() ? KuboCard.GREEN : KuboCard.RED));
        }
        Button brief = KuboCard.small(smart.shortMinutes() > 0 ? t("quick test, {0}", Parts.duration(
                smart.shortMinutes() * 60L)) : t("quick test"), () -> act(t("starting the test"), () -> watch.service()
                .test(disk.name(), smart.type(), false)));
        Button whole = KuboCard.small(smart.longMinutes() > 0 ? t("whole disk, {0}", Parts.duration(
                smart.longMinutes() * 60L)) : t("whole disk"), () -> act(t("starting the test"), () -> watch.service()
                .test(disk.name(), smart.type(), true)));
        brief.setDisable(!doing.isEmpty());
        whole.setDisable(!doing.isEmpty());
        detail.getChildren().add(new HBox(10, brief, whole));
    }

    /** Asked of the disks, then read again. */
    private void act(String words, java.util.function.Supplier<CommandEntry> action) {
        doing = words;
        trouble = "";
        draw();
        watch.act(action, said -> {
            doing = "";
            trouble = said == null ? "" : said;
            draw();
            watch.askHealth();
        });
    }

    // Disks together

    private void drawPool(Hardware machine, Hardware.Pool pool) {
        detail.getChildren().add(Parts.head(DiskMap.colour(pool), pool.title(), DiskMap.state(pool)));
        detail.getChildren().add(Parts.fact(t("kind"), DiskMap.how(pool), null));
        if (pool.spared()) {
            boolean safe = pool.state() == Hardware.State.WHOLE;
            detail.getChildren().add(Parts.fact(t("one disk lost"), safe ? t("nothing is lost") : t("another one lost "
                    + "takes everything"), safe ? KuboCard.GREEN : KuboCard.RED));
        } else if (pool.kind() != Hardware.PoolKind.MERGERFS && pool.disks().size() > 1 && !pool.level().isEmpty()) {
            detail.getChildren().add(Parts.fact(t("one disk lost"), t("takes everything"), KuboCard.AMBER));
        }
        if (!pool.missing().isEmpty()) {
            detail.getChildren().add(Parts.fact(t("missing"), String.join(", ", pool.missing()), KuboCard.RED));
        }
        if (!pool.left().isEmpty()) {
            detail.getChildren().add(Parts.fact(t("ends in"), pool.left(), null));
        }
        if (pool.errors() >= 0) {
            detail.getChildren().add(Parts.fact(t("errors"), pool.errors() == 0 ? Words.context("errors", "none")
                    : Format.count(pool.errors()), pool.errors() > 0 ? KuboCard.AMBER : null));
        }
        if (!pool.checked().isEmpty()) {
            detail.getChildren().add(Parts.fact(t("last check"), pool.checked(), null));
        }
        if (pool.size() > 0) {
            detail.getChildren().add(Parts.fact(t("size"), Format.bytes(pool.size()), null));
        }
        if (pool.kind() != Hardware.PoolKind.MERGERFS && pool.kind() != Hardware.PoolKind.LVM && pool.spared()
                && pool.doing().isEmpty() && pool.state() == Hardware.State.WHOLE) {
            Button check = KuboCard.small(t("compare the copies"), () -> check(pool));
            check.setDisable(!doing.isEmpty() || !watch.elevated());
            detail.getChildren().add(watch.elevated() ? new HBox(check) : new HBox(10, check,
                    Parts.quiet(t("needs root"))));
        }
        detail.getChildren().add(section(t("disks")));
        for (String name : pool.disks()) {
            Hardware.Disk disk = machine.disk(name);
            if (disk != null) {
                DiskMap.Said said = DiskMap.out(pool, name) ? new DiskMap.Said(t("out of {0}", pool.title()),
                        KuboCard.RED) : DiskMap.said(disk, watch.health(), watch.elevated());
                HBox row = Parts.row(Parts.dot(said.colour()), Parts.words(name, disk.model(), "fetch-value"),
                        Parts.quiet(said.words()));
                row.setOnMouseClicked(event -> focus("disk:" + name));
                detail.getChildren().add(row);
            }
        }
    }

    private void check(Hardware.Pool pool) {
        ConfirmCard card = new ConfirmCard(Glyph.Kind.EYE, t("compare the copies of {0}?", pool.title()),
                t("its disks are read whole and slower meanwhile"), null, t("compare"), false, done -> {
                    doing = t("starting");
                    draw();
                    watch.act(() -> watch.service().scrub(pool), said -> {
                        doing = "";
                        if (said == null) {
                            hands.hide();
                        } else {
                            done.accept(said);
                        }
                        watch.read();
                    });
                }, hands::hide);
        hands.show(card);
    }

    // A folder

    private void drawFolder(Hardware machine, Hardware.Mount one) {
        double share = one.share();
        Color level = share >= 0.95 ? KuboCard.RED : share >= 0.85 ? KuboCard.AMBER : null;
        detail.getChildren().add(Parts.head(level == null ? KuboCard.CYAN : level, one.path(), share < 0 ? ""
                : t("{0} %", Math.round(share * 100))));
        detail.getChildren().add(new HBox(KuboCard.small(t("open the folder"), () -> hands.openFolder(one.path()))));
        if (!one.remote().isEmpty()) {
            detail.getChildren().add(Parts.fact(t("comes from"), one.remote(), Heart.ICE));
        }
        if (one.total() > 0) {
            detail.getChildren().add(Parts.fact(t("free"), t("{0} of {1}", Format.bytes(one.free()),
                    Format.bytes(one.total())), level));
        }
        detail.getChildren().add(Parts.fact(t("format"), one.format() + (one.encrypted() ? "  ·  " + t("encrypted")
                : ""), null));
        if (one.remote().isEmpty() && !one.device().equals("mergerfs")) {
            detail.getChildren().add(Parts.fact(t("device"), one.device(), null));
        }
        Hardware.Uses uses = watch.uses();
        if (uses == null) {
            if (!watch.reading()) {
                detail.getChildren().add(Parts.fact(t("who uses it"), t("no answer"), null, readAgain()));
            }
            return;
        }
        List<Hardware.Use> all = uses.of(one.path());
        detail.getChildren().add(section(t("who uses it")));
        for (Hardware.Use use : all) {
            String how = use.who() == Hardware.Who.CONTAINER ? (use.writes() ? t("writes") : t("only reads")) + "  ·  "
                    + use.folder() : use.who() == Hardware.Who.DOCKER ? use.folder() : t("writes");
            HBox row = Parts.row(Glyph.of(DiskMap.sign(use.who()), 14, DiskMap.colour(use.who())),
                    Parts.words(DiskMap.name(use), how, "fetch-value"));
            int index = all.indexOf(use);
            row.setOnMouseClicked(event -> pick(new DiskMap.Pick(DiskPlan.Column.USERS, one.path(), index)));
            detail.getChildren().add(row);
        }
        List<String> unseen = new ArrayList<>();
        if (!uses.programs()) {
            unseen.add(t("programs: needs root"));
        }
        if (!uses.docker()) {
            unseen.add(t("containers: needs root"));
        }
        if (!unseen.isEmpty()) {
            detail.getChildren().add(Parts.fact(all.isEmpty() ? t("not read") : t("and"), String.join("  ·  ", unseen),
                    null, KuboCard.small(t("become root"), hands::askRoot)));
        } else if (all.isEmpty()) {
            detail.getChildren().add(Parts.muted(t("nobody writes there now")));
        }
    }

    private HBox folderRow(Hardware.Mount one) {
        double share = one.share();
        Color level = share >= 0.95 ? KuboCard.RED : share >= 0.85 ? KuboCard.AMBER : KuboCard.CYAN;
        HBox row = Parts.row(Parts.dot(level), Parts.words(one.path(), one.total() <= 0 ? one.format()
                : t("{0} free of {1}", Format.bytes(one.free()), Format.bytes(one.total())), "fetch-value"));
        row.setOnMouseClicked(event -> focus("folder:" + one.path()));
        return row;
    }

    // Who uses it

    private void drawUser(Hardware.Use use) {
        detail.getChildren().add(Parts.head(DiskMap.colour(use.who()), DiskMap.name(use), use.writes() ? t("writes")
                : t("only reads")));
        Button go = switch (use.who()) {
            case CONTAINER, DOCKER -> KuboCard.small(t("see the containers"), hands::openContainers);
            case MACHINE -> KuboCard.small(t("see the machines"), hands::openMachines);
            case SERVICE -> KuboCard.small(t("see the service"), () -> hands.openService(use.name()));
            case PROGRAM -> null;
        };
        if (go != null) {
            detail.getChildren().add(new HBox(go));
        }
        if (!use.folder().isEmpty()) {
            detail.getChildren().add(Parts.fact(t("folder"), use.folder(), null, KuboCard.small(t("open"),
                    () -> hands.openFolder(use.folder()))));
        }
        if (!use.inside().isEmpty()) {
            detail.getChildren().add(Parts.fact(t("sees it as"), use.inside(), null));
        }
        detail.getChildren().add(section(t("folder")));
        Hardware.Mount on = watch.machine().mount(use.mount());
        if (on != null) {
            detail.getChildren().add(folderRow(on));
        }
    }

    private static Node section(String name) {
        Label title = new Label(name);
        title.getStyleClass().add("db-section");
        Region rule = Parts.rule();
        HBox.setHgrow(rule, Priority.ALWAYS);
        rule.setMaxWidth(Double.MAX_VALUE);
        HBox row = new HBox(10, title, rule);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(6, 0, 0, 0));
        return row;
    }

    // Previews

    /** Only for the previews: the light stopped, one thing picked. */
    void previewOn(String key, double seconds) {
        focus(key);
        map.freeze(seconds);
    }
}
