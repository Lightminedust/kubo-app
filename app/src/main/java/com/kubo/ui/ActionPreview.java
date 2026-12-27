package com.kubo.ui;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.ui.ActionStory.Lane;
import com.kubo.ui.ActionStory.Mark;
import com.kubo.ui.ActionStory.Piece;
import com.kubo.ui.ActionStory.Sign;
import com.kubo.ui.ActionStory.State;
import javafx.animation.PauseTransition;
import javafx.geometry.Bounds;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Labeled;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Stop;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.stage.Popup;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.IntFunction;
import java.util.function.Supplier;

/**
 * What a button does, drawn before it is clicked and read at a glance: on top, in one line of words, what it comes down
 * to; under it the thing as it is now, the click, and what comes after, each with its state written on it. A cut is a
 * hole between two blocks, and what is never cut has none. Nothing moves.
 *
 * <p>Shown over the button while the pointer rests on it ({@link #on}), and at the top of the card that asks before an
 * action that takes something away ({@link #picture}).
 */
public final class ActionPreview extends Flow {

    /** What the action does, each one told its own way. */
    public enum Verb {
        START, STOP,
        /** All of them stopped, then started. */
        RESTART,
        /** One after the other, each stopped then started. */
        RESTART_EACH,
        /** Replaced one after the other while the others answer: no gap, but a call under way may be cut. */
        ROLL,
        /** The settings read again by the running program: nothing stops. */
        RELOAD,
        REMOVE,
        /** Removed, then made again by what manages it, as a pod is by its deployment. */
        RECREATE,
        SHUT_DOWN, FORCE_OFF, REBOOT,
        /** Started with the server, or no longer. */
        BOOT_ON, BOOT_OFF,
        /** From {@code units} to {@code to}. */
        SCALE,
        /** Run once, out of its schedule. */
        RUN_ONCE,
        /** Its next runs left out, or counted again; {@link Scene#at} says when the next one is due. */
        PAUSE, RESUME,
        /** A site put where its server reads them. */
        LINK
    }

    /** An action and what is known of the thing it is done to. What was not read is left unsaid. */
    public static final class Scene {

        private final Verb verb;
        private final String name;
        private final Glyph.Kind sign;
        private int units = 1;
        private int to = 1;
        private IntFunction<String> counted = String::valueOf;
        private List<String> names = List.of();
        private int pace = 1;
        private boolean running = true;
        private boolean scheduled;
        private String beside = "";
        private String at = "";
        private Boolean back;
        private String host = "";
        private String called = "";
        private String says = "";
        private List<String> goes = List.of();
        private List<String> kept = List.of();

        private Scene(Verb verb, String name, Glyph.Kind sign) {
            this.verb = Objects.requireNonNull(verb, "verb");
            this.name = name == null ? "" : name;
            this.sign = sign == null ? Glyph.Kind.BOX : sign;
        }

        public static Scene of(Verb verb, String name, Glyph.Kind sign) {
            return new Scene(verb, name, sign);
        }

        /** @param words a number of them in words, such as "4 processes" */
        public Scene units(int count, IntFunction<String> words) {
            units = Math.max(1, count);
            counted = Objects.requireNonNull(words, "words");
            return this;
        }

        /** What each of them is called, when they do not all go the same way. */
        public Scene named(List<String> each) {
            names = List.copyOf(each);
            return this;
        }

        /** How many are done at once. */
        public Scene pace(int atOnce) {
            pace = Math.max(1, atOnce);
            return this;
        }

        /** The others of its kind, in words, which nothing is done to; empty when it is alone. */
        public Scene beside(String others) {
            beside = others;
            return this;
        }

        /** For {@link Verb#SCALE}, how many there will be. */
        public Scene to(int count) {
            to = Math.max(0, count);
            return this;
        }

        /** Whether it runs now. */
        public Scene running(boolean runs) {
            running = runs;
            return this;
        }

        /** For what runs at given hours: before the click it waits for the next one. */
        public Scene scheduled() {
            scheduled = true;
            return this;
        }

        /** Where it answers, such as ":3000"; empty when it answers nobody, or when that was not read. */
        public Scene at(String address) {
            at = address == null ? "" : address;
            return this;
        }

        /** The ports it answers on, two of them by name. */
        public Scene ports(List<Integer> open) {
            List<String> each = open.stream().distinct().sorted().map(port -> ":" + port).toList();
            return at(switch (each.size()) {
                case 0 -> "";
                case 1 -> each.get(0);
                case 2 -> t("{0} and {1}", each.get(0), each.get(1));
                default -> t("{0} and {1} more", each.get(0), each.size() - 1);
            });
        }

        /** Whether it runs after the server restarts, once this is done; null when nobody could tell. */
        public Scene back(Boolean withTheServer) {
            back = withTheServer;
            return this;
        }

        /** What restarts, when it is not the server that is looked at. */
        public Scene host(String words) {
            host = words;
            return this;
        }

        /** The words of the button, when they are not those of the action. */
        public Scene called(String words) {
            called = words == null ? "" : words;
            return this;
        }

        /** What it comes down to, when the action has more to it than its verb. */
        public Scene says(String words) {
            says = words;
            return this;
        }

        public Scene deleting(List<String> lost) {
            goes = List.copyOf(lost);
            return this;
        }

        public Scene keeping(List<String> stays) {
            kept = List.copyOf(stays);
            return this;
        }

        Verb verb() {
            return verb;
        }

        String name() {
            return name;
        }

        Glyph.Kind sign() {
            return sign;
        }

        int units() {
            return units;
        }

        int to() {
            return to;
        }

        String counted(int count) {
            return counted.apply(count);
        }

        List<String> names() {
            return names;
        }

        String called(int index) {
            return index < names.size() ? names.get(index) : Words.context("action", "copy") + " " + (index + 1);
        }

        int pace() {
            return pace;
        }

        String beside() {
            return beside;
        }

        boolean running() {
            return running;
        }

        boolean isScheduled() {
            return scheduled;
        }

        String at() {
            return at;
        }

        Boolean back() {
            return back;
        }

        String host() {
            return host.isEmpty() ? t("the server restarts") : host;
        }

        /** What was said of it, or what its verb says. */
        String said(String usual) {
            return says.isEmpty() ? usual : says;
        }

        List<String> goes() {
            return goes;
        }

        List<String> kept() {
            return kept;
        }

        String called() {
            return !called.isEmpty() ? called : switch (verb) {
                case START -> t("start");
                case STOP -> t("stop");
                case RESTART, RESTART_EACH, ROLL -> t("restart");
                case RELOAD -> t("reload");
                case REMOVE -> t("delete");
                case RECREATE -> t("replace");
                case SHUT_DOWN -> t("shut down");
                case FORCE_OFF -> t("force off");
                case REBOOT -> t("reboot");
                case BOOT_ON -> t("turn on at boot");
                case BOOT_OFF -> t("turn off at boot");
                case SCALE -> t("apply");
                case RUN_ONCE -> t("run now");
                case PAUSE -> t("pause");
                case RESUME -> t("resume");
                case LINK -> t("enable");
            };
        }
    }

    /** How wide it is over a button, without the names of several things. */
    static final double WIDE = 420;
    /** The most room their names take. */
    static final double NAMES = 150;
    static final double SIDE = 14;
    private static final double LINE = 17;
    private static final double TALL = 26;
    private static final double GAP = 5;
    private static final double ROW = 18;
    private static final Font NAME = Font.font("Consolas", FontWeight.BOLD, 12.5);
    private static final Color RULE = Color.web("#24242f");

    private final boolean named;
    private Scene scene;
    private ActionStory story;

    /** @param named with the name of the thing on top, for a picture that stands alone */
    private ActionPreview(Scene scene, boolean named) {
        super(100, false);
        if (named) {
            // It has the frame of what floats over a button.
            getStyleClass().remove("kdiagram");
        }
        this.named = named;
        this.scene = scene;
        this.story = ActionStory.of(scene);
        setPrefHeight(Region.USE_COMPUTED_SIZE);
        setMinHeight(Region.USE_PREF_SIZE);
    }

    /** The picture for the top of a card, whose question names the thing already. */
    public static ActionPreview picture(Scene scene) {
        return new ActionPreview(scene, false);
    }

    /** The picture as it is over a button. */
    static ActionPreview alone(Scene scene) {
        ActionPreview made = new ActionPreview(scene, true);
        double wide = WIDE + made.names(NAMES);
        made.setPrefWidth(wide);
        made.setMinWidth(wide);
        return made;
    }

    /** What the names on the left take, with the room after them; nothing when there is only one thing. */
    double names(double most) {
        double wide = story.lanes().stream().mapToDouble(lane -> width(lane.name(), SMALL)).max().orElse(0);
        return wide == 0 ? 0 : Math.min(most, Math.ceil(wide)) + 14;
    }

    /** The end of a name too long for its place: that is where names of the same family differ. */
    private static String tail(String name, double wide) {
        String shown = name;
        while (shown.length() > 1 && width(shown.length() < name.length() ? "…" + shown : shown, SMALL) > wide) {
            shown = shown.substring(1);
        }
        return shown.length() < name.length() ? "…" + shown : name;
    }

    @Override
    public Orientation getContentBias() {
        return Orientation.HORIZONTAL;
    }

    @Override
    protected double computePrefHeight(double width) {
        double w = width > 0 ? width : getWidth() > 0 ? getWidth() : WIDE;
        int rows = rows(story.goes(), w) + rows(story.stays(), w);
        return 12 + (named ? 21 : 0) + 16 + (says(w).size() - 1) * LINE + 12 + 14 + 7 + story.lanes().size() * (TALL + GAP) - GAP
                + (story.more() == 0 ? 0 : ROW) + (rows == 0 ? 0 : 12 + rows * ROW) + 12;
    }

    @Override
    protected void paint(GraphicsContext gc, double w, double h, double t) {
        double y = 12 + 8;
        if (named) {
            sign(gc, scene.sign(), SIDE, y - 6.5, 13, MapSigns.DIM);
            ClickMap.write(gc, ClickMap.cut(scene.name(), NAME, w - 2 * SIDE - 21), SIDE + 21, y, TEXT, NAME);
            y += 21;
        }
        List<String> says = says(w);
        for (int i = 0; i < says.size(); i++) {
            ClickMap.write(gc, says.get(i), SIDE, y + i * LINE, story.ink(), LABEL);
        }
        y += (says.size() - 1) * LINE + 8 + 12 + 7;

        double names = names(Math.min(NAMES, w * 0.3));
        double left = SIDE + names;
        double right = w - SIDE;
        double[] places = places(left, right);
        double top = y + 7 + 7;
        double bottom = top + story.lanes().size() * (TALL + GAP) - GAP;
        for (int i = 0; i < places.length; i++) {
            mark(gc, story.marks().get(i), places[i], y, top, bottom);
        }
        for (Lane lane : story.lanes()) {
            ClickMap.write(gc, tail(lane.name(), names - 14), SIDE, top + TALL / 2, MapSigns.DIM, SMALL);
            for (Block block : blocks(lane, left, right, places)) {
                piece(gc, block.piece(), block.from(), block.to(), top);
            }
            top += TALL + GAP;
        }
        if (story.more() > 0) {
            ClickMap.write(gc, t("{0} more, the same way", story.more()), left + 9, top - GAP + ROW / 2 + 1, MUTED, SMALL);
            top += ROW;
        }
        y = top - GAP + 12 + ROW / 2;
        y = things(gc, t("deleted"), story.goes(), MapSigns.ALERT, false, y, w);
        things(gc, t("kept"), story.stays(), MapSigns.GREEN, true, y, w);
    }

    /** What it comes down to, on a second line when it is too long for one. */
    private List<String> says(double w) {
        return ClickMap.wrapped(story.says(), LABEL, w - 2 * SIDE, 2);
    }

    // Time

    /** A piece where it is drawn. */
    record Block(Piece piece, double from, double to) {
    }

    List<Block> blocks(Lane lane, double left, double right, double[] places) {
        List<Block> blocks = new ArrayList<>();
        double from = left;
        for (Piece piece : lane.pieces()) {
            double to = along(piece.to(), left, right, places);
            if (piece.state() == State.MOVES) {
                // Short, and never shorter than its word.
                to = Math.max(to, from + width(piece.words(), SMALL) + 26);
            }
            blocks.add(new Block(piece, from, to));
            from = to;
        }
        return blocks;
    }

    ActionStory story() {
        return story;
    }

    /** Whether it says the same as another one. */
    private boolean says(ActionPreview other) {
        return scene.name().equals(other.scene.name()) && story.equals(other.story);
    }

    /** Where each moment stands: as far along as the story says, unless the words before it need more room. */
    double[] places(double left, double right) {
        List<Mark> marks = story.marks();
        double[] at = new double[marks.size()];
        for (int i = 0; i < at.length; i++) {
            at[i] = left + marks.get(i).at() * (right - left);
            if (i > 0) {
                at[i] = Math.max(at[i], at[i - 1] + wide(marks.get(i - 1)) + 12);
            }
        }
        double limit = right;
        for (int i = at.length - 1; i > 0; i--) {
            at[i] = Math.min(at[i], limit - wide(marks.get(i)));
            limit = at[i] - 12;
        }
        for (int i = 0; i < at.length; i++) {
            at[i] = Math.round(at[i]) + 0.5;
        }
        return at;
    }

    static double wide(Mark mark) {
        return width(mark.words(), SMALL) + (mark.sign() == Sign.TIME ? 0 : 13);
    }

    /** Where this moment of the story is, between the moments that have a place. */
    private double along(double moment, double left, double right, double[] places) {
        double before = 0;
        double from = left;
        for (int i = 0; i <= places.length; i++) {
            double after = i < places.length ? story.marks().get(i).at() : 1;
            double to = i < places.length ? places[i] : right;
            if (moment <= after) {
                return after == before ? to : from + (to - from) * (moment - before) / (after - before);
            }
            before = after;
            from = to;
        }
        return right;
    }

    private static void mark(GraphicsContext gc, Mark mark, double x, double y, double top, double bottom) {
        boolean click = mark.sign() == Sign.CLICK;
        Color ink = click ? MapSigns.CYAN : mark.sign() == Sign.LATER ? MapSigns.DIM : MUTED;
        if (click) {
            pointer(gc, x, y - 5.5, ink);
        } else if (mark.sign() == Sign.LATER) {
            sign(gc, Glyph.Kind.RESTART, x, y - 4.5, 9, ink);
        }
        ClickMap.write(gc, mark.words(), x + (mark.sign() == Sign.TIME ? 0 : 13), y, ink, SMALL);
        if (mark.sign() != Sign.TIME) {
            gc.setStroke(ink.deriveColor(0, 1, 1, 0.55));
            gc.setLineWidth(1);
            gc.strokeLine(x, y + 8, x, bottom);
        }
    }

    /** The pointer, where the click is. */
    private static void pointer(GraphicsContext gc, double x, double y, Color ink) {
        gc.setFill(ink);
        gc.fillPolygon(new double[]{x, x, x + 2.5, x + 4.1, x + 5.6, x + 4, x + 7.2},
                new double[]{y, y + 10, y + 7.7, y + 11, y + 10.3, y + 7.1, y + 6.9}, 7);
    }

    // States

    /** How tall a state is. */
    public static final double BLOCK = TALL;

    /**
     * A state for another drawing: it runs.
     *
     * @param before whether it already did before what is drawn, and {@code on} whether it goes on after it
     */
    public static void runs(GraphicsContext gc, double x, double y, double wide, String words, boolean before, boolean on) {
        block(gc, x, y, wide, MapSigns.GREEN, before, on, false);
        ClickMap.write(gc, words, x + (before ? 20 : 9), y + TALL / 2, TEXT, SMALL);
    }

    /** A state for another drawing: it does not run, {@code words} saying why or for how long. */
    public static void down(GraphicsContext gc, double x, double y, double wide, String words, Color ink) {
        double after = words.isEmpty() ? x : x + 4 + ClickMap.write(gc, words, x + 4, y + TALL / 2, ink, SMALL) + 7;
        if (x + wide - after > 6) {
            gc.setStroke(ink.deriveColor(0, 1, 1, 0.6));
            gc.setLineWidth(1);
            gc.setLineDashes(2, 5);
            gc.strokeLine(after, Math.round(y + TALL / 2) + 0.5, x + wide, Math.round(y + TALL / 2) + 0.5);
            gc.setLineDashes();
        }
    }

    private static void piece(GraphicsContext gc, Piece piece, double from, double to, double y) {
        boolean first = piece.from() <= 0;
        boolean last = piece.to() >= 1;
        double x = from + (first ? 0 : 3);
        double wide = to - (last ? 0 : 3) - x;
        double middle = y + TALL / 2;
        String words = piece.words();
        switch (piece.state()) {
            case RUNS -> {
                block(gc, x, y, wide, MapSigns.GREEN, first, last, false);
                ClickMap.write(gc, words, x + 9, middle, TEXT, SMALL);
            }
            case MOVES -> {
                block(gc, x, y, wide, MapSigns.AMBER, first, last, true);
                ClickMap.write(gc, words, x + 9, middle, MapSigns.AMBER, SMALL);
            }
            case STOPPED, CUT, GONE -> {
                Color ink = piece.state() == State.STOPPED ? MUTED : MapSigns.ALERT;
                double said = x + 9;
                if (piece.state() == State.GONE) {
                    stop(gc, x + 13, middle, ink);
                    said += 15;
                }
                double after = words.isEmpty() ? x + 9 : said + ClickMap.write(gc, words, said, middle, ink, SMALL) + 7;
                if (x + wide - after > 6) {
                    gc.setStroke(ink.deriveColor(0, 1, 1, 0.6));
                    gc.setLineWidth(1);
                    gc.setLineDashes(2, 5);
                    gc.strokeLine(after, Math.round(middle) + 0.5, x + wide - (last ? 0 : 4), Math.round(middle) + 0.5);
                    gc.setLineDashes();
                }
            }
        }
    }

    /** It is there. What was before the click, or goes on after, has no end on that side. */
    private static void block(GraphicsContext gc, double x, double y, double wide, Color ink, boolean before, boolean on,
                              boolean dashed) {
        double fade = Math.min(0.4, 26 / Math.max(1, wide));
        gc.setFill(faded(x, wide, ink, dashed ? 0.05 : 0.13, before ? fade : 0, on ? fade : 0));
        gc.fillRoundRect(x, y, wide, TALL, 6, 6);
        gc.setStroke(faded(x, wide, ink, 0.8, before ? fade : 0, on ? fade : 0));
        gc.setLineWidth(1);
        if (dashed) {
            gc.setLineDashes(3, 3);
        }
        gc.strokeRoundRect(Math.round(x) + 0.5, Math.round(y) + 0.5, Math.round(wide) - 1, TALL - 1, 6, 6);
        gc.setLineDashes();
    }

    private static LinearGradient faded(double x, double wide, Color ink, double opacity, double in, double out) {
        Color full = ink.deriveColor(0, 1, 1, opacity);
        Color none = ink.deriveColor(0, 1, 1, 0);
        return new LinearGradient(x, 0, x + wide, 0, false, CycleMethod.NO_CYCLE, new Stop(0, in > 0 ? none : full),
                new Stop(in, full), new Stop(1 - out, full), new Stop(1, out > 0 ? none : full));
    }

    // What goes and what stays

    /** How many lines they take, in a picture this wide. */
    private static int rows(List<String> things, double w) {
        if (things.isEmpty()) {
            return 0;
        }
        int rows = 1;
        double x = start();
        for (String thing : things) {
            double wide = width(thing, SMALL) + 15;
            if (x > start() && x + wide > w - SIDE) {
                rows++;
                x = start();
            }
            x += wide + 14;
        }
        return rows;
    }

    private static double start() {
        return SIDE + Math.max(width(t("deleted"), SMALL), width(t("kept"), SMALL)) + 14;
    }

    private static double things(GraphicsContext gc, String title, List<String> things, Color ink, boolean stays, double y,
                                 double w) {
        if (things.isEmpty()) {
            return y;
        }
        ClickMap.write(gc, title, SIDE, y, MUTED, SMALL);
        double x = start();
        for (String thing : things) {
            double wide = width(thing, SMALL) + 15;
            if (x > start() && x + wide > w - SIDE) {
                y += ROW;
                x = start();
            }
            gc.setStroke(ink);
            gc.setLineWidth(1.2);
            if (stays) {
                gc.strokePolyline(new double[]{x, x + 3, x + 8}, new double[]{y, y + 3.5, y - 3.5}, 3);
            } else {
                gc.strokeLine(x + 0.5, y - 3.5, x + 7.5, y + 3.5);
                gc.strokeLine(x + 0.5, y + 3.5, x + 7.5, y - 3.5);
            }
            ClickMap.write(gc, thing, x + 15, y, TEXT, SMALL);
            x += wide + 14;
        }
        return y + ROW;
    }

    // Over a button

    private static Popup popup;
    private static Node owner;
    private static final PauseTransition WAIT = new PauseTransition(Duration.millis(320));
    /** A panel that is drawn again puts another button under the pointer within this time. */
    private static final PauseTransition AWAY = new PauseTransition(Duration.millis(250));

    /**
     * Shows what {@code trigger} does while the pointer rests on it. The scene is asked for at that moment, so it is
     * drawn from what is on screen then. A disabled button shows nothing: it does nothing.
     */
    public static void on(Node trigger, Supplier<Scene> scene) {
        Objects.requireNonNull(trigger, "trigger");
        Objects.requireNonNull(scene, "scene");
        trigger.addEventHandler(MouseEvent.MOUSE_ENTERED, event -> {
            owner = trigger;
            AWAY.stop();
            if (popup != null && popup.isShowing()) {
                // The same button, made again under the pointer: what is said of it stays there.
                show(trigger, scene);
                return;
            }
            WAIT.setOnFinished(done -> show(trigger, scene));
            WAIT.playFromStart();
        });
        trigger.addEventHandler(MouseEvent.MOUSE_EXITED, event -> {
            if (trigger.getScene() == null) {
                leave(trigger);
            } else {
                close(trigger);
            }
        });
        trigger.addEventHandler(MouseEvent.MOUSE_PRESSED, event -> close(trigger));
        trigger.sceneProperty().addListener((observable, before, now) -> {
            if (now == null) {
                leave(trigger);
            }
        });
    }

    private static void show(Node trigger, Supplier<Scene> scene) {
        if (owner != trigger || !trigger.isHover()) {
            return;
        }
        Scene asked = trigger.isDisabled() ? null : scene.get();
        if (asked == null) {
            close(trigger);
            return;
        }
        if (asked.called.isEmpty() && trigger instanceof Labeled button) {
            asked.called(button.getText());
        }
        open(trigger, asked);
    }

    /** Its button was taken off the screen: it goes too, unless another one comes in its place. */
    private static void leave(Node trigger) {
        if (owner != trigger) {
            return;
        }
        WAIT.stop();
        AWAY.setOnFinished(done -> close(trigger));
        AWAY.playFromStart();
    }

    /** The picture and its frame, as they are over a button. */
    static Region framed(Scene scene) {
        StackPane frame = new StackPane(alone(scene));
        frame.setPadding(new Insets(1));
        frame.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        frame.setStyle("-fx-background-color: #0b0b11; -fx-background-radius: 8; -fx-border-color: #2a2a36;"
                + " -fx-border-radius: 8;");
        return frame;
    }

    private static void open(Node trigger, Scene scene) {
        if (trigger.getScene() == null || trigger.getScene().getWindow() == null) {
            return;
        }
        Bounds bounds = trigger.localToScreen(trigger.getBoundsInLocal());
        if (bounds == null) {
            return;
        }
        if (popup == null) {
            popup = new Popup();
            popup.setAutoHide(true);
            // The press that puts it away is the one on the button: it has to reach it.
            popup.setConsumeAutoHidingEvents(false);
        }
        Region frame = framed(scene);
        ActionPreview picture = (ActionPreview) frame.getChildrenUnmodifiable().get(0);
        if (popup.isShowing() && popup.getContent().get(0) instanceof Region before
                && before.getChildrenUnmodifiable().get(0) instanceof ActionPreview shown && shown.says(picture)) {
            return;
        }
        popup.getContent().setAll(frame);
        double width = picture.getPrefWidth() + 4;
        double height = picture.prefHeight(picture.getPrefWidth()) + 4;
        double x = bounds.getMinX() + bounds.getWidth() / 2 - width / 2;
        double y = bounds.getMinY() - height - 8;
        javafx.geometry.Rectangle2D screen = javafx.stage.Screen.getScreensForRectangle(bounds.getMinX(),
                bounds.getMinY(), 1, 1).stream().findFirst().orElse(javafx.stage.Screen.getPrimary())
                .getVisualBounds();
        if (y < screen.getMinY()) {
            y = bounds.getMaxY() + 8;
        }
        x = Math.max(screen.getMinX() + 4, Math.min(x, screen.getMaxX() - width - 4));
        popup.show(trigger.getScene().getWindow(), x, y);
    }

    private static void close(Node trigger) {
        if (owner != trigger) {
            return;
        }
        WAIT.stop();
        AWAY.stop();
        owner = null;
        if (popup != null) {
            popup.hide();
        }
    }
}
