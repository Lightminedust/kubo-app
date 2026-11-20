package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;

import com.kubo.files.FileBrowser;
import com.kubo.model.files.Account;
import com.kubo.model.files.RemoteEntry;
import com.kubo.ui.scope.Format;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;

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
 * folder measured when it is picked, what the colours of the tree mean, and the few keys worth knowing.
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
        javafx.scene.control.Button gitOpen = com.kubo.ui.KuboCard.smallQuiet(t("open in github"),
                () -> openRepository.run());
        gitRow.getChildren().add(gitOpen);
        gitRow.setVisible(false);
        gitRow.setManaged(false);
        VBox facts = new VBox(7, fact(t("size"), sizeValue), itemsRow, fact(t("changed"), modifiedValue),
                fact(t("mode"), permissionsValue), fact(t("owner"), ownerValue), linkRow, gitRow);

        VBox legend = new VBox(5,
                legendRow(BranchStyle.FOLDER, t("folder: its size is what it holds"), false),
                legendRow(BranchStyle.CODE, t("code, settings and text"), false),
                legendRow(BranchStyle.MEDIA, t("pictures, video, sound, pdf"), false),
                legendRow(BranchStyle.ARCHIVE, t("archives, programs, databases"), false),
                legendRow(BranchStyle.OTHER, t("anything else"), false),
                legendRow(BranchStyle.LINK, t("a link"), true),
                legendRow(Color.web("#ff2d55"), t("closed to this account"), true));

        VBox keys = new VBox(4,
                key(t("right click"), t("what can be done to it")),
                key(t("click a branch"), t("new file, new folder")),
                key(t("enter  f2  del"), t("open, rename, delete")),
                key(t("backspace"), t("closes the last folder")),
                key(t("ctrl + wheel"), t("zooms")));

        getChildren().addAll(new VBox(6, head, pathValue, accessValue), rule(), facts, rule(),
                part(t("colours"), legend), part(t("keys"), keys));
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
        itemsValue.setText(!entry.readable() ? t("closed to this account")
                : entry.childCount() >= 0 ? String.valueOf(entry.childCount()) : "–");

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

    private static HBox key(String keys, String does) {
        Label name = new Label(keys);
        name.getStyleClass().add("kfact-value");
        name.setMinWidth(110);
        name.setPrefWidth(110);
        name.setWrapText(true);
        name.setMinHeight(Region.USE_PREF_SIZE);
        Label what = new Label(does);
        what.getStyleClass().add("home-muted");
        what.setWrapText(true);
        what.setMinHeight(Region.USE_PREF_SIZE);
        HBox.setHgrow(what, Priority.ALWAYS);
        HBox row = new HBox(8, name, what);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private static HBox legendRow(Color color, String text, boolean ring) {
        Circle marker = new Circle(4);
        if (ring) {
            marker.setFill(Color.TRANSPARENT);
            marker.setStroke(color);
        } else {
            marker.setFill(color);
        }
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
