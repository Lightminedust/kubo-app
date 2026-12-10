package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;

import com.kubo.files.FileBrowser;
import com.kubo.model.files.Account;
import com.kubo.model.files.RemoteEntry;
import com.kubo.ui.scope.Format;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;
import java.util.concurrent.Executor;

/**
 * The right tile of the file manager: what the picked entry is and what the account may do with it, the size of a
 * folder measured when it is picked, and what the colours of the tree mean.
 */
final class DetailsPanel extends VBox {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("EEE d MMM yyyy  HH:mm", Locale.ENGLISH)
            .withZone(ZoneId.systemDefault());

    private final FileBrowser browser;
    private final Executor worker;
    private final BranchCanvas canvas;

    private final Region square = new Region();
    private final Label nameLabel = new Label("–");
    private final Label kindLabel = new Label();
    private final Label pathValue = new Label();
    private final Label accessValue = new Label();
    private final Label sizeValue = value();
    private final Label itemsValue = value();
    private final Label modifiedValue = value();
    private final Label permissionsValue = value();
    private final Label ownerValue = value();
    private final Label linkValue = value();
    private final HBox linkRow;
    private final HBox itemsRow;

    private final Map<String, Long> measured = new HashMap<>();
    private final Set<String> measuring = new HashSet<>();
    private String selectedPath;
    private final HBox gitRow;
    private Runnable openRepository = () -> { };
    private final HBox composeRow;
    private Runnable openCompose = () -> { };
    /** What an archive read holds, on its own row. */
    private final Label archiveValue = value();
    private final HBox archiveRow;
    private Archives archives;
    private Runnable onProperties = () -> { };

    /**
     * @param browser null without a server (previews): folder sizes are then not measured
     */
    DetailsPanel(FileBrowser browser, Executor worker, BranchCanvas canvas) {
        this.browser = browser;
        this.worker = worker;
        this.canvas = canvas;

        square.setMinSize(10, 10);
        square.setMaxSize(10, 10);
        square.setStyle("-fx-background-color: #3a3a4a;");
        nameLabel.getStyleClass().add("kpanel-name");
        nameLabel.setWrapText(true);
        nameLabel.setMinWidth(0);
        nameLabel.setMnemonicParsing(false);
        kindLabel.getStyleClass().add("home-muted");
        kindLabel.setMinWidth(Region.USE_PREF_SIZE);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox head = new HBox(10, square, nameLabel, gap, kindLabel);
        head.setAlignment(Pos.CENTER_LEFT);
        pathValue.getStyleClass().add("home-muted");
        pathValue.setWrapText(true);
        pathValue.setMinHeight(Region.USE_PREF_SIZE);
        accessValue.getStyleClass().add("ktile-line");
        accessValue.setWrapText(true);
        accessValue.setMinHeight(Region.USE_PREF_SIZE);
        linkValue.setWrapText(true);

        itemsRow = fact(t("items"), itemsValue);
        linkRow = fact(t("points to"), linkValue);
        Label gitValue = value();
        gitValue.setText(t("a repository"));
        gitRow = fact("git", gitValue);
        javafx.scene.control.Button gitOpen = com.kubo.ui.KuboCard.smallQuiet(t("look"),
                () -> openRepository.run());
        gitRow.getChildren().add(gitOpen);
        gitRow.setVisible(false);
        gitRow.setManaged(false);
        Label composeValue = value();
        composeValue.setText(t("a compose project"));
        composeRow = fact("docker", composeValue);
        composeRow.getChildren().add(com.kubo.ui.KuboCard.smallQuiet(t("look"), () -> openCompose.run()));
        composeRow.setVisible(false);
        composeRow.setManaged(false);
        archiveValue.setWrapText(true);
        archiveRow = fact(t("holds"), archiveValue);
        archiveRow.setVisible(false);
        archiveRow.setManaged(false);
        javafx.scene.control.Button properties = com.kubo.ui.KuboCard.smallQuiet(t("properties"),
                () -> onProperties.run());
        Label propertiesKey = new Label("alt+enter");
        propertiesKey.getStyleClass().add("ktile-line");
        HBox propertiesRow = new HBox(10, properties, propertiesKey);
        propertiesRow.setAlignment(Pos.CENTER_LEFT);
        VBox facts = new VBox(7, fact(t("size"), sizeValue), itemsRow, archiveRow, fact(t("changed"), modifiedValue),
                fact(t("mode"), permissionsValue), fact(t("owner"), ownerValue), linkRow, gitRow, composeRow,
                propertiesRow);

        VBox legend = new VBox(5,
                legendRow(RemoteEntry.Type.DIRECTORY, BranchStyle.FOLDER, t("folder")),
                legendRow(RemoteEntry.Type.FILE, BranchStyle.CODE, t("code and text")),
                legendRow(RemoteEntry.Type.FILE, BranchStyle.MEDIA, t("media")),
                bundleRow(t("archive, opens like a folder")),
                legendRow(RemoteEntry.Type.FILE, BranchStyle.ARCHIVE, t("programs and data")),
                legendRow(RemoteEntry.Type.FILE, BranchStyle.OTHER, t("other")),
                legendRow(RemoteEntry.Type.LINK, BranchStyle.LINK, t("link")),
                legendRow(RemoteEntry.Type.DIRECTORY, BranchStyle.ALERT, t("no access")));

        getChildren().addAll(new VBox(6, head, pathValue, accessValue), rule(), facts, rule(),
                part(t("colours"), legend));
        setSpacing(14);
        setMinWidth(0);
    }

    /**
     * A message instead of an entry, such as while the home folder is being found.
     */
    void status(String title, String detail) {
        nameLabel.setText(title);
        pathValue.setText(detail == null ? "" : lower(detail));
        kindLabel.setText("");
    }

    /** The archives open in the tree: an entry of one is told from what was read, never measured on the server. */
    void setArchives(Archives archives) {
        this.archives = archives;
    }

    void setOnProperties(Runnable onProperties) {
        this.onProperties = onProperties == null ? () -> { } : onProperties;
    }

    void show(RemoteEntry entry, Account account, boolean elevated) {
        selectedPath = entry.path();
        Color colour = BranchStyle.color(entry);
        square.setStyle("-fx-background-color: " + web(colour) + ";");
        nameLabel.setText(ActionCard.displayName(entry));
        kindLabel.setText("●  " + ActionCard.typeName(entry));
        kindLabel.setStyle("-fx-text-fill: " + web(colour) + ";");
        pathValue.setText(entry.path());
        modifiedValue.setText(entry.modified().equals(Instant.EPOCH) ? "–" : (com.kubo.i18n.Words.french() ? DATE.withLocale(Locale.FRANCE) : DATE).format(entry.modified()));
        permissionsValue.setText(entry.permissions().isEmpty() ? "–" : entry.permissions());
        ownerValue.setText(entry.owner().isEmpty() ? "–" : entry.owner() + " : " + entry.group());
        linkValue.setText(entry.linkTarget());
        linkRow.setVisible(!entry.linkTarget().isEmpty());
        linkRow.setManaged(!entry.linkTarget().isEmpty());
        accessValue.setText(ActionCard.accessText(account, entry, elevated));
        itemsRow.setVisible(entry.isDirectory());
        itemsRow.setManaged(entry.isDirectory());
        itemsValue.setText(!entry.readable() ? t("no access")
                : entry.childCount() >= 0 ? String.valueOf(entry.childCount()) : "–");

        java.util.Optional<com.kubo.files.ArchiveIndex> read = archives == null ? java.util.Optional.empty()
                : archives.at(entry.path());
        archiveRow.setVisible(read.isPresent());
        archiveRow.setManaged(read.isPresent());
        read.ifPresent(index -> archiveValue.setText(index.format().tag() + "  ·  "
                + t("{0} files", Format.count(index.files())) + "  ·  "
                + (index.sizesKnown() ? Format.bytes(index.bytes()) : "?")));
        if (archives != null && archives.inside(entry.path())) {
            // Read from the archive: its sizes are what it says, a folder's the sum of what is under it.
            java.util.Optional<Archives.Located> located = archives.locate(entry.path());
            RemoteEntry holder = archives.knownHolder(entry.path());
            accessValue.setText(holder == null ? "" : t("in {0}", holder.name()));
            sizeValue.setText(located.map(found -> entry.isDirectory()
                    ? Format.bytes(found.index().bytesUnder(found.member().path()))
                    : found.member().sizeKnown() ? Format.bytes(found.member().size()) : "?").orElse("–"));
            canvas.setMeasuring(null);
            return;
        }
        if (!entry.isDirectory()) {
            sizeValue.setText(Format.bytes(entry.sizeBytes()));
        } else if (measured.containsKey(entry.path())) {
            sizeValue.setText(Format.bytes(measured.get(entry.path())));
        } else if (entry.readable() && browser != null) {
            measure(entry.path());
        } else {
            sizeValue.setText("–");
        }
        canvas.setMeasuring(measuring.contains(entry.path()) ? entry.path() : null);
    }

    /**
     * Says the folder shown is a git repository, with the way to it; null when it is not, or not known.
     */
    void repository(Runnable open) {
        openRepository = open == null ? () -> { } : open;
        gitRow.setVisible(open != null);
        gitRow.setManaged(open != null);
    }

    /** A folder Compose starts containers from: the row that says so, and how to look. */
    void compose(Runnable open) {
        openCompose = open == null ? () -> { } : open;
        composeRow.setVisible(open != null);
        composeRow.setManaged(open != null);
    }

    /**
     * An entry is gone: its details are cleared if they were shown.
     */
    void forget(String path) {
        if (selectedPath != null && (selectedPath.equals(path) || selectedPath.startsWith(path + "/"))) {
            selectedPath = null;
            nameLabel.setText("–");
            kindLabel.setText("");
            pathValue.setText("");
            square.setStyle("-fx-background-color: #3a3a4a;");
            for (Label value : new Label[]{sizeValue, itemsValue, modifiedValue, permissionsValue, ownerValue,
                    linkValue}) {
                value.setText("–");
            }
            accessValue.setText("");
            archiveRow.setVisible(false);
            archiveRow.setManaged(false);
        }
    }

    /**
     * Something changed on the server: folder sizes measured before may be wrong now.
     */
    void clearMeasurements() {
        measured.clear();
    }

    private void measure(String path) {
        sizeValue.setText(t("measuring…"));
        if (!measuring.add(path)) {
            return;
        }
        worker.execute(() -> {
            OptionalLong size = browser.measure(path);
            Platform.runLater(() -> {
                measuring.remove(path);
                size.ifPresent(bytes -> measured.put(path, bytes));
                if (path.equals(selectedPath)) {
                    sizeValue.setText(size.isPresent() ? Format.bytes(size.getAsLong()) : t("too large, or not readable"));
                    canvas.setMeasuring(null);
                }
            });
        });
    }

    private static HBox fact(String key, Label value) {
        Label name = new Label(key);
        name.getStyleClass().add("fetch-key");
        name.setMinWidth(70);
        value.setMinWidth(0);
        value.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(value, Priority.ALWAYS);
        HBox row = new HBox(10, name, value);
        row.setAlignment(Pos.TOP_LEFT);
        return row;
    }

    private static VBox part(String name, VBox rows) {
        Label title = new Label(name);
        title.getStyleClass().add("fetch-key");
        return new VBox(7, title, rows);
    }

    /** The mark of an archive that opens like a folder, as the tree draws it. */
    private static HBox bundleRow(String text) {
        Canvas marker = new Canvas(12, 12);
        BranchPainter.bundle(marker.getGraphicsContext2D(), BranchStyle.ARCHIVE, 6, 6, 7.5, 0.5, false, 1);
        Label label = new Label(text);
        label.getStyleClass().add("home-muted");
        label.setWrapText(true);
        label.setMinHeight(Region.USE_PREF_SIZE);
        HBox.setHgrow(label, Priority.ALWAYS);
        HBox row = new HBox(10, marker, label);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    /** A kind of entry and its mark, drawn as the tree draws it. */
    private static HBox legendRow(RemoteEntry.Type type, Color colour, String text) {
        Canvas marker = new Canvas(12, 12);
        BranchPainter.mark(marker.getGraphicsContext2D(), type, colour, 6, 6, 7.5, 0.5, false, 1);
        Label label = new Label(text);
        label.getStyleClass().add("home-muted");
        label.setWrapText(true);
        label.setMinHeight(Region.USE_PREF_SIZE);
        HBox.setHgrow(label, Priority.ALWAYS);
        HBox row = new HBox(10, marker, label);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private static Region rule() {
        Region rule = new Region();
        rule.getStyleClass().add("fetch-rule");
        rule.setMinHeight(1);
        rule.setMaxHeight(1);
        return rule;
    }

    private static Label value() {
        Label label = new Label("–");
        label.getStyleClass().add("fetch-value");
        label.setMnemonicParsing(false);
        return label;
    }

    private static String lower(String text) {
        return text.isEmpty() ? text : Character.toLowerCase(text.charAt(0)) + text.substring(1);
    }

    private static String web(Color color) {
        return String.format(Locale.ROOT, "#%02x%02x%02x",
                Math.round(color.getRed() * 255), Math.round(color.getGreen() * 255), Math.round(color.getBlue() * 255));
    }
}
