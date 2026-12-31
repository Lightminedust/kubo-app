package com.kubo.ui;

import com.kubo.session.Server;
import com.kubo.session.Servers;
import com.kubo.ui.look.Brush;
import com.kubo.ui.look.Looks;
import com.kubo.ui.look.Signs;
import javafx.animation.AnimationTimer;
import javafx.beans.InvalidationListener;
import javafx.beans.WeakInvalidationListener;
import javafx.geometry.Pos;
import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The dock at the foot of the main window: its pages, then the shells and the logs, each a sign with its name under it. A sign grows
 * under the pointer, and its neighbours a little; none of them leaves its place.
 */
public final class Dock extends HBox {

    /** What it takes at the foot of a page, with the air around it. */
    public static final double TALL = 92;
    private static final double ICON = 40;
    private static final double GROWS = 0.34;
    /** How far from the pointer a sign still grows. */
    private static final double REACH = 62;

    private final HBox bar = new HBox(6);
    private final Map<Button, String> screens = new LinkedHashMap<>();
    private final List<Button> all = new ArrayList<>();
    private final InvalidationListener windows = observable -> javafx.application.Platform.runLater(this::mark);
    private Button lit;
    private Button coming;
    private double jumping;
    private double pointer = -1;
    private long before = -1;
    private final AnimationTimer growing = new AnimationTimer() {
        @Override
        public void handle(long now) {
            grow(before < 0 ? 1.0 / 60 : Math.min(0.1, (now - before) / 1e9));
            before = now;
        }
    };

    /** @param pages the pages of the window, one of them shown */
    public Dock(Button... pages) {
        setAlignment(Pos.TOP_CENTER);
        setMinHeight(TALL);
        setPrefHeight(TALL);
        setMaxHeight(TALL);
        // What is behind it is reached on both sides of the bar.
        setPickOnBounds(false);
        bar.getStyleClass().add("dock");
        bar.setAlignment(Pos.CENTER);
        bar.setMaxHeight(Region.USE_PREF_SIZE);
        getChildren().add(bar);
        for (Button page : pages) {
            add(page);
        }
        bar.setOnMouseMoved(event -> point(event.getX()));
        bar.setOnMouseExited(event -> point(-1));
        Window.getWindows().addListener(new WeakInvalidationListener(windows));
    }

    /** The bar itself, without the air around it. */
    public Region bar() {
        return bar;
    }

    /** Dresses a button as a page of the window, with its sign and its name. */
    public static void page(Button name, String screen) {
        Icon icon = new Icon(screen);
        icon.relocate(-ICON / 2, -ICON / 2);
        icon.setScaleX(0.5);
        icon.setScaleY(0.5);
        Pane holder = new Pane(icon);
        holder.setMinSize(ICON, ICON);
        holder.setPrefSize(ICON, ICON);
        holder.setMaxSize(ICON, ICON);
        name.setGraphic(holder);
        name.setContentDisplay(ContentDisplay.TOP);
        name.setGraphicTextGap(5);
        name.setFocusTraversable(false);
        name.setMinWidth(Region.USE_PREF_SIZE);
        name.getStyleClass().setAll("button", "dock-item");
    }

    private void add(Button name) {
        all.add(name);
        bar.getChildren().add(name);
    }

    /** One that opens something in the page, and no window. */
    public Dock also(Button name, String sign) {
        page(name, sign);
        add(name);
        return this;
    }

    /** Whether it stands on the picture of the home, whose glass is behind it. */
    public void onGlass(boolean on) {
        bar.getStyleClass().remove("dock-glass");
        if (on) {
            bar.getStyleClass().add("dock-glass");
        }
    }

    /** What follows the pages: the shells, the logs. */
    public Dock tool(Button name, String screen) {
        if (screens.isEmpty()) {
            Region rule = new Region();
            rule.getStyleClass().add("dock-rule");
            bar.getChildren().add(rule);
        }
        page(name, screen);
        screens.put(name, screen);
        add(name);
        return this;
    }

    /** The page that is shown. */
    public static void shown(Button page, boolean on) {
        page.getStyleClass().remove("dock-item-on");
        if (on) {
            page.getStyleClass().add("dock-item-on");
        }
        if (page.getGraphic() instanceof Pane holder && holder.getChildren().get(0) instanceof Icon icon) {
            icon.on(on);
        }
    }

    /** One that is open inside this window. */
    public void lit(Button name, boolean on) {
        lit = on ? name : null;
        mark();
    }

    /** Its page is on its way: the sign jumps until it is there. Null once it is. */
    public void comes(Button name) {
        if (name != coming) {
            coming = name;
            jumping = 0;
            before = -1;
            growing.start();
        }
    }

    /** Marks the ones that are open. */
    private void mark() {
        Window window = getScene() == null ? null : getScene().getWindow();
        Server server = window instanceof Stage stage ? Servers.of(stage) : null;
        screens.forEach((name, screen) -> shown(name, name == lit || server != null && Window.getWindows().stream().anyMatch(other -> other != window
                && other.isShowing() && other instanceof Stage stage && Servers.of(stage) == server && screen.equals(Servers.screenOf(other)))));
    }

    /** The sign of one of them, in the look the user chose: the page that is shown has the colour of the theme. */
    private static final class Icon extends Canvas {

        /** Drawn twice as large as it stands: it stays sharp when it grows. */
        private static final double TWO = 2 * ICON;

        private final String sign;
        private final InvalidationListener changed = observable -> draw();
        private boolean on;

        Icon(String sign) {
            super(TWO, TWO);
            this.sign = sign;
            Looks.shared().nowProperty().addListener(new WeakInvalidationListener(changed));
            draw();
        }

        void on(boolean on) {
            if (on != this.on) {
                this.on = on;
                draw();
            }
        }

        private void draw() {
            Brush gc = Brush.of(this);
            gc.clearRect(0, 0, TWO, TWO);
            gc.setTextBaseline(VPos.CENTER);
            Signs.page(gc, Looks.shared().style(), sign, TWO, on, 2);
        }
    }

    private void point(double x) {
        pointer = x;
        before = -1;
        growing.start();
    }

    private void grow(double passed) {
        boolean moving = coming != null;
        jumping += passed;
        for (Button one : all) {
            Node icon = ((Pane) one.getGraphic()).getChildren().get(0);
            double far = pointer < 0 ? REACH * 9 : pointer - (one.getBoundsInParent().getMinX() + one.getWidth() / 2);
            double to = 1 + GROWS * Math.exp(-far * far / (REACH * REACH) * 2);
            double at = icon.getScaleX() * 2;
            double next = Math.abs(to - at) < 0.004 ? to : at + (to - at) * (1 - Math.exp(-passed * 16));
            moving |= next != to;
            icon.setScaleX(next / 2);
            icon.setScaleY(next / 2);
            // It grows upwards: its foot stays where it was.
            icon.setTranslateY(-(next - 1) * ICON / 2 - (one == coming ? 11 * Math.abs(Math.sin(jumping * 5)) : 0));
        }
        if (!moving) {
            growing.stop();
        }
    }
}
