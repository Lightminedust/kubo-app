package com.kubo.ui.health;

import com.kubo.command.CommandEntry;
import com.kubo.health.Finding;
import com.kubo.health.HealthService;
import com.kubo.ui.Pulse;
import com.kubo.ui.Tile;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;

import static com.kubo.i18n.Words.t;

/**
 * The server's health in one place, the first thing seen on connecting: what is broken, what is worth a look,
 * and what was checked and is fine, gathered from every screen's own reading. Each line opens its screen on the
 * thing it is about, and the few repairs that are safe from here are done from the line itself.
 */
public final class HealthView extends BorderPane {

    private static final System.Logger LOG = System.getLogger(HealthView.class.getName());
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");
    private static final Map<String, String> SCREEN = Map.of("disk", "server", "services", "services", "apps", "apps",
            "tasks", "tasks", "users", "users", "network", "network", "packages", "packages");

    private final HealthService service;
    private final BiConsumer<String, String> open;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-health");
        thread.setDaemon(true);
        return thread;
    });
    private final Map<String, List<Finding>> found = new LinkedHashMap<>();
    private final Map<String, Boolean> reading = new LinkedHashMap<>();
    private final HBox cards = new HBox(12);
    private final FlowPane checks = new FlowPane(8, 8);
    private final VBox lines = new VBox(0);
    private final Label when = new Label();
    private final Button recheck = action(t("check again"));
    private final Label rootNote = new Label();
    private boolean running;
    private boolean closed;

    /**
     * @param service null to build the view without a server, for the previews
     * @param open    opens a screen on a thing: the area of a finding, and its focus
     */
    public HealthView(HealthService service, BiConsumer<String, String> open) {
        this.service = service;
        this.open = open;
        getStyleClass().addAll("home-body", "tiles");
        recheck.setOnAction(event -> check());
        when.getStyleClass().add("home-muted");
        rootNote.getStyleClass().add("home-muted");
        rootNote.setWrapText(true);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox head = new HBox(16, cards, gap, new VBox(6, recheck, when));
        head.setAlignment(Pos.TOP_LEFT);
        checks.setAlignment(Pos.CENTER_LEFT);

        ScrollPane scroll = new ScrollPane(lines);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("track-scroll");
        VBox.setVgrow(scroll, Priority.ALWAYS);
        VBox body = new VBox(16, head, checks, rootNote, scroll);
        Tile tile = new Tile(t("health"), body).accent("tile-green");
        setCenter(tile);
        for (HealthService.Check check : HealthService.CHECKS) {
            reading.put(check.area(), false);
        }
        draw();
    }

    /** Runs every check, one after the other, the screen filling as each answers. */
    public void check() {
        if (running || service == null || closed) {
            return;
        }
        running = true;
        recheck.setDisable(true);
        recheck.setText(t("checking…"));
        for (HealthService.Check check : HealthService.CHECKS) {
            reading.put(check.area(), true);
        }
        draw();
        for (HealthService.Check check : HealthService.CHECKS) {
            worker.execute(() -> {
                List<Finding> answer;
                try {
                    answer = service.run(check.area());
                } catch (RuntimeException e) {
                    LOG.log(System.Logger.Level.WARNING, "A health check failed: " + check.area(), e);
                    answer = List.of(new Finding(Finding.Severity.LOOK, check.area(), t("{0} could not be read", check.words()),
                            e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(), "", Finding.Fix.NONE));
                }
                List<Finding> read = answer;
                Platform.runLater(() -> {
                    if (closed) {
                        return;
                    }
                    found.put(check.area(), read);
                    reading.put(check.area(), false);
                    if (reading.values().stream().noneMatch(Boolean::booleanValue)) {
                        running = false;
                        recheck.setDisable(false);
                        recheck.setText(t("check again"));
                        when.setText(t("checked at {0}", LocalTime.now().format(CLOCK)));
                    }
                    draw();
                });
            });
        }
    }

    /** Says whether root is on: off, some things are read only as far as the account sees. */
    public void setRootOn(boolean on, String account) {
        rootNote.setText(on ? "" : t("root is off: {0} reads what it can, and a few checks see less. "
                + "the root button above reads everything.", account));
        rootNote.setVisible(!on);
        rootNote.setManaged(!on);
    }

    public void shutdown() {
        closed = true;
        worker.shutdownNow();
    }

    // Drawing

    private void draw() {
        Map<Finding.Severity, Integer> counts = new EnumMap<>(Finding.Severity.class);
        List<Finding> all = new ArrayList<>();
        for (List<Finding> some : found.values()) {
            all.addAll(some);
        }
        for (Finding finding : all) {
            counts.merge(finding.severity(), 1, Integer::sum);
        }
        cards.getChildren().setAll(
                card(counts.getOrDefault(Finding.Severity.FIX, 0), t("to fix"), "health-fix"),
                card(counts.getOrDefault(Finding.Severity.LOOK, 0), t("to look at"), "health-look"),
                card(counts.getOrDefault(Finding.Severity.FINE, 0), t("checked and fine"), "health-fine"));
        int unseen = counts.getOrDefault(Finding.Severity.UNSEEN, 0);
        if (unseen > 0) {
            cards.getChildren().add(card(unseen, t("needs root to tell"), "health-unseen"));
        }

        checks.getChildren().clear();
        for (HealthService.Check check : HealthService.CHECKS) {
            checks.getChildren().add(checkChip(check));
        }

        lines.getChildren().clear();
        all.sort((a, b) -> a.severity().compareTo(b.severity()));
        Finding.Severity group = null;
        for (Finding finding : all) {
            if (finding.severity() != group) {
                group = finding.severity();
                lines.getChildren().add(heading(group));
            }
            lines.getChildren().add(row(finding));
        }
        if (all.isEmpty()) {
            Label waiting = new Label(service == null ? t("the checks run on the server") : running
                    ? t("reading the server: each check fills in as it answers") : t("check again reads the server"));
            waiting.getStyleClass().add("home-muted");
            waiting.setPadding(new Insets(20, 0, 0, 4));
            lines.getChildren().add(waiting);
        }
    }

    private static VBox card(int count, String words, String tone) {
        Label number = new Label(String.valueOf(count));
        number.getStyleClass().addAll("health-card-number", count == 0 ? "health-zero" : tone + "-text");
        Label label = new Label(words);
        label.getStyleClass().add("home-muted");
        VBox card = new VBox(2, number, label);
        card.getStyleClass().addAll("health-card", count == 0 ? "health-card-zero" : tone);
        card.setPadding(new Insets(10, 18, 10, 16));
        card.setMinWidth(150);
        return card;
    }

    /** One check as a chip: reading, or how it came out. */
    private Node checkChip(HealthService.Check check) {
        boolean busy = reading.getOrDefault(check.area(), false);
        List<Finding> answer = found.get(check.area());
        HBox chip = new HBox(6);
        chip.setAlignment(Pos.CENTER_LEFT);
        chip.getStyleClass().add("health-check");
        if (busy) {
            Pulse pulse = new Pulse();
            pulse.setText(check.words());
            pulse.setRunning(true);
            chip.getChildren().add(pulse);
            return chip;
        }
        String tone;
        String mark;
        if (answer == null) {
            tone = "health-check-idle";
            mark = "·";
        } else if (answer.stream().anyMatch(finding -> finding.severity() == Finding.Severity.FIX)) {
            tone = "health-fix-text";
            mark = "!";
        } else if (answer.stream().anyMatch(finding -> finding.severity() == Finding.Severity.LOOK)) {
            tone = "health-look-text";
            mark = "?";
        } else if (answer.stream().anyMatch(finding -> finding.severity() == Finding.Severity.UNSEEN)) {
            // The root prompt: what is left of this check needs root to be read.
            tone = "health-unseen-text";
            mark = "#";
        } else if (answer.isEmpty()) {
            tone = "health-check-idle";
            mark = "–";
        } else {
            tone = "health-fine-text";
            mark = "✓";
        }
        Label sign = new Label(mark);
        sign.getStyleClass().add(tone);
        Label name = new Label(check.words());
        name.getStyleClass().add(answer == null || answer.isEmpty() ? "home-muted" : "fetch-value");
        chip.getChildren().addAll(sign, name);
        if (answer != null && answer.isEmpty()) {
            chip.setOpacity(0.6);
        }
        return chip;
    }

    private static Label heading(Finding.Severity group) {
        Label heading = new Label(switch (group) {
            case FIX -> t("to fix");
            case LOOK -> t("to look at");
            case UNSEEN -> t("needs root to tell");
            case FINE -> t("checked and fine");
        });
        heading.getStyleClass().addAll("health-heading", "health-heading-" + switch (group) {
            case FIX -> "fix";
            case LOOK -> "look";
            case UNSEEN -> "unseen";
            case FINE -> "fine";
        });
        heading.setPadding(new Insets(14, 0, 6, 2));
        return heading;
    }

    private HBox row(Finding finding) {
        String tone = switch (finding.severity()) {
            case FIX -> "health-fix";
            case LOOK -> "health-look";
            case UNSEEN -> "health-unseen";
            case FINE -> "health-fine";
        };
        Region bar = new Region();
        bar.setMinWidth(3);
        bar.setMaxWidth(3);
        bar.getStyleClass().add(tone + "-bar");
        Label title = new Label(finding.title());
        boolean quiet = finding.severity() == Finding.Severity.FINE || finding.severity() == Finding.Severity.UNSEEN;
        title.getStyleClass().add(quiet ? "fetch-value" : "health-title");
        title.setWrapText(true);
        title.setMinHeight(Region.USE_PREF_SIZE);
        VBox text = new VBox(3, title);
        if (!finding.detail().isEmpty()) {
            Label detail = new Label(finding.detail());
            detail.getStyleClass().add("home-muted");
            detail.setWrapText(true);
            detail.setMinHeight(Region.USE_PREF_SIZE);
            text.getChildren().add(detail);
        }
        text.setMinWidth(0);
        HBox.setHgrow(text, Priority.ALWAYS);
        Label area = new Label(t(SCREEN.getOrDefault(finding.area(), finding.area())));
        area.getStyleClass().add("health-area");
        area.setMinWidth(Region.USE_PREF_SIZE);
        HBox buttons = new HBox(14);
        buttons.setAlignment(Pos.CENTER_RIGHT);
        buttons.setMinWidth(Region.USE_PREF_SIZE);
        if (finding.fix() == Finding.Fix.PM2_SAVE && service != null) {
            Button save = action(t("save the list"));
            save.getStyleClass().add("apps-warn");
            save.setOnAction(event -> {
                save.setDisable(true);
                save.setText(t("saving…"));
                worker.execute(() -> {
                    CommandEntry entry = service.savePm2();
                    Platform.runLater(() -> {
                        if (entry.success()) {
                            found.put("apps", List.of());
                            rerun("apps");
                        } else {
                            save.setDisable(false);
                            save.setText(t("save failed: try again"));
                        }
                    });
                });
            });
            buttons.getChildren().add(save);
        }
        if (finding.severity() != Finding.Severity.FINE || !finding.area().equals("disk")) {
            Button go = action(t("open {0}", area.getText()));
            if (finding.severity() == Finding.Severity.FIX) {
                go.getStyleClass().add("apps-lit");
            }
            go.setOnAction(event -> open.accept(finding.area(), finding.focus()));
            buttons.getChildren().add(go);
        }
        HBox row = new HBox(12, bar, text, buttons);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(finding.severity() == Finding.Severity.FINE ? 6 : 10, 10,
                finding.severity() == Finding.Severity.FINE ? 6 : 10, 0));
        row.getStyleClass().add("apps-mini-row");
        return row;
    }

    /** One check again, after a repair from its line. */
    private void rerun(String area) {
        reading.put(area, true);
        draw();
        worker.execute(() -> {
            List<Finding> answer = service.run(area);
            Platform.runLater(() -> {
                found.put(area, answer);
                reading.put(area, false);
                draw();
            });
        });
    }

    private static Button action(String text) {
        Button button = new Button(text);
        button.getStyleClass().add("ghost-button");
        button.setFocusTraversable(false);
        button.setMinWidth(Region.USE_PREF_SIZE);
        return button;
    }

    /** Only for the previews: findings as if the checks had answered. */
    void showForPreview(Map<String, List<Finding>> answers) {
        found.clear();
        found.putAll(answers);
        for (String area : reading.keySet()) {
            reading.put(area, !answers.containsKey(area));
        }
        when.setText("checked at 14:32");
        draw();
    }
}
