package com.kubo.ui;

import static com.kubo.i18n.Words.t;

import com.kubo.ui.look.Framed;
import com.kubo.ui.look.Worn;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * The card every Kubo screen opens over itself to ask or to change something: a badge and a title on top, the
 * questions in sections, and one clear button at the bottom that says what it will do.
 *
 * <p>Few words on purpose. A section has a title of two or three words; what more there is to say goes in the
 * little i beside it. Choices are tiles to click, not lists to read. The card's colour runs through its fields,
 * its tiles and its button, so each kind of card is known at a glance.
 */
public class KuboCard extends VBox {

    /** How the line at the bottom reads. */
    public enum Tone { WORKING, DONE, PROBLEM, NOTE }

    /** How tall the drawing and the questions are together at most; more scrolls. A screen of 768 lines holds that much. */
    private static final double MOST = 560;
    /** The same without a head, that has its title on its edge. */
    private static final double PLAIN = 592;
    /** Between the quiet words at the foot of a plain one. */
    private static final double QUIET_GAP = 24;

    private final VBox body = new VBox(18);
    /** A drawing held above the scrolling body, so it stays in sight while the questions under it scroll. */
    private final VBox pinned = new VBox();
    private final ScrollPane scroll;
    private final HBox footer = new Footer();
    private final HBox statusBox = new HBox(8);
    private final Pulse pulse = new Pulse();
    private final Label status = new Label();
    private final Label titleLabel = new Label();
    private final Label subtitleLabel = new Label();
    /** The block that opens the head, the way the journal opens with "reading": what the card is about. */
    private final Label mark = new Label();
    private Color accent;
    private Glyph.Kind icon;
    private HBox head;
    private Region rule;
    private Button primary;
    /** The drawing pinned, or scrolled with the body while the card is too short to keep it in sight. */
    private Node drawing;
    private boolean drawingScrolls;
    private boolean bodyShown = true;
    /** Without its block and its line, the title on its edge: see {@link Sheet}. */
    private boolean plain;
    /** Its glass and its frame in the look of the user. */
    private final Framed framed;

    public KuboCard(Glyph.Kind icon, Color accent, String title, String subtitle, Runnable onClose) {
        this.accent = accent;
        this.icon = icon;
        getStyleClass().add("kcard");
        paintAccent();
        setSpacing(0);
        setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        setPrefWidth(620);

        titleLabel.setText(title);
        titleLabel.getStyleClass().add("kcard-title");
        titleLabel.setMnemonicParsing(false);
        setSubtitle(subtitle);
        subtitleLabel.getStyleClass().add("kcard-sub");
        subtitleLabel.setWrapText(true);
        mark.getStyleClass().add("kcard-mark");
        mark.setMinWidth(Region.USE_PREF_SIZE);
        mark.setText(markOf(icon));
        HBox titleLine = new HBox(12, mark, titleLabel);
        titleLine.setAlignment(Pos.CENTER_LEFT);
        VBox names = new VBox(6, titleLine, subtitleLabel);
        names.setMinWidth(0);
        HBox.setHgrow(names, Priority.ALWAYS);
        Button close = new Button();
        close.setText("×");
        close.getStyleClass().add("kcard-close");
        close.setFocusTraversable(false);
        close.setOnAction(event -> onClose.run());
        // A card that is the whole window, such as a password a screen cannot open without, has nothing to close.
        close.setVisible(onClose != null);
        close.setManaged(onClose != null);
        head = new HBox(14, names, close);
        head.setAlignment(Pos.TOP_LEFT);
        head.setPadding(new Insets(18, 16, 14, 22));

        // A region painted by css, not a canvas bound to the card's width: a canvas reports its width as what it
        // prefers, so the card would measure itself from it plus its own border and grow a little every layout.
        rule = new Region();
        rule.setMinHeight(1.5);
        rule.setPrefHeight(1.5);
        rule.setMaxHeight(1.5);
        rule.setMinWidth(0);
        rule.setPrefWidth(0);
        rule.setMaxWidth(Double.MAX_VALUE);
        paintRule();

        body.setPadding(new Insets(18, 24, 8, 24));
        scroll = new ScrollPane(body) {
            @Override
            protected double computePrefHeight(double width) {
                double inner = getViewportBounds().getWidth();
                double wanted = inner > 0 ? body.prefHeight(inner) : body.prefHeight(-1);
                // A pinned drawing takes its height from the scrolling part, so the card stays the same size.
                double held = pinned.isManaged() ? pinned.prefHeight(-1) : 0;
                return Math.min(Math.ceil(wanted) + 2, Math.max(240, (plain ? PLAIN : MOST) - held));
            }
        };
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().addAll("track-scroll", "kcard-scroll");

        pulse.setRunning(false);
        pulse.setVisible(false);
        pulse.setManaged(false);
        status.setWrapText(true);
        status.setMinHeight(Region.USE_PREF_SIZE);
        status.setMinWidth(0);
        statusBox.getChildren().addAll(pulse, status);
        statusBox.setAlignment(Pos.CENTER_LEFT);
        statusBox.setMinWidth(0);
        HBox.setHgrow(statusBox, Priority.ALWAYS);
        footer.getChildren().add(statusBox);
        footer.setAlignment(Pos.CENTER_RIGHT);
        footer.setPadding(new Insets(14, 22, 18, 24));
        footer.getStyleClass().add("kcard-footer");

        pinned.setPadding(new Insets(18, 24, 0, 24));
        pinned.setVisible(false);
        pinned.setManaged(false);

        getChildren().addAll(head, rule, pinned, scroll, footer);
        framed = Framed.card(this);
        footer.getChildren().addListener((javafx.collections.ListChangeListener<Node>) change -> showFooter());
        showFooter();
        body.getChildren().addListener((javafx.collections.ListChangeListener<Node>) change -> arrange());
        arrange();
        if (onClose != null) {
            // Heard by the scene: what opened the card often keeps the focus, and Escape is meant for the card.
            javafx.event.EventHandler<javafx.scene.input.KeyEvent> escape = event -> {
                if (event.getCode() == KeyCode.ESCAPE && !event.isConsumed() && isSeen() && last(getScene().getRoot(), null) == this) {
                    onClose.run();
                    event.consume();
                }
            };
            sceneProperty().addListener((observable, before, now) -> {
                if (before != null) {
                    before.removeEventHandler(javafx.scene.input.KeyEvent.KEY_PRESSED, escape);
                }
                if (now != null) {
                    now.addEventHandler(javafx.scene.input.KeyEvent.KEY_PRESSED, escape);
                }
            });
        }
    }

    /** Its title on the upper edge, the way a tile of a screen has it, and a drawing right under it from side to side. */
    protected final void plain() {
        plain = true;
        getStyleClass().add("ksheet");
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        subtitleLabel.setWrapText(false);
        head.getChildren().add(0, titleLabel);
        head.getChildren().set(1, gap);
        head.getChildren().add(2, subtitleLabel);
        head.setSpacing(0);
        head.setAlignment(Pos.CENTER_LEFT);
        head.setPadding(new Insets(0, 21, 0, 19));
        head.setMinHeight(20);
        head.setPrefHeight(20);
        head.setMaxHeight(20);
        body.setPadding(new Insets(20, 28, 24, 27));
        body.setSpacing(16);
        pinned.setPadding(Insets.EMPTY);
        pinned.getStyleClass().add("ksheet-drawing");
        footer.setPadding(new Insets(16, 28, 17, 27));
        arrange();
    }

    @Override
    protected void layoutChildren() {
        super.layoutChildren();
        // The words of a plain one stand on its edge.
        framed.around(this, plain ? 10 : 0, plain ? head.getChildren().stream().filter(one -> one.isManaged() && (one instanceof Button || one instanceof Label its
                && !its.getText().isEmpty())).toList() : List.of());
    }

    /** The card that lies over all the others in there: Escape is meant for that one alone. */
    private static KuboCard last(Node within, KuboCard before) {
        KuboCard found = within instanceof KuboCard card && card.isSeen() ? card : before;
        if (within instanceof javafx.scene.Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) {
                found = last(child, found);
            }
        }
        return found;
    }

    private boolean isSeen() {
        for (Node up = this; up != null; up = up.getParent()) {
            if (!up.isVisible()) {
                return false;
            }
        }
        return true;
    }

    /**
     * What the card says, on the left of its buttons; on a line of its own above them when there it would be cut into a
     * column of single words.
     */
    private final class Footer extends HBox {

        private static final double GAP = 14;

        Footer() {
            super(GAP);
        }

        private boolean stacked(double width) {
            if (plain) {
                return (pulse.isManaged() || status.isManaged() && !status.getText().isEmpty()) && statusBox.prefWidth(-1) > beside(width);
            }
            if (getChildren().size() < 2 || width <= 0) {
                return false;
            }
            double room = width - getInsets().getLeft() - getInsets().getRight();
            for (Node button : getChildren()) {
                room -= button == statusBox || !button.isManaged() ? 0 : button.prefWidth(-1) + GAP;
            }
            if (pulse.isManaged()) {
                return pulse.prefWidth(-1) > room;
            }
            // Two lines beside the buttons read well, more do not.
            return status.isManaged() && !status.getText().isEmpty()
                    && (room < 60 || status.prefHeight(room) > status.prefHeight(-1) + 18);
        }

        /** What is left on the line of the buttons, for something short to be said there. */
        private double beside(double width) {
            double room = width - getInsets().getLeft() - getInsets().getRight();
            for (Node button : getChildren()) {
                room -= button == statusBox || !button.isManaged() ? 0 : button.prefWidth(-1) + QUIET_GAP;
            }
            return room;
        }

        private double saidHeight(double width) {
            return statusBox.prefHeight(width - getInsets().getLeft() - getInsets().getRight());
        }

        private double buttonsHeight() {
            return getChildren().stream().filter(node -> node != statusBox && node.isManaged())
                    .mapToDouble(node -> node.prefHeight(-1)).max().orElse(0);
        }

        @Override
        protected double computePrefHeight(double width) {
            if (plain && getChildren().size() < 2) {
                return getInsets().getTop() + saidHeight(width) + getInsets().getBottom();
            }
            return stacked(width) ? getInsets().getTop() + saidHeight(width) + (plain ? 14 : 12) + buttonsHeight() + getInsets().getBottom()
                    : super.computePrefHeight(width);
        }

        @Override
        protected double computeMinHeight(double width) {
            return stacked(width) ? computePrefHeight(width) : super.computeMinHeight(width);
        }

        @Override
        protected void layoutChildren() {
            double width = getWidth();
            if (plain) {
                layoutPlain(width);
                return;
            }
            if (!stacked(width)) {
                super.layoutChildren();
                return;
            }
            double left = getInsets().getLeft();
            double said = saidHeight(width);
            statusBox.resizeRelocate(left, getInsets().getTop(), width - left - getInsets().getRight(), said);
            double x = width - getInsets().getRight();
            double y = getInsets().getTop() + said + 12;
            double high = buttonsHeight();
            for (int i = getChildren().size() - 1; i > 0; i--) {
                Node button = getChildren().get(i);
                if (button.isManaged()) {
                    double wide = button.prefWidth(-1);
                    double own = button.prefHeight(wide);
                    x -= wide;
                    button.resizeRelocate(x, y + (high - own) / 2, wide, own);
                    x -= GAP;
                }
            }
        }
    }

    /**
     * The quiet words from the left, the button that does it at the right, and what is said between them, or on a line of its own above
     * them when it is longer than that.
     */
    private void layoutPlain(double width) {
        Insets around = footer.getInsets();
        double y = around.getTop();
        double said = ((Footer) footer).saidHeight(width);
        double high = ((Footer) footer).buttonsHeight();
        boolean above = ((Footer) footer).stacked(width) || high == 0;
        statusBox.resizeRelocate(around.getLeft(), y, width - around.getLeft() - around.getRight(), said);
        if (above) {
            y += said + 14;
        }
        double x = around.getLeft();
        for (Node button : footer.getChildren()) {
            if (button == statusBox || !button.isManaged()) {
                continue;
            }
            double wide = button.prefWidth(-1);
            double own = button.prefHeight(wide);
            boolean last = button == primary;
            button.resizeRelocate(last ? width - around.getRight() - wide : x, y + (high - own) / 2, wide, own);
            x += last ? 0 : wide + QUIET_GAP;
        }
        if (!above) {
            double wide = Math.max(0, ((Footer) footer).beside(width));
            double tall = statusBox.prefHeight(wide);
            statusBox.resizeRelocate(x, y + (high - tall) / 2, wide, tall);
        }
    }

    /** Takes one button off the footer, such as a back button with nowhere left to go back to. */
    public void removeAction(Button button) {
        footer.getChildren().remove(button);
    }

    /** The footer only when it holds something: a word, or a button. */
    private void showFooter() {
        boolean any = footer.getChildren().size() > 1 || !status.getText().isEmpty() || pulse.isVisible();
        footer.setVisible(any);
        footer.setManaged(any);
    }

    public Color accent() {
        return accent;
    }

    /** Another colour and sign, for a card that turns into a step of another kind, such as a deletion. */
    public void setAccent(Glyph.Kind icon, Color accent) {
        this.icon = icon;
        this.accent = accent;
        paintAccent();
        paintRule();
        mark.setText(markOf(icon));
    }

    /** Names the block at the head of the card, when the word its sign gives is not the right one. */
    public void setMark(String word) {
        mark.setText(word);
    }

    /** The word a card's sign stands for, written in its block. */
    static String markOf(Glyph.Kind icon) {
        if (icon == null) {
            return "kubo";
        }
        return t(switch (icon) {
            case KEY -> "key";
            case USER, PEOPLE -> "account";
            case SHIELD, SHIELD_CHECK -> "firewall";
            case GLOBE -> "site";
            case CLOCK -> "task";
            case LOCK -> "locked";
            case CHECK -> "confirm";
            case CROSS -> "error";
            case TERMINAL -> "command";
            case PORT -> "port";
            case PULSE -> "service";
            case WRENCH -> "tools";
            case LINK -> "link";
            case TRASH -> "delete";
            case PLUS -> "new";
            case PACKAGE -> "package";
            case FOLDER -> "folder";
            case FILE -> "file";
            case BOX -> "data";
            case LOG -> "log";
            case EYE -> "help";
            case ARROWS -> "move";
            case SERVER -> "server";
            case LAPTOP -> "local";
            case RESTART -> "restart";
            case DOWNLOAD -> "get";
            case BRANCH -> "git";
            case COMMIT -> "commit";
            case MAIL -> "mail";
            case POWER -> "boot";
            case DATABASE -> "data";
            case WINDOW -> "app";
            case CRATES -> "docker";
            case LINKED -> "servers";
            case TILES -> "desktop";
            case PICTURE -> "image";
        });
    }

    /**
     * The colour a display may use for this one. Kubo's screens speak a terminal's few colours: green for what
     * works, red for what broke, amber for what waits, grey for what is quiet, and light text for everything
     * else. A colour of its own per thing is for the drawings, not for what is read.
     */
    public static Color terminal(Color colour) {
        if (colour == null) {
            return LIGHT;
        }
        if (near(colour, RED) || near(colour, Color.web("#ff5a6e"))) {
            return RED;
        }
        if (near(colour, GREEN)) {
            return GREEN;
        }
        if (near(colour, AMBER) || near(colour, Color.web("#e8c35a"))) {
            return AMBER;
        }
        if (near(colour, GREY) || colour.getSaturation() < 0.15) {
            return GREY;
        }
        return LIGHT;
    }

    private static boolean near(Color a, Color b) {
        return Math.abs(a.getRed() - b.getRed()) + Math.abs(a.getGreen() - b.getGreen())
                + Math.abs(a.getBlue() - b.getBlue()) < 0.2;
    }

    /** The title takes the card's colour in the terminal's few: green, red for what takes away, amber. */
    private void paintAccent() {
        Color shown = terminal(accent);
        Color title = shown == RED || shown == AMBER ? shown : GREEN;
        Worn.style(this, "-k-accent: " + hex(title) + "; -k-accent-soft: " + rgba(title, 0.12) + "; -k-accent-line: "
                + rgba(title, 0.5) + "; -k-title: " + hex(title) + ";");
    }

    /** One plain line under the head, as under the journal's. */
    private void paintRule() {
        Worn.style(rule, "-fx-background-color: #262633;");
    }

    public void setTitle(String title) {
        titleLabel.setText(title);
    }

    public void setSubtitle(String subtitle) {
        subtitleLabel.setText(subtitle == null ? "" : subtitle);
        subtitleLabel.setVisible(!subtitleLabel.getText().isBlank());
        subtitleLabel.setManaged(subtitleLabel.isVisible());
    }

    // Content

    /** A section: a title of a few words, and what it asks. */
    public VBox section(String name, Node content) {
        Label title = new Label(name);
        title.getStyleClass().add("ksection-title");
        HBox head = new HBox(8, title);
        head.setAlignment(Pos.CENTER_LEFT);
        VBox section = new VBox(9, head, content);
        body.getChildren().add(section);
        return section;
    }

    /** Anything else in the body, as it is. */
    public void add(Node node) {
        body.getChildren().add(node);
    }

    public VBox body() {
        return body;
    }

    /**
     * A drawing above every section: what the card is about, shown. It is pinned, not scrolled: a picture of what
     * the answers below will do is no use once it has scrolled out of sight.
     */
    public void picture(Node picture) {
        pin(picture);
        setPrefWidth(Math.max(getPrefWidth(), 560));
    }

    /** The drawing held above the body, or null. */
    public Node pinnedPicture() {
        return drawing;
    }

    /** Holds a drawing above the scrolling body, in sight whatever is scrolled under it. */
    public void pin(Node picture) {
        if (drawing != null) {
            body.getChildren().remove(drawing);
        }
        drawing = picture;
        placeDrawing();
    }

    /** Takes the pinned drawing away, for a card turning into a step without one. */
    public void unpin() {
        if (drawing != null) {
            body.getChildren().remove(drawing);
        }
        drawing = null;
        placeDrawing();
    }

    /**
     * The tallest the card may be, from whoever places it: a pinned drawing that would leave the questions under
     * it too little room scrolls with them instead, and comes back once there is room again.
     */
    public void fitHeight(double limit) {
        if (drawing == null) {
            return;
        }
        double width = getWidth() > 0 ? getWidth() : getPrefWidth();
        double around = head.prefHeight(width) + rule.prefHeight(-1) + pinned.getPadding().getTop()
                + (footer.isManaged() ? footer.prefHeight(width) : 0);
        boolean scrolls = limit - around - drawing.prefHeight(-1) < 170;
        if (scrolls != drawingScrolls) {
            drawingScrolls = scrolls;
            placeDrawing();
        }
    }

    private void placeDrawing() {
        arrange();
        if (drawing == null) {
            pinned.getChildren().clear();
            pinned.setVisible(false);
            pinned.setManaged(false);
            return;
        }
        if (drawingScrolls) {
            pinned.getChildren().clear();
            pinned.setVisible(false);
            pinned.setManaged(false);
            if (!body.getChildren().contains(drawing)) {
                body.getChildren().add(0, drawing);
            }
            return;
        }
        body.getChildren().remove(drawing);
        pinned.getChildren().setAll(drawing);
        pinned.setVisible(true);
        pinned.setManaged(true);
    }

    /** Takes the scrolling part away, for a card that is all in what it pins, or gives it back. */
    public void showBody(boolean shown) {
        bodyShown = shown;
        arrange();
    }

    /** A card with nothing between its title and its buttons, a plain question, has no empty band there either. */
    private void arrange() {
        boolean nothing = (plain || drawing == null) && body.getChildren().isEmpty();
        scroll.setVisible(bodyShown && !nothing);
        scroll.setManaged(bodyShown && !nothing);
        rule.setVisible(!nothing && !plain);
        rule.setManaged(!nothing && !plain);
    }

    /** Replaces everything in the body: for a card that turns into its next step. */
    public void clearBody() {
        body.getChildren().clear();
        if (drawing != null && drawingScrolls) {
            body.getChildren().add(drawing);
        }
    }

    /** The one button that does what the card is for, on the right of the footer. */
    public Button primary(String text, Runnable action) {
        if (primary != null) {
            footer.getChildren().remove(primary);
        }
        primary = new Button(text);
        primary.getStyleClass().add("kprimary");
        primary.setMinWidth(Region.USE_PREF_SIZE);
        primary.setMnemonicParsing(false);
        primary.setOnAction(event -> action.run());
        footer.getChildren().add(primary);
        return primary;
    }

    public Button primaryButton() {
        return primary;
    }

    /** Takes the buttons off the footer, for a card going back to its first step. */
    public void clearActions() {
        footer.getChildren().setAll(statusBox);
        primary = null;
    }

    /** A quieter button beside the primary one. */
    public Button secondary(String text, Runnable action) {
        Button button = ghost(text);
        button.setOnAction(event -> action.run());
        footer.getChildren().add(primary == null ? footer.getChildren().size() : footer.getChildren().indexOf(primary),
                button);
        return button;
    }

    /** The line at the bottom: working shows a pulse, the others a word in their colour. */
    public void say(Tone tone, String text) {
        boolean working = tone == Tone.WORKING;
        pulse.setVisible(working);
        pulse.setManaged(working);
        pulse.setRunning(working);
        status.getStyleClass().setAll("label", switch (tone) {
            case WORKING -> "kstatus-working";
            case DONE -> "kstatus-done";
            case PROBLEM -> "kstatus-problem";
            case NOTE -> "kstatus-note";
        });
        // Working, the pulse says it: one line, not the pulse's own words beside the card's. An answer reads the
        // way the journal reads one: [  OK  ] or [FAILED], then what happened.
        pulse.setText(working ? text : "");
        String said = text == null || text.isBlank() ? "" : plain ? text : switch (tone) {
            case DONE -> "[  OK  ]  " + text;
            case PROBLEM -> t("[FAILED]  ") + text;
            default -> text;
        };
        status.setText(working ? "" : said);
        status.setVisible(!working);
        status.setManaged(!working);
        showFooter();
        if (primary != null) {
            primary.setDisable(working);
        }
    }

    // Pieces

    /** Something that cannot be done here, said in two words with a lock; the reason under the pointer. */
    public static Node locked(String words, String reason) {
        Label label = new Label(words);
        label.getStyleClass().add("klock-text");
        HBox lock = new HBox(6, Glyph.of(Glyph.Kind.LOCK, 12, Color.web("#8a8ca0")), label);
        lock.setAlignment(Pos.CENTER_LEFT);
        lock.getStyleClass().add("klock");
        if (reason != null && !reason.isBlank()) {
            Tooltip tip = new Tooltip(reason);
            tip.setWrapText(true);
            tip.setMaxWidth(380);
            tip.setShowDelay(javafx.util.Duration.millis(150));
            Tooltip.install(lock, tip);
        }
        return lock;
    }

    /** A small word in a rounded frame of its colour: a state beside a name. */
    public static Label pill(String text, Color colour) {
        // A state between brackets, the way the journal writes [  OK  ]: no box, no colour of its own.
        Label pill = new Label("[ " + text + " ]");
        pill.getStyleClass().add("kpill");
        pill.setMnemonicParsing(false);
        pill.setMinWidth(Region.USE_PREF_SIZE);
        Worn.style(pill, "-fx-text-fill: " + hex(terminal(colour)) + ";");
        return pill;
    }

    /** One thing among several, such as a service or a source: a block with its colour down the left edge. */
    public static VBox block(Color colour, Node... children) {
        VBox block = new VBox(8, children);
        block.getStyleClass().add("kblock");
        Color mark = terminal(colour);
        Worn.style(block, "-fx-border-color: #262633 #262633 #262633 " + hex(mark == LIGHT ? GREY : mark) + ";");
        block.setPadding(new Insets(10, 12, 10, 12));
        return block;
    }

    /** A short muted line that wraps. */
    public static Label line(String text) {
        Label line = new Label(text);
        line.getStyleClass().add("ktile-line");
        line.setWrapText(true);
        line.setMinHeight(Region.USE_PREF_SIZE);
        line.setMinWidth(0);
        line.setMnemonicParsing(false);
        return line;
    }

    /** A name, a path, a version: something to read exactly, in the bright mono type. */
    public static Label mono(String text) {
        Label mono = new Label(text);
        mono.getStyleClass().add("kaddress");
        mono.setMnemonicParsing(false);
        mono.setMinWidth(0);
        return mono;
    }

    /** A fact in a chip: what it is, muted, then its value. */
    public static HBox fact(String key, String value) {
        Label name = new Label(key);
        name.getStyleClass().add("ktile-line");
        Label shown = new Label(value);
        shown.getStyleClass().add("kfact-value");
        shown.setMnemonicParsing(false);
        HBox chip = new HBox(7, name, shown);
        chip.setAlignment(Pos.CENTER_LEFT);
        chip.getStyleClass().add("kfact");
        return chip;
    }

    /** The small button of one row, in the card's colour. */
    public static Button small(String text, Runnable action) {
        Button button = new Button(text);
        button.getStyleClass().add("ksmall-primary");
        button.setFocusTraversable(false);
        button.setMinWidth(Region.USE_PREF_SIZE);
        button.setMnemonicParsing(false);
        button.setOnAction(event -> action.run());
        return button;
    }

    /** The same in red, for the row action that takes something away or cannot be taken back. */
    public static Button smallDanger(String text, Runnable action) {
        Button button = small(text, action);
        button.getStyleClass().add("ksmall-danger");
        return button;
    }

    /** A quiet button with an outline, for a row action that changes little. */
    public static Button smallQuiet(String text, Runnable action) {
        Button button = small(text, action);
        button.getStyleClass().setAll("button", "ksmall-quiet");
        return button;
    }

    /**
     * A guard for what cannot be taken back: the button stays off until the word is typed in the field.
     *
     * @return the field, to put above the button
     */
    public static Field typedGuard(String word, Button button) {
        Field field = Field.text(t("type {0} to go ahead", word), word, "");
        button.setDisable(true);
        field.input().textProperty().addListener((observable, before, now) ->
                button.setDisable(now == null || !now.strip().equalsIgnoreCase(word)));
        if (field.input() instanceof TextField text) {
            text.setOnAction(event -> {
                if (!button.isDisabled()) {
                    button.fire();
                }
            });
        }
        return field;
    }

    public static Button ghost(String text) {
        Button button = new Button(text);
        button.getStyleClass().add("ghost-button");
        button.setFocusTraversable(false);
        button.setMinWidth(Region.USE_PREF_SIZE);
        button.setMnemonicParsing(false);
        return button;
    }

    // Fields

    /** A field with its name above it and a word under it for what is wrong or right with what is typed. */
    public static final class Field extends VBox {
        private final TextInputControl input;
        private final Label title = new Label();
        private final Label message = new Label();

        public Field(String name, TextInputControl input) {
            this.input = input;
            setSpacing(5);
            input.getStyleClass().add("kfield");
            message.getStyleClass().add("kfield-message");
            message.setWrapText(true);
            message.setMinHeight(Region.USE_PREF_SIZE);
            message.setManaged(false);
            message.setVisible(false);
            title.getStyleClass().add("kfield-label");
            if (name != null && !name.isEmpty()) {
                title.setText(name);
                getChildren().add(title);
            }
            getChildren().addAll(input, message);
        }

        /** What it asks for, when a choice beside it changes that. */
        public void rename(String name) {
            title.setText(name);
        }

        /** What it asks for is written whole, on above what stands beside it. */
        public Field whole() {
            title.setMinWidth(Region.USE_PREF_SIZE);
            setMinWidth(0);
            return this;
        }

        /** With a button beside it, level with what is typed whatever is said under it. */
        public HBox beside(Button button) {
            Label above = new Label(" ");
            above.getStyleClass().add("kfield-label");
            if (!getChildren().contains(title)) {
                HBox level = new HBox(8, this, button);
                HBox.setHgrow(this, Priority.ALWAYS);
                HBox.setMargin(button, new Insets(5, 0, 0, 0));
                return level;
            }
            HBox row = new HBox(8, this, new VBox(getSpacing(), above, button));
            HBox.setHgrow(this, Priority.ALWAYS);
            return row;
        }

        public static Field text(String name, String prompt, String value) {
            TextField field = new TextField(value == null ? "" : value);
            field.setPromptText(prompt);
            return new Field(name, field);
        }

        public static Field password(String name, String prompt) {
            PasswordField field = new PasswordField();
            field.setPromptText(prompt);
            return new Field(name, field);
        }

        public TextInputControl input() {
            return input;
        }

        public String text() {
            return input.getText() == null ? "" : input.getText();
        }

        /** The word under the field: empty hides it; good is green, otherwise amber. */
        public void say(String text, boolean good) {
            boolean shown = text != null && !text.isEmpty();
            message.setText(shown ? text : "");
            message.setManaged(shown);
            message.setVisible(shown);
            message.getStyleClass().setAll("label", "kfield-message", good ? "kfield-good" : "kfield-bad");
        }
    }

    // Tiles

    /**
     * One choice among a few, as tiles: a sign, a word, a line under it. A tile that cannot be picked shows a lock
     * and says why under the pointer.
     */
    public record Option<T>(T value, Glyph.Kind icon, String title, String line, Color colour, String lockedWhy) {

        public Option(T value, Glyph.Kind icon, String title, String line, Color colour) {
            this(value, icon, title, line, colour, null);
        }
    }

    /** Tiles of which one is chosen. */
    public static final class Choice<T> extends FlowPane {
        private final List<Option<T>> options;
        private final List<VBox> tiles = new ArrayList<>();
        private final Consumer<T> onPick;
        private T chosen;

        public Choice(List<Option<T>> options, T chosen, Consumer<T> onPick) {
            super(10, 10);
            // Wide enough that a row of tiles stays a row beside other things; a narrow card still wraps it.
            setPrefWrapLength(640);
            this.options = options;
            this.chosen = chosen;
            this.onPick = onPick;
            for (Option<T> option : options) {
                VBox tile = tile(option, () -> pick(option.value(), true));
                tiles.add(tile);
                getChildren().add(tile);
            }
            paint();
        }

        public T chosen() {
            return chosen;
        }

        public void pick(T value, boolean tell) {
            chosen = value;
            paint();
            if (tell && onPick != null) {
                onPick.accept(value);
            }
        }

        private void paint() {
            for (int i = 0; i < options.size(); i++) {
                lit(tiles.get(i), options.get(i), java.util.Objects.equals(options.get(i).value(), chosen));
            }
        }
    }

    /** Tiles that are each on or off, such as an account's groups. */
    public static final class Toggles<T> extends FlowPane {
        private final List<Option<T>> options;
        private final List<VBox> tiles = new ArrayList<>();
        private final java.util.Set<T> on;

        public Toggles(List<Option<T>> options, java.util.Collection<T> on, BiConsumer<T, Boolean> onFlip) {
            super(10, 10);
            setPrefWrapLength(640);
            this.options = options;
            this.on = new java.util.HashSet<>(on);
            for (Option<T> option : options) {
                VBox tile = tile(option, () -> {
                    boolean now = !this.on.contains(option.value());
                    set(option.value(), now);
                    onFlip.accept(option.value(), now);
                });
                tiles.add(tile);
                getChildren().add(tile);
            }
            paint();
        }

        public void set(T value, boolean now) {
            if (now) {
                on.add(value);
            } else {
                on.remove(value);
            }
            paint();
        }

        public boolean isOn(T value) {
            return on.contains(value);
        }

        public void setBusy(T value, boolean busy) {
            int index = options.stream().map(Option::value).toList().indexOf(value);
            if (index >= 0) {
                tiles.get(index).setDisable(busy);
            }
        }

        private void paint() {
            for (int i = 0; i < options.size(); i++) {
                lit(tiles.get(i), options.get(i), on.contains(options.get(i).value()));
            }
        }
    }

    /**
     * A tile that does something when clicked, rather than being chosen: run a check, open a screen. Locked with
     * the reason under the pointer when it cannot.
     */
    public static VBox actionTile(Glyph.Kind icon, String title, String line, Color colour, String lockedWhy,
                                  Runnable click) {
        return tile(new Option<>(title, icon, title, line, colour, lockedWhy), click);
    }

    private static <T> VBox tile(Option<T> option, Runnable click) {
        boolean locked = option.lockedWhy() != null && !option.lockedWhy().isBlank();
        Canvas sign = Glyph.of(locked ? Glyph.Kind.LOCK : option.icon(), 16, locked ? Color.web("#6b6b80")
                : terminal(option.colour()));
        Label title = new Label(option.title());
        title.getStyleClass().add("ktile-title");
        title.setMnemonicParsing(false);
        HBox top = new HBox(8, sign, title);
        top.setAlignment(Pos.CENTER_LEFT);
        VBox tile = new VBox(4, top);
        if (option.line() != null && !option.line().isBlank()) {
            Label line = new Label(option.line());
            line.getStyleClass().add("ktile-line");
            line.setWrapText(true);
            line.setMaxWidth(190);
            tile.getChildren().add(line);
        }
        tile.getStyleClass().add("ktile");
        tile.setPadding(new Insets(9, 12, 9, 11));
        tile.setMinWidth(104);
        tile.setUserData(option.colour());
        if (locked) {
            tile.getStyleClass().add("ktile-locked");
            Tooltip tip = new Tooltip(option.lockedWhy());
            tip.setWrapText(true);
            tip.setMaxWidth(360);
            Tooltip.install(tile, tip);
        } else {
            tile.setCursor(Cursor.HAND);
            tile.setOnMouseClicked(event -> click.run());
        }
        return tile;
    }

    private static <T> void lit(VBox tile, Option<T> option, boolean on) {
        // Chosen reads as the light line of a terminal's selection, whatever the option's own colour.
        Worn.style(tile, on ? "-fx-border-color: #d8d8e2; -fx-background-color: #13131b;" : "");
        tile.getStyleClass().remove("ktile-on");
        if (on) {
            tile.getStyleClass().add("ktile-on");
        }
    }

    // Colours

    public static String hex(Color colour) {
        return String.format("#%02x%02x%02x", (int) Math.round(colour.getRed() * 255),
                (int) Math.round(colour.getGreen() * 255), (int) Math.round(colour.getBlue() * 255));
    }

    public static String rgba(Color colour, double alpha) {
        return String.format(java.util.Locale.ROOT, "rgba(%d, %d, %d, %.2f)", (int) Math.round(colour.getRed() * 255),
                (int) Math.round(colour.getGreen() * 255), (int) Math.round(colour.getBlue() * 255), alpha);
    }

    /** Kubo's colours, for the cards and their tiles. */
    public static final Color RED = Color.web("#ff2d55");
    public static final Color AMBER = Color.web("#ffb347");
    public static final Color GREEN = Color.web("#35e0a1");
    public static final Color CYAN = Color.web("#35e8ff");
    public static final Color VIOLET = Color.web("#b58cff");
    public static final Color GREY = Color.web("#8a8ca0");
    /** The light text of a terminal: what is neither good, broken, waiting nor quiet. */
    public static final Color LIGHT = Color.web("#d8d8e2");
}
