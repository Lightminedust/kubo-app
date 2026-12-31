package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;

import com.kubo.files.ArchiveFormat;
import com.kubo.files.Peek;
import com.kubo.model.docker.EnvVar;
import com.kubo.model.files.RemoteEntry;
import com.kubo.model.media.MediaKind;
import com.kubo.shell.ShellSecrets;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Parts;
import com.kubo.ui.Spinner;
import com.kubo.ui.look.Worn;
import com.kubo.ui.scope.Format;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import javafx.util.Duration;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What is in the entry picked, under its details: the first lines of a file, the last ones of a log, a picture, or what
 * weighs the most in a folder. Read once an entry stayed picked, one at a time, and left as soon as another one is.
 */
final class Glimpse extends VBox {

    /** How long an entry stays picked before it is read: walking through a folder reads nothing. */
    private static final Duration PICKED = Duration.millis(350);
    /** Pictures read in passing weigh at most this. */
    static final long PICTURE = 1_500_000;
    private static final int KEPT = 30;
    /** A line longer than this is no line anybody reads here. */
    private static final int LETTERS = 400;

    private static final int MOST_PIXELS = 720;
    private static final Color QUIET = Color.web("#6e6e7d");
    private static final Color WORDS = Color.web("#b9b9c6");
    private static final Pattern ERROR = Pattern.compile("(?i)\\b(error|fatal|critical|crit|panic|emerg|alert|traceback)\\b");
    private static final Pattern WARNING = Pattern.compile("(?i)\\bwarn(ing)?\\b");
    private static final Pattern SETTING = Pattern.compile("^(\\s*-?\\s*(?:export\\s+)?[\"']?([A-Za-z0-9_.-]+)[\"']?\\s*[=:]\\s*)(\\S.*)$");

    private final FilesView view;
    private final ExecutorService worker;
    private final Label title = new Label();
    private final Label aside = new Label();
    private final Spinner spinner = new Spinner();
    private final StackPane content = new StackPane();
    private final PauseTransition settle = new PauseTransition(PICKED);
    private Future<?> reading;
    private String shown = "";
    /** What was read of the last files, so that coming back to one reads nothing. */
    private final Map<String, Node> kept = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Node> eldest) {
            return size() > KEPT;
        }
    };

    Glimpse(FilesView view, ExecutorService worker) {
        this.view = view;
        this.worker = worker;
        title.getStyleClass().add("fetch-key");
        title.setMinWidth(Region.USE_PREF_SIZE);
        aside.getStyleClass().add("home-muted");
        aside.setMinWidth(0);
        spinner.setVisible(false);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox head = new HBox(10, title, spinner, gap, aside);
        head.setAlignment(Pos.CENTER_LEFT);
        content.setAlignment(Pos.TOP_LEFT);
        content.setMinSize(0, 0);
        VBox.setVgrow(content, Priority.ALWAYS);
        getChildren().addAll(Parts.rule(), head, content);
        setSpacing(7);
        setMinHeight(0);
        clear();
    }

    /** Nothing to show of what is picked. */
    void clear() {
        stop();
        shown = "";
        content.getChildren().clear();
        Parts.show(this, false);
    }

    /** Files changed on the server: what was read of them may be wrong now. */
    void forget() {
        kept.clear();
        shown = "";
    }

    /** A file the account may read, picked in the tree. */
    void of(RemoteEntry file) {
        String key = file.path() + "|" + file.sizeBytes() + "|" + file.modified();
        if (key.equals(shown)) {
            return;
        }
        clear();
        boolean media = MediaKind.of(file.name()).isPresent();
        boolean picture = MediaKind.playable(file.name()).filter(kind -> kind == MediaKind.IMAGE).isPresent()
                && file.sizeBytes() <= PICTURE;
        if (view.browser() == null || file.type() == RemoteEntry.Type.OTHER || file.sizeBytes() == 0
                || media && !picture || ArchiveFormat.ofName(file.name()).isPresent()) {
            return;
        }
        shown = key;
        if (Peek.isKey(file)) {
            heading(t("a key"), "");
            content.getChildren().setAll(KuboCard.line(t("shown only when opened")));
            return;
        }
        boolean end = Peek.byItsEnd(file);
        Node before = kept.get(key);
        if (before != null) {
            heading(picture ? t("picture") : end ? t("last lines") : t("first lines"), "");
            content.getChildren().setAll(before);
            return;
        }
        settle.setOnFinished(event -> {
            heading(picture ? t("picture") : end ? t("last lines") : t("first lines"), "");
            spinner.setVisible(true);
            if (picture) {
                read(key, () -> view.browser().bytes(file.path(), PICTURE).map(Glimpse::decoded).orElse(null),
                        image -> picture(key, image));
            } else {
                read(key, () -> view.browser().peek(file.path(), end), peek -> lines(key, peek));
            }
        });
        settle.playFromStart();
    }

    private <T> void read(String key, java.util.function.Supplier<T> task, Consumer<T> then) {
        reading = worker.submit(() -> {
            T answer;
            try {
                answer = task.get();
            } catch (RuntimeException failed) {
                answer = null;
            }
            T read = answer;
            Platform.runLater(() -> {
                if (key.equals(shown)) {
                    spinner.setVisible(false);
                    then.accept(read);
                }
            });
        });
    }

    /** What the server gave of a file; package-private for the pictures of the preview. */
    void lines(String key, Peek peek) {
        shown = key;
        if (peek == null || peek.kind() == Peek.Kind.UNREAD) {
            shown = "";
            heading(t("not read"), "");
            content.getChildren().clear();
            return;
        }
        switch (peek.kind()) {
            case CLOSED -> clear();
            case BINARY -> {
                if (peek.what().isEmpty()) {
                    clear();
                    return;
                }
                heading(t("not text"), "");
                Label what = KuboCard.line(peek.what());
                keep(key, what);
            }
            default -> {
                boolean last = peek.kind() == Peek.Kind.LAST;
                heading(last ? t("last lines") : t("first lines"), "");
                keep(key, text(peek.lines(), last));
            }
        }
    }

    private void picture(String key, Image image) {
        if (image == null || image.isError()) {
            clear();
            return;
        }
        ImageView picture = new ImageView(image);
        picture.setPreserveRatio(true);
        picture.setSmooth(true);
        StackPane frame = new StackPane(picture);
        frame.setAlignment(Pos.TOP_LEFT);
        frame.setMinSize(0, 0);
        // Never larger than it is, nor than the room it has.
        picture.fitWidthProperty().bind(javafx.beans.binding.Bindings.min(image.getWidth(), frame.widthProperty()));
        picture.fitHeightProperty().bind(javafx.beans.binding.Bindings.min(image.getHeight(), frame.heightProperty()));
        heading(t("picture"), "");
        keep(key, frame);
    }

    /** The picture at its own size, a large one read smaller at once: whole, a photo takes a hundred megabytes. */
    static Image decoded(byte[] bytes) {
        boolean large = largest(bytes) > MOST_PIXELS;
        return new Image(new ByteArrayInputStream(bytes), large ? MOST_PIXELS : 0, large ? MOST_PIXELS : 0, true, true);
    }

    /** The longer side of a picture, read from its first bytes; more than anything shown when they do not say. */
    private static int largest(byte[] bytes) {
        try (ImageInputStream head = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(head);
            if (!readers.hasNext()) {
                return Integer.MAX_VALUE;
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(head);
                return Math.max(reader.getWidth(0), reader.getHeight(0));
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException unknown) {
            return Integer.MAX_VALUE;
        }
    }

    private void keep(String key, Node node) {
        kept.put(key, node);
        content.getChildren().setAll(node);
    }

    /** What weighs the most right under a folder, each with its share of it; a click goes to it. */
    void weights(RemoteEntry folder, long total, List<Map.Entry<String, Long>> largest, Consumer<String> open) {
        clear();
        List<Map.Entry<String, Long>> heavy = largest.stream().filter(one -> one.getValue() > 0).toList();
        if (heavy.isEmpty() || total <= 0) {
            return;
        }
        shown = folder.path();
        heading(t("what weighs the most"), "");
        VBox rows = new VBox(0);
        for (Map.Entry<String, Long> one : heavy) {
            // The figure and its bar first, all in line: the name then has the rest of the row, however long it is.
            Label name = new Label(one.getKey());
            name.getStyleClass().add("kmenu-name");
            Worn.style(name, "-fx-font-size: 11.5px;");
            name.setMnemonicParsing(false);
            name.setWrapText(true);
            name.setMinWidth(0);
            Label bytes = new Label(Format.bytes(one.getValue()));
            bytes.getStyleClass().add("ktile-line");
            bytes.setMinWidth(56);
            bytes.setAlignment(Pos.CENTER_RIGHT);
            HBox row = Parts.row(Parts.bar(one.getValue() / (double) total, BranchStyle.FOLDER, 62), bytes, name);
            Worn.style(row, "-fx-padding: 3 6 3 6;");
            VBox.setMargin(row, new Insets(0, -6, 0, -6));
            row.setOnMouseClicked(event -> open.accept(RemoteEntry.join(folder.path(), one.getKey())));
            rows.getChildren().add(row);
        }
        content.getChildren().setAll(rows);
    }

    private void heading(String words, String beside) {
        title.setText(words);
        aside.setText(beside);
        spinner.setVisible(false);
        Parts.show(this, true);
    }

    private void stop() {
        settle.stop();
        spinner.setVisible(false);
        if (reading != null) {
            reading.cancel(true);
            reading = null;
        }
    }

    // Lines

    /** Lines as they are written, their remarks quieter than the rest; a log's long lines go on under themselves. */
    private static ScrollPane text(List<String> lines, boolean log) {
        TextFlow flow = new TextFlow();
        flow.setLineSpacing(2);
        List<String> clean = shown(lines);
        for (int i = 0; i < clean.size(); i++) {
            String line = clean.get(i);
            Text text = new Text(line + (i + 1 < clean.size() ? "\n" : ""));
            text.setFont(javafx.scene.text.Font.font("Consolas", 11));
            text.setFill(log ? worded(line) : remark(line) ? QUIET : WORDS);
            flow.getChildren().add(text);
        }
        ScrollPane scroll = Parts.scroll(flow);
        scroll.setMinSize(0, 0);
        if (!log) {
            scroll.setFitToWidth(false);
            scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        } else {
            // What was written last is at the bottom, and that is what is read first.
            flow.heightProperty().addListener((observable, before, now) -> scroll.setVvalue(1));
        }
        return scroll;
    }

    /** The lines as they may be shown in passing: tabs opened, the end of endless ones left out, secrets covered. */
    static List<String> shown(List<String> lines) {
        String whole = String.join("\n", lines.stream().map(line -> line.replace("\t", "    ").replaceAll("\\p{Cntrl}", ""))
                .map(line -> line.length() > LETTERS ? line.substring(0, LETTERS) + "…" : line).toList());
        return ShellSecrets.mask(whole).lines().map(Glimpse::covered).toList();
    }

    /** A setting named for a password keeps its name and loses its value. */
    private static String covered(String line) {
        Matcher setting = SETTING.matcher(line);
        if (!setting.matches() || remark(line)) {
            return line;
        }
        EnvVar read = new EnvVar(setting.group(2), setting.group(3), false);
        // An author is no authorisation.
        return EnvVar.parse(read.key() + "=").sensitive() && !read.key().toLowerCase(java.util.Locale.ROOT).startsWith("author")
                ? setting.group(1) + read.masked() : line;
    }

    /** A line of a log in the colour of what it tells. */
    private static Color worded(String line) {
        return ERROR.matcher(line).find() ? BranchStyle.DENIED_TEXT : WARNING.matcher(line).find() ? BranchStyle.LINK : WORDS;
    }

    private static boolean remark(String line) {
        String text = line.stripLeading();
        return text.startsWith("#") || text.startsWith("//") || text.startsWith(";") || text.startsWith("/*")
                || text.startsWith("* ") || text.startsWith("<!--");
    }
}
