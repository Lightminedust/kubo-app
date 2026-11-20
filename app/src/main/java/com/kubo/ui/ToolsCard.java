package com.kubo.ui;

import com.kubo.model.tools.PackageManager;
import com.kubo.model.tools.Tool;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The tools Kubo can use if the server has them, and the offer to install one.
 *
 * <p>The only place in Kubo that adds anything to a server, so every line says the same three things in the
 * same three places: the tool, what it unlocks, and whether it is there. The command that would run is one
 * click away, in full, because nobody should have to trust a button that writes to /usr without reading it.
 * An install turns its line into a readout of what the package manager prints; nothing else on the card moves.
 */
public final class ToolsCard extends KuboCard {

    /** What the card asks the screen to do. */
    public interface Hands {
        /** Installs one tool and reports with null when it worked, or the reason it did not. */
        void install(Tool tool, java.util.function.Consumer<String> done);

        /**
         * Installs one tool, handing every line the package manager prints to {@code onLine} as it arrives. The
         * default falls back to {@link #install}, so a screen with no way to watch still works.
         */
        default void install(Tool tool, java.util.function.Consumer<String> onLine,
                             java.util.function.Consumer<String> done) {
            install(tool, done);
        }
    }

    private final Hands hands;
    private final boolean canInstall;
    private final String cannotInstallBecause;
    private final Set<Tool> showingCommand = java.util.EnumSet.noneOf(Tool.class);
    private final Map<Tool, InstallReadout> readouts = new EnumMap<>(Tool.class);
    private Set<Tool> present = Set.of();
    private PackageManager manager = PackageManager.NONE;
    private boolean filled;
    private Tool installing;

    /**
     * @param canInstall           false when root is off, which is what installing needs whoever is connected
     * @param cannotInstallBecause said in place of the install buttons when it cannot
     */
    public ToolsCard(Hands hands, boolean canInstall, String cannotInstallBecause, Runnable onClose) {
        super(Glyph.Kind.WRENCH, VIOLET, "tools kubo can use", "looking at what this server already has", onClose);
        this.hands = hands;
        this.canInstall = canInstall;
        this.cannotInstallBecause = cannotInstallBecause;
        setPrefWidth(700);
        say(Tone.WORKING, "reading which tools are here");
    }

    /** Fills the card once the server has answered. */
    public void show(Set<Tool> present, PackageManager manager) {
        this.present = Set.copyOf(present);
        this.manager = manager;
        this.filled = true;
        say(Tone.NOTE, "");
        draw();
    }

    /** Only for the previews: opens one line's command, the way its button does. */
    public void showCommandForPreview(Tool tool) {
        showingCommand.add(tool);
        draw();
    }

    /** Only for the previews: an install readout in one line, filled with what a server printed. */
    public void showInstallingForPreview(Tool tool, java.util.List<String> printed) {
        showInstallingForPreview(tool, printed, false);
    }

    /**
     * @param finished true to show it as it looks once the install worked, the line turned green
     */
    public void showInstallingForPreview(Tool tool, java.util.List<String> printed, boolean finished) {
        InstallReadout readout = new InstallReadout(tool.binary(), manager.binary());
        readouts.put(tool, readout);
        if (finished) {
            present = java.util.stream.Stream.concat(present.stream(), java.util.stream.Stream.of(tool))
                    .collect(java.util.stream.Collectors.toUnmodifiableSet());
            say(Tone.DONE, tool.binary() + " is installed: what it feeds works from the next reading");
        } else {
            installing = tool;
        }
        draw();
        readout.showForPreview(printed, finished, finished);
    }

    /** Says the read failed, rather than an empty list that reads as "this server has nothing". */
    public void showProblem(String reason) {
        filled = false;
        clearBody();
        say(Tone.PROBLEM, "kubo could not read which tools this server has: " + reason);
    }

    private void draw() {
        if (!filled) {
            return;
        }
        clearBody();
        int here = (int) java.util.Arrays.stream(Tool.values()).filter(present::contains).count();
        setSubtitle(here + " of " + Tool.values().length + " here  ·  " + (manager.known() ? manager.binary() + "  ·  "
                + manager.family().toLowerCase(Locale.ROOT) : "no package manager kubo knows"));
        add(gauge(here));
        if (!manager.known()) {
            add(locked("installing by hand only", "no package manager kubo knows how to drive was found: it can "
                    + "only say what is missing"));
        } else if (!canInstall) {
            add(locked("installing needs root", cannotInstallBecause));
        }
        for (Tool.Group group : Tool.Group.values()) {
            VBox rows = new VBox(6);
            for (Tool tool : Tool.of(group)) {
                rows.getChildren().add(row(tool));
            }
            section(group.title().toLowerCase(Locale.ROOT), group.why(), rows);
        }
    }

    /** How many are here, as a row of cells: none of these is needed, each one turns something on. */
    private HBox gauge(int here) {
        HBox cells = new HBox(4);
        cells.setAlignment(Pos.CENTER_LEFT);
        for (Tool tool : Tool.values()) {
            Region cell = new Region();
            cell.setMinSize(22, 6);
            cell.setMaxSize(22, 6);
            cell.setStyle("-fx-background-radius: 3; -fx-background-color: " + (present.contains(tool)
                    ? hex(GREEN) : "#1c1c26") + ";");
            Tooltip.install(cell, new Tooltip(tool.binary() + (present.contains(tool) ? ": here" : ": missing")));
            cells.getChildren().add(cell);
        }
        Label words = new Label("kubo needs none of these. each one turns a feature that is greyed out into one "
                + "that works, and nothing else changes on the server.");
        words.getStyleClass().add("ktile-line");
        words.setWrapText(true);
        words.setMinHeight(Region.USE_PREF_SIZE);
        HBox box = new HBox(14, cells, words);
        box.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(words, Priority.ALWAYS);
        return box;
    }

    /** One tool: a sign, its name, what it unlocks, and on the right whether it is here or the way to add it. */
    private VBox row(Tool tool) {
        boolean here = present.contains(tool);
        Color colour = here ? GREEN : GREY;
        Label name = new Label(tool.binary());
        name.getStyleClass().add("ktile-title");
        name.setMinWidth(96);
        Label what = new Label(tool.unlocks());
        what.getStyleClass().add("ktile-line");
        what.setWrapText(true);
        what.setMinHeight(Region.USE_PREF_SIZE);
        what.setMinWidth(0);
        VBox words = new VBox(3, what);
        if (!tool.caveat().isBlank()) {
            Label caveat = new Label(tool.caveat());
            caveat.getStyleClass().add("ktile-line");
            caveat.setStyle("-fx-text-fill: " + hex(AMBER) + ";");
            caveat.setWrapText(true);
            caveat.setMinHeight(Region.USE_PREF_SIZE);
            words.getChildren().add(caveat);
        }
        HBox.setHgrow(words, Priority.ALWAYS);
        HBox head = new HBox(12, Glyph.of(here ? Glyph.Kind.CHECK : Glyph.Kind.PACKAGE, 15, colour), name, words,
                state(tool, here));
        head.setAlignment(Pos.TOP_LEFT);
        VBox block = new VBox(8, head);
        block.getStyleClass().add("kblock");
        block.setStyle("-fx-border-color: " + rgba(colour, 0.25) + " " + rgba(colour, 0.12) + " "
                + rgba(colour, 0.12) + " " + hex(colour) + ";");
        block.setPadding(new Insets(10, 12, 10, 12));
        InstallReadout readout = readouts.get(tool);
        if (readout != null) {
            block.getChildren().add(readout);
        }
        if (showingCommand.contains(tool) && manager.known()) {
            TextArea command = new TextArea(manager.install(tool.packageFor(manager)));
            command.setEditable(false);
            command.setWrapText(true);
            command.setPrefHeight(64);
            command.setMinHeight(64);
            command.getStyleClass().add("redis-diagnostic-output");
            block.getChildren().add(command);
        }
        return block;
    }

    /** The right of a line: always in the same place. */
    private HBox state(Tool tool, boolean here) {
        HBox box = new HBox(8);
        box.setAlignment(Pos.CENTER_RIGHT);
        box.setMinWidth(Region.USE_PREF_SIZE);
        if (here) {
            Label mark = new Label("here");
            mark.getStyleClass().add("khere");
            box.getChildren().add(mark);
            return box;
        }
        if (!manager.known()) {
            Label mark = new Label("missing");
            mark.getStyleClass().add("kbanned");
            box.getChildren().add(mark);
            return box;
        }
        Button command = new Button();
        command.setGraphic(Glyph.of(Glyph.Kind.TERMINAL, 13, showingCommand.contains(tool) ? VIOLET : GREY));
        command.getStyleClass().add("kicon-button");
        command.setTooltip(new Tooltip("the command it runs"));
        command.setOnAction(event -> {
            if (!showingCommand.remove(tool)) {
                showingCommand.add(tool);
            }
            draw();
        });
        Button install = new Button(installing == tool ? "installing…" : "install");
        install.getStyleClass().add("ksmall-primary");
        install.setDisable(!canInstall || installing != null);
        install.setOnAction(event -> run(tool));
        box.getChildren().addAll(command, install);
        return box;
    }

    /** Starts an install and turns its line into a readout for as long as it runs. */
    private void run(Tool tool) {
        InstallReadout readout = new InstallReadout(tool.binary(), manager.binary());
        readouts.put(tool, readout);
        installing = tool;
        say(Tone.WORKING, "installing " + tool.binary());
        draw();
        readout.start();
        hands.install(tool,
                line -> javafx.application.Platform.runLater(() -> readout.accept(line)),
                trouble -> {
                    readout.finish(trouble == null);
                    installing = null;
                    if (trouble == null) {
                        present = java.util.stream.Stream.concat(present.stream(), java.util.stream.Stream.of(tool))
                                .collect(java.util.stream.Collectors.toUnmodifiableSet());
                        say(Tone.DONE, tool.binary() + " is installed: what it feeds works from the next reading");
                    } else {
                        say(Tone.PROBLEM, trouble);
                    }
                    draw();
                });
    }
}
