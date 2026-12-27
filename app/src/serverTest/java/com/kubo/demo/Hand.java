package com.kubo.demo;

import com.kubo.ui.files.ScreenDriver;
import javafx.animation.AnimationTimer;
import javafx.collections.ListChangeListener;
import javafx.event.Event;
import javafx.event.EventType;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Labeled;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.skin.TextInputControlSkin;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Pane;
import javafx.stage.PopupWindow;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/**
 * Whoever uses Kubo in the filmed demonstrations: moves a pointer everybody sees, clicks where it stands, types letter
 * by letter, scrolls, and takes the time to read. It finds things by what they say on screen, words of the drawings
 * included, and goes to them in full view. Kubo gets the events a mouse and a keyboard would give it, so what lights
 * up, opens or answers is Kubo itself; the real mouse is never moved.
 *
 * <p>Its methods are called from the scene's own thread and come back once the gesture is over.
 */
final class Hand {

    /** Told to stop by whoever is filming. */
    static final class Stopped extends RuntimeException {
        Stopped() {
            super("stopped", null, false, false);
        }
    }

    /** Something on screen: a point of a node, which may still move. */
    record Target(Window window, Node node, double x, double y) {

        Point2D inScene() {
            return node.localToScene(x, y);
        }

        Point2D onScreen() {
            Point2D at = inScene();
            Scene scene = node.getScene();
            return new Point2D(window.getX() + scene.getX() + at.getX(), window.getY() + scene.getY() + at.getY());
        }
    }

    private static final Method MOUSE = hook("processMouseEvent", MouseEvent.class);
    private static final Method KEY = hook("processKeyEvent", KeyEvent.class);
    private static final Method PICK = hook("pick", double.class, double.class);

    private final double pace;
    private final Random chance = new Random(7);
    /** Kubo's windows, the one in front last. */
    private final List<Stage> stages = new ArrayList<>();
    private final ListChangeListener<Window> watching = change -> {
        while (change.next()) {
            change.getAddedSubList().forEach(this::seen);
            change.getRemoved().forEach(stages::remove);
        }
    };
    private final AnimationTimer clock;
    private double x = 700;
    private double y = 420;
    private boolean down;
    private Window under;
    private long ringSince = -1;
    private Pointer.Shape worn = Pointer.Shape.ARROW;
    private volatile boolean stopped;
    /** When the hand last clicked or pressed a key: Kubo brings a window to the front because of that. */
    private volatile long acted;
    private Motion motion;
    private long lastFrame;
    private long looked;
    private int frames;
    private int late;

    private record Motion(long from, double millis, double x0, double y0, double bendX, double bendY, Target target,
                          Point2D fixed, CompletableFuture<Void> done) {
    }

    /** How long what is awaited may take, in seconds: a server answers in its own time. */
    double patience = 45;
    /** Whether the window of the film is put back in front when somebody brings another one there. */
    boolean insists;

    /** @param pace how fast, 1 for a person who shows something to somebody */
    Hand(double pace) {
        this.pace = pace;
        this.clock = new AnimationTimer() {
            @Override
            public void handle(long now) {
                frame(now);
            }
        };
    }

    private static Method hook(String name, Class<?>... types) {
        try {
            Method method = Scene.class.getDeclaredMethod(name, types);
            method.setAccessible(true);
            return method;
        } catch (NoSuchMethodException changed) {
            throw new IllegalStateException(changed);
        }
    }

    // Its life

    void start() throws Exception {
        ScreenDriver.act(() -> {
            Window.getWindows().forEach(this::seen);
            Window.getWindows().addListener(watching);
            clock.start();
        });
    }

    void end() throws Exception {
        ScreenDriver.act(() -> {
            clock.stop();
            Window.getWindows().removeListener(watching);
            for (Window window : Window.getWindows()) {
                if (window.getScene() != null && window.getScene().getRoot() instanceof Pane pane) {
                    pane.getChildren().removeIf(Pointer.class::isInstance);
                }
            }
        });
    }

    /** From any thread: the gesture under way ends there, and the scene with it. */
    void stop() {
        stopped = true;
    }

    String smoothness() {
        return frames == 0 ? "" : frames + " frames of movement, " + late + " late";
    }

    private void seen(Window window) {
        if (window instanceof Stage stage && !stages.contains(stage) && !Cue.is(stage)) {
            stages.add(stage);
            stage.focusedProperty().addListener((observable, before, now) -> {
                if (now && stages.contains(stage) && stage != front()) {
                    cameUp(stage);
                }
            });
        }
    }

    /** Brought up by what the hand just did, it is where the film goes on. By somebody at the computer, it is not. */
    private void cameUp(Stage stage) {
        if (System.nanoTime() - acted < 4e9) {
            stages.remove(stage);
            stages.add(stage);
        } else if (insists) {
            Stage mine = front();
            javafx.application.Platform.runLater(() -> {
                mine.toFront();
                mine.requestFocus();
            });
        }
    }

    /** The window in front. */
    Stage front() {
        for (int i = stages.size() - 1; i >= 0; i--) {
            if (stages.get(i).isShowing()) {
                return stages.get(i);
            }
        }
        throw new IllegalStateException("no window is open");
    }

    // The pointer, on the JavaFX thread

    private void frame(long now) {
        if (stages.isEmpty()) {
            return;
        }
        Motion going = motion;
        if (going != null) {
            if (lastFrame != 0) {
                frames++;
                if (now - lastFrame > 40_000_000L) {
                    late++;
                }
            }
            double t = Math.min(1, (now - going.from()) / 1e6 / going.millis());
            // The least jerky way from one point to another, which is how a hand goes.
            double way = t * t * t * (10 + t * (6 * t - 15));
            Point2D to = going.target() == null || going.target().node().getScene() == null ? going.fixed()
                    : going.target().onScreen();
            double bend = 4 * way * (1 - way);
            x = going.x0() + (to.getX() - going.x0()) * way + going.bendX() * bend;
            y = going.y0() + (to.getY() - going.y0()) * way + going.bendY() * bend;
            moved();
            if (t >= 1 || stopped) {
                motion = null;
                going.done().complete(null);
            }
        }
        lastFrame = motion == null ? 0 : now;
        Window here = window();
        if (here != under) {
            if (under != null && under.isShowing() && !down) {
                give(under, MouseEvent.MOUSE_EXITED, MouseButton.NONE, 0, true);
            }
            under = here;
            moved();
        }
        // What is under a pointer that rests may change: its shape follows, as a real one does.
        if (motion == null && now - looked > 150_000_000L) {
            looked = now;
            RealMouse.watch();
            worn = shape(here);
        }
        place(now);
    }

    private void moved() {
        Window here = window();
        give(here, down ? MouseEvent.MOUSE_DRAGGED : MouseEvent.MOUSE_MOVED,
                down ? MouseButton.PRIMARY : MouseButton.NONE, 0, false);
        worn = shape(here);
    }

    /** The window under the pointer: what floats over Kubo first, then Kubo's window in front. */
    private Window window() {
        List<Window> windows = Window.getWindows();
        for (int i = windows.size() - 1; i >= 0; i--) {
            Window one = windows.get(i);
            if (one instanceof PopupWindow && !(one instanceof javafx.scene.control.Tooltip) && one.isShowing()
                    && holds(one)) {
                return one;
            }
        }
        return front();
    }

    private boolean holds(Window window) {
        return x >= window.getX() && x < window.getX() + window.getWidth() && y >= window.getY()
                && y < window.getY() + window.getHeight();
    }

    private void place(long now) {
        double share = ringSince < 0 ? 1 : (now - ringSince) / 3.2e8;
        Stage front = front();
        for (Window window : new ArrayList<>(Window.getWindows())) {
            Scene scene = window.getScene();
            if (scene == null || !(scene.getRoot() instanceof Pane pane)
                    || !(window == front || window instanceof PopupWindow)) {
                continue;
            }
            Pointer pointer = null;
            for (Node child : pane.getChildren()) {
                if (child instanceof Pointer found) {
                    pointer = found;
                }
            }
            if (pointer == null) {
                pointer = new Pointer();
                pane.getChildren().add(pointer);
            }
            Point2D at = pane.sceneToLocal(x - window.getX() - scene.getX(), y - window.getY() - scene.getY());
            pointer.relocateTo(at);
            pointer.wear(worn);
            pointer.ring(share);
        }
    }

    private Pointer.Shape shape(Window window) {
        PickResult picked = pick(window);
        for (Node up = picked == null ? null : picked.getIntersectedNode(); up != null; up = up.getParent()) {
            Cursor cursor = up.getCursor();
            if (cursor == Cursor.TEXT) {
                return Pointer.Shape.TEXT;
            }
            if (cursor == Cursor.HAND || cursor == Cursor.OPEN_HAND || cursor == Cursor.CLOSED_HAND) {
                return Pointer.Shape.HAND;
            }
            if (cursor != null) {
                break;
            }
        }
        return Pointer.Shape.ARROW;
    }

    private PickResult pick(Window window) {
        Scene scene = window.getScene();
        return scene == null ? null : (PickResult) call(PICK, scene, x - window.getX() - scene.getX(),
                y - window.getY() - scene.getY());
    }

    private void give(Window window, EventType<MouseEvent> type, MouseButton button, int clicks, boolean still) {
        Scene scene = window.getScene();
        if (scene == null || !window.isShowing()) {
            return;
        }
        boolean primary = down && button == MouseButton.PRIMARY;
        boolean secondary = down && button == MouseButton.SECONDARY;
        call(MOUSE, scene, new MouseEvent(type, x - window.getX() - scene.getX(), y - window.getY() - scene.getY(), x, y,
                button, clicks, false, false, false, false, primary, false, secondary, false, false, still, null));
    }

    private static Object call(Method method, Object owner, Object... with) {
        try {
            return method.invoke(owner, with);
        } catch (IllegalAccessException changed) {
            throw new IllegalStateException(changed);
        } catch (InvocationTargetException thrown) {
            throw new IllegalStateException(thrown.getCause());
        }
    }

    // Finding things

    /** What says these words in front, or null: a button first, then a word of a drawing, then anything written. */
    Target find(String words) {
        return find(words, node -> true);
    }

    private Target find(String words, Predicate<Node> within) {
        List<Window> windows = new ArrayList<>();
        for (Window one : Window.getWindows()) {
            if (one instanceof PopupWindow && !(one instanceof javafx.scene.control.Tooltip) && one.isShowing()) {
                windows.add(0, one);
            }
        }
        windows.add(front());
        for (int exact = 0; exact < 2; exact++) {
            for (Window window : windows) {
                if (window.getScene() == null) {
                    continue;
                }
                List<Node> nodes = ScreenDriver.all(window.getScene().getRoot()).stream().filter(ScreenDriver::shown)
                        .filter(within).toList();
                Target hidden = null;
                for (int kind = 0; kind < 3; kind++) {
                    for (int i = nodes.size() - 1; i >= 0; i--) {
                        for (Target found : saying(window, nodes.get(i), words, exact == 0, kind)) {
                            if (reachable(found)) {
                                return found;
                            }
                            hidden = hidden == null && scroller(found) != null ? found : hidden;
                        }
                    }
                    if (hidden != null) {
                        return hidden;
                    }
                }
            }
        }
        return null;
    }

    private static List<Target> saying(Window window, Node node, String words, boolean exact, int kind) {
        if (kind == 1 && node instanceof Canvas canvas && canvas.getWidth() > 60) {
            return Drawn.whole(canvas).stream().filter(word -> same(word.text(), words, exact))
                    .map(word -> new Target(window, canvas, word.x(), word.y())).toList();
        }
        if (kind != 1 && node instanceof Labeled labeled && kind == (node instanceof ButtonBase ? 0 : 2)
                && labeled.getText() != null && same(labeled.getText(), words, exact) && !labeled.isDisabled()) {
            return List.of(middle(window, node));
        }
        return List.of();
    }

    private static boolean same(String said, String wanted, boolean exact) {
        String clean = said.strip();
        return exact ? clean.equals(wanted) : clean.startsWith(wanted) || clean.endsWith(wanted);
    }

    static Target middle(Window window, Node node) {
        Bounds box = node.getLayoutBounds();
        return new Target(window, node, box.getMinX() + box.getWidth() / 2, box.getMinY() + box.getHeight() / 2);
    }

    /** Whether the pointer would touch it there, and not something over it. */
    private boolean reachable(Target target) {
        Point2D at = target.inScene();
        Scene scene = target.node().getScene();
        if (at.getX() < 0 || at.getY() < 0 || at.getX() > scene.getWidth() || at.getY() > scene.getHeight()) {
            return false;
        }
        if (target.node() instanceof Canvas canvas && (target.y() < 4 || target.y() > canvas.getHeight() - 4)) {
            return false;
        }
        PickResult picked = (PickResult) call(PICK, scene, at.getX(), at.getY());
        for (Node up = picked == null ? null : picked.getIntersectedNode(); up != null; up = up.getParent()) {
            if (up == target.node() || up == target.node().getParent()) {
                return true;
            }
        }
        return false;
    }

    /** What has to be scrolled for it to show, or null when nothing would. */
    private static Node scroller(Target target) {
        if (target.node() instanceof Canvas canvas && (target.y() < 4 || target.y() > canvas.getHeight() - 4)) {
            return canvas;
        }
        for (Node up = target.node(); up != null; up = up.getParent()) {
            if (up instanceof ScrollPane || up instanceof TextArea) {
                return up;
            }
        }
        return null;
    }

    /** Waits for a thing of this kind, by its class's simple name. */
    Node node(String simpleName) throws Exception {
        until(simpleName, () -> ScreenDriver.find(ScreenDriver.root(front()), simpleName) != null);
        return ScreenDriver.fx(() -> ScreenDriver.find(ScreenDriver.root(front()), simpleName));
    }

    /** Waits for these words to be on screen, wherever they are written. */
    void see(String words) throws Exception {
        until("“" + words + "”", () -> find(words) != null);
    }

    /** Waits for these words to leave the screen: what they said is no longer true. */
    void gone(String words) throws Exception {
        until("the end of “" + words + "”", () -> find(words) == null);
    }

    /** Closes the window in front, by its own cross. */
    void close() throws Exception {
        Stage closing = ScreenDriver.fx(this::front);
        click(styled("window-close"));
        until("the window closed", () -> !closing.isShowing());
    }

    boolean sees(String words) throws Exception {
        return ScreenDriver.fx(() -> find(words) != null);
    }

    void until(String what, BooleanSupplier there) throws Exception {
        until(what, there, patience);
    }

    void until(String what, BooleanSupplier there, double seconds) throws Exception {
        long end = System.currentTimeMillis() + (long) (seconds * 1000);
        while (!ScreenDriver.fx(there::getAsBoolean)) {
            pause(90);
            if (System.currentTimeMillis() > end) {
                throw new IllegalStateException("never came: " + what + "\n  on screen: "
                        + ScreenDriver.fx(() -> ScreenDriver.texts(ScreenDriver.root(front()))));
            }
        }
    }

    // Gestures

    /** Goes to what says these words, without a click: what a finger does while somebody explains. */
    void go(String words) throws Exception {
        go(() -> find(words), "“" + words + "”");
    }

    void go(Node node) throws Exception {
        go(() -> middle(node.getScene().getWindow(), node), node.toString());
    }

    void click(String words) throws Exception {
        go(words);
        click();
    }

    /** Opens a folder or a file of the tree, and leaves it the time to come. */
    void open(String words) throws Exception {
        go(words);
        doubleClick();
        read(0.7);
    }

    /** The one of these words that is the closest to other ones: the button of that very row. */
    void clickNear(String words, String others) throws Exception {
        go(() -> {
            Target near = find(others, node -> node instanceof Labeled);
            return near == null ? null : closest(words, near);
        }, "“" + words + "” near “" + others + "”");
        click();
    }

    private Target closest(String words, Target near) {
        Point2D from = near.inScene();
        return ScreenDriver.all(near.window().getScene().getRoot()).stream().filter(ScreenDriver::shown)
                .flatMap(node -> java.util.stream.IntStream.range(0, 3).boxed()
                        .flatMap(kind -> saying(near.window(), node, words, true, kind).stream()))
                .filter(this::reachable)
                .min(java.util.Comparator.comparingDouble(target -> Math.abs(target.inScene().getY() - from.getY()) * 4
                        + Math.abs(target.inScene().getX() - from.getX()))).orElse(null);
    }

    /** The one of these words that is inside this part of the screen, by the simple name of its class. */
    void click(String words, String inside) throws Exception {
        goIn(words, inside);
        click();
    }

    void goIn(String words, String inside) throws Exception {
        go(() -> find(words, node -> {
            for (Node up = node; up != null; up = up.getParent()) {
                if (up.getClass().getSimpleName().equals(inside)) {
                    return true;
                }
            }
            return false;
        }), "“" + words + "” in " + inside);
    }

    void click(Node node) throws Exception {
        go(node);
        click();
    }

    interface Finder {
        Target find();
    }

    void go(Finder finder, String what) throws Exception {
        until(what, () -> finder.find() != null);
        for (int tries = 0; tries < 60; tries++) {
            Target target = ScreenDriver.fx(finder::find);
            if (target == null) {
                pause(80);
                continue;
            }
            if (ScreenDriver.fx(() -> reachable(target)) || ScreenDriver.fx(() -> scroller(target)) == null) {
                move(target, ScreenDriver.fx(target::onScreen));
                return;
            }
            reveal(target);
        }
        throw new IllegalStateException("cannot be reached: " + what);
    }

    /** Scrolls what holds it, the pointer over it, until it shows. */
    private void reveal(Target target) throws Exception {
        Node holder = ScreenDriver.fx(() -> scroller(target));
        boolean over = ScreenDriver.fx(() -> {
            Bounds box = holder.localToScene(holder.getLayoutBounds());
            Window window = holder.getScene().getWindow();
            double inX = x - window.getX() - holder.getScene().getX();
            double inY = y - window.getY() - holder.getScene().getY();
            return box.contains(inX, inY);
        });
        if (!over) {
            Target middle = ScreenDriver.fx(() -> middle(holder.getScene().getWindow(), holder));
            move(middle, ScreenDriver.fx(middle::onScreen));
        }
        double away = ScreenDriver.fx(() -> {
            Bounds box = holder.localToScene(holder.getLayoutBounds());
            double wanted = target.inScene().getY();
            double middle = box.getMinY() + box.getHeight() / 2;
            return wanted - middle;
        });
        scroll(Math.abs(away) < 60 ? Math.signum(away) * 60 : away);
    }

    void move(double sceneX, double sceneY) throws Exception {
        Point2D to = ScreenDriver.fx(() -> new Point2D(front().getX() + front().getScene().getX() + sceneX,
                front().getY() + front().getScene().getY() + sceneY));
        move(null, to);
    }

    private void move(Target target, Point2D to) throws Exception {
        halt();
        double far = Math.hypot(to.getX() - x, to.getY() - y);
        if (far < 2) {
            return;
        }
        double millis = (230 + 23 * Math.sqrt(far)) / pace;
        double bend = far * 0.05 * (chance.nextBoolean() ? 1 : -1);
        CompletableFuture<Void> done = new CompletableFuture<>();
        ScreenDriver.act(() -> motion = new Motion(System.nanoTime(), millis, x, y, -(to.getY() - y) / far * bend,
                (to.getX() - x) / far * bend, target, to, done));
        done.get(30, TimeUnit.SECONDS);
        halt();
        pause(110 / pace);
    }

    void click() throws Exception {
        press(MouseButton.PRIMARY, 1);
    }

    void doubleClick() throws Exception {
        press(MouseButton.PRIMARY, 1);
        pause(70);
        press(MouseButton.PRIMARY, 2);
    }

    void rightClick() throws Exception {
        press(MouseButton.SECONDARY, 1);
    }

    private void press(MouseButton button, int clicks) throws Exception {
        halt();
        pause(90 / pace);
        ScreenDriver.act(() -> {
            Window here = window();
            if (here instanceof Stage stage && !stage.isFocused()) {
                stage.requestFocus();
            }
            down = true;
            acted = System.nanoTime();
            ringSince = acted;
            give(here, MouseEvent.MOUSE_PRESSED, button, clicks, true);
        });
        pause(75);
        ScreenDriver.act(() -> {
            down = false;
            Window here = window();
            give(here, MouseEvent.MOUSE_RELEASED, button, clicks, true);
        });
        pause(160 / pace);
    }

    /** Held down from one point of the window to another. */
    void drag(double toX, double toY) throws Exception {
        ScreenDriver.act(() -> {
            down = true;
            give(window(), MouseEvent.MOUSE_PRESSED, MouseButton.PRIMARY, 1, true);
        });
        pause(120);
        move(toX, toY);
        ScreenDriver.act(() -> {
            down = false;
            give(window(), MouseEvent.MOUSE_RELEASED, MouseButton.PRIMARY, 1, false);
        });
        pause(120);
    }

    /** Turns the wheel where the pointer stands; down when positive. */
    void scroll(double pixels) throws Exception {
        halt();
        double left = Math.abs(pixels);
        double sign = Math.signum(pixels);
        while (left > 0) {
            // A finger on a wheel: quick in the middle, slow at the end.
            double step = Math.max(3, Math.min(left, Math.min(17, left * 0.12 + 3)));
            double by = Math.min(left, step);
            ScreenDriver.act(() -> {
                Window here = window();
                PickResult picked = pick(here);
                Node at = picked == null ? null : picked.getIntersectedNode();
                if (at != null) {
                    Scene scene = here.getScene();
                    Event.fireEvent(at, new ScrollEvent(ScrollEvent.SCROLL, x - here.getX() - scene.getX(),
                            y - here.getY() - scene.getY(), x, y, false, false, false, false, false, false, 0,
                            -sign * by, 0, -sign * by, ScrollEvent.HorizontalTextScrollUnits.NONE, 0,
                            ScrollEvent.VerticalTextScrollUnits.NONE, 0, 0, picked));
                }
            });
            left -= by;
            pause(16);
        }
        pause(120);
    }

    /** Goes to these words in the text being edited, and picks them: a double click for one word, a drag for more. */
    void pick(String words) throws Exception {
        TextArea area = editor();
        int from = ScreenDriver.fx(() -> area.getText().indexOf(words));
        if (from < 0) {
            throw new IllegalStateException("not in the file: " + words);
        }
        go(() -> in(area, from), "“" + words + "” in the file");
        double[] ends = ScreenDriver.fx(() -> new double[] {in(area, from).inScene().getX(),
                in(area, from + words.length()).inScene().getX(), in(area, from).inScene().getY()});
        drag(ends[1], ends[2]);
    }

    /** Puts the caret at the end of the line these words are on. */
    void after(String words) throws Exception {
        TextArea area = editor();
        int at = ScreenDriver.fx(() -> {
            int from = area.getText().indexOf(words);
            int end = area.getText().indexOf('\n', from);
            return from < 0 ? -1 : end < 0 ? area.getLength() : end;
        });
        if (at < 0) {
            throw new IllegalStateException("not in the file: " + words);
        }
        go(() -> in(area, at), "after “" + words + "”");
        click();
    }

    TextArea editor() throws Exception {
        until("the editor", () -> area() != null && area().getLength() > 0);
        return ScreenDriver.fx(this::area);
    }

    private TextArea area() {
        return (TextArea) ScreenDriver.all(ScreenDriver.root(front())).stream().filter(node -> node instanceof TextArea
                && ScreenDriver.shown(node)).findFirst().orElse(null);
    }

    /** Where a letter of a text area stands. */
    private static Target in(TextArea area, int index) {
        TextInputControlSkin<?> skin = (TextInputControlSkin<?>) area.getSkin();
        javafx.geometry.Rectangle2D box = skin.getCharacterBounds(Math.min(index, Math.max(0, area.getLength() - 1)));
        boolean end = index > 0 && index < area.getLength() && area.getText().charAt(index) == '\n';
        return new Target(area.getScene().getWindow(), area, box.getMinX() + (end ? 1 : 0.5),
                box.getMinY() + box.getHeight() / 2);
    }

    /** Clicks in a field, empties it if it holds something, and types. */
    void fill(Node field, String text) throws Exception {
        click(field);
        if (field instanceof TextInputControl input && ScreenDriver.fx(() -> input.getLength() > 0)) {
            press(KeyCode.A, true);
            pause(140);
        }
        type(text);
    }

    void type(String text) throws Exception {
        for (char letter : text.toCharArray()) {
            halt();
            if (letter == '\n') {
                press(KeyCode.ENTER);
            } else {
                String said = String.valueOf(letter);
                KeyCode code = Character.isLetterOrDigit(letter) && letter < 128
                        ? KeyCode.getKeyCode(said.toUpperCase(java.util.Locale.ROOT)) : KeyCode.UNDEFINED;
                KeyCode key = code == null ? KeyCode.UNDEFINED : letter == ' ' ? KeyCode.SPACE : code;
                boolean shift = Character.isUpperCase(letter);
                key(KeyEvent.KEY_PRESSED, KeyEvent.CHAR_UNDEFINED, said, key, shift, false);
                key(KeyEvent.KEY_TYPED, said, "", KeyCode.UNDEFINED, shift, false);
                key(KeyEvent.KEY_RELEASED, KeyEvent.CHAR_UNDEFINED, said, key, shift, false);
            }
            pause((38 + chance.nextInt(62) + (letter == ' ' ? 40 : 0)) / pace);
        }
    }

    void press(KeyCode code) throws Exception {
        press(code, false);
    }

    void press(KeyCode code, boolean control) throws Exception {
        halt();
        acted = System.nanoTime();
        key(KeyEvent.KEY_PRESSED, KeyEvent.CHAR_UNDEFINED, "", code, false, control);
        if (code == KeyCode.ENTER) {
            key(KeyEvent.KEY_TYPED, "\r", "", KeyCode.UNDEFINED, false, control);
        }
        key(KeyEvent.KEY_RELEASED, KeyEvent.CHAR_UNDEFINED, "", code, false, control);
        pause(70);
    }

    private void key(EventType<KeyEvent> type, String typed, String text, KeyCode code, boolean shift, boolean control)
            throws Exception {
        ScreenDriver.act(() -> call(KEY, front().getScene(), new KeyEvent(type, typed, text, code, shift, control,
                false, false)));
    }

    /** The time somebody watching needs to read what came. */
    void read(double seconds) throws Exception {
        long end = System.nanoTime() + (long) (seconds * 1e9 / pace);
        while (System.nanoTime() < end) {
            pause(Math.min(60, Math.max(1, (end - System.nanoTime()) / 1e6)));
        }
    }

    private void pause(double millis) throws Exception {
        halt();
        Thread.sleep((long) Math.max(1, millis));
    }

    private void halt() {
        if (stopped) {
            throw new Stopped();
        }
    }

    /** The first shown field whose empty state says this. */
    Node field(String prompt) throws Exception {
        until("the field " + prompt, () -> field(ScreenDriver.root(front()), prompt) != null);
        return ScreenDriver.fx(() -> field(ScreenDriver.root(front()), prompt));
    }

    private static Node field(Parent root, String prompt) {
        for (Node node : ScreenDriver.all(root)) {
            if (node instanceof TextInputControl input && prompt.equals(input.getPromptText())
                    && ScreenDriver.shown(input) && !input.isDisabled()) {
                return input;
            }
        }
        return null;
    }

    /** The last shown thing dressed this way: a card over the page comes after the page. */
    Node styled(String styleClass) throws Exception {
        until("." + styleClass, () -> styled(ScreenDriver.root(front()), styleClass) != null);
        return ScreenDriver.fx(() -> styled(ScreenDriver.root(front()), styleClass));
    }

    private static Node styled(Parent root, String styleClass) {
        Node last = null;
        for (Node node : ScreenDriver.all(root)) {
            if (node.getStyleClass().contains(styleClass) && ScreenDriver.shown(node) && !node.isDisabled()) {
                last = node;
            }
        }
        return last;
    }

    /** The field in which a password is asked, wherever it is. */
    Node password() throws Exception {
        until("a password field", () -> ScreenDriver.password(ScreenDriver.root(front())) != null);
        return ScreenDriver.fx(() -> ScreenDriver.password(ScreenDriver.root(front())));
    }
}
