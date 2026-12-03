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
 * The server's health in one place, the first thing seen on connecting: one sentence that says how it is, then
 * every check on its own line with what it measured drawn small, what it found and what to do. The findings are every
 * screen's own; each opens its screen on the thing it is about, and the few repairs that are safe from here are done
 * from the line itself.
 */
public final class HealthView extends BorderPane {

    private static final System.Logger LOG = System.getLogger(HealthView.class.getName());
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");

    private final HealthService service;
    private final BiConsumer<String, String> open;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-health");
        thread.setDaemon(true);
        return thread;
    });
    private final Map<String, List<Finding>> found = new LinkedHashMap<>();
    private final Map<String, Boolean> reading = new LinkedHashMap<>();
    private final HealthBoard board = new HealthBoard();
    private final Map<String, com.kubo.health.Gauge> gauges = new LinkedHashMap<>();
    private final Label verdict = new Label();
    private final Label besides = new Label();
    private final Button rootButton = action(t("become root"));
    private final Label when = new Label();
    private final Button recheck = action(t("check again"));
    private Runnable root;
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
        recheck.getStyleClass().add("apps-lit");
        when.getStyleClass().add("home-muted");
        verdict.getStyleClass().add("health-verdict");
        verdict.setStyle("-fx-font-family: Consolas; -fx-font-size: 18px; -fx-font-weight: bold;");
        besides.getStyleClass().add("home-muted");
        rootButton.getStyleClass().add("apps-warn");
        rootButton.setOnAction(event -> {
            if (root != null) {
                root.run();
            }
        });
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox head = new HBox(16, verdict, besides, rootButton, gap, when, recheck);
        head.setAlignment(Pos.CENTER_LEFT);
        head.setPadding(new Insets(0, 0, 6, 2));
        board.setHands(new HealthBoard.Hands() {
            @Override
            public void open(String area, String focus) {
                HealthView.this.open.accept(area, focus);
            }

            @Override
            public void fix(Finding finding) {
                if (finding.fix() == Finding.Fix.PM2_SAVE) {
                    savePm2();
                }
            }

            @Override
            public Runnable root() {
                return root;
            }
        });
        ScrollPane scroll = new ScrollPane(board);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("track-scroll");
        VBox.setVgrow(scroll, Priority.ALWAYS);
        VBox body = new VBox(10, head, scroll);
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
                HealthService.Answer answer;
                try {
                    answer = service.check(check.area());
                } catch (RuntimeException e) {
                    LOG.log(System.Logger.Level.WARNING, "A health check failed: " + check.area(), e);
                    answer = new HealthService.Answer(List.of(new Finding(Finding.Severity.LOOK, check.area(),
                            t("{0} could not be read", check.words()), e.getMessage() == null
                            ? e.getClass().getSimpleName() : e.getMessage(), "", Finding.Fix.NONE)), null);
                }
                HealthService.Answer read = answer;
                Platform.runLater(() -> {
                    if (closed) {
                        return;
                    }
                    found.put(check.area(), read.findings());
                    gauges.put(check.area(), read.gauge());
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
        draw();
    }

    /** How root is asked for, from a place only root can read; null when it cannot be. */
    public void setRoot(Runnable root) {
        this.root = root;
        draw();
    }

    public void shutdown() {
        closed = true;
        worker.shutdownNow();
    }

    // Drawing

    /** The sentence on top: the worst there is, what else, and root when only root can tell the rest. */
    private void draw() {
        Map<Finding.Severity, Integer> tally = new EnumMap<>(Finding.Severity.class);
        for (List<Finding> some : found.values()) {
            for (Finding finding : some) {
                tally.merge(finding.severity(), 1, Integer::sum);
            }
        }
        int fix = tally.getOrDefault(Finding.Severity.FIX, 0);
        int look = tally.getOrDefault(Finding.Severity.LOOK, 0);
        int unseen = tally.getOrDefault(Finding.Severity.UNSEEN, 0);
        boolean busy = reading.values().stream().anyMatch(Boolean::booleanValue);
        String said;
        com.kubo.ui.KuboCard.Tone tone;
        if (fix > 0) {
            said = fix == 1 ? t("1 thing to fix") : t("{0} things to fix", fix);
        } else if (look > 0) {
            said = look == 1 ? t("nothing broken, 1 thing to look at") : t("nothing broken, {0} things to look at", look);
        } else if (busy && found.isEmpty()) {
            said = t("checking the server");
        } else {
            said = busy ? t("all well so far") : t("all well");
        }
        javafx.scene.paint.Color colour = fix > 0 ? com.kubo.ui.KuboCard.RED : look > 0 ? com.kubo.ui.KuboCard.AMBER
                : busy && found.isEmpty() ? com.kubo.ui.KuboCard.GREY : com.kubo.ui.KuboCard.GREEN;
        verdict.setText(said);
        verdict.setStyle("-fx-font-family: Consolas; -fx-font-size: 18px; -fx-font-weight: bold; -fx-text-fill: "
                + com.kubo.ui.KuboCard.hex(colour) + ";");
        List<String> more = new ArrayList<>();
        if (fix > 0 && look > 0) {
            more.add(look == 1 ? t("1 to look at") : t("{0} to look at", look));
        }
        if (unseen > 0) {
            more.add(unseen == 1 ? t("1 thing only root can tell") : t("{0} things only root can tell", unseen));
        }
        besides.setText(more.isEmpty() ? "" : "·  " + String.join("  ·  ", more));
        boolean askRoot = unseen > 0 && root != null;
        rootButton.setVisible(askRoot);
        rootButton.setManaged(askRoot);
        board.show(found, gauges, reading);
    }

    /** pm2 save, from the place that says apps are not saved; then the apps are checked again. */
    private void savePm2() {
        if (service == null) {
            return;
        }
        reading.put("apps", true);
        draw();
        worker.execute(() -> {
            CommandEntry entry = service.savePm2();
            Platform.runLater(() -> {
                if (!entry.success()) {
                    reading.put("apps", false);
                    draw();
                    return;
                }
                rerun("apps");
            });
        });
    }

    /** One check again, after a repair from its line. */
    private void rerun(String area) {
        reading.put(area, true);
        draw();
        worker.execute(() -> {
            HealthService.Answer answer = service.check(area);
            Platform.runLater(() -> {
                found.put(area, answer.findings());
                gauges.put(area, answer.gauge());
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
    void showForPreview(Map<String, List<Finding>> answers, Map<String, com.kubo.health.Gauge> measured) {
        found.clear();
        found.putAll(answers);
        gauges.clear();
        gauges.putAll(measured);
        for (String area : reading.keySet()) {
            reading.put(area, !answers.containsKey(area));
        }
        when.setText(t("checked at {0}", "14:32"));
        draw();
    }
}
