package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.files.FileBrowser;
import com.kubo.files.FileCommands;
import com.kubo.model.files.FileText;
import com.kubo.model.files.RemoteEntry;
import com.kubo.ui.scope.Format;
import javafx.animation.AnimationTimer;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.Text;
import javafx.scene.text.TextAlignment;
import javafx.util.Duration;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Edits one text file of the server. The file is read whole, edited locally and written back in one go;
 * a save is refused when someone changed the file on the server meanwhile, unless the user overwrites it.
 */
public final class FileEditor extends StackPane {

    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault());
    private static final Font TEXT_FONT = Font.font("Consolas", 13);
    private static final Font GUTTER_FONT = Font.font("Consolas", 11);
    private static final Font SMALL_FONT = Font.font("Segoe UI", 9);
    // Must match ".editor-area .content" in the stylesheet.
    private static final double PADDING_TOP = 10;
    private static final Color GROUND = Color.web("#050508");
    private static final Color RULE = Color.web("#1c1c24");
    private static final Color MUTED = Color.web("#4a4a57");
    private static final Color TEXT = Color.web("#f4f4f7");
    private static final Color CHANGED = Color.web("#ff3fd8");
    private static final Color LINE = Color.web("#8d8d9b");

    private final FileBrowser browser;
    private final String path;
    private final String name;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-editor");
        thread.setDaemon(true);
        return thread;
    });

    private final TextArea area = new TextArea();
    /** What the file can also be shown as, when its name says: a tree, columns, or names and values. */
    private final java.util.Optional<com.kubo.ui.StructuredView.Format> format;
    private final StackPane viewHolder = new StackPane();
    private final javafx.scene.control.ToggleGroup modeGroup = new javafx.scene.control.ToggleGroup();
    private final javafx.scene.control.ToggleButton viewMode = new javafx.scene.control.ToggleButton(t("view"));
    private final javafx.scene.control.ToggleButton textMode = new javafx.scene.control.ToggleButton(t("text"));
    private HBox textBody;
    private final Canvas gutter = new Canvas();
    private final Canvas minimap = new Canvas();
    private final Canvas sparks = new Canvas(220, 150);
    private final Label sizeBadge = badge("—");
    private final Label endingBadge = badge("lf");
    private final Label encodingBadge = badge("utf-8");
    private final Label readOnlyBadge = badge("");
    private final Label statusLabel = label(t("reading…"), "editor-status");
    private final Label positionLabel = label(t("ln 1, col 1"), "editor-status");
    private final Label linesLabel = label("", "editor-status");
    private final TextField findField = new TextField();
    private final Button saveButton = new Button(t("save"));
    /** Turns a file opened to read into one being edited. */
    private final Button editButton = new Button(t("edit"));
    private final Label kicker = label("", "series");
    private final Label keysLabel = label("", "editor-status");
    /** True while the file is only being read. */
    private boolean reading;
    /** For a file read out of an archive: how its start, or its end, is read. Null for a file of the server. */
    private final java.util.function.Function<Boolean, FileText> source;
    /** True to read the end of a file of an archive, where a log says what happened last. */
    private boolean end;
    private final javafx.scene.control.ToggleGroup partGroup = new javafx.scene.control.ToggleGroup();
    private final javafx.scene.control.ToggleButton startPart = new javafx.scene.control.ToggleButton(t("start"));
    private final javafx.scene.control.ToggleButton endPart = new javafx.scene.control.ToggleButton(t("end"));
    private final Button reloadButton = new Button(t("reload"));
    private final HBox conflictBar;
    private final VBox messageCard = new VBox(8);
    private final VBox loadingCard;
    private final StackPane dialogLayer = new StackPane();
    private final PauseTransition analysis = new PauseTransition(Duration.millis(140));
    private final AnimationTimer animation;
    private final double lineHeight;

    private FileText loaded;
    private String savedText = "";
    private String version = "";
    private boolean saving;
    private boolean loading;
    private boolean closeAfterSave;
    private double clock;
    private double savedFlash = -1;

    /** For a script: its text in colour, what it does beside it, proposals as it is typed. Null otherwise. */
    private ShellOverlay overlay;
    private ScriptPanel panel;
    private CompletionBox completion;
    private final Pane popupLayer = new Pane();
    private final StackPane areaStack = new StackPane();
    private final javafx.scene.control.ToggleButton panelToggle = new javafx.scene.control.ToggleButton(t("workbench"));
    private com.kubo.shell.ScriptReading scriptReading;
    /** True once asked to show the secrets written in the script. */
    private boolean secretsShown;
    /** The line a run of the script has reached, counted from 1; 0 when none runs. */
    private int runningLine;
    private final PauseTransition readingPause = new PauseTransition(Duration.millis(300));
    private final PauseTransition proposing = new PauseTransition(Duration.millis(90));
    private final HBox lineReading = new HBox(8);
    private final java.util.Map<String, java.util.List<RemoteEntry>> folders = new java.util.HashMap<>();
    private String home = "";
    private boolean typedOne;
    private Runnable afterSave;
    private Runnable afterSaveFailed;

    /** For a configuration file: its kind, what it says, the workbench beside. Null otherwise. */
    private com.kubo.conf.ConfKind confKind;
    private com.kubo.conf.ConfReading confReading;
    private ConfPanel confPanel;
    /** The margin's bars for a configuration file: what the reading and the server found wrong, by line. */
    private java.util.Map<Integer, Color> confBars = java.util.Map.of();

    private int[] lineStarts = {0};
    private int[] lineIndent = {0};
    private int[] lineLength = {0};
    private int changedFrom = -1;
    private int changedTo = -1;

    private Consumer<String> onSaved = saved -> {
    };
    private Consumer<String> onTitle = title -> {
    };
    private Runnable onClose = () -> {
    };

    /**
     * @param browser null to build the editor without a server (previews)
     */
    public FileEditor(FileBrowser browser, String path) {
        this(browser, path, false);
    }

    /**
     * @param reading true to open the file to read it: nothing can change until "edit" is pressed
     */
    public FileEditor(FileBrowser browser, String path, boolean reading) {
        this(browser, path, reading, null);
    }

    /**
     * A file of an archive, read straight out of it: it is only read, and its start or its end is asked for.
     *
     * @param source reads the file, its end when given true
     */
    public FileEditor(FileBrowser browser, String path, java.util.function.Function<Boolean, FileText> source) {
        this(browser, path, true, source);
    }

    private FileEditor(FileBrowser browser, String path, boolean reading,
                       java.util.function.Function<Boolean, FileText> source) {
        this.reading = reading;
        this.source = source;
        this.browser = browser;
        this.path = path;
        this.name = RemoteEntry.folder(path).name();
        this.format = com.kubo.ui.StructuredView.formatOf(name);
        this.lineHeight = measureLineHeight();
        getStyleClass().add("editor-view");

        area.getStyleClass().add("editor-area");
        // The margin and the colours are drawn with TEXT_FONT: the area keeps that very font, whatever a sheet says.
        area.setStyle("-fx-font-family: \"Consolas\"; -fx-font-size: 13px;");
        area.setWrapText(false);
        area.setEditable(false);
        HBox.setHgrow(area, Priority.ALWAYS);

        Pane gutterPane = canvasPane(gutter, 62, this::drawGutter);
        Pane minimapPane = canvasPane(minimap, 104, this::drawMinimap);
        areaStack.getChildren().add(area);
        HBox.setHgrow(areaStack, Priority.ALWAYS);
        textBody = new HBox(gutterPane, areaStack, minimapPane);
        gutter.setOnMouseClicked(this::gutterClicked);
        viewHolder.setPadding(new Insets(4, 40, 8, 36));
        viewHolder.setVisible(false);
        viewHolder.setManaged(false);
        StackPane body = new StackPane(textBody, viewHolder);

        conflictBar = buildConflictBar();
        VBox top = new VBox(buildHeader(), buildInfoRow(), conflictBar);

        lineReading.setAlignment(Pos.CENTER_LEFT);
        lineReading.setMinWidth(0);
        HBox.setHgrow(lineReading, Priority.SOMETIMES);
        HBox bar = new HBox(22, positionLabel, linesLabel, lineReading);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        bar.getChildren().addAll(spacer, keysLabel);
        bar.getStyleClass().add("editor-bar");
        bar.setAlignment(Pos.CENTER_LEFT);

        BorderPane layout = new BorderPane(body);
        layout.setTop(top);
        layout.setBottom(bar);

        loadingCard = new VBox(4, sparks, label(t("reading {0}", path), "mono-muted"));
        loadingCard.setAlignment(Pos.CENTER);
        loadingCard.setMouseTransparent(true);
        messageCard.getStyleClass().add("chooser-card");
        messageCard.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        messageCard.setVisible(false);
        dialogLayer.setVisible(false);
        dialogLayer.getStyleClass().add("picker-scrim");
        popupLayer.setPickOnBounds(false);
        getChildren().addAll(layout, popupLayer, loadingCard, messageCard, dialogLayer);

        area.textProperty().addListener((observable, previous, text) -> {
            indexLines(text);
            analysis.playFromStart();
            refreshState();
            drawGutter();
            if (overlay != null) {
                overlay.setText(text);
                readingPause.playFromStart();
                if (panel != null) {
                    panel.runner().textChanged();
                }
                typedOne = previous != null && text.length() == previous.length() + 1;
                if (completion.showing() || typedOne) {
                    proposing.playFromStart();
                }
            }
        });
        readingPause.setOnFinished(event -> readScript());
        proposing.setOnFinished(event -> propose(false));
        analysis.setOnFinished(event -> analyzeChanges());
        area.caretPositionProperty().addListener((observable, previous, caret) -> {
            updatePosition();
            drawGutter();
            showLineReading();
        });
        area.scrollTopProperty().addListener((observable, previous, scroll) -> {
            drawGutter();
            drawMinimap();
        });
        area.heightProperty().addListener((observable, previous, height) -> drawMinimap());
        minimap.setOnMousePressed(this::scrollFromMinimap);
        minimap.setOnMouseDragged(this::scrollFromMinimap);

        addEventFilter(KeyEvent.KEY_PRESSED, this::handleKey);

        animation = new AnimationTimer() {
            private long start = -1;

            @Override
            public void handle(long now) {
                if (start < 0) {
                    start = now;
                }
                clock = (now - start) / 1e9;
                drawSparks();
                drawMinimap();
                if (!loading && !saving && (savedFlash < 0 || clock - savedFlash > 1.2)) {
                    stop();
                    start = -1;
                    drawMinimap();
                }
            }
        };
        setLoading(true);
        refreshState();
    }

    public void setOnSaved(Consumer<String> onSaved) {
        this.onSaved = onSaved;
    }

    /**
     * Receives the window title, now and whenever it changes.
     */
    public void setOnTitle(Consumer<String> onTitle) {
        this.onTitle = onTitle;
        refreshState();
    }

    /**
     * Called when the editor asks its window to close, after the user decided about unsaved changes.
     */
    public void setOnClose(Runnable onClose) {
        this.onClose = onClose;
    }

    public void load() {
        if (browser == null) {
            return;
        }
        if (source == null && format.orElse(null) == com.kubo.ui.StructuredView.Format.SQLITE) {
            loadDatabase();
            return;
        }
        setLoading(true);
        boolean tail = end;
        worker.execute(() -> {
            FileText text = source != null ? source.apply(tail) : reading ? browser.readToLook(path)
                    : browser.read(path);
            Platform.runLater(() -> show(text));
        });
    }

    public boolean isDirty() {
        return loaded != null && !loaded.failed() && !area.getText().equals(savedText);
    }

    /**
     * Asks what to do with unsaved changes before closing.
     */
    public void confirmClose() {
        if (!isDirty()) {
            onClose.run();
            return;
        }
        Button save = primary(t("save and close"), () -> {
            hideDialog();
            closeAfterSave = true;
            save(false);
        });
        Button discard = danger(t("discard"), () -> {
            hideDialog();
            onClose.run();
        });
        showDialog(t("unsaved changes"), name, save, discard);
    }

    public void shutdown() {
        animation.stop();
        analysis.stop();
        worker.shutdownNow();
    }

    /**
     * Shows a file read from the server; also used by previews.
     */
    void show(FileText text) {
        setLoading(false);
        loaded = text;
        conflictBar.setVisible(false);
        conflictBar.setManaged(false);
        if (text.failed()) {
            area.clear();
            savedText = "";
            area.setDisable(true);
            showMessage(t("cannot open this file"), text.error());
            setStatus(text.error().lines().findFirst().orElse(""), "editor-status-error");
            refreshState();
            return;
        }
        boolean binary = text.readOnly() && text.text().isEmpty() && text.readOnlyReason().equals("Binary file");
        area.setDisable(binary);
        savedText = text.text();
        version = text.version();
        area.setText(text.text());
        area.positionCaret(0);
        area.setScrollTop(0);
        area.setEditable(!text.readOnly() && !reading);
        if (binary) {
            showMessage(t("binary file"), "");
        } else {
            messageCard.setVisible(false);
        }
        endingBadge.setText(text.crlf() ? "crlf" : "lf");
        readOnlyBadge.setText(text.readOnly() ? t("read only  ·  {0}", t(text.readOnlyReason())) : "");
        readOnlyBadge.setVisible(text.readOnly());
        readOnlyBadge.setManaged(text.readOnly());
        analyzeChanges();
        setStatus(t("opened {0}", CLOCK.format(Instant.now())), "editor-status");
        if (!binary && isScript(name, text.text())) {
            startScript(text.text());
        } else if (!binary && (confPanel != null || overlay == null)) {
            com.kubo.conf.ConfKind.of(path, text.text()).ifPresent(kind -> startConf(kind, text.text()));
        }
        refreshState();
        // A file Kubo can show for what it holds opens that way: the text is one click away to edit it. A
        // configuration file opens in its workbench instead.
        if (format.isPresent() && !binary && confPanel == null
                && com.kubo.ui.StructuredView.worthShowing(format.get(), text.text())) {
            setViewing(true);
        } else {
            Platform.runLater(area::requestFocus);
        }
    }

    /** Shows the file for what it holds, or as text to edit; the view is built from the text as it is now. */
    void setViewing(boolean viewing) {
        if (format.isEmpty()) {
            return;
        }
        (viewing ? viewMode : textMode).setSelected(true);
        if (viewing) {
            viewHolder.getChildren().setAll(com.kubo.ui.StructuredView.viewOf(format.get(), area.getText(), path));
        } else {
            viewHolder.getChildren().clear();
            Platform.runLater(area::requestFocus);
        }
        viewHolder.setVisible(viewing);
        viewHolder.setManaged(viewing);
        textBody.setVisible(!viewing);
        textBody.setManaged(!viewing);
        findField.setVisible(!viewing);
        findField.setManaged(!viewing);
    }

    /**
     * Replaces the text as if typed, for previews.
     */
    void type(String text) {
        area.setText(text);
        analyzeChanges();
    }

    // Saving

    private void save(boolean overwrite) {
        if (loaded == null || loaded.failed() || loaded.readOnly() || saving || reading) {
            return;
        }
        if (browser == null) {
            return;
        }
        String text = area.getText();
        saving = true;
        setStatus(t("saving…"), "editor-status");
        refreshState();
        startAnimation();
        worker.execute(() -> {
            CommandEntry result = browser.write(path, text, loaded.crlf(),
                    overwrite ? Optional.empty() : Optional.of(version));
            Platform.runLater(() -> saved(text, result));
        });
    }

    private void saved(String text, CommandEntry result) {
        saving = false;
        if (result.success()) {
            savedText = text;
            version = FileCommands.parseVersion(result).orElse(version);
            conflictBar.setVisible(false);
            conflictBar.setManaged(false);
            setStatus(t("saved {0}", CLOCK.format(Instant.now())), "editor-status-ok");
            savedFlash = clock;
            startAnimation();
            analyzeChanges();
            onSaved.accept(path);
            if (panel != null) {
                panel.check();
            }
            if (confPanel != null) {
                confPanel.saved(text);
            }
            Runnable then = afterSave;
            afterSave = null;
            afterSaveFailed = null;
            if (then != null) {
                then.run();
            }
            if (closeAfterSave) {
                onClose.run();
            }
        } else if (result.exitCode() == FileCommands.CHANGED_EXIT) {
            closeAfterSave = false;
            afterSave = null;
            failedSave();
            conflictBar.setVisible(true);
            conflictBar.setManaged(true);
            setStatus(t("not saved: changed on the server"), "editor-status-error");
        } else {
            closeAfterSave = false;
            afterSave = null;
            failedSave();
            setStatus(t("not saved: {0}", FileCommands.problem(result).lines().findFirst().orElse(""))
                    , "editor-status-error");
        }
        refreshState();
    }

    /** A save asked by a workbench did not happen: it is told. */
    private void failedSave() {
        Runnable failed = afterSaveFailed;
        afterSaveFailed = null;
        if (failed != null) {
            failed.run();
        }
    }

    private void reload() {
        if (isDirty()) {
            Button reload = danger(t("reload"), () -> {
                hideDialog();
                load();
            });
            showDialog(t("reload from the server?"), t("your changes to {0} will be lost.", name), reload);
        } else {
            load();
        }
    }

    /** Reads the start or the end of a file of an archive; the button pressed again stays pressed. */
    private void readPart(boolean tail) {
        (tail ? endPart : startPart).setSelected(true);
        if (tail == end && loaded != null && !loading) {
            return;
        }
        end = tail;
        load();
    }

    /** From reading to editing: the same text, now open to change. */
    private void startEditing() {
        if (loaded == null || loaded.failed() || loaded.readOnly()) {
            return;
        }
        reading = false;
        area.setEditable(true);
        refreshState();
        setViewing(false);
        if (overlay != null) {
            // Now that it can change, the workbench offers its fixes.
            readScript();
        }
    }

    /**
     * An SQLite database is not text: the server opens it read-only and says its schema and rows, which are drawn
     * the way an SQL file is.
     */
    private void loadDatabase() {
        setLoading(true);
        worker.execute(() -> {
            com.kubo.command.CommandEntry answer = browser.sqlite(path);
            Platform.runLater(() -> {
                setLoading(false);
                textBody.setVisible(false);
                textBody.setManaged(false);
                findField.setVisible(false);
                findField.setManaged(false);
                if (answer.output().contains(com.kubo.files.FileCommands.NO_SQLITE)) {
                    showMessage(t("no sqlite3 or python3 on the server"), "");
                    return;
                }
                if (!answer.success()) {
                    String why = answer.error().isBlank() ? t("exit {0}", answer.exitCode()) : answer.error().strip();
                    showMessage(t("cannot open this file"), why.lines().findFirst().orElse(""));
                    setStatus(why.lines().findFirst().orElse(""), "editor-status-error");
                    return;
                }
                viewHolder.getChildren().setAll(new com.kubo.ui.SchemaView(com.kubo.model.files.SqlSchema.fromSqlite(
                        answer.output(), com.kubo.files.FileCommands.COUNTS), "sqlite"));
                viewHolder.setVisible(true);
                viewHolder.setManaged(true);
                setStatus(t("opened {0}", CLOCK.format(Instant.now())), "editor-status");
                refreshState();
            });
        });
    }

    // State

    private void refreshState() {
        boolean dirty = isDirty();
        boolean editable = loaded != null && !loaded.failed() && !loaded.readOnly();
        saveButton.setDisable(!editable || !dirty || saving);
        saveButton.setVisible(!reading);
        saveButton.setManaged(!reading);
        boolean database = format.orElse(null) == com.kubo.ui.StructuredView.Format.SQLITE;
        editButton.setVisible(reading && !database && source == null);
        editButton.setManaged(reading && !database && source == null);
        editButton.setDisable(!editable);
        kicker.setText(reading ? t("read.scope") : t("edit.scope"));
        keysLabel.setText(reading ? t("ctrl+f find") : t("ctrl+s save  ·  ctrl+f find"));
        reloadButton.setDisable(loading || saving);
        boolean showsDirty = statusLabel.getStyleClass().contains("editor-status-dirty");
        boolean showsError = statusLabel.getStyleClass().contains("editor-status-error");
        if (dirty && !saving && !showsDirty && !showsError) {
            setStatus(t("● modified"), "editor-status-dirty");
        } else if (!dirty && showsDirty) {
            setStatus(com.kubo.i18n.Words.context("editor", "saved"), "editor-status");
        }
        onTitle.accept((dirty ? "● " : "") + name);
    }

    private void setStatus(String text, String styleClass) {
        statusLabel.getStyleClass().setAll("label", "editor-status", styleClass);
        statusLabel.setText(text);
    }

    private void setLoading(boolean value) {
        loading = value;
        loadingCard.setVisible(value);
        if (value) {
            setStatus(t("reading…"), "editor-status");
            messageCard.setVisible(false);
            startAnimation();
        }
    }

    private void startAnimation() {
        animation.start();
    }

    private void showMessage(String title, String text) {
        Label note = label(text, "lede");
        note.setWrapText(true);
        note.setMaxWidth(420);
        messageCard.getChildren().setAll(label(name, "series"), label(title, "host-key-host"), note);
        messageCard.setVisible(true);
    }

    private void showDialog(String title, String text, Button... actions) {
        Label note = label(text, "card-note");
        note.setWrapText(true);
        note.setMaxWidth(360);
        Button cancel = new Button(t("cancel"));
        cancel.getStyleClass().add("ghost-button");
        cancel.setOnAction(event -> {
            closeAfterSave = false;
            hideDialog();
        });
        HBox buttons = new HBox(16, actions);
        buttons.getChildren().add(cancel);
        buttons.setAlignment(Pos.CENTER_LEFT);
        VBox card = new VBox(12, label(title, "card-title"), note, buttons);
        card.getStyleClass().add("float-card");
        card.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        dialogLayer.getChildren().setAll(card);
        dialogLayer.setVisible(true);
        Platform.runLater(() -> actions[0].requestFocus());
    }

    private void hideDialog() {
        dialogLayer.setVisible(false);
        dialogLayer.getChildren().clear();
        area.requestFocus();
    }

    // Keys and find

    private void handleKey(KeyEvent event) {
        if (completion != null && completion.showing() && area.isFocused()) {
            switch (event.getCode()) {
                case DOWN -> {
                    completion.move(1);
                    event.consume();
                    return;
                }
                case UP -> {
                    completion.move(-1);
                    event.consume();
                    return;
                }
                case TAB, ENTER -> {
                    if (completion.take()) {
                        event.consume();
                        return;
                    }
                }
                case ESCAPE -> {
                    completion.hide();
                    event.consume();
                    return;
                }
                case LEFT, RIGHT, HOME, END, PAGE_UP, PAGE_DOWN -> completion.hide();
                default -> {
                }
            }
        }
        if (overlay != null && area.isFocused() && area.isEditable()) {
            if (event.isControlDown() && event.getCode() == KeyCode.SPACE) {
                propose(true);
                event.consume();
                return;
            }
            if (event.getCode() == KeyCode.ENTER && !event.isShortcutDown() && !event.isShiftDown()) {
                newLine();
                event.consume();
                return;
            }
        }
        if (event.getCode() == KeyCode.ESCAPE) {
            if (dialogLayer.isVisible()) {
                closeAfterSave = false;
                hideDialog();
            } else if (findField.isFocused()) {
                area.requestFocus();
            }
            event.consume();
        } else if (event.isShortcutDown() && event.getCode() == KeyCode.S) {
            save(false);
            event.consume();
        } else if (event.isShortcutDown() && event.getCode() == KeyCode.F) {
            String selected = area.getSelectedText();
            if (!selected.isEmpty() && selected.indexOf('\n') < 0) {
                findField.setText(selected);
            }
            findField.requestFocus();
            findField.selectAll();
            event.consume();
        } else if (event.getCode() == KeyCode.F3) {
            find(event.isShiftDown());
            event.consume();
        }
    }

    private void find(boolean backwards) {
        String query = findField.getText().toLowerCase(Locale.ROOT);
        findField.getStyleClass().remove("find-missing");
        if (query.isEmpty()) {
            return;
        }
        String text = area.getText().toLowerCase(Locale.ROOT);
        int index = backwards
                ? text.lastIndexOf(query, area.getSelection().getStart() - 1)
                : text.indexOf(query, area.getSelection().getEnd());
        if (index < 0) {
            index = backwards ? text.lastIndexOf(query) : text.indexOf(query);
        }
        if (index < 0) {
            findField.getStyleClass().add("find-missing");
            return;
        }
        area.selectRange(index, index + query.length());
        double y = PADDING_TOP + lineOf(index) * lineHeight;
        if (y < area.getScrollTop() + lineHeight || y > area.getScrollTop() + area.getHeight() - lineHeight * 3) {
            area.setScrollTop(clampScroll(y - area.getHeight() / 3));
        }
    }

    // Lines

    private void indexLines(String text) {
        int count = 1;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                count++;
            }
        }
        int[] starts = new int[count];
        int line = 1;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                starts[line++] = i + 1;
            }
        }
        lineStarts = starts;
        linesLabel.setText(count == 1 ? t("1 line") : t("{0} lines", count));
        updatePosition();
    }

    /**
     * The changed region (from the first to the last differing character) and each line's shape for the minimap.
     */
    private void analyzeChanges() {
        String text = area.getText();
        int lines = lineStarts.length;
        int[] indent = new int[lines];
        int[] length = new int[lines];
        for (int i = 0; i < lines; i++) {
            int start = lineStarts[i];
            int end = i + 1 < lines ? lineStarts[i + 1] - 1 : text.length();
            int spaces = 0;
            while (start + spaces < end && spaces < 60 && (text.charAt(start + spaces) == ' ' || text.charAt(start + spaces) == '\t')) {
                spaces++;
            }
            indent[i] = spaces;
            length[i] = end - start - spaces;
        }
        lineIndent = indent;
        lineLength = length;

        if (text.equals(savedText)) {
            changedFrom = -1;
            changedTo = -1;
        } else {
            int prefix = 0;
            int max = Math.min(text.length(), savedText.length());
            while (prefix < max && text.charAt(prefix) == savedText.charAt(prefix)) {
                prefix++;
            }
            int suffix = 0;
            while (suffix < max - prefix
                    && text.charAt(text.length() - 1 - suffix) == savedText.charAt(savedText.length() - 1 - suffix)) {
                suffix++;
            }
            changedFrom = lineOf(prefix);
            changedTo = Math.max(changedFrom, lineOf(Math.max(prefix, text.length() - suffix)));
        }
        sizeBadge.setText(Format.bytes(FileCommands.encode(text, loaded != null && loaded.crlf()).length));
        drawGutter();
        drawMinimap();
    }

    private int lineOf(int position) {
        int index = Arrays.binarySearch(lineStarts, position);
        return index >= 0 ? index : Math.max(0, -index - 2);
    }

    private void updatePosition() {
        int caret = Math.min(area.getCaretPosition(), area.getLength());
        int line = lineOf(caret);
        positionLabel.setText(t("ln {0}, col {1}", line + 1, caret - lineStarts[line] + 1));
    }

    // Drawing

    private void drawGutter() {
        double width = gutter.getWidth();
        double height = gutter.getHeight();
        if (width < 1 || height < 1) {
            return;
        }
        GraphicsContext gc = gutter.getGraphicsContext2D();
        gc.setGlobalAlpha(1);
        gc.setFill(GROUND);
        gc.fillRect(0, 0, width, height);
        gc.setStroke(RULE);
        gc.strokeLine(width - 0.5, 0, width - 0.5, height);
        if (loaded == null || loaded.failed()) {
            return;
        }
        double top = area.getScrollTop();
        int caretLine = lineOf(Math.min(area.getCaretPosition(), area.getLength()));
        int first = Math.max(0, (int) Math.floor((top - PADDING_TOP) / lineHeight));
        gc.setFont(GUTTER_FONT);
        gc.setTextAlign(TextAlignment.RIGHT);
        gc.setTextBaseline(VPos.CENTER);
        for (int i = first; i < lineStarts.length; i++) {
            double y = PADDING_TOP + i * lineHeight - top;
            if (y > height) {
                break;
            }
            if (i >= changedFrom && i <= changedTo) {
                gc.setFill(CHANGED);
                gc.fillRect(width - 4, y + 1, 2, lineHeight - 2);
            }
            gc.setFill(i == caretLine ? TEXT : MUTED);
            gc.fillText(String.valueOf(i + 1), width - 14, y + lineHeight / 2);
            if (scriptReading != null) {
                markLine(gc, i + 1, y);
            } else if (confReading != null) {
                markConfLine(gc, i + 1, y);
            }
        }
    }

    /**
     * Every line as a particle bar: its indent, its length, magenta where it changed; the frame shows what the
     * editor shows, and a light runs down while saving.
     */
    private void drawMinimap() {
        double width = minimap.getWidth();
        double height = minimap.getHeight();
        if (width < 1 || height < 1) {
            return;
        }
        GraphicsContext gc = minimap.getGraphicsContext2D();
        gc.setGlobalAlpha(1);
        gc.setFill(Color.web("#06060a"));
        gc.fillRect(0, 0, width, height);
        gc.setStroke(RULE);
        gc.strokeLine(0.5, 0, 0.5, height);
        if (loaded == null || loaded.failed()) {
            return;
        }
        int lines = Math.min(lineIndent.length, lineStarts.length);
        double pitch = Math.min(3, (height - 24) / Math.max(1, lines));
        for (int i = 0; i < lines; i++) {
            double y = 12 + i * pitch;
            if (y > height - 12) {
                break;
            }
            if (lineLength[i] <= 0) {
                continue;
            }
            boolean changed = i >= changedFrom && i <= changedTo;
            double x = 12 + lineIndent[i] * 1.6;
            double length = Math.min(lineLength[i], 80) * 1.05;
            gc.setFill(changed ? CHANGED : LINE);
            gc.setGlobalAlpha(changed ? 0.95 : 0.4 + 0.3 * hash(i));
            gc.fillRect(x, y, Math.max(1, Math.min(length, width - x - 8)), Math.max(0.8, pitch - (pitch >= 2 ? 1 : 0.2)));
        }

        double first = Math.max(0, (area.getScrollTop() - PADDING_TOP) / lineHeight);
        double shown = Math.max(1, area.getHeight() / lineHeight);
        double frameTop = 12 + first * pitch;
        double frameHeight = Math.max(6, Math.min(shown, lines) * pitch);
        gc.setGlobalAlpha(0.07);
        gc.setFill(BranchStyle.FOLDER);
        gc.fillRect(4, frameTop - 2, width - 8, frameHeight + 4);
        gc.setGlobalAlpha(0.85);
        gc.setStroke(BranchStyle.FOLDER);
        gc.setLineWidth(1);
        gc.strokeRect(4.5, frameTop - 1.5, width - 9, frameHeight + 3);

        double contentHeight = Math.min(height - 24, lines * pitch);
        if (saving) {
            double y = 12 + (clock * 0.8 % 1) * contentHeight;
            glow(gc, width / 2, y, BranchStyle.CODE);
        } else if (savedFlash >= 0 && clock - savedFlash < 1.2) {
            double t = (clock - savedFlash) / 1.2;
            gc.setGlobalAlpha((1 - t) * 0.35);
            gc.setFill(BranchStyle.CODE);
            gc.fillRect(2, 12, width - 4, contentHeight * Math.min(1, t * 2.5));
        }
        gc.setGlobalAlpha(1);
    }

    private void drawSparks() {
        double width = sparks.getWidth();
        double height = sparks.getHeight();
        GraphicsContext gc = sparks.getGraphicsContext2D();
        gc.clearRect(0, 0, width, height);
        if (!loading) {
            return;
        }
        double cx = width / 2;
        double cy = height / 2 - 8;
        for (int ring = 0; ring < 2; ring++) {
            double phase = (clock * 0.9 + ring * 0.5) % 1;
            double radius = 10 + phase * 40;
            gc.setStroke(BranchStyle.FOLDER);
            gc.setGlobalAlpha((1 - phase) * 0.55);
            gc.strokeOval(cx - radius, cy - radius, radius * 2, radius * 2);
        }
        for (int i = 0; i < 18; i++) {
            double angle = clock * 2.6 + i * Math.PI * 2 / 18;
            double radius = 22 + 5 * Math.sin(clock * 4 + i);
            gc.setFill(i % 3 == 0 ? BranchStyle.CODE : i % 3 == 1 ? BranchStyle.FOLDER : CHANGED);
            gc.setGlobalAlpha(0.3 + 0.7 * i / 18.0);
            gc.fillOval(cx + Math.cos(angle) * radius - 1.6, cy + Math.sin(angle) * radius - 1.6, 3.2, 3.2);
        }
        // Lines of text flowing in toward the centre.
        for (int j = 0; j < 7; j++) {
            double t = (clock * 0.7 + j / 7.0) % 1;
            double y = cy - 30 + j * 10;
            gc.setGlobalAlpha((1 - t) * 0.5);
            gc.setFill(LINE);
            gc.fillRect(width - 20 - t * (width / 2 - 40), y, 14 + 10 * hash(j), 1.5);
        }
        gc.setGlobalAlpha(0.6 + 0.4 * Math.sin(clock * 4));
        gc.setFill(Color.web("#6e6e7d"));
        gc.setFont(SMALL_FONT);
        gc.setTextAlign(TextAlignment.CENTER);
        gc.setTextBaseline(VPos.CENTER);
        gc.fillText(t("reading"), cx, cy + 58);
        gc.setGlobalAlpha(1);
    }

    private static void glow(GraphicsContext gc, double x, double y, Color color) {
        gc.setFill(color);
        gc.setGlobalAlpha(0.25);
        gc.fillOval(x - 9, y - 9, 18, 18);
        gc.setGlobalAlpha(0.95);
        gc.fillOval(x - 2, y - 2, 4, 4);
        gc.setGlobalAlpha(0.5);
        gc.fillRect(8, y - 0.5, gc.getCanvas().getWidth() - 16, 1);
    }

    private void scrollFromMinimap(MouseEvent event) {
        int lines = lineStarts.length;
        double pitch = Math.min(3, (minimap.getHeight() - 24) / Math.max(1, lines));
        double line = (event.getY() - 12) / pitch;
        area.setScrollTop(clampScroll(PADDING_TOP + line * lineHeight - area.getHeight() / 2));
    }

    // Scripts

    /** A shell script, by its name or by its first line. */
    static boolean isScript(String name, String text) {
        if (name.endsWith(".sh") || name.endsWith(".bash")) {
            return true;
        }
        String first = text == null ? "" : text.lines().findFirst().orElse("");
        return first.startsWith("#!") && first.matches("#!\\s*\\S*(/|env\\s+)(ba|da|z|k)?sh\\b.*");
    }

    /** The workbench for a script: colours, the margin's signs, the panel beside, proposals. Once. */
    private void startScript(String text) {
        if (overlay == null) {
            overlay = new ShellOverlay(area, TEXT_FONT, lineHeight);
            areaStack.getChildren().add(overlay);
            completion = new CompletionBox(this::takeProposal);
            popupLayer.getChildren().add(completion);
            panel = new ScriptPanel(scriptHost(), browser, worker, path);
            textBody.getChildren().add(panel);
            panelToggle.setVisible(true);
            panelToggle.setManaged(true);
            // Narrow, the text keeps the room: the panel already draws the whole script.
            Node minimapPane = textBody.getChildren().get(2);
            Runnable fit = () -> {
                boolean room = textBody.getWidth() - (panel.isVisible() ? ScriptPanel.WIDTH : 0) > 860;
                minimapPane.setVisible(room);
                minimapPane.setManaged(room);
            };
            textBody.widthProperty().addListener((observable, before, now) -> fit.run());
            panel.visibleProperty().addListener((observable, before, now) -> fit.run());
            fit.run();
            area.focusedProperty().addListener((observable, before, now) -> {
                if (!now) {
                    completion.hide();
                }
            });
        }
        overlay.setText(text);
        readScript();
        if (browser != null) {
            panel.check();
            worker.execute(() -> {
                String found = browser.account().map(com.kubo.model.files.Account::home).orElse("");
                Platform.runLater(() -> home = found);
            });
        }
    }

    private ScriptPanel.Host scriptHost() {
        return new ScriptPanel.Host() {
            @Override
            public String text() {
                return area.getText();
            }

            @Override
            public int caret() {
                return area.getCaretPosition();
            }

            @Override
            public void goToLine(int line) {
                FileEditor.this.goToLine(line);
            }

            @Override
            public void replace(int from, int to, String text) {
                if (!area.isEditable()) {
                    return;
                }
                area.replaceText(Math.max(0, from), Math.min(area.getLength(), to), text);
                area.requestFocus();
            }

            @Override
            public boolean dirty() {
                return isDirty();
            }

            @Override
            public void save(Runnable then) {
                afterSave = then;
                FileEditor.this.save(false);
                if (!saving) {
                    afterSave = null;
                }
            }

            @Override
            public void checked() {
                markScript();
            }

            @Override
            public boolean editable() {
                return area.isEditable();
            }

            @Override
            public void revealSecrets(boolean shown) {
                secretsShown = shown;
                hideSecrets();
            }

            @Override
            public void runningLine(int line) {
                runningLine = line;
                drawGutter();
            }
        };
    }

    /** The secrets of the text put out of sight in its picture, unless asked to show them. */
    private void hideSecrets() {
        if (overlay == null || scriptReading == null && confReading == null) {
            return;
        }
        java.util.List<int[]> ranges = new java.util.ArrayList<>();
        if (!secretsShown) {
            for (com.kubo.shell.ShellSecrets.Secret secret : confReading != null ? confReading.secrets()
                    : scriptReading.secrets()) {
                ranges.add(new int[]{secret.start(), secret.end()});
            }
        }
        overlay.setHidden(ranges);
    }

    /** Reads the script again, as it is now. */
    private void readScript() {
        if (confPanel != null) {
            readConf();
            return;
        }
        if (overlay == null) {
            return;
        }
        scriptReading = com.kubo.shell.ScriptReading.read(area.getText(), name);
        hideSecrets();
        panel.update(scriptReading);
        markScript();
        showLineReading();
    }

    /** The words the shell, shellcheck and Kubo found wrong, underlined; the margin drawn again. */
    private void markScript() {
        if (overlay == null) {
            return;
        }
        java.util.List<ShellOverlay.Mark> marks = new java.util.ArrayList<>();
        com.kubo.shell.ScriptCheck.Result check = panel.lastCheck();
        if (check != null) {
            check.syntax().forEach(problem -> marks.add(new ShellOverlay.Mark(problem.line(), 0,
                    com.kubo.ui.KuboCard.RED)));
            check.lint().forEach(problem -> marks.add(new ShellOverlay.Mark(problem.line(), problem.column(),
                    problem.level().equals("error") ? com.kubo.ui.KuboCard.RED : com.kubo.ui.KuboCard.AMBER)));
        }
        if (scriptReading != null) {
            for (com.kubo.shell.ScriptReading.Finding finding : scriptReading.findings()) {
                if (finding.kind() == com.kubo.shell.ScriptReading.Finding.Kind.RM_UNQUOTED
                        || finding.kind() == com.kubo.shell.ScriptReading.Finding.Kind.RM_EMPTY) {
                    marks.add(new ShellOverlay.Mark(finding.line(), 0, com.kubo.ui.KuboCard.RED));
                }
            }
        }
        overlay.setMarks(marks);
        drawGutter();
    }

    /** In the margin, a line's sign: what it does, in its colour; a bar where something is wrong. */
    private void markLine(GraphicsContext gc, int line, double y) {
        com.kubo.shell.ScriptReading.Act.Kind kind = scriptReading.lines().get(line);
        if (ScriptLook.marked(kind)) {
            com.kubo.ui.Flow.sign(gc, ScriptLook.glyph(kind), 6, y + (lineHeight - 10) / 2, 10,
                    ScriptLook.colour(kind));
        }
        javafx.scene.paint.Color bar = null;
        com.kubo.shell.ScriptCheck.Result check = panel.lastCheck();
        if (check != null && check.syntax().stream().anyMatch(problem -> problem.line() == line)) {
            bar = com.kubo.ui.KuboCard.RED;
        } else if (scriptReading.findingLines().contains(line) && line > 1
                || check != null && check.lint().stream().anyMatch(problem -> problem.line() == line)) {
            bar = com.kubo.ui.KuboCard.AMBER;
        }
        if (bar != null) {
            gc.setFill(bar);
            gc.fillRect(0, y + 2, 2, lineHeight - 4);
        }
        if (line == runningLine) {
            // The line a run has reached: a cyan block at the edge, like the terminal's cursor.
            gc.setFill(com.kubo.ui.KuboCard.CYAN);
            gc.fillRect(0, y + 1, 4, lineHeight - 2);
        }
    }

    private void gutterClicked(MouseEvent event) {
        if (loaded == null || loaded.failed()) {
            return;
        }
        int line = (int) Math.floor((event.getY() + area.getScrollTop() - PADDING_TOP) / lineHeight);
        if (line >= 0 && line < lineStarts.length) {
            goToLine(line + 1);
        }
    }

    /**
     * A scroll the text can really take: past its end the text area stops moving but keeps the asked value, and
     * the margin and the colours, drawn from that value, would slide away from the lines.
     */
    private double clampScroll(double wanted) {
        double most = Math.max(0, PADDING_TOP * 2 + lineStarts.length * lineHeight - area.getHeight());
        return Math.max(0, Math.min(wanted, most));
    }

    /** The caret at the start of a line, counted from 1, the line chosen and shown. */
    void goToLine(int line) {
        int index = Math.max(0, Math.min(lineStarts.length - 1, line - 1));
        int start = lineStarts[index];
        int end = index + 1 < lineStarts.length ? lineStarts[index + 1] - 1 : area.getLength();
        area.selectRange(end, start);
        double y = PADDING_TOP + index * lineHeight;
        if (y < area.getScrollTop() + lineHeight || y > area.getScrollTop() + area.getHeight() - lineHeight * 3) {
            area.setScrollTop(clampScroll(y - area.getHeight() / 3));
        }
        area.requestFocus();
    }

    /** Under the text, what the caret's line does: its action, its command, what it acts on. */
    private void showLineReading() {
        lineReading.getChildren().clear();
        if (confReading != null) {
            showConfLine();
            return;
        }
        if (scriptReading == null) {
            return;
        }
        int line = lineOf(Math.min(area.getCaretPosition(), area.getLength())) + 1;
        java.util.List<com.kubo.shell.ScriptReading.Act> acts = scriptReading.actsOn(line);
        com.kubo.shell.ScriptReading.Act strongest = null;
        for (com.kubo.shell.ScriptReading.Act act : acts) {
            if (strongest == null || act.kind().ordinal() < strongest.kind().ordinal()) {
                strongest = act;
            }
        }
        if (strongest == null || !ScriptLook.marked(strongest.kind())) {
            return;
        }
        String word = ScriptLook.word(strongest.kind());
        Label tag = com.kubo.ui.KuboCard.pill(word.toUpperCase(Locale.ROOT), ScriptLook.colour(strongest.kind()));
        String targets = String.join("  ·  ", strongest.targets());
        Label what = label(com.kubo.shell.ShellSecrets.mask((strongest.sudo() ? "sudo " : "") + strongest.command()
                + (targets.isEmpty() ? "" : "  " + targets)), "editor-status");
        what.setMinWidth(0);
        what.setTextOverrun(javafx.scene.control.OverrunStyle.ELLIPSIS);
        lineReading.getChildren().addAll(tag, what);
    }

    /** A new line keeps the indentation of the one before, one step more after "then", "do", "{". */
    private void newLine() {
        String text = area.getText();
        int caret = area.getCaretPosition();
        int start = text.lastIndexOf('\n', Math.max(0, caret - 1)) + 1;
        if (caret == 0) {
            start = 0;
        }
        String line = text.substring(start, caret);
        int k = 0;
        while (k < line.length() && (line.charAt(k) == ' ' || line.charAt(k) == '\t')) {
            k++;
        }
        String indent = line.substring(0, k);
        String code = line.strip();
        if (confKind != null) {
            if (code.endsWith("{")) {
                indent += indent.contains("\t") ? "\t" : "    ";
            }
            area.replaceSelection("\n" + indent);
            return;
        }
        if (code.endsWith("then") || code.endsWith("do") || code.endsWith("{") || code.endsWith("else")
                || code.matches(".*\\bin$") || code.endsWith(")") && code.matches("[^()]*\\)$")
                && !code.startsWith("(")) {
            indent += indent.contains("\t") ? "\t" : "  ";
        }
        area.replaceSelection("\n" + indent);
    }

    // Proposals

    /**
     * Proposes what fits where the caret is. Typed one character at a time, it shows only when something fits
     * well; asked with Ctrl+Space, it shows whatever fits.
     */
    private void propose(boolean asked) {
        propose(asked, false);
    }

    private void propose(boolean asked, boolean anyway) {
        if (overlay == null || !anyway && (!area.isFocused() || !area.isEditable())) {
            return;
        }
        if (confKind != null) {
            proposeConf(asked);
            return;
        }
        String text = area.getText();
        int caret = area.getCaretPosition();
        if (area.getSelection().getLength() > 0) {
            completion.hide();
            return;
        }
        com.kubo.shell.ShellCompletion.Ask ask = com.kubo.shell.ShellCompletion.at(text, caret);
        boolean shown = completion.showing();
        String prefix = ask.prefix();
        boolean worth = switch (ask.context()) {
            case COMMAND -> prefix.length() >= 2;
            case OPTION -> prefix.length() >= 1;
            case WORD -> prefix.length() >= 1;
            case VARIABLE -> prefix.length() >= 1;
            case PATH -> true;
            case NONE -> false;
        };
        if (!asked && !shown && !(worth && typedOne)) {
            return;
        }
        if (!asked && shown && ask.context() == com.kubo.shell.ShellCompletion.Context.NONE) {
            completion.hide();
            return;
        }
        javafx.geometry.Point2D at = popupLayer.sceneToLocal(overlay.localToScene(overlay.caretPoint()));
        if (ask.context() == com.kubo.shell.ShellCompletion.Context.PATH) {
            String folder = com.kubo.shell.ShellCompletion.folderToList(ask.folder(), home,
                    path.substring(0, Math.max(1, path.lastIndexOf('/'))), scriptReading);
            java.util.List<RemoteEntry> known = folders.get(folder);
            if (folder.isEmpty() || known == null && browser == null) {
                completion.hide();
                return;
            }
            if (known == null) {
                completion.waitFor(t("reading {0}…", folder), at.getX(), at.getY());
                worker.execute(() -> {
                    com.kubo.model.files.DirectoryListing listing = browser.list(folder);
                    java.util.List<RemoteEntry> entries = listing.failed() ? java.util.List.of() : listing.entries();
                    Platform.runLater(() -> {
                        folders.put(folder, entries);
                        if (completion.showing()) {
                            propose(true);
                        }
                    });
                });
                return;
            }
            java.util.List<String> folderNames = new java.util.ArrayList<>();
            java.util.List<String> fileNames = new java.util.ArrayList<>();
            for (RemoteEntry entry : known) {
                (entry.type() == RemoteEntry.Type.DIRECTORY ? folderNames : fileNames).add(entry.name());
            }
            completion.show(com.kubo.shell.ShellCompletion.paths(ask, folderNames, fileNames), at.getX(), at.getY());
            return;
        }
        com.kubo.shell.ScriptCheck.Result check = panel.lastCheck();
        java.util.List<com.kubo.shell.ShellCompletion.Item> items = com.kubo.shell.ShellCompletion.items(ask,
                scriptReading, check == null ? java.util.Set.of() : check.commands());
        if (!asked && items.size() == 1 && items.get(0).insert().equals(prefix)) {
            completion.hide();
            return;
        }
        completion.show(items, at.getX(), at.getY());
    }

    /** Puts a proposal in place of the word being typed; a folder proposes its own names next. */
    private void takeProposal(com.kubo.shell.ShellCompletion.Item item) {
        if (confKind != null) {
            takeConfProposal(item);
            return;
        }
        String text = area.getText();
        int caret = area.getCaretPosition();
        com.kubo.shell.ShellCompletion.Ask ask = com.kubo.shell.ShellCompletion.at(text, caret);
        int lineStart = text.lastIndexOf('\n', Math.max(0, ask.from() - 1)) + 1;
        int k = lineStart;
        while (k < text.length() && (text.charAt(k) == ' ' || text.charAt(k) == '\t')) {
            k++;
        }
        String insert = com.kubo.shell.ShellCompletion.indented(item.insert(), text.substring(lineStart, k));
        int mark = insert.indexOf(com.kubo.shell.ShellCompletion.CARET);
        insert = insert.replace(String.valueOf(com.kubo.shell.ShellCompletion.CARET), "");
        area.replaceText(ask.from(), caret, insert);
        area.positionCaret(ask.from() + (mark >= 0 ? mark : insert.length()));
        if (item.type() == com.kubo.shell.ShellCompletion.ItemKind.FOLDER) {
            Platform.runLater(() -> propose(true));
        }
    }


    // Configuration files

    /** The workbench for a configuration file: colours, the margin's signs, the panel beside, proposals. Once. */
    private void startConf(com.kubo.conf.ConfKind kind, String text) {
        if (overlay == null) {
            confKind = kind;
            overlay = new ShellOverlay(area, TEXT_FONT, lineHeight, ConfLook.cutter(kind), ScriptLook.WORD);
            areaStack.getChildren().add(overlay);
            completion = new CompletionBox(this::takeProposal);
            popupLayer.getChildren().add(completion);
            confPanel = new ConfPanel(confHost(), browser, worker, path, kind);
            textBody.getChildren().add(confPanel);
            panelToggle.setVisible(true);
            panelToggle.setManaged(true);
            // Narrow, the text keeps the room: the panel already draws the whole file.
            Node minimapPane = textBody.getChildren().get(2);
            Runnable fit = () -> {
                boolean room = textBody.getWidth() - (confPanel.isVisible() ? ConfPanel.WIDTH : 0) > 860;
                minimapPane.setVisible(room);
                minimapPane.setManaged(room);
            };
            textBody.widthProperty().addListener((observable, before, now) -> fit.run());
            confPanel.visibleProperty().addListener((observable, before, now) -> fit.run());
            fit.run();
            area.focusedProperty().addListener((observable, before, now) -> {
                if (!now) {
                    completion.hide();
                }
            });
        }
        overlay.setText(text);
        readConf();
        if (browser != null) {
            confPanel.check();
        }
    }

    private ConfPanel.Host confHost() {
        return new ConfPanel.Host() {
            @Override
            public String text() {
                return area.getText();
            }

            @Override
            public int caret() {
                return area.getCaretPosition();
            }

            @Override
            public void goToLine(int line) {
                FileEditor.this.goToLine(line);
            }

            @Override
            public void replace(int from, int to, String text) {
                if (!area.isEditable()) {
                    return;
                }
                area.replaceText(Math.max(0, from), Math.min(area.getLength(), to), text);
                area.requestFocus();
            }

            @Override
            public boolean dirty() {
                return isDirty();
            }

            @Override
            public void save(Consumer<Boolean> then) {
                afterSave = () -> then.accept(true);
                afterSaveFailed = () -> then.accept(false);
                FileEditor.this.save(false);
                if (!saving) {
                    afterSave = null;
                    afterSaveFailed = null;
                    then.accept(false);
                }
            }

            @Override
            public String savedText() {
                return savedText;
            }

            @Override
            public void writeBack(String text, Consumer<Boolean> done) {
                FileEditor.this.writeBack(text, done);
            }

            @Override
            public void checked() {
                markConf();
            }

            @Override
            public boolean editable() {
                return area.isEditable();
            }

            @Override
            public void revealSecrets(boolean shown) {
                secretsShown = shown;
                hideSecrets();
            }
        };
    }

    /**
     * Writes a text over the file on the server, the text being edited left as it is: it shows unsaved again. Used
     * to put the previous version back when a program refuses the new one.
     */
    private void writeBack(String text, Consumer<Boolean> done) {
        if (browser == null || loaded == null || loaded.failed()) {
            done.accept(false);
            return;
        }
        saving = true;
        setStatus(t("putting the previous version back…"), "editor-status");
        refreshState();
        startAnimation();
        worker.execute(() -> {
            CommandEntry result = browser.write(path, text, loaded.crlf(), Optional.of(version));
            Platform.runLater(() -> {
                saving = false;
                if (result.success()) {
                    savedText = text;
                    version = FileCommands.parseVersion(result).orElse(version);
                    setStatus(t("previous version back {0}", CLOCK.format(Instant.now())), "editor-status-error");
                    analyzeChanges();
                } else {
                    setStatus(t("not put back: {0}", FileCommands.problem(result).lines().findFirst().orElse("")),
                            "editor-status-error");
                }
                refreshState();
                done.accept(result.success());
            });
        });
    }

    /** Reads the configuration file again, as it is now. */
    private void readConf() {
        if (confPanel == null) {
            return;
        }
        confReading = com.kubo.conf.ConfReading.read(confKind, path, area.getText());
        hideSecrets();
        confPanel.update(confReading);
        markConf();
        showLineReading();
    }

    /** The lines the reading and the server found wrong: underlined, and a bar in the margin. */
    private void markConf() {
        if (overlay == null || confReading == null) {
            return;
        }
        java.util.Map<Integer, Color> bars = new java.util.HashMap<>();
        java.util.List<ShellOverlay.Mark> marks = new java.util.ArrayList<>();
        for (com.kubo.conf.ConfReading.Finding finding : confReading.findings()) {
            if (finding.line() <= 0 || finding.kind() == com.kubo.conf.ConfReading.Kind.CRLF) {
                continue;
            }
            switch (finding.level()) {
                case RISK -> {
                    bars.put(finding.line(), com.kubo.ui.KuboCard.RED);
                    marks.add(new ShellOverlay.Mark(finding.line(), 0, com.kubo.ui.KuboCard.RED));
                }
                case WARN -> bars.putIfAbsent(finding.line(), com.kubo.ui.KuboCard.AMBER);
                case NOTE -> {
                }
            }
        }
        confPanel.liveMarks().forEach((line, colour) -> {
            if (colour.equals(com.kubo.ui.KuboCard.RED)) {
                bars.put(line, colour);
                marks.add(new ShellOverlay.Mark(line, 0, colour));
            } else {
                bars.putIfAbsent(line, colour);
            }
        });
        confBars = bars;
        overlay.setMarks(marks);
        drawGutter();
    }

    /** In the margin, a line's sign: what it opens or names, in its colour; a bar where something is wrong. */
    private void markConfLine(GraphicsContext gc, int line, double y) {
        com.kubo.conf.ConfReading.Sign sign = confReading.signs().get(line);
        if (sign != null && ConfLook.marked(sign)) {
            com.kubo.ui.Flow.sign(gc, ConfLook.glyph(sign), 6, y + (lineHeight - 10) / 2, 10, ConfLook.colour(sign));
        }
        Color bar = confBars.get(line);
        if (bar != null) {
            gc.setFill(bar);
            gc.fillRect(0, y + 2, 2, lineHeight - 4);
        }
    }

    /** Under the text, what the caret's line does: a door, a name, where it sends, what it reads. */
    private void showConfLine() {
        int line = lineOf(Math.min(area.getCaretPosition(), area.getLength())) + 1;
        com.kubo.conf.ConfReading.Say say = confReading.says().get(line);
        if (say == null) {
            return;
        }
        Label tag = com.kubo.ui.KuboCard.pill(ConfLook.word(say.sign()).toUpperCase(Locale.ROOT),
                ConfLook.colour(say.sign()));
        Label what = label(com.kubo.shell.ShellSecrets.mask(secretsShown ? say.detail()
                : confReading.masked(say.detail())), "editor-status");
        what.setMinWidth(0);
        what.setTextOverrun(javafx.scene.control.OverrunStyle.ELLIPSIS);
        lineReading.getChildren().addAll(tag, what);
    }

    /** Proposes the keys, sections and values that fit where the caret is. */
    private void proposeConf(boolean asked) {
        String text = area.getText();
        int caret = area.getCaretPosition();
        if (area.getSelection().getLength() > 0) {
            completion.hide();
            return;
        }
        com.kubo.conf.ConfWords.Ask ask = com.kubo.conf.ConfWords.at(confKind, text, caret);
        boolean shown = completion.showing();
        if (ask == null) {
            completion.hide();
            return;
        }
        boolean worth = ask.bracket() || (ask.key() ? ask.prefix().length() >= 2 : ask.prefix().length() >= 1);
        if (!asked && !shown && !(worth && typedOne)) {
            return;
        }
        java.util.List<com.kubo.shell.ShellCompletion.Item> items = com.kubo.conf.ConfWords.complete(confKind, text,
                caret);
        if (items.isEmpty() || !asked && items.size() == 1 && items.get(0).label().equals(ask.prefix())) {
            completion.hide();
            return;
        }
        javafx.geometry.Point2D at = popupLayer.sceneToLocal(overlay.localToScene(overlay.caretPoint()));
        completion.show(items, at.getX(), at.getY());
    }

    /** Puts a key, a section or a value in place of the word being typed; a key then proposes its values. */
    private void takeConfProposal(com.kubo.shell.ShellCompletion.Item item) {
        String text = area.getText();
        int caret = area.getCaretPosition();
        com.kubo.conf.ConfWords.Ask ask = com.kubo.conf.ConfWords.at(confKind, text, caret);
        if (ask == null) {
            return;
        }
        int lineStart = text.lastIndexOf('\n', Math.max(0, ask.from() - 1)) + 1;
        int k = lineStart;
        while (k < text.length() && (text.charAt(k) == ' ' || text.charAt(k) == '\t')) {
            k++;
        }
        String insert = com.kubo.shell.ShellCompletion.indented(item.insert(), text.substring(lineStart, k));
        String after = text.substring(caret);
        // What already follows is not written twice: the "]" of a section, the "=" of a key.
        boolean skip = insert.endsWith("]") && after.startsWith("]") || insert.endsWith("=") && after.startsWith("=");
        if (skip) {
            insert = insert.substring(0, insert.length() - 1);
        }
        int mark = insert.indexOf(com.kubo.shell.ShellCompletion.CARET);
        insert = insert.replace(String.valueOf(com.kubo.shell.ShellCompletion.CARET), "");
        area.replaceText(ask.from(), caret, insert);
        area.positionCaret(ask.from() + (mark >= 0 ? mark : insert.length() + (skip ? 1 : 0)));
        if (ask.key() && !ask.bracket() && !com.kubo.conf.ConfWords.values(confKind,
                item.label()).isEmpty()) {
            Platform.runLater(() -> propose(true));
        }
    }

    // Building blocks

    private HBox buildHeader() {
        Label wordmark = com.kubo.ui.RootButton.wordmark();
        HBox brand = new HBox(wordmark);
        brand.setAlignment(Pos.BOTTOM_LEFT);

        kicker.setText(reading ? t("read.scope") : t("edit.scope"));
        Label title = label(name, "files-title");
        Label pathLabel = label(path, "mono-muted");
        VBox names = new VBox(1, title, pathLabel);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        findField.getStyleClass().add("find-field");
        findField.setPromptText(t("find  (ctrl+f)"));
        findField.setOnAction(event -> find(false));
        findField.textProperty().addListener((observable, previous, text) -> findField.getStyleClass().remove("find-missing"));

        reloadButton.getStyleClass().add("ghost-button");
        reloadButton.setOnAction(event -> reload());
        saveButton.getStyleClass().addAll("primary-button", "compact-button");
        saveButton.setOnAction(event -> save(false));

        editButton.getStyleClass().addAll("primary-button", "compact-button");
        editButton.setOnAction(event -> startEditing());
        HBox header = new HBox(20, brand, kicker, names, spacer, findField, reloadButton, editButton, saveButton);
        panelToggle.getStyleClass().add("kfilter");
        panelToggle.setFocusTraversable(false);
        panelToggle.setSelected(true);
        panelToggle.setVisible(false);
        panelToggle.setManaged(false);
        panelToggle.setOnAction(event -> {
            Node side = panel != null ? panel : confPanel;
            if (side != null) {
                side.setVisible(panelToggle.isSelected());
                side.setManaged(panelToggle.isSelected());
            }
        });
        header.getChildren().add(header.getChildren().indexOf(findField), panelToggle);
        if (source != null) {
            // Out of an archive, a file is read from its start or from its end, a few megabytes at most.
            for (javafx.scene.control.ToggleButton part : new javafx.scene.control.ToggleButton[]{startPart, endPart}) {
                part.getStyleClass().add("kfilter");
                part.setFocusTraversable(false);
                part.setToggleGroup(partGroup);
            }
            startPart.setSelected(true);
            startPart.setOnAction(event -> readPart(false));
            endPart.setOnAction(event -> readPart(true));
            HBox parts = new HBox(4, startPart, endPart);
            parts.setAlignment(Pos.CENTER_LEFT);
            header.getChildren().add(header.getChildren().indexOf(findField), parts);
        }
        if (format.isPresent() && format.get() != com.kubo.ui.StructuredView.Format.SQLITE) {
            for (javafx.scene.control.ToggleButton mode : new javafx.scene.control.ToggleButton[]{viewMode, textMode}) {
                mode.getStyleClass().add("kfilter");
                mode.setFocusTraversable(false);
                mode.setToggleGroup(modeGroup);
            }
            textMode.setSelected(true);
            viewMode.setOnAction(event -> setViewing(true));
            textMode.setOnAction(event -> setViewing(false));
            HBox modes = new HBox(4, viewMode, textMode);
            modes.setAlignment(Pos.CENTER_LEFT);
            header.getChildren().add(header.getChildren().indexOf(findField), modes);
        }
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(20, 40, 8, 36));
        return header;
    }

    private HBox buildInfoRow() {
        readOnlyBadge.getStyleClass().add("badge-alert");
        readOnlyBadge.setVisible(false);
        readOnlyBadge.setManaged(false);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox row = new HBox(8, sizeBadge, encodingBadge, endingBadge, readOnlyBadge, spacer, statusLabel);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(0, 40, 12, 36));
        return row;
    }

    private HBox buildConflictBar() {
        Label text = label(t("changed on the server since opened"), "card-problem");
        text.setWrapText(true);
        HBox.setHgrow(text, Priority.ALWAYS);
        Button overwrite = danger(t("overwrite with mine"), () -> save(true));
        Button reload = new Button(t("reload theirs"));
        reload.getStyleClass().add("ghost-button");
        reload.setOnAction(event -> reload());
        HBox bar = new HBox(18, text, reload, overwrite);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("conflict-bar");
        bar.setVisible(false);
        bar.setManaged(false);
        return bar;
    }

    private static Pane canvasPane(Canvas canvas, double width, Runnable redraw) {
        Pane pane = new Pane(canvas) {
            @Override
            protected void layoutChildren() {
                canvas.setWidth(getWidth());
                canvas.setHeight(getHeight());
                redraw.run();
            }
        };
        pane.setPrefWidth(width);
        pane.setMinWidth(width);
        return pane;
    }

    private static double measureLineHeight() {
        Text one = new Text("Ag");
        one.setFont(TEXT_FONT);
        Text two = new Text("Ag\nAg");
        two.setFont(TEXT_FONT);
        return two.getLayoutBounds().getHeight() - one.getLayoutBounds().getHeight();
    }

    private static double hash(int value) {
        int mixed = value * 0x9E3779B1;
        mixed ^= mixed >>> 15;
        return (mixed & 0xffff) / 65535.0;
    }

    private static Button primary(String text, Runnable action) {
        Button button = new Button(text);
        button.getStyleClass().addAll("primary-button", "compact-button");
        button.setOnAction(event -> action.run());
        return button;
    }

    private static Button danger(String text, Runnable action) {
        Button button = new Button(text);
        button.getStyleClass().add("danger-button");
        button.setOnAction(event -> action.run());
        return button;
    }

    private static Label badge(String text) {
        return label(text, "badge");
    }

    private static Label label(String text, String styleClass) {
        Label label = new Label(text);
        label.getStyleClass().add(styleClass);
        return label;
    }

    /**
     * For previews: the nodes whose layout must settle before a snapshot.
     */
    Node area() {
        return area;
    }

    /**
     * For previews: a script's workbench as it is once read and checked, on one of its tabs, the caret on a line.
     */
    void settleScript(com.kubo.shell.ScriptCheck.Result check, int tab, int caretLine) {
        if (overlay == null) {
            return;
        }
        readingPause.stop();
        readScript();
        panel.showCheck(check);
        panel.showTab(tab);
        area.positionCaret(lineStarts[Math.max(0, Math.min(lineStarts.length - 1, caretLine - 1))]);
        showLineReading();
        applyCss();
        layout();
        overlay.paintNow();
        drawGutter();
    }

    /**
     * For previews: a configuration file's workbench as it is once read and checked, on one of its tabs, the caret
     * on a line.
     */
    void settleConf(com.kubo.conf.ConfCheck.Result check, int tab, int caretLine) {
        if (confPanel == null) {
            return;
        }
        readingPause.stop();
        readConf();
        if (check != null) {
            confPanel.showCheck(check);
        }
        confPanel.showTab(tab);
        area.positionCaret(lineStarts[Math.max(0, Math.min(lineStarts.length - 1, caretLine - 1))]);
        showLineReading();
        applyCss();
        layout();
        overlay.paintNow();
        drawGutter();
    }

    /** For previews: the configuration workbench's panel. */
    ConfPanel confPanel() {
        return confPanel;
    }

    /** For previews: a folder's names, as if read from the server. */
    void knowFolder(String folder, java.util.List<RemoteEntry> entries) {
        folders.put(folder, entries);
    }

    /** For previews: the workbench's panel. */
    ScriptPanel scriptPanel() {
        return panel;
    }

    /** For previews: the proposals as they show with the caret at this place. */
    void proposeAt(int caret) {
        area.positionCaret(caret);
        typedOne = true;
        propose(true, true);
        applyCss();
        layout();
        overlay.paintNow();
    }

    /** For previews: the colours painted now, rather than at the next pulse. */
    void paintScript() {
        if (overlay != null) {
            applyCss();
            layout();
            overlay.paintNow();
            drawGutter();
        }
    }
}
