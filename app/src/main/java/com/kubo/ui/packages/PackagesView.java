package com.kubo.ui.packages;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.model.packages.PackageEntry;
import com.kubo.model.packages.PackageInventory;
import com.kubo.model.packages.PackageRole;
import com.kubo.packages.AptCommands;
import com.kubo.packages.AptService;
import com.kubo.privilege.RootSession;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Pulse;
import com.kubo.ui.Stat;
import com.kubo.ui.Tile;
import com.kubo.ui.docker.SudoPrompt;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * What is installed on the server and what to do about it.
 *
 * <p>Counts on top that are also the way to see what they count, the map of what packages are for under them,
 * the list of what the counts and the map chose on the right, and the package picked in it below that, with
 * what can be done to it. Every change is a card that shows what apt would do before it does it.
 */
public final class PackagesView extends StackPane {

    private static final Color ALERT = PackagePalette.ALERT;
    private static final Color AMBER = PackagePalette.AMBER;
    private static final Color LIVE = PackagePalette.LIVE;

    /** What the list shows, chosen with the counts above the map. */
    private enum Show { WAITING, SECURITY, UNNEEDED, ALL }

    private final AptService apt;
    /** What apt is doing right now, or null. One lock on the machine means one job at a time. */
    private String running;
    /** Only to restart what needrestart names. Everything else about services is on the services screen. */
    private final com.kubo.services.ServiceControl services;
    private final RootSession root;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-packages");
        thread.setDaemon(true);
        return thread;
    });

    private final PackageTree tree = new PackageTree();
    private final Stat securityStat = new Stat(com.kubo.i18n.Words.context("package count", "security fixes"), KuboCard.RED, () -> choose(Show.SECURITY));
    private final Stat waitingStat = new Stat(t("waiting"), KuboCard.AMBER, () -> choose(Show.WAITING));
    private final Stat unneededStat = new Stat(com.kubo.i18n.Words.context("package count", "no longer needed"), KuboCard.VIOLET, () -> choose(Show.UNNEEDED));
    private final Stat installedStat = new Stat(t("installed"), KuboCard.GREEN, () -> choose(Show.ALL));
    private final Stat diskStat = new Stat(t("on disk"), KuboCard.CYAN, null);
    private final HBox restartSlot = new HBox();
    private final Pulse aptPulse = new Pulse();
    private final Label message = new Label();
    private final VBox notesBox = new VBox(3);
    private final Label tally = new Label();
    private final Button upgradeButton = action(t("upgrade all"), event -> showUpgrade(false));

    private final Tile mapTile;
    private final Tile listTile;
    private final Tile packageTile;
    private final Label listNote = new Label();
    private final ToggleButton askedForOnly = new ToggleButton(t("asked for only"));
    private final TextField findField = new TextField();
    private final ListView<PackageEntry> list = new ListView<>();
    private final javafx.collections.ObservableList<PackageEntry> shown =
            javafx.collections.FXCollections.observableArrayList();
    private final VBox packageBox = new VBox(7);

    private PackageInventory inventory = PackageInventory.empty();
    private PackageRole role;
    private String section;
    private Show show = Show.WAITING;
    /** True once somebody clicked a count: from then on a new reading keeps what they chose. */
    private boolean showChosen;
    private StackPane overlay;

    /**
     * @param services restarts a unit that is running on a library that has been replaced; null when this
     *                 screen was built without one, in which case the card only reads
     */
    public PackagesView(AptService apt, RootSession root, com.kubo.services.ServiceControl services) {
        this.services = services;
        this.apt = apt;
        this.root = root;
        getStyleClass().add("scope-view");

        tree.setOnOpen((opened, chosen) -> {
            role = opened;
            section = chosen;
            // A branch is opened to see what is in it: unless a count was chosen, the list shows all of it.
            if (!showChosen) {
                show = Show.ALL;
            }
            refreshList();
        });
        tree.setOnPackage(chosen -> {
            list.getSelectionModel().select(chosen);
            list.scrollTo(chosen);
        });

        mapTile = new Tile(t("packages"), buildMap()).accent("tile-cyan");
        listTile = new Tile(t("waiting for an update"), buildList()).accent("tile-amber");
        packageTile = new Tile(t("package"), packageBox).accent("tile-violet");
        drawPackage(null);

        HBox.setHgrow(mapTile, Priority.ALWAYS);
        mapTile.setMinWidth(520);
        VBox.setVgrow(listTile, Priority.ALWAYS);
        packageTile.setMinHeight(Region.USE_PREF_SIZE);
        VBox right = new VBox(18, listTile, packageTile);
        right.setMinWidth(340);
        right.setPrefWidth(410);
        right.setMaxWidth(450);
        HBox body = new HBox(18, mapTile, right);
        body.getStyleClass().addAll("home-body", "tiles");
        VBox.setVgrow(body, Priority.ALWAYS);
        getChildren().add(new VBox(buildActions(), body));
    }

    /**
     * Builds the screen without a live service, for previews.
     */
    PackagesView() {
        this(null, null, null);
    }

    /** The reading as Kubo's journal of what apt is asked, laid over the map it fills. */
    private final com.kubo.ui.Journal journal = new com.kubo.ui.Journal(PackagesView::words);
    private Runnable stopJournal = () -> { };
    private String who = "you@server";

    /** What one of the apt commands reads, in a few words, or null for one not worth a line. */
    static String words(String command) {
        if (command == null) {
            return null;
        }
        if (command.equals(com.kubo.packages.AptCommands.STATUS)) {
            return t("is apt here");
        }
        if (command.equals(com.kubo.packages.AptCommands.INSTALLED)) {
            return t("what is installed");
        }
        if (command.equals(com.kubo.packages.AptCommands.UPGRADABLE_LIST)) {
            return t("what is waiting to be upgraded");
        }
        if (command.equals(com.kubo.packages.AptCommands.AUTOREMOVE_PREVIEW)) {
            return t("what is no longer needed");
        }
        if (command.equals(com.kubo.packages.AptCommands.MANUAL)) {
            return t("what was asked for by hand");
        }
        if (command.equals(com.kubo.packages.AptCommands.REBOOT_REQUIRED)) {
            return t("does it want a reboot");
        }
        if (command.equals(com.kubo.packages.AptCommands.SOURCES)) {
            return t("where packages come from");
        }
        if (command.equals(com.kubo.packages.AptCommands.KEYS)) {
            return t("the keys they are signed with");
        }
        if (command.equals(com.kubo.packages.AptCommands.NEEDRESTART)) {
            return t("what runs on old libraries");
        }
        return null;
    }

    /** Only for the previews: a reading part way through. */
    void readingForPreview() {
        java.time.Instant now = java.time.Instant.now();
        journal.showForPreview(t("reading"), "xana@vmi2412345",
                t("what apt has installed, what is waiting, what it would change"), java.util.List.of(
                        new com.kubo.command.CommandEntry(now, com.kubo.packages.AptCommands.STATUS, false, 0, "", "",
                                java.time.Duration.ofMillis(19)),
                        new com.kubo.command.CommandEntry(now, com.kubo.packages.AptCommands.INSTALLED, false, 0, "",
                                "", java.time.Duration.ofMillis(388)),
                        new com.kubo.command.CommandEntry(now, com.kubo.packages.AptCommands.UPGRADABLE_LIST, false,
                                0, "", "", java.time.Duration.ofMillis(1240))));
        aptPulse.setText(t("reading"));
        aptPulse.setRunning(true);
        setShown(aptPulse, true);
    }

    public void start() {
        refresh();
    }

    /**
     * Lets the journal follow what apt is asked while a reading is out.
     *
     * @param who the account and machine, as user@host
     */
    public void watch(com.kubo.command.CommandService commands, String who) {
        stopJournal.run();
        stopJournal = journal.follow(commands, com.kubo.command.CommandService.Origin.PACKAGES);
        this.who = who;
    }

    public void shutdown() {
        stopJournal.run();
        tree.stop();
        worker.shutdownNow();
    }

    // Reading

    private boolean reading;

    private void refresh() {
        if (apt == null || reading) {
            return;
        }
        reading = true;
        sayWorking();
        tree.setLoading(true);
        journal.start(t("reading"), who, t("what apt has installed, what is waiting, what it would change"));
        worker.execute(() -> {
            PackageInventory read;
            try {
                read = apt.read();
            } catch (RuntimeException e) {
                Platform.runLater(() -> {
                    reading = false;
                    sayWorking();
                    tree.setLoading(false);
                    journal.finish(com.kubo.i18n.Words.context("journal result", "read"), e.getMessage() == null ? t("the reading failed") : e.getMessage());
                });
                return;
            }
            Platform.runLater(() -> {
                reading = false;
                sayWorking();
                tree.setLoading(false);
                journal.finish(com.kubo.i18n.Words.context("journal result", "read"), null);
                apply(read);
            });
        });
    }

    private void apply(PackageInventory read) {
        this.inventory = read;
        tree.setInventory(read);

        long waiting = read.upgradable();
        long security = read.security();
        securityStat.set(security);
        waitingStat.set(waiting);
        unneededStat.set(read.autoRemovable());
        installedStat.set(read.total());
        diskStat.set(bytes(read.bytes()), false);
        restartSlot.getChildren().setAll(read.status().rebootRequired()
                ? List.of(KuboCard.actionTile(Glyph.Kind.RESTART, com.kubo.i18n.Words.context("package shortcut", "restart needed"), t("which services, exactly"),
                        KuboCard.AMBER, null, this::showRestartNeeds))
                : List.of());
        upgradeButton.getStyleClass().removeAll("apps-lit", "apps-warn");
        if (waiting > 0) {
            upgradeButton.getStyleClass().add(security > 0 ? "apps-warn" : "apps-lit");
        }
        long branches = read.packages().stream().map(PackageEntry::role).distinct().count();
        mapTile.setTag(read.status().usable()
                ? t("apt {0}  ·  {1} branches  ·  {2} asked for, {3} came as dependencies",
                        read.status().version(), branches, read.manual(), read.total() - read.manual())
                : t("this server does not use apt"));
        tally.setText(t("{0} installed  ·  {1} waiting", read.total(), waiting)
                + (security > 0 ? "  ·  " + t("{0} security", security) : ""));
        if (!read.status().usable()) {
            // Naming what is there, rather than leaving somebody to wonder whether Kubo is confused or their
            // server unusual.
            nameTheManager();
        }
        if (!showChosen) {
            show = waiting > 0 ? Show.WAITING : Show.ALL;
        }

        notesBox.getChildren().clear();
        for (String note : read.notes()) {
            Label line = KuboCard.line("·  " + lower(note));
            line.setStyle("-fx-text-fill: #b8a070;");
            notesBox.getChildren().add(line);
        }
        setShown(notesBox, !read.notes().isEmpty());
        refreshList();
    }

    /** A count was clicked: show what it counts, or let go of it when it was already chosen. */
    private void choose(Show which) {
        if (which == Show.ALL) {
            // Everything, and the map closed back to its branches.
            tree.closeAll();
            role = null;
            section = null;
            show = Show.ALL;
        } else {
            show = show == which ? Show.ALL : which;
        }
        showChosen = true;
        refreshList();
    }

    /**
     * The list on the right: the branch opened on the map, or everything, narrowed by the count chosen and by
     * whatever is typed.
     */
    private void refreshList() {
        List<PackageEntry> source = new ArrayList<>();
        String title;
        String note;
        if (role == null) {
            source.addAll(inventory.packages());
            title = t("everything installed");
            note = t("open a branch on the map to see what is in it");
        } else if (section == null) {
            inventory.packages().stream().filter(entry -> entry.role() == role).forEach(source::add);
            title = role.title();
            note = role.note();
        } else {
            inventory.packages().stream()
                    .filter(entry -> entry.role() == role && entry.family().equals(section))
                    .forEach(source::add);
            title = role.title() + " · " + section;
            note = t("the {0} section of {1}", section, role.title());
        }
        switch (show) {
            case WAITING -> {
                source.removeIf(entry -> !entry.upgradable());
                title = role == null ? t("waiting for an update") : title + " · " + t("waiting");
            }
            case SECURITY -> {
                source.removeIf(entry -> !entry.security());
                title = role == null ? t("security fixes") : title + " · " + t("security");
                note = t("each has a fix for a known hole waiting");
            }
            case UNNEEDED -> {
                source.removeIf(entry -> !entry.autoRemovable());
                title = role == null ? t("no longer needed") : title + " · " + t("unneeded");
                note = t("came in as dependencies, and nothing needs them now");
            }
            case ALL -> { }
        }
        if (askedForOnly.isSelected()) {
            source.removeIf(entry -> !entry.manual());
        }
        source.sort(java.util.Comparator.comparing(PackageEntry::security).reversed()
                .thenComparing(java.util.Comparator.comparing(PackageEntry::upgradable).reversed())
                .thenComparing(java.util.Comparator.comparing(PackageEntry::manual).reversed())
                .thenComparing(java.util.Comparator.comparingLong(PackageEntry::installedKb).reversed())
                .thenComparing(PackageEntry::name));
        String filter = findField.getText() == null ? "" : findField.getText().strip().toLowerCase(Locale.ROOT);
        List<PackageEntry> matching = filter.isEmpty() ? source
                : source.stream().filter(entry -> entry.name().toLowerCase(Locale.ROOT).contains(filter)).toList();
        PackageEntry chosen = list.getSelectionModel().getSelectedItem();
        shown.setAll(matching);
        if (chosen != null && matching.contains(chosen)) {
            list.getSelectionModel().select(chosen);
        }
        listTile.setTitle(title);
        listTile.setTag(String.valueOf(matching.size()));
        listNote.setText(note);
        securityStat.setLit(show == Show.SECURITY);
        waitingStat.setLit(show == Show.WAITING);
        unneededStat.setLit(show == Show.UNNEEDED);
        installedStat.setLit(show == Show.ALL && role == null);
    }

    /** The package picked in the list: what it is, and what can be done to it. */
    private void drawPackage(PackageEntry entry) {
        packageBox.getChildren().clear();
        if (entry == null) {
            packageTile.setTag("");
            packageBox.getChildren().add(muted(t("pick a package in the list, or on the map")));
            return;
        }
        Color colour = colour(entry);
        Region square = new Region();
        square.setMinSize(10, 10);
        square.setMaxSize(10, 10);
        square.setStyle("-fx-background-color: " + KuboCard.hex(colour) + ";");
        Label name = new Label(entry.name());
        name.getStyleClass().add("kpanel-name");
        name.setMnemonicParsing(false);
        name.setMinWidth(0);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        Label state = new Label("●  " + (entry.security() ? t("security fix") : entry.upgradable() ? t("update waiting")
                : entry.autoRemovable() ? com.kubo.i18n.Words.context("package state", "no longer needed") : t("up to date")));
        state.getStyleClass().add("home-muted");
        state.setStyle("-fx-text-fill: " + KuboCard.hex(colour) + ";");
        state.setMinWidth(Region.USE_PREF_SIZE);
        HBox head = new HBox(10, square, name, gap, state);
        head.setAlignment(Pos.CENTER_LEFT);
        packageBox.getChildren().add(head);

        packageBox.getChildren().add(fact(t("version"), entry.version(), null));
        if (entry.upgradable()) {
            packageBox.getChildren().add(fact(com.kubo.i18n.Words.context("package version", "new"), entry.candidate() + (entry.security() ? "  ·  " + t("a security fix")
                    : ""), colour));
        }
        packageBox.getChildren().add(fact(t("size"), bytes(entry.installedBytes()), null));
        packageBox.getChildren().add(fact(t("for"), entry.role().title() + "  ·  " + entry.family(), null));
        packageBox.getChildren().add(fact(t("came"), entry.manual() ? t("asked for by somebody") : t("as a dependency"),
                null));
        if (entry.essential()) {
            packageBox.getChildren().add(fact(t("kept"), t("essential: the system does not run without it"), AMBER));
        }
        Region rule = new Region();
        rule.getStyleClass().add("fetch-rule");
        rule.setMinHeight(1);
        rule.setMaxHeight(1);
        Button what = action(t("what is it"), event -> showSheet(entry.name()));
        what.getStyleClass().add("apps-lit");
        HBox actions = new HBox(18, what);
        actions.setAlignment(Pos.CENTER_LEFT);
        if (entry.essential()) {
            actions.getChildren().add(KuboCard.locked(t("kept"), t("essential: removing it would break the server")));
        } else {
            Button remove = action(t("remove"), event -> propose(entry.name(), false));
            remove.getStyleClass().add("port-danger");
            actions.getChildren().add(remove);
        }
        packageBox.getChildren().addAll(rule, actions);
    }

    private static HBox fact(String key, String value, Color colour) {
        Label name = new Label(key);
        name.getStyleClass().add("fetch-key");
        name.setMinWidth(66);
        Label text = new Label(value);
        text.getStyleClass().add("fetch-value");
        text.setWrapText(true);
        text.setMinWidth(0);
        text.setMnemonicParsing(false);
        if (colour != null) {
            text.setStyle("-fx-text-fill: " + KuboCard.hex(colour) + ";");
        }
        HBox.setHgrow(text, Priority.ALWAYS);
        HBox row = new HBox(10, name, text);
        row.setAlignment(Pos.TOP_LEFT);
        return row;
    }

    // Actions

    /**
     * Opens the card for one apt job: what it will do, then what it is doing.
     *
     * @param go      the button's words, or null to start the moment it opens
     * @param confirm the word to type before the button works, or null
     * @param work    the streaming call on the service
     */
    private void showWork(Glyph.Kind icon, Color accent, String title, String subtitle, String listName,
                          String listMore, Node before, String go, String confirm,
                          Function<Consumer<String>, CommandEntry> work) {
        if (apt == null) {
            return;
        }
        if (running != null) {
            // Apt takes one lock for the whole machine. A second job started while the first runs does not fail,
            // it waits, silently, for as long as the first takes.
            report(t("apt is already {0}: wait for it, two at once only queue behind each other", running), true);
            return;
        }
        showOverlay(new AptWorkCard(icon, accent, title, subtitle, listName, listMore, before, go, confirm,
                (onLine, done) -> runWithRoot(() -> {
                    running = title;
                    sayWorking();
                    worker.execute(() -> {
                        CommandEntry result = work.apply(onLine);
                        Platform.runLater(() -> {
                            running = null;
                            sayWorking();
                            String trouble = result.success() ? null
                                    : firstLine(result.error().isBlank() ? result.output() : result.error());
                            done.accept(trouble);
                            if (trouble == null) {
                                report(t("{0}: done", title), false);
                            } else {
                                report(trouble, true);
                            }
                            refresh();
                        });
                    });
                }), this::hideOverlay));
    }

    /** Says beside the actions what apt is doing, so closing a card does not lose the thread. */
    private void sayWorking() {
        boolean busy = running != null || reading;
        aptPulse.setText(running != null ? t("apt is busy: {0}", running) : t("reading"));
        aptPulse.setRunning(busy);
        setShown(aptPulse, busy);
    }

    /** A package by name: what apt would do to install it comes first. */
    private void showInstall() {
        KuboCard card = new KuboCard(Glyph.Kind.PACKAGE, KuboCard.CYAN, t("install a package"),
                t("apt says what it would do before anything happens"), this::hideOverlay);
        card.setPrefWidth(520);
        KuboCard.Field name = KuboCard.Field.text(null, "htop", "");
        card.section(t("its name"), t("the name apt knows it by. the next step shows what comes with it, and nothing is "
                + "installed until you say so there."), name);
        Runnable go = () -> {
            String typed = name.text().strip();
            java.util.Optional<String> problem = AptCommands.nameProblem(typed);
            if (typed.isEmpty() || problem.isPresent()) {
                name.say(typed.isEmpty() ? t("a name first") : lower(problem.get()), false);
                return;
            }
            propose(typed, true);
        };
        card.primary(t("see what it does"), go);
        if (name.input() instanceof TextField field) {
            field.setOnAction(event -> go.run());
        }
        showOverlay(card);
        Platform.runLater(() -> name.input().requestFocus());
    }

    /**
     * Where apt fetches from, and the keys it checks signatures against. Both in one go: they are the same subject
     * from two ends, and an expired key only means something next to the repository it belongs to.
     */
    private void showSources() {
        if (apt == null) {
            return;
        }
        runWithRoot(() -> {
            waiting(Glyph.Kind.GLOBE, KuboCard.VIOLET, t("where the software comes from"),
                    t("reading the sources and the keys they are signed with"));
            worker.execute(() -> {
                List<com.kubo.model.packages.AptSource> sources = apt.sources();
                List<com.kubo.model.packages.SigningKey> keys = apt.keys();
                long cache = apt.cacheBytes();
                Platform.runLater(() -> showOverlay(new SourcesCard(sources, keys, java.time.LocalDate.now(), cache,
                        sourcesHands(), this::hideOverlay)));
            });
        });
    }

    private SourcesCard.Hands sourcesHands() {
        return new SourcesCard.Hands() {
            @Override
            public void switchSource(com.kubo.model.packages.AptSource source, boolean enable,
                                     Consumer<String> done) {
                runWithRoot(() -> worker.execute(() -> {
                    CommandEntry result = apt.switchSource(source.file(), source.line(), enable);
                    Platform.runLater(() -> done.accept(result.success() ? null
                            : firstLine(result.error().isBlank() ? result.output() : result.error())));
                }));
            }

            @Override
            public void addSource(String name, String uri, String suite, String components, String signedBy,
                                  Consumer<String> done) {
                // Checked here first so a typo answers straight away rather than after a round trip.
                try {
                    AptCommands.addSource(name);
                    AptCommands.sourceLine(uri, suite, components, signedBy);
                } catch (IllegalArgumentException wrong) {
                    done.accept(lower(wrong.getMessage()));
                    return;
                }
                runWithRoot(() -> worker.execute(() -> {
                    CommandEntry result = apt.addSource(name, uri, suite, components, signedBy);
                    Platform.runLater(() -> {
                        done.accept(result.success() ? null
                                : firstLine(result.error().isBlank() ? result.output() : result.error()));
                        if (result.success()) {
                            refresh();
                        }
                    });
                }));
            }
        };
    }

    /** Only for the previews: the sources and keys as they were read. */
    void showSourcesForPreview(List<com.kubo.model.packages.AptSource> sources,
                               List<com.kubo.model.packages.SigningKey> keys, java.time.LocalDate today) {
        showOverlay(new SourcesCard(sources, keys, today, 412_000_000L, (source, enable, done) -> { }, () -> { }));
    }

    /** Which services are running on libraries that have been replaced, and a button each. */
    private void showRestartNeeds() {
        if (apt == null) {
            return;
        }
        runWithRoot(() -> {
            waiting(Glyph.Kind.RESTART, KuboCard.AMBER, t("what needs a restart"),
                    t("asking which services still run on old libraries"));
            worker.execute(() -> {
                com.kubo.model.packages.RestartNeeds needs = apt.restartNeeds();
                Platform.runLater(() -> showOverlay(new RestartCard(needs, new RestartCard.Hands() {
                    @Override
                    public void restart(String unit, Consumer<String> done) {
                        if (services == null) {
                            done.accept(t("this screen was opened without a way to restart services"));
                            return;
                        }
                        worker.execute(() -> {
                            CommandEntry result = services.run(com.kubo.model.services.Action.RESTART, unit);
                            Platform.runLater(() -> done.accept(result.success() ? null
                                    : firstLine(result.error().isBlank() ? result.output() : result.error())));
                        });
                    }

                    @Override
                    public void reboot(Consumer<String> done) {
                        worker.execute(() -> {
                            CommandEntry result = apt.reboot();
                            // A reboot cuts the connection while it answers, so a command that did not come back
                            // is the expected outcome rather than a failure worth reporting.
                            Platform.runLater(() -> done.accept(result.success() || !result.ran() ? null
                                    : firstLine(result.error().isBlank() ? result.output() : result.error())));
                        });
                    }
                }, this::hideOverlay)));
            });
        });
    }

    /**
     * Asks which manager this machine has and says so on the map's edge. Only when there is no apt: it is a cheap
     * command, but there is no reason to send it to a machine whose answer is already on the screen.
     */
    private void nameTheManager() {
        if (apt == null) {
            return;
        }
        worker.execute(() -> {
            com.kubo.model.tools.PackageManager manager = apt.manager();
            Platform.runLater(() -> {
                if (manager == com.kubo.model.tools.PackageManager.NONE) {
                    report(t("kubo found no package manager it knows on this machine"), true);
                    return;
                }
                mapTile.setTag(t("this server uses {0}  ·  {1}  ·  kubo reads apt only",
                        manager.name().toLowerCase(Locale.ROOT), manager.family().toLowerCase(Locale.ROOT)));
                report(t("kubo reads apt in full, and knows {0} well enough to install tools with it, not to list its packages",
                        manager.name().toLowerCase(Locale.ROOT)), false);
            });
        });
    }

    /** What apt said it would do: the warning first when there is one, then what goes and what comes. */
    private static Node planBody(com.kubo.model.packages.PackagePlan plan) {
        VBox body = new VBox(12);
        if (!plan.warning().isEmpty()) {
            Label warning = KuboCard.line(lower(plan.warning()));
            warning.setStyle("-fx-text-fill: #ff8095;");
            HBox head = new HBox(8, Glyph.of(Glyph.Kind.SHIELD, 14, KuboCard.RED), new Label(t("this cannot be put "
                    + "back")) {{ getStyleClass().add("ktile-title"); }});
            head.setAlignment(Pos.CENTER_LEFT);
            VBox box = new VBox(6, head, warning);
            box.getStyleClass().add("kdanger");
            body.getChildren().add(box);
        }
        if (!plan.cost().isEmpty()) {
            FlowPane costs = new FlowPane(8, 8);
            for (String part : plan.cost().split("  ·  ")) {
                int space = part.indexOf(' ', part.indexOf(' ') + 1);
                costs.getChildren().add(space > 0 ? KuboCard.fact(part.substring(space + 1), part.substring(0, space))
                        : KuboCard.fact("", part));
            }
            body.getChildren().add(costs);
        }
        names(body, t("going"), plan.removing(), KuboCard.RED);
        names(body, t("arriving"), plan.installing(), KuboCard.GREEN);
        names(body, t("to a newer version"), plan.upgrading(), KuboCard.CYAN);
        if (plan.removing().isEmpty() && plan.installing().isEmpty() && plan.upgrading().isEmpty()) {
            body.getChildren().add(KuboCard.line(t("apt did not name anything it would change")));
        }
        return body;
    }

    private static void names(VBox into, String heading, List<String> names, Color colour) {
        if (names.isEmpty()) {
            return;
        }
        FlowPane pane = new FlowPane(6, 6);
        for (String name : names) {
            pane.getChildren().add(KuboCard.pill(name, colour));
        }
        Label title = new Label(heading + "  " + names.size());
        title.getStyleClass().add("ktile-line");
        title.setStyle("-fx-text-fill: " + KuboCard.hex(colour) + ";");
        into.getChildren().add(new VBox(6, title, pane));
    }

    /** What a package is, read into a card. Needs no root: describing a package reads the index. */
    private void showSheet(String name) {
        if (apt == null) {
            return;
        }
        waiting(Glyph.Kind.PACKAGE, KuboCard.CYAN, name, t("reading what apt says of it"));
        worker.execute(() -> {
            com.kubo.model.packages.PackageSheet sheet =
                    com.kubo.model.packages.PackageSheet.parse(apt.describe(name).output());
            Platform.runLater(() -> {
                if (sheet.isEmpty()) {
                    hideOverlay();
                    report(t("apt knows nothing about {0}", name), true);
                    return;
                }
                showOverlay(new PackageSheetCard(sheet, sheetHands(), this::hideOverlay));
            });
        });
    }

    private PackageSheetCard.Hands sheetHands() {
        return new PackageSheetCard.Hands() {
            @Override
            public void open(String name, Consumer<com.kubo.model.packages.PackageSheet> done) {
                worker.execute(() -> {
                    com.kubo.model.packages.PackageSheet read =
                            com.kubo.model.packages.PackageSheet.parse(apt.describe(name).output());
                    Platform.runLater(() -> done.accept(read));
                });
            }

            @Override
            public void browse(String url) {
                // On this computer. The server has no browser, and the address came out of the package index.
                try {
                    com.kubo.platform.Host.openLink(url);
                } catch (RuntimeException | java.io.IOException e) {
                    report(t("could not open that link: {0}", e.getMessage()), true);
                }
            }
        };
    }

    /** Every waiting version, listed before it happens and named again by apt as it goes. */
    private void showUpgrade(boolean full) {
        List<PackageEntry> waiting = inventory.waiting();
        showWork(Glyph.Kind.DOWNLOAD, full ? KuboCard.AMBER : KuboCard.CYAN,
                full ? t("full upgrade") : t("upgrade everything"), AptWorkCard.waitingHeadline(waiting),
                t("what moves"), full ? t("every waiting version, and apt may add or remove packages to satisfy new "
                        + "dependencies.") : t("every waiting version is installed. nothing is added and nothing is "
                        + "removed."), AptWorkCard.waitingList(waiting),
                waiting.isEmpty() ? t("read the index first") : full ? t("full upgrade") : t("upgrade {0}", waiting.size()),
                full ? t("full") : null,
                onLine -> full ? apt.fullUpgrade(onLine) : apt.upgrade(onLine));
    }

    /**
     * Removing what nothing depends on any more, with the list of what that is shown first. The list comes from
     * the reading the screen already has, so opening the card costs no command; apt names each one again as it
     * goes, which settles any disagreement.
     */
    private void showAutoremove() {
        List<PackageEntry> orphans = inventory.packages().stream().filter(PackageEntry::autoRemovable).toList();
        if (orphans.isEmpty()) {
            KuboCard card = new KuboCard(Glyph.Kind.TRASH, KuboCard.VIOLET, t("remove what is no longer needed"),
                    t("nothing came in as a dependency that nothing needs now"), this::hideOverlay);
            card.setPrefWidth(500);
            card.say(KuboCard.Tone.DONE, t("nothing to remove"));
            showOverlay(card);
            return;
        }
        VBox rows = new VBox(2);
        for (PackageEntry entry : orphans) {
            Label name = KuboCard.mono(entry.name());
            name.setPrefWidth(260);
            HBox row = new HBox(10, Glyph.of(Glyph.Kind.TRASH, 12, KuboCard.VIOLET), name,
                    KuboCard.line(entry.version()), new Region(), KuboCard.line(bytes(entry.installedBytes())));
            HBox.setHgrow(row.getChildren().get(3), Priority.ALWAYS);
            row.setAlignment(Pos.CENTER_LEFT);
            row.getStyleClass().add("krow");
            row.setStyle("-fx-padding: 3 6 3 6;");
            rows.getChildren().add(row);
        }
        long freed = orphans.stream().mapToLong(PackageEntry::installedBytes).sum();
        showWork(Glyph.Kind.TRASH, KuboCard.VIOLET, t("remove what is no longer needed"),
                (orphans.size() == 1 ? t("1 package") : t("{0} packages", orphans.size()))
                        + "  ·  " + t("{0} back on disk", bytes(freed)), t("what goes"), t("each came in as a dependency of something, and nothing "
                        + "depends on it any more."), rows, t("remove {0}", orphans.size()), t("remove"),
                onLine -> apt.autoremove(onLine));
    }

    /** Reading the index, watched: it downloads from every source and is where a broken one shows itself. */
    private void showIndex() {
        showWork(Glyph.Kind.DOWNLOAD, KuboCard.CYAN, t("read the index"),
                t("apt asks every source what it has now  ·  nothing installed changes"), null, null, null, null, null,
                onLine -> apt.updateIndex(onLine));
    }

    /**
     * Only for the previews: the upgrade card, either as it opens or partway through.
     *
     * @param printed what apt has said so far, or null for the card before anything was confirmed
     */
    void showUpgradeForPreview(List<PackageEntry> waiting, boolean full, List<String> printed) {
        AptWorkCard card = new AptWorkCard(Glyph.Kind.DOWNLOAD, full ? KuboCard.AMBER : KuboCard.CYAN,
                full ? t("full upgrade") : t("upgrade everything"), AptWorkCard.waitingHeadline(waiting), t("what moves"),
                t("every waiting version is installed. nothing is added and nothing is removed."),
                AptWorkCard.waitingList(waiting), t("upgrade {0}", waiting.size()), full ? t("full") : null,
                (onLine, done) -> { }, () -> { });
        if (printed != null) {
            card.showForPreview(printed, false, false);
        }
        showOverlay(card);
    }

    /** Only for the previews: what needs restarting, with one already done. */
    void showRestartForPreview(com.kubo.model.packages.RestartNeeds needs, String restarted) {
        RestartCard card = new RestartCard(needs, (unit, done) -> { }, () -> { });
        if (restarted != null) {
            card.markForPreview(restarted);
        }
        showOverlay(card);
    }

    /** Only for the previews: one package's sheet. */
    void showSheetForPreview(com.kubo.model.packages.PackageSheet sheet) {
        showOverlay(new PackageSheetCard(sheet, new PackageSheetCard.Hands() {
            @Override
            public void open(String name, Consumer<com.kubo.model.packages.PackageSheet> done) {
            }

            @Override
            public void browse(String url) {
            }
        }, () -> { }));
    }

    /** Only for the previews: reading the index, partway through. */
    void showIndexForPreview(List<String> printed, boolean finished, boolean worked) {
        AptWorkCard card = new AptWorkCard(Glyph.Kind.DOWNLOAD, KuboCard.CYAN, t("read the index"),
                t("apt asks every source what it has now  ·  nothing installed changes"), null, null, null,
                "never", null, (onLine, done) -> { }, () -> { });
        card.showForPreview(printed, finished, worked);
        showOverlay(card);
    }

    /** Only for the previews: the install card, as it opens. */
    void showInstallForPreview() {
        showInstall();
    }

    /** Only for the previews: a package picked in the list. */
    void pickForPreview(String name) {
        inventory.packages().stream().filter(entry -> entry.name().equals(name)).findFirst().ifPresent(entry -> {
            list.getSelectionModel().select(entry);
            drawPackage(entry);
        });
    }

    /** Only for the previews: a count clicked. */
    void chooseForPreview(String which) {
        choose(Show.valueOf(which));
    }

    /** Asks apt what a change would do, then shows that answer before letting it happen. */
    private void propose(String name, boolean installing) {
        if (apt == null) {
            return;
        }
        java.util.Optional<String> problem = AptCommands.nameProblem(name);
        if (problem.isPresent()) {
            report(lower(problem.get()), true);
            return;
        }
        String clean = name.strip().toLowerCase(Locale.ROOT);
        waiting(installing ? Glyph.Kind.PACKAGE : Glyph.Kind.TRASH, installing ? KuboCard.CYAN : KuboCard.RED,
                (installing ? t("install {0}", clean) : t("remove {0}", clean)), t("asking apt what it would do"));
        worker.execute(() -> {
            com.kubo.model.packages.PackagePlan plan =
                    installing ? apt.planInstall(clean) : apt.planRemove(clean);
            Platform.runLater(() -> {
                if (plan.refused()) {
                    hideOverlay();
                    report(lower(plan.problem()), true);
                    return;
                }
                hideOverlay();
                showWork(installing ? Glyph.Kind.PACKAGE : Glyph.Kind.TRASH,
                        installing ? KuboCard.CYAN : KuboCard.RED, (installing ? t("install {0}", clean) : t("remove {0}", clean)),
                        plan.summary().isBlank() ? t("apt did not say what it would do") : lower(plan.summary()),
                        t("what changes"), t("apt was asked to pretend first: this is its answer, and nothing has "
                                + "changed yet."), planBody(plan), (installing ? t("install {0}", clean) : t("remove {0}", clean)),
                        !installing || !plan.breaking().isEmpty() ? clean : null,
                        onLine -> installing ? apt.install(clean, onLine) : apt.remove(clean, onLine));
            });
        });
    }

    /** A short job with nothing to read first: a card with a pulse while it runs, then a line beside the actions. */
    private void run(String label, String what, java.util.function.Supplier<CommandEntry> work) {
        if (apt == null) {
            return;
        }
        runWithRoot(() -> {
            waiting(Glyph.Kind.PACKAGE, KuboCard.CYAN, label, what);
            worker.execute(() -> {
                CommandEntry result = work.get();
                Platform.runLater(() -> {
                    hideOverlay();
                    if (result.success()) {
                        report(t("{0}: done", label), false);
                    } else {
                        report(firstLine(result.error().isBlank() ? result.output() : result.error()), true);
                    }
                    refresh();
                });
            });
        });
    }

    private void report(String text, boolean bad) {
        message.getStyleClass().setAll("label", bad ? "kstatus-problem" : "kstatus-done");
        message.setText(text);
        setShown(message, text != null && !text.isEmpty());
    }

    private static String firstLine(String text) {
        return text == null ? t("failed") : lower(text.strip().lines().findFirst().orElse(t("failed")));
    }

    // Root

    private void runWithRoot(Runnable action) {
        if (apt != null && apt.needsPassword() && root != null) {
            showOverlay(new SudoPrompt(root.privilege(),
                    (command, done) -> worker.execute(() -> {
                        CommandEntry entry = apt.verify(command);
                        Platform.runLater(() -> done.accept(entry.success()));
                    }),
                    () -> {
                        root.refresh();
                        hideOverlay();
                        action.run();
                    },
                    this::hideOverlay));
        } else {
            action.run();
        }
    }

    /**
     * A card the moment something is asked of apt, saying what, with a pulse, until its answer replaces it: a click
     * is seen at once, and a second one has nothing to land on.
     */
    private void waiting(Glyph.Kind icon, Color accent, String title, String what) {
        KuboCard card = new KuboCard(icon, accent, title, "apt", this::hideOverlay);
        card.setPrefWidth(480);
        card.say(KuboCard.Tone.WORKING, what);
        showOverlay(card);
    }

    private void showOverlay(Region card) {
        hideOverlay();
        Region scrim = new Region();
        scrim.getStyleClass().add("picker-scrim");
        scrim.setOnMouseClicked(event -> {
            // A click beside a card that is only waiting closes nothing: the answer is on its way.
        });
        overlay = new StackPane(scrim, card);
        overlay.setMinSize(0, 0);
        overlay.setPadding(new Insets(24));
        getChildren().add(overlay);
    }

    private void hideOverlay() {
        if (overlay != null) {
            getChildren().remove(overlay);
            overlay = null;
        }
    }

    // Building

    private FlowPane buildActions() {
        Button install = action(t("install"), event -> showInstall());
        Button index = action(t("read the index"), event -> showIndex());
        Button full = action(t("full upgrade"), event -> showUpgrade(true));
        Button autoremove = action(t("remove unneeded"), event -> showAutoremove());
        Button clean = action(t("clean the cache"), event -> run(t("clean the cache"), t("emptying the packages apt "
                + "downloaded"), apt == null ? null : apt::clean));
        Button sources = action(t("sources & keys"), event -> showSources());
        Button reread = action(t("re-read"), event -> refresh());
        Button legend = action("?", event -> showOverlay(new PackagesHelp(this::hideOverlay)));
        legend.setTooltip(new javafx.scene.control.Tooltip(t("what the colours, the rings and the arcs mean")));

        aptPulse.setRunning(false);
        setShown(aptPulse, false);
        findField.getStyleClass().add("kfind");
        findField.setPromptText(t("find a package"));
        findField.setPrefColumnCount(14);
        findField.setMinWidth(130);
        findField.textProperty().addListener((observable, before, value) -> refreshList());
        tally.getStyleClass().add("home-muted");
        tally.setMinWidth(Region.USE_PREF_SIZE);
        FlowPane row = new FlowPane(18, 8, reread, install, upgradeButton, full, index, autoremove, clean, sources, legend,
                aptPulse, findField, tally);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().addAll("home-nav", "redis-actions");
        return row;
    }

    private VBox buildMap() {
        restartSlot.setAlignment(Pos.CENTER_LEFT);
        HBox stats = new HBox(10, securityStat, waitingStat, unneededStat, installedStat, diskStat, restartSlot);
        stats.setAlignment(Pos.CENTER_LEFT);
        securityStat.setTip(t("waiting updates that fix a known hole: click to list them"));
        waitingStat.setTip(t("every package with a newer version waiting: click to list them"));
        unneededStat.setTip(t("came in as dependencies, and nothing needs them now: click to list them"));
        installedStat.setTip(t("everything, with the map closed back to its branches"));

        message.setWrapText(true);
        message.setMinHeight(Region.USE_PREF_SIZE);
        setShown(message, false);
        setShown(notesBox, false);

        Button zoomOut = action("−", event -> tree.zoomOut());
        Button fit = action(t("fit"), event -> tree.fit());
        Button zoomIn = action("+", event -> tree.zoomIn());
        HBox camera = new HBox(12, zoomOut, fit, zoomIn);
        camera.setAlignment(Pos.CENTER);
        camera.getStyleClass().add("map-camera");
        camera.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        StackPane.setAlignment(camera, Pos.BOTTOM_RIGHT);
        StackPane.setMargin(camera, new Insets(0, 10, 6, 0));
        StackPane map = new StackPane(tree, journal, camera);
        map.setMinHeight(260);
        VBox.setVgrow(map, Priority.ALWAYS);
        return new VBox(14, stats, message, notesBox, map);
    }

    private VBox buildList() {
        listNote.getStyleClass().add("home-muted");
        listNote.setWrapText(true);
        listNote.setMinHeight(Region.USE_PREF_SIZE);
        askedForOnly.getStyleClass().add("kfilter");
        askedForOnly.setMinWidth(Region.USE_PREF_SIZE);
        askedForOnly.setFocusTraversable(false);
        askedForOnly.setTooltip(new javafx.scene.control.Tooltip(t("hides, here and on the map, what only came in as "
                + "a dependency")));
        askedForOnly.setOnAction(event -> {
            tree.setAskedForOnly(askedForOnly.isSelected());
            refreshList();
        });
        list.setItems(shown);
        list.getStyleClass().add("redis-list");
        list.setFixedCellSize(34);
        list.setPlaceholder(muted(t("nothing here")));
        list.setCellFactory(view -> new PackageCell());
        list.getSelectionModel().selectedItemProperty().addListener((observable, before, chosen) -> {
            tree.reveal(chosen);
            drawPackage(chosen);
        });
        list.setMinHeight(160);
        VBox.setVgrow(list, Priority.ALWAYS);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox head = new HBox(10, listNote, gap, askedForOnly);
        HBox.setHgrow(listNote, Priority.SOMETIMES);
        head.setAlignment(Pos.CENTER_LEFT);
        return new VBox(10, head, list);
    }

    /** One package: its colour, its name, its versions, and what it weighs. */
    private static final class PackageCell extends ListCell<PackageEntry> {

        private final Circle dot = new Circle(3.5);
        private final Label name = label("", "redis-row-name");
        private final Label note = label("", "redis-row-ttl");
        private final Label size = label("", "redis-row-ttl");
        private final VBox lines = new VBox(1, name, note);
        private final HBox row = new HBox(9, dot, lines, size);

        PackageCell() {
            getStyleClass().add("redis-row");
            row.setAlignment(Pos.CENTER_LEFT);
            lines.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(lines, Priority.ALWAYS);
            name.setMnemonicParsing(false);
        }

        @Override
        protected void updateItem(PackageEntry entry, boolean empty) {
            super.updateItem(entry, empty);
            if (empty || entry == null) {
                setGraphic(null);
                setText(null);
                return;
            }
            Color colour = colour(entry);
            dot.setFill(colour);
            name.setText(entry.name());
            note.setText(entry.upgradable()
                    ? entry.version() + "  →  " + entry.candidate() + (entry.security() ? "   " + t("security") : "")
                    : entry.autoRemovable() ? entry.version() + "   " + com.kubo.i18n.Words.context("package state", "no longer needed")
                    : entry.version() + (entry.essential() ? "   " + t("essential") : ""));
            note.setStyle("-fx-text-fill: " + KuboCard.hex(colour) + ";");
            size.setText(bytes(entry.installedBytes()));
            setGraphic(row);
        }
    }

    private static Color colour(PackageEntry entry) {
        return entry.security() ? ALERT : entry.upgradable() ? AMBER
                : entry.autoRemovable() || !entry.manual() ? PackagePalette.QUIET : LIVE;
    }

    // Small shared pieces

    private static Button action(String text, javafx.event.EventHandler<javafx.event.ActionEvent> handler) {
        Button button = new Button(text);
        button.getStyleClass().add("ghost-button");
        button.setFocusTraversable(false);
        button.setMinWidth(Region.USE_PREF_SIZE);
        button.setMnemonicParsing(false);
        button.setOnAction(handler);
        return button;
    }

    private static Label muted(String text) {
        Label label = label(text, "home-muted");
        label.setWrapText(true);
        return label;
    }

    private static void setShown(Node node, boolean shown) {
        node.setVisible(shown);
        node.setManaged(shown);
    }

    private static String bytes(long value) {
        if (value >= 1_073_741_824L) {
            return String.format(com.kubo.i18n.Words.french() ? Locale.FRANCE : Locale.ROOT, t("%.1f GB"), value / 1_073_741_824.0);
        }
        if (value >= 1_048_576L) {
            return String.format(com.kubo.i18n.Words.french() ? Locale.FRANCE : Locale.ROOT, t("%.0f MB"), value / 1_048_576.0);
        }
        return String.format(com.kubo.i18n.Words.french() ? Locale.FRANCE : Locale.ROOT, t("%.0f KB"), value / 1024.0);
    }

    private static String lower(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        // Lower the first letter only when the second is not a capital too: "SSH" and "PHP" stay as they are.
        if (text.length() > 1 && Character.isUpperCase(text.charAt(1))) {
            return text;
        }
        return Character.toLowerCase(text.charAt(0)) + text.substring(1);
    }

    private static Label label(String text, String styleClass) {
        Label label = new Label(text);
        label.getStyleClass().add(styleClass);
        return label;
    }

    // Previews reach in through these.

    PackageTree tree() {
        return tree;
    }

    void showForPreview(PackageInventory read) {
        apply(read);
    }

    void showLegendForPreview() {
        showOverlay(new PackagesHelp(this::hideOverlay));
    }
}
