package com.kubo.ui;

import javafx.beans.binding.Bindings;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.stage.Stage;
import javafx.stage.StageStyle;

import java.util.Objects;

/**
 * Shared dark frame. Expansion uses explicit work-area bounds, leaving shell edges accessible.
 */
public final class KuboWindow extends BorderPane {

    private static final int LEFT = 1;
    private static final int RIGHT = 2;
    private static final int TOP = 4;
    private static final int BOTTOM = 8;
    private static final double EDGE = 6;

    private final Stage stage;
    private final javafx.scene.layout.StackPane layers = new javafx.scene.layout.StackPane();
    private Node screen;
    private Node over;
    /** The bars of the screens the window holds; while there is one, it stands for the window's own. */
    private final java.util.List<HeadBar> heads = new java.util.ArrayList<>();
    private final HBox own;
    /** The buttons of the window, and what they stand beside: over the screen's bar, under no card. */
    private final HBox buttons = new HBox();
    private final ServerChips chips;
    private final Button minimize = control("—", "MINIMIZE");
    private final Button maximize = control("□", "MAXIMIZE");
    private final Button close = control("×", "CLOSE");
    private final Region spacer = new Region();
    private LineMark line;
    /** A window opened only to be read has nothing but a cross. */
    private boolean minimizeMissing;
    private int resizing;
    private double pressedX;
    private double pressedY;
    private double originalX;
    private double originalY;
    private double originalWidth;
    private double originalHeight;
    private double dragX;
    private double dragY;
    private boolean moving;
    private boolean expanded;
    private javafx.geometry.Rectangle2D restoreBounds;

    private KuboWindow(Stage stage, Node content, boolean full) {
        this.stage = stage;
        getStyleClass().add("kubo-window");
        chips = full ? new ServerChips(stage) : null;
        own = titleBar(full);
        setTop(own);
        buttons.getStyleClass().add("window-buttons");
        buttons.setAlignment(Pos.CENTER_RIGHT);
        buttons.setManaged(false);
        // Above the screens and their cards, whichever comes after.
        buttons.setViewOrder(-1);
        buttons.setPickOnBounds(false);
        if (chips != null) {
            chips.setViewOrder(-1);
            chips.managedProperty().addListener((observable, before, now) -> requestLayout());
            chips.widthProperty().addListener((observable, before, now) -> requestLayout());
        }
        installResizeEdges();
        setContent(content);
        stage.getProperties().put(KuboWindow.class, this);
        // Ctrl+K in any Kubo window: the palette of screens and actions.
        addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, event -> {
            if (Palette.opens(event)) {
                Palette.open(stage);
                event.consume();
            }
        });
        stage.addEventHandler(javafx.stage.WindowEvent.WINDOW_SHOWN, event -> {
            if (expanded) {
                if (restoreBounds == null) rememberBounds();
                fitWorkArea();
            } else {
                rememberBounds();
            }
        });
        // Windows can request native maximization through a system shortcut. Convert it
        // into the same work-area expansion as the title-bar button.
        stage.maximizedProperty().addListener((observable, before, now) -> {
            if (now) javafx.application.Platform.runLater(() -> {
                if (!stage.isMaximized()) return;
                stage.setMaximized(false);
                expanded = true;
                fitWorkArea();
                updateMaximizeButton();
            });
        });
    }

    /**
     * Installs the custom frame. Must be called before the stage is shown.
     */
    public static KuboWindow install(Stage stage, Node content) {
        return install(stage, content, true);
    }

    /**
     * The same frame with one button on it.
     *
     * <p>For a window that is watching something rather than holding a screen: it is opened to be read and
     * closed when it has been. Minimise and maximise on a panel like that are two more things to decide about
     * and neither is ever wanted. It still moves by its bar and still resizes by its edges.
     */
    public static KuboWindow installBare(Stage stage, Node content) {
        return install(stage, content, false);
    }

    private static KuboWindow install(Stage stage, Node content, boolean full) {
        Objects.requireNonNull(stage, "stage");
        Objects.requireNonNull(content, "content");
        stage.initStyle(StageStyle.UNDECORATED);
        AppIcons.applyTo(stage);
        return new KuboWindow(stage, content, full);
    }

    public void setContent(Node content) {
        screen = Objects.requireNonNull(content, "content");
        layers.getChildren().setAll(screen);
        if (over != null) {
            layers.getChildren().add(over);
        }
        if (getCenter() != layers) {
            setCenter(layers);
        }
    }

    Stage stage() {
        return stage;
    }

    /** A screen's bar comes in the window, or leaves it. */
    void headed(HeadBar head, boolean in) {
        heads.remove(head);
        if (in) {
            heads.add(head);
            installMove(head);
        }
        boolean lent = !heads.isEmpty();
        if (lent == (getTop() == null)) {
            return;
        }
        if (lent) {
            setTop(null);
            buttons.getChildren().setAll(line, minimize, maximize, close);
            getChildren().add(buttons);
            if (chips != null) {
                own.getChildren().remove(chips);
                chips.setAlignment(Pos.CENTER_LEFT);
                getChildren().add(chips);
            }
        } else {
            getChildren().remove(buttons);
            own.getChildren().addAll(line, minimize, maximize, close);
            if (chips != null) {
                getChildren().remove(chips);
                own.getChildren().add(own.getChildren().indexOf(spacer), chips);
            }
            setTop(own);
        }
        if (minimizeMissing) {
            buttons.getChildren().removeAll(minimize, maximize);
            own.getChildren().removeAll(minimize, maximize);
        }
    }

    /** A screen's bar was laid out: the other servers stand where it kept room for them. */
    void seated(HeadBar head) {
        if (chips != null && getTop() == null && head.inSight()) {
            double at = Math.round(sceneToLocal(head.seat()).getX());
            if (chips.getLayoutX() != at) {
                chips.setLayoutX(at);
            }
        }
    }

    @Override
    protected void layoutChildren() {
        super.layoutChildren();
        if (getTop() != null) {
            return;
        }
        javafx.geometry.Insets edge = getInsets();
        double wide = buttons.prefWidth(-1);
        buttons.resizeRelocate(getWidth() - edge.getRight() - wide, edge.getTop(), wide, HeadBar.TALL - 1);
        double others = 0;
        if (chips != null) {
            others = chips.isVisible() ? Math.ceil(chips.prefWidth(-1)) : 0;
            chips.resize(others, HeadBar.TALL - 1);
            chips.setLayoutY(edge.getTop());
        }
        for (HeadBar head : heads) {
            head.room(wide, others);
        }
    }

    /** Lays something over whatever screen the window shows, or takes it off when null. It stays when the screen changes under it. */
    public void cover(Node node) {
        if (over != null) {
            layers.getChildren().remove(over);
        }
        over = node;
        if (over != null) {
            layers.getChildren().add(over);
        }
    }

    /** The frame of this stage, or null when it has none. */
    public static KuboWindow of(Stage stage) {
        return stage.getProperties().get(KuboWindow.class) instanceof KuboWindow frame ? frame : null;
    }

    /** Expands an installed frame, including calls made before the window is first shown. */
    public static void maximize(Stage stage) {
        KuboWindow frame = (KuboWindow) stage.getProperties().get(KuboWindow.class);
        if (frame == null) throw new IllegalStateException("Install KuboWindow before expanding it");
        if (!frame.expanded) frame.toggleMaximized();
    }

    /** True when the window fills its screen's work area. */
    public static boolean isExpanded(Stage stage) {
        KuboWindow frame = (KuboWindow) stage.getProperties().get(KuboWindow.class);
        return frame != null && frame.expanded;
    }

    /** Puts the window at these bounds, out of the expanded state: to stand where another stood, or beside it. */
    public static void placeAt(Stage stage, javafx.geometry.Rectangle2D bounds) {
        KuboWindow frame = (KuboWindow) stage.getProperties().get(KuboWindow.class);
        if (frame == null) {
            return;
        }
        if (frame.expanded) {
            frame.expanded = false;
            frame.updateMaximizeButton();
        }
        frame.place(bounds);
        frame.rememberBounds();
    }

    /** The work area of the screen the window is mostly on. */
    public static javafx.geometry.Rectangle2D workArea(Stage stage) {
        KuboWindow frame = (KuboWindow) stage.getProperties().get(KuboWindow.class);
        javafx.stage.Screen screen = frame == null ? javafx.stage.Screen.getPrimary() : frame.currentScreen();
        return screen.getVisualBounds();
    }

    private HBox titleBar(boolean full) {
        HeadBar.Way way = new HeadBar.Way(null);
        way.of(stage);
        RootWatch.follow(way, way::root);
        Label title = new Label();
        title.textProperty().bind(Bindings.createStringBinding(() -> windowTitle(stage.getTitle()), stage.titleProperty()));
        title.getStyleClass().add("window-title");

        HBox.setHgrow(spacer, Priority.ALWAYS);
        close.getStyleClass().add("window-close");
        minimize.setOnAction(event -> stage.setIconified(true));
        maximize.setOnAction(event -> toggleMaximized());
        close.setOnAction(event -> stage.fireEvent(new javafx.stage.WindowEvent(stage,
                javafx.stage.WindowEvent.WINDOW_CLOSE_REQUEST)));

        line = new LineMark(stage);
        minimizeMissing = !full;
        HBox bar = full
                ? new HBox(10, way, title, chips, spacer, line, minimize, maximize, close)
                : new HBox(10, way, title, spacer, line, close);
        bar.getStyleClass().add("window-title-bar");
        bar.setAlignment(Pos.CENTER_LEFT);
        installMove(bar);
        return bar;
    }

    private static Button control(String text, String accessibleText) {
        Button button = new Button(text);
        button.getStyleClass().add("window-control");
        button.setAccessibleText(accessibleText);
        button.setFocusTraversable(false);
        return button;
    }

    private static String windowTitle(String title) {
        if (title == null || title.isBlank() || title.equals("Kubo")) {
            return "";
        }
        String said = title.startsWith("Kubo — ") ? title.substring("Kubo — ".length()) : title;
        // The server and its account are drawn at the start of the bar.
        int at = said.lastIndexOf(" — ");
        if (at > 0 && said.substring(at + 3).matches("[^\\s@]+@\\S+")) {
            said = said.substring(0, at);
        }
        return said.endsWith(" — Kubo") ? said.substring(0, said.length() - " — Kubo".length()) : said;
    }

    private void toggleMaximized() {
        if (expanded) {
            expanded = false;
            if (restoreBounds != null) place(restoreBounds);
        } else {
            if (stage.isShowing()) rememberBounds();
            expanded = true;
            if (stage.isShowing()) fitWorkArea();
        }
        updateMaximizeButton();
    }

    private void updateMaximizeButton() {
        pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("expanded"), expanded);
        maximize.setText(expanded ? "❐" : "□");
        maximize.setAccessibleText(expanded ? "RESTORE" : "MAXIMIZE");
    }

    private void rememberBounds() {
        restoreBounds = new javafx.geometry.Rectangle2D(stage.getX(), stage.getY(),
                stage.getWidth(), stage.getHeight());
    }

    private javafx.stage.Screen currentScreen() {
        if (!Double.isFinite(stage.getX()) || !Double.isFinite(stage.getY())) return javafx.stage.Screen.getPrimary();
        javafx.geometry.Rectangle2D bounds = new javafx.geometry.Rectangle2D(stage.getX(), stage.getY(),
                Math.max(1, stage.getWidth()), Math.max(1, stage.getHeight()));
        return javafx.stage.Screen.getScreens().stream()
                .max(java.util.Comparator.comparingDouble(screen -> WindowArea.overlap(bounds, screen.getBounds())))
                .orElse(javafx.stage.Screen.getPrimary());
    }

    private void fitWorkArea() {
        javafx.stage.Screen screen = currentScreen();
        place(WindowArea.expanded(screen.getBounds(), screen.getVisualBounds(), com.kubo.platform.Host.isWindows()));
    }

    private void place(javafx.geometry.Rectangle2D bounds) {
        // A monitor may be smaller than the one this window was created on.
        stage.setMinWidth(Math.min(stage.getMinWidth(), bounds.getWidth()));
        stage.setMinHeight(Math.min(stage.getMinHeight(), bounds.getHeight()));
        stage.setX(bounds.getMinX());
        stage.setY(bounds.getMinY());
        stage.setWidth(bounds.getWidth());
        stage.setHeight(bounds.getHeight());
    }

    private void installMove(HBox bar) {
        bar.setOnMousePressed(event -> {
            if (event.getButton() != MouseButton.PRIMARY || isWindowControl(event.getTarget())) {
                return;
            }
            moving = true;
            dragX = event.getScreenX() - stage.getX();
            dragY = event.getScreenY() - stage.getY();
        });
        bar.setOnMouseDragged(event -> {
            if (!moving || event.getButton() != MouseButton.PRIMARY) {
                return;
            }
            if (expanded) {
                double ratio = event.getSceneX() / Math.max(1, stage.getWidth());
                toggleMaximized();
                stage.setX(event.getScreenX() - stage.getWidth() * ratio);
                stage.setY(event.getScreenY() - 17);
                dragX = event.getScreenX() - stage.getX();
                dragY = event.getScreenY() - stage.getY();
            }
            stage.setX(event.getScreenX() - dragX);
            stage.setY(event.getScreenY() - dragY);
        });
        bar.setOnMouseReleased(event -> {
            moving = false;
            if (!expanded) rememberBounds();
        });
        bar.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2
                    && !isWindowControl(event.getTarget())) {
                toggleMaximized();
            }
        });
    }

    private static boolean isWindowControl(Object target) {
        Node node = target instanceof Node value ? value : null;
        while (node != null) {
            if (node.getStyleClass().contains("window-control")) {
                return true;
            }
            node = node.getParent();
        }
        return false;
    }

    private void installResizeEdges() {
        addEventFilter(MouseEvent.MOUSE_MOVED, event -> {
            if (!expanded && resizing == 0) {
                int edge = edgeAt(event.getSceneX(), event.getSceneY());
                setCursor(cursorFor(edge));
            }
        });
        addEventFilter(MouseEvent.MOUSE_PRESSED, event -> {
            if (event.getButton() != MouseButton.PRIMARY || expanded
                    || isWindowControl(event.getTarget())) {
                return;
            }
            resizing = edgeAt(event.getSceneX(), event.getSceneY());
            if (resizing == 0) {
                return;
            }
            pressedX = event.getScreenX();
            pressedY = event.getScreenY();
            originalX = stage.getX();
            originalY = stage.getY();
            originalWidth = stage.getWidth();
            originalHeight = stage.getHeight();
            event.consume();
        });
        addEventFilter(MouseEvent.MOUSE_DRAGGED, event -> {
            if (resizing == 0) {
                return;
            }
            resizeStage(event.getScreenX() - pressedX, event.getScreenY() - pressedY);
            event.consume();
        });
        addEventFilter(MouseEvent.MOUSE_RELEASED, event -> {
            if (resizing != 0 && !expanded) rememberBounds();
            resizing = 0;
        });
    }

    private int edgeAt(double x, double y) {
        int edge = 0;
        if (x <= EDGE) {
            edge |= LEFT;
        } else if (x >= getWidth() - EDGE) {
            edge |= RIGHT;
        }
        if (y <= EDGE) {
            edge |= TOP;
        } else if (y >= getHeight() - EDGE) {
            edge |= BOTTOM;
        }
        return edge;
    }

    private void resizeStage(double dx, double dy) {
        double minWidth = Math.max(320, stage.getMinWidth());
        double minHeight = Math.max(240, stage.getMinHeight());
        if ((resizing & LEFT) != 0) {
            double width = Math.max(minWidth, originalWidth - dx);
            stage.setX(originalX + originalWidth - width);
            stage.setWidth(width);
        } else if ((resizing & RIGHT) != 0) {
            stage.setWidth(Math.max(minWidth, originalWidth + dx));
        }
        if ((resizing & TOP) != 0) {
            double height = Math.max(minHeight, originalHeight - dy);
            stage.setY(originalY + originalHeight - height);
            stage.setHeight(height);
        } else if ((resizing & BOTTOM) != 0) {
            stage.setHeight(Math.max(minHeight, originalHeight + dy));
        }
    }

    private static Cursor cursorFor(int edge) {
        return switch (edge) {
            case LEFT -> Cursor.W_RESIZE;
            case RIGHT -> Cursor.E_RESIZE;
            case TOP -> Cursor.N_RESIZE;
            case BOTTOM -> Cursor.S_RESIZE;
            case LEFT | TOP -> Cursor.NW_RESIZE;
            case RIGHT | TOP -> Cursor.NE_RESIZE;
            case LEFT | BOTTOM -> Cursor.SW_RESIZE;
            case RIGHT | BOTTOM -> Cursor.SE_RESIZE;
            default -> Cursor.DEFAULT;
        };
    }
}
