package com.kubo.ui;

import com.kubo.model.tools.PackageManager;
import com.kubo.model.tools.Software;
import com.kubo.tools.SoftwareService;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * The small download page: software a server can have, what each one is for, and one click to add it.
 *
 * <p>Nothing on it is needed. Each tile says what it turns on and what installing it changes, the exact command is
 * under the pointer on its button, and once it is there the tile opens the screen it feeds. One install at a time,
 * with the package manager's own lines shown while it runs.
 */
public final class SoftwareCard extends KuboCard {

    private static final double TILE = 250;

    /** How any window reaches the session's screens: set by the server screen when a session opens. */
    private static Consumer<Software.Screen> screens = screen -> { };

    private final SoftwareService service;
    private final Executor worker;
    private final Consumer<Software.Screen> open;
    private final VBox installing = new VBox(8);
    private Set<Software> present = EnumSet.noneOf(Software.class);
    private PackageManager manager = PackageManager.NONE;
    private boolean filled;
    private Software running;
    private boolean canInstall;
    private String whyNot = "";

    /**
     * @param service null only in the previews
     * @param open    opens the screen a piece of software feeds; the card closes first
     */
    public SoftwareCard(SoftwareService service, Executor worker, Consumer<Software.Screen> open, Runnable onClose) {
        super(Glyph.Kind.DOWNLOAD, CYAN, "add to this server", "optional  ·  one click each", onClose);
        this.service = service;
        this.worker = worker;
        this.open = screen -> {
            if (onClose != null) {
                onClose.run();
            }
            open.accept(screen);
        };
        setPrefWidth(TILE * 3 + 20 * 2 + 60);
        setMaxWidth(TILE * 3 + 20 * 2 + 60);
        installing.setMinWidth(0);
        if (service != null) {
            canInstall = service.canInstall();
            whyNot = service.whyNot();
            // Root turned on while the card is open unlocks the buttons, without closing and opening it again.
            ChangeListener<Boolean> root = (observable, before, now) -> {
                canInstall = service.canInstall();
                whyNot = service.whyNot();
                draw();
            };
            sceneProperty().addListener((observable, before, scene) -> {
                if (scene == null) {
                    com.kubo.privilege.RootSession.elevatedProperty().removeListener(root);
                } else {
                    com.kubo.privilege.RootSession.elevatedProperty().addListener(root);
                }
            });
            read();
        }
    }

    /**
     * Opens the card over a screen: reads what the server has and offers the rest.
     *
     * @param show puts a card over the screen
     * @param hide takes it away
     */
    public static SoftwareCard open(com.kubo.connection.ssh.SshConnection connection,
                                    com.kubo.command.CommandService commands,
                                    com.kubo.privilege.RootSession root, Consumer<Region> show, Runnable hide,
                                    Consumer<Software.Screen> openScreen) {
        SoftwareService service = new SoftwareService(connection, commands, root);
        Executor worker = task -> {
            Thread thread = new Thread(task, "kubo-software");
            thread.setDaemon(true);
            thread.start();
        };
        SoftwareCard card = new SoftwareCard(service, worker, openScreen, hide);
        show.accept(card);
        return card;
    }

    /** Says how to open the session's screens, so a card opened from any window can open them. */
    public static void setScreens(Consumer<Software.Screen> opener) {
        screens = opener == null ? screen -> { } : opener;
    }

    /** Opens one of the session's screens. */
    public static void openScreen(Software.Screen screen) {
        screens.accept(screen);
    }

    /** Opens the card over a screen, with the session's own way of opening the screens it feeds. */
    public static SoftwareCard open(com.kubo.connection.ssh.SshConnection connection,
                                    com.kubo.command.CommandService commands,
                                    com.kubo.privilege.RootSession root, Consumer<Region> show, Runnable hide) {
        return open(connection, commands, root, show, hide, SoftwareCard::openScreen);
    }

    private void read() {
        say(Tone.WORKING, "looking at what this server already has");
        worker.execute(() -> {
            try {
                SoftwareService.Reading reading = service.read();
                Platform.runLater(() -> show(reading));
            } catch (RuntimeException failed) {
                Platform.runLater(() -> say(Tone.PROBLEM, "kubo could not read what this server has: "
                        + failed.getMessage()));
            }
        });
    }

    /** Fills the card once the server has answered. */
    public void show(SoftwareService.Reading reading) {
        present = reading.present().isEmpty() ? EnumSet.noneOf(Software.class) : EnumSet.copyOf(reading.present());
        manager = reading.manager();
        filled = true;
        say(Tone.NOTE, "");
        draw();
    }

    /** Only for the previews: root on or off, and one install under way. */
    public void showForPreview(SoftwareService.Reading reading, boolean root, Software busy,
                               java.util.List<String> printed) {
        canInstall = root;
        whyNot = root ? "" : "turn root on first: installing writes to the system";
        show(reading);
        if (busy != null) {
            running = busy;
            InstallReadout readout = new InstallReadout(busy.title(), manager.binary());
            installing.getChildren().setAll(readout);
            readout.showForPreview(printed, false, false);
            say(Tone.WORKING, "installing " + busy.title());
            draw();
        }
    }

    private void draw() {
        if (!filled) {
            return;
        }
        clearBody();
        int here = (int) java.util.Arrays.stream(Software.values()).filter(present::contains).count();
        setSubtitle(here + " of " + Software.values().length + " here  ·  " + (manager.known()
                ? manager.binary() + "  ·  " + manager.family().toLowerCase(Locale.ROOT)
                : "no package manager kubo knows"));
        if (!manager.known()) {
            add(locked("by hand only", "no package manager kubo knows how to drive was found: it can only say what "
                    + "is missing"));
        } else if (!canInstall) {
            add(locked("installing needs root", whyNot));
        }
        if (!installing.getChildren().isEmpty()) {
            add(installing);
        }
        for (Software.Group group : Software.Group.values()) {
            FlowPane tiles = new FlowPane(10, 10);
            tiles.setPrefWrapLength(TILE * 3 + 20);
            for (Software software : Software.of(group)) {
                tiles.getChildren().add(tile(software));
            }
            section(group.title(), group.why(), tiles);
        }
    }

    /** One piece of software: its sign, its name, what it is for, and what to do with it in the same place. */
    private VBox tile(Software software) {
        boolean here = present.contains(software);
        Color colour = colour(software.group());
        Label name = new Label(software.title());
        name.getStyleClass().add("ktile-title");
        name.setMinWidth(0);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox top = new HBox(10, Glyph.of(icon(software), 15, here ? GREEN : terminal(colour)), name, gap);
        top.setAlignment(Pos.CENTER_LEFT);
        if (here) {
            top.getChildren().add(pill("here", GREEN));
        }
        Label does = new Label(software.does());
        does.getStyleClass().add("ktile-line");
        does.setWrapText(true);
        does.setMinHeight(Region.USE_PREF_SIZE);
        VBox tile = new VBox(6, top, does);
        if (!software.caveat().isBlank() && !here) {
            Label caveat = new Label(software.caveat());
            caveat.getStyleClass().add("ktile-line");
            caveat.setStyle("-fx-text-fill: " + hex(AMBER) + ";");
            caveat.setWrapText(true);
            caveat.setMinHeight(Region.USE_PREF_SIZE);
            tile.getChildren().add(caveat);
        }
        Region push = new Region();
        VBox.setVgrow(push, Priority.ALWAYS);
        tile.getChildren().addAll(push, action(software, here));
        tile.getStyleClass().add("ktile");
        tile.setPadding(new Insets(10, 12, 10, 12));
        tile.setPrefWidth(TILE);
        tile.setMinWidth(TILE);
        tile.setMaxWidth(TILE);
        tile.setMinHeight(118);
        tile.setStyle("-fx-border-color: " + (here ? "#2c5a48" : "#262633") + ";");
        return tile;
    }

    /** The bottom of a tile: open it, install it, or why not. */
    private HBox action(Software software, boolean here) {
        HBox row = new HBox(8);
        row.setAlignment(Pos.CENTER_LEFT);
        if (here) {
            if (software.screen() != Software.Screen.NONE) {
                row.getChildren().add(small("open " + screenWord(software.screen()), () ->
                        open.accept(software.screen())));
            } else {
                row.getChildren().add(line("ready in the shell"));
            }
            return row;
        }
        String packages = software.packageFor(manager);
        if (!manager.known() || packages.isEmpty()) {
            row.getChildren().add(locked("not offered here", "kubo does not know which package carries "
                    + software.title() + " with " + (manager.known() ? manager.binary() : "this system")));
            return row;
        }
        if (!canInstall) {
            row.getChildren().add(locked("needs root", whyNot));
            return row;
        }
        Button install = small(running == software ? "installing…" : "install", () -> install(software));
        install.setDisable(running != null);
        Tooltip tip = new Tooltip(SoftwareService.command(software, manager));
        tip.setWrapText(true);
        tip.setMaxWidth(420);
        install.setTooltip(tip);
        row.getChildren().add(install);
        return row;
    }

    private void install(Software software) {
        if (running != null || service == null) {
            return;
        }
        running = software;
        InstallReadout readout = new InstallReadout(software.title(), manager.binary());
        installing.getChildren().setAll(readout);
        say(Tone.WORKING, "installing " + software.title());
        draw();
        readout.start();
        PackageManager using = manager;
        worker.execute(() -> {
            String trouble;
            try {
                var entry = service.install(software, using, printed -> Platform.runLater(() ->
                        readout.accept(printed)));
                trouble = entry.success() ? null : entry.ran() ? "the package manager said no (exit "
                        + entry.exitCode() + "): its last lines are above" : "the server did not answer";
            } catch (RuntimeException failed) {
                trouble = failed.getMessage();
            }
            String said = trouble;
            Platform.runLater(() -> {
                readout.finish(said == null);
                running = null;
                if (said == null) {
                    present.add(software);
                    say(Tone.DONE, software.title() + " is installed");
                } else {
                    say(Tone.PROBLEM, said);
                }
                draw();
            });
        });
    }

    private static String screenWord(Software.Screen screen) {
        return screen.name().toLowerCase(Locale.ROOT);
    }

    private static Color colour(Software.Group group) {
        return switch (group) {
            case KUBO -> CYAN;
            case SAFETY -> AMBER;
            case RUNTIMES -> VIOLET;
            case HANDY -> GREY;
        };
    }

    private static Glyph.Kind icon(Software software) {
        return switch (software) {
            case GIT -> Glyph.Kind.BRANCH;
            case GH -> Glyph.Kind.COMMIT;
            case DOCKER -> Glyph.Kind.BOX;
            case REDIS -> Glyph.Kind.KEY;
            case POSTGRES, MARIADB -> Glyph.Kind.BOX;
            case NGINX -> Glyph.Kind.GLOBE;
            case SUPERVISOR -> Glyph.Kind.PULSE;
            case UFW -> Glyph.Kind.SHIELD;
            case FAIL2BAN -> Glyph.Kind.LOCK;
            case NODE, TMUX -> Glyph.Kind.TERMINAL;
            case PIP -> Glyph.Kind.PACKAGE;
            case HTOP -> Glyph.Kind.EYE;
            case CURL -> Glyph.Kind.DOWNLOAD;
            case UNZIP -> Glyph.Kind.FOLDER;
            case RSYNC -> Glyph.Kind.ARROWS;
        };
    }
}
