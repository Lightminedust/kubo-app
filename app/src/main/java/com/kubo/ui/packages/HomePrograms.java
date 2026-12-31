package com.kubo.ui.packages;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.command.ExitCodes;
import com.kubo.command.OnlyReading;
import com.kubo.command.Pace;
import com.kubo.connection.ServerConnection;
import com.kubo.model.packages.HomeProgram;
import com.kubo.packages.HomeKeeper;
import com.kubo.ui.ConfirmCard;
import com.kubo.ui.CureBar;
import com.kubo.ui.LogLines;
import com.kubo.ui.Parts;
import com.kubo.ui.Pulse;
import com.kubo.ui.Tile;
import com.kubo.ui.look.Worn;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/** The programs of the computer Kubo runs on, when what installs them is winget or Homebrew. */
final class HomePrograms extends VBox {

    private static final Duration READING = Duration.ofSeconds(90);
    private static final Duration EVERY = Duration.ofMinutes(15);
    private static final Duration WORK = Duration.ofHours(1);

    private final HomeKeeper keeper;
    private final ServerConnection connection;
    private final CommandService commands;
    private final Executor worker;
    private final Executor aside;
    private final Consumer<Region> overlay;
    private final Pace pace;
    /** Run each time it answered, or did not. */
    private final Runnable told;
    private final TextField find = new TextField();
    private final HBox line = new HBox(16);
    private final CureBar bar = new CureBar();
    private final HomeShelves shelves = new HomeShelves(this::pick, one -> change(HomeShelves.Act.UPGRADE, one), one -> change(HomeShelves.Act.INSTALL, one));
    private final LogLines written = new LogLines(2000);
    private final Tile tile;
    private final Tile writtenTile;
    private final PauseTransition typing = new PauseTransition(javafx.util.Duration.millis(500));

    private List<HomeProgram> programs;
    private List<HomeProgram> found = List.of();
    private HomeProgram chosen;
    private String busy;
    private boolean reading;
    private long asked;
    private boolean looking;

    /** @param overlay shows a card over the screen, or takes it away when it is given none */
    HomePrograms(HomeKeeper keeper, ServerConnection connection, CommandService commands, Executor worker, Executor aside, Pace pace, Runnable told, Consumer<Region> overlay) {
        super(18);
        this.keeper = keeper;
        this.connection = connection;
        this.commands = commands;
        this.worker = worker;
        this.aside = aside;
        this.overlay = overlay;
        this.pace = pace;
        this.told = told;
        getStyleClass().add("tiles");
        find.getStyleClass().add("find-field");
        find.setPromptText(t("find or install a program"));
        find.setMinWidth(330);
        find.setPrefWidth(330);
        find.textProperty().addListener((observable, was, now) -> sought());
        find.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                find.clear();
                event.consume();
            } else if (event.getCode() == KeyCode.ENTER && !shelves.first().isEmpty()) {
                pick(shelves.first().get(0));
            }
        });
        typing.setOnFinished(event -> search());
        shelves.setOnBlank(() -> pick(null));
        line.setAlignment(Pos.CENTER_LEFT);
        line.setMinHeight(30);
        VBox.setVgrow(shelves, Priority.ALWAYS);
        VBox.setMargin(shelves, new Insets(8, 0, 0, 0));
        VBox column = new VBox(6, line, bar, shelves);
        column.setMinSize(0, 0);
        tile = new Tile(t("programs"), column).accent("tile-cyan");
        VBox.setVgrow(tile, Priority.ALWAYS);
        writtenTile = new Tile(t("what {0} writes", keeper.word()), written).accent("tile-green");
        writtenTile.setPrefHeight(190);
        writtenTile.setMinHeight(150);
        Parts.show(writtenTile, false);
        getChildren().setAll(tile, writtenTile);
        draw();
    }

    // Reading

    /** What installs them takes seconds to tell, and little of it moves: it is not asked each minute. */
    void readWhenOld() {
        if (asked == 0 || System.nanoTime() - asked > EVERY.toNanos()) {
            read();
        }
    }

    void read() {
        if (reading || busy != null || connection == null) {
            return;
        }
        reading = true;
        asked = System.nanoTime();
        pace.begins();
        draw();
        worker.execute(() -> {
            CommandEntry said = OnlyReading.of(() -> connection.read(keeper.list(), null, READING));
            commands.add(new CommandEntry(said.executedAt(), keeper.list(), false, said.exitCode(), "", said.error(), said.duration()), CommandService.Origin.PACKAGES);
            List<HomeProgram> all = keeper.read(said.output());
            Platform.runLater(() -> {
                reading = false;
                pace.ends();
                if (all.isEmpty()) {
                    bar.unread(said.exitCode() == 127 ? t("{0} is not on this computer", keeper.word()) : t("{0} did not answer", keeper.word()), this::read);
                } else {
                    bar.clear();
                    apply(all);
                }
                draw();
                told.run();
            });
        });
    }

    void apply(List<HomeProgram> all) {
        List<HomeProgram> sorted = new ArrayList<>(all);
        sorted.sort(Comparator.comparing(HomeProgram::name, String.CASE_INSENSITIVE_ORDER));
        programs = List.copyOf(sorted);
        chosen = chosen == null ? null : programs.stream().filter(one -> one.id().equals(chosen.id())).findFirst().orElse(null);
        draw();
    }

    /** Only for the previews. @param all null while they are read */
    void showForPreview(List<HomeProgram> all, String picked) {
        reading = all == null;
        if (all == null) {
            draw();
        } else {
            apply(all);
            pick(all.stream().filter(one -> one.name().equals(picked)).findFirst().orElse(null));
        }
    }

    private void sought() {
        found = List.of();
        looking = find.getText().strip().length() > 1 && connection != null;
        if (looking) {
            typing.playFromStart();
        } else {
            typing.stop();
        }
        draw();
    }

    private void search() {
        String words = find.getText().strip();
        aside.execute(() -> {
            CommandEntry said = OnlyReading.of(() -> connection.read(keeper.search(words), null, READING));
            List<HomeProgram> all = keeper.found(said.output());
            Platform.runLater(() -> {
                if (words.equals(find.getText().strip())) {
                    looking = false;
                    found = all.stream().filter(one -> programs == null || programs.stream().noneMatch(here -> here.id().equals(one.id()))).toList();
                    draw();
                }
            });
        });
    }

    // Changing

    private void pick(HomeProgram one) {
        chosen = one;
        draw();
    }

    private void remove(HomeProgram one) {
        overlay.accept(new ConfirmCard(t("remove {0}?", one.name()), one.version(), null, t("remove"), true, done -> {
            overlay.accept(null);
            change(HomeShelves.Act.REMOVE, one);
        }, () -> overlay.accept(null)));
    }

    /** @param one null for all that waits */
    private void change(HomeShelves.Act act, HomeProgram one) {
        if (busy != null || connection == null) {
            return;
        }
        chosen = one;
        busy = one == null ? "" : one.id();
        bar.clear();
        written.clearLines();
        Parts.show(writtenTile, true);
        draw();
        String command = switch (act) {
            case UPGRADE -> keeper.upgrade(one);
            case INSTALL -> keeper.install(one);
            case REMOVE -> keeper.remove(one);
        };
        worker.execute(() -> {
            CommandEntry said = connection.execWatching(command, null, this::heard, WORK);
            commands.add(new CommandEntry(said.executedAt(), command, false, said.exitCode(), said.output(), said.error(), said.duration()), CommandService.Origin.PACKAGES);
            Platform.runLater(() -> {
                busy = null;
                if (said.success()) {
                    Parts.show(writtenTile, false);
                    if (act == HomeShelves.Act.INSTALL) {
                        find.clear();
                    }
                } else {
                    String last = said.output().strip().lines().reduce((before, after) -> after).orElse(said.error().strip());
                    bar.say(last.isEmpty() ? t("it ended with {0}", ExitCodes.written(said.exitCode())) : last, null, null);
                }
                read();
            });
        });
    }

    /** What turns and what fills up while it fetches is not kept. */
    private void heard(String said) {
        String text = said.strip();
        if (text.length() > 2 && text.chars().noneMatch(letter -> letter >= 0x2580 && letter <= 0x259f)) {
            Platform.runLater(() -> {
                written.append(text, "journal-line");
                written.follow();
            });
        }
    }

    // Drawing

    private void draw() {
        List<Node> said = new ArrayList<>(List.of(find));
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        if (chosen != null) {
            HomeProgram one = chosen;
            said.add(named(one.name()));
            said.add(label(one.id() + (one.version().isEmpty() ? "" : "  ·  " + one.version())));
            if (busy == null) {
                boolean here = programs != null && programs.contains(one);
                if (one.waits()) {
                    said.add(PackagesScope.action(t("update"), event -> change(HomeShelves.Act.UPGRADE, one)));
                }
                said.add(here ? PackagesScope.action(t("remove"), event -> remove(one)) : PackagesScope.action(t("install"), event -> change(HomeShelves.Act.INSTALL, one)));
                said.add(PackagesScope.action(t("‹ back"), event -> pick(null)));
            }
        }
        said.add(gap);
        long waits = programs == null ? 0 : programs.stream().filter(HomeProgram::waits).count();
        if (reading) {
            said.add(Pulse.waiting(t("reading")));
        } else if (busy != null) {
            said.add(Pulse.waiting(t("{0} is at work", keeper.word())));
        } else if (waits > 0) {
            said.add(PackagesScope.action(t("update all {0}", waits), event -> change(HomeShelves.Act.UPGRADE, null)));
        }
        if (!line.getChildren().contains(find)) {
            line.getChildren().setAll(said);
        } else {
            // The field keeps what is being typed in it.
            line.getChildren().remove(1, line.getChildren().size());
            line.getChildren().addAll(said.subList(1, said.size()));
        }
        tile.setTag(programs == null ? "" : keeper.word() + "  ·  " + programs.size());
        shelves.show(keeper.word(), programs == null ? List.of() : programs, found, find.getText(), looking || programs == null, chosen == null ? null : chosen.id(), busy);
        Parts.show(shelves, programs != null);
    }

    private static Label named(String text) {
        Label label = new Label(text);
        Worn.style(label, "-fx-font-family: Consolas; -fx-font-weight: bold; -fx-font-size: 14px; -fx-text-fill: #f0f0f5;");
        label.setMinWidth(0);
        return label;
    }

    private static Label label(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("home-muted");
        label.setMinWidth(0);
        return label;
    }

    /** Only for the previews: this one picked, that being typed. */
    void showForPreview(List<HomeProgram> all, List<HomeProgram> could, String typed, String picked) {
        programs = List.copyOf(all);
        find.setText(typed);
        found = could;
        looking = false;
        chosen = all.stream().filter(one -> one.id().equals(picked)).findFirst().orElse(null);
        draw();
    }
}
