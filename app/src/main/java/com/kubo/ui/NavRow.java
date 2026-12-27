package com.kubo.ui;

import com.kubo.session.Server;
import com.kubo.session.Servers;
import javafx.animation.AnimationTimer;
import javafx.animation.PauseTransition;
import javafx.beans.InvalidationListener;
import javafx.beans.WeakInvalidationListener;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.shape.Rectangle;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.List;

/**
 * The row that leads to the screens. The pages of the window itself stand together with their names; every other screen is its
 * sign alone, and its name slides out of it under the pointer, which stays on it whatever folds beside. A screen whose window is
 * open is underlined.
 */
public final class NavRow extends Pane {

    private static final double TALL = 44;
    private static final double HIGH = 28;
    private static final double SIGN = 16;
    /** The seat of a sign alone. */
    private static final double SEAT = 34;
    private static final double GAP = 2;
    private static final double LEFT = 24;
    private static final double RIGHT = 28;
    /** Between the pages and the screens. */
    private static final double APART = 14;
    /** How far inside the one pointed at the pointer is kept. */
    private static final double EDGE = 6;
    /** How long a name stays once the pointer has left. */
    private static final Duration STAYS = Duration.millis(220);

    /** One screen: its sign, and how far its name is out. */
    private final class Way {
        private final Button name;
        private final String screen;
        private final Rectangle clip = new Rectangle(SEAT, HIGH);
        private final Rectangle mark = new Rectangle(14, 2);
        private final Side side;
        private double out;
        private double at;

        Way(Button name, String screen, Side side) {
            this.name = name;
            this.screen = screen;
            this.side = side;
            ScreenSigns.Sign sign = ScreenSigns.of(screen);
            name.setGraphic(Glyph.of(sign.kind(), SIGN, sign.ink()));
            // Far enough for nothing of the name to show in the seat of a sign alone.
            name.setGraphicTextGap(14);
            name.setAlignment(Pos.CENTER_LEFT);
            name.setFocusTraversable(false);
            name.getStyleClass().setAll("button", "nav-way");
            clip.setArcWidth(10);
            clip.setArcHeight(10);
            name.setClip(clip);
            mark.setFill(sign.ink());
            mark.setMouseTransparent(true);
            mark.setVisible(false);
            name.setOnMouseEntered(event -> point(this, name.getLayoutX() + event.getX()));
            name.setOnMouseExited(event -> leaving.playFromStart());
            name.textProperty().addListener((observable, before, now) -> requestLayout());
        }

        double wide() {
            return SEAT + out * (full() - SEAT);
        }

        double full() {
            return Math.max(SEAT, Math.ceil(name.prefWidth(HIGH)));
        }
    }

    /** The screens of one end of the row. */
    private static final class Side {
        private final List<Way> ways = new ArrayList<>();
        private final boolean right;
        /** The one pointed at, and where it goes: at its place, or as near as the pointer stays on it. */
        private Way held;
        private double holds;
        private double from = Double.NaN;

        Side(boolean right) {
            this.right = right;
        }

        double wide() {
            double sum = Math.max(0, ways.size() - 1) * GAP;
            for (Way way : ways) {
                sum += way.wide();
            }
            return sum;
        }

        double rest() {
            return ways.size() * SEAT + Math.max(0, ways.size() - 1) * GAP;
        }
    }

    private final HBox pages;
    private final Rectangle rule = new Rectangle(1, 18);
    private final Side screens = new Side(false);
    private final Side tools = new Side(true);
    private final PauseTransition leaving = new PauseTransition(STAYS);
    private final InvalidationListener windows = observable -> javafx.application.Platform.runLater(this::mark);
    private final AnimationTimer slide = new AnimationTimer() {
        @Override
        public void handle(long now) {
            double passed = last < 0 ? 1.0 / 60 : Math.min(0.05, (now - last) / 1e9);
            last = now;
            if (!step(1 - Math.exp(-passed * 17))) {
                stop();
                last = -1;
            }
        }
    };
    private long last = -1;
    private Way pointed;
    private Button lit;

    /** @param pages the pages the window itself holds, one of them shown */
    public NavRow(Button... pages) {
        this.pages = new HBox(pages);
        this.pages.getStyleClass().add("nav-pages");
        this.pages.setAlignment(Pos.CENTER_LEFT);
        getStyleClass().add("home-nav");
        rule.getStyleClass().add("nav-rule");
        setMinHeight(TALL);
        setPrefHeight(TALL);
        setMaxHeight(TALL);
        getChildren().addAll(this.pages, rule);
        leaving.setOnFinished(event -> point(null, 0));
        Window.getWindows().addListener(new WeakInvalidationListener(windows));
        setOnMouseEntered(event -> mark());
    }

    /** A page of the window itself, with its sign and its name. */
    public static void page(Button name, String screen) {
        ScreenSigns.Sign sign = ScreenSigns.of(screen);
        name.setGraphic(Glyph.of(sign.kind(), 14, sign.ink()));
        name.setGraphicTextGap(7);
        name.setFocusTraversable(false);
        name.getStyleClass().add("nav-page");
    }

    /** A screen that opens in its own window. */
    public NavRow screen(Button name, String screen) {
        return add(screens, name, screen);
    }

    /** What stands at the other end: the shells, the logs. */
    public NavRow tool(Button name, String screen) {
        return add(tools, name, screen);
    }

    private NavRow add(Side side, Button name, String screen) {
        Way way = new Way(name, screen, side);
        side.ways.add(way);
        getChildren().addAll(name, way.mark);
        return this;
    }

    /** One that is open inside this window. */
    public void lit(Button name, boolean on) {
        lit = on ? name : null;
        mark();
    }

    /** For the previews: as with the pointer on this one. */
    public void pointForPreview(String screen) {
        for (Side side : List.of(screens, tools)) {
            for (Way way : side.ways) {
                if (way.screen.equals(screen)) {
                    layout();
                    point(way, way.at + 9);
                    slide.stop();
                    step(1);
                    way.name.getStyleClass().add("nav-way-on");
                }
            }
        }
    }

    private void mark() {
        Window window = getScene() == null ? null : getScene().getWindow();
        Server server = window instanceof Stage stage ? Servers.of(stage) : null;
        List<String> open = new ArrayList<>();
        for (Window other : Window.getWindows()) {
            if (server != null && other != window && other.isShowing() && other instanceof Stage stage && Servers.of(stage) == server
                    && Servers.screenOf(other) != null) {
                open.add(Servers.screenOf(other));
            }
        }
        for (Side side : List.of(screens, tools)) {
            for (Way way : side.ways) {
                way.mark.setVisible(way.name == lit || open.contains(way.screen));
            }
        }
    }

    private void point(Way way, double pointer) {
        leaving.stop();
        if (way == pointed) {
            return;
        }
        pointed = way;
        for (Side side : List.of(screens, tools)) {
            side.held = way != null && way.side == side ? way : null;
            if (side.held != null) {
                double place = home(side, way.full());
                for (Way before : side.ways) {
                    if (before == way) {
                        break;
                    }
                    place += SEAT + GAP;
                }
                side.holds = Math.max(pointer + EDGE - way.full(), Math.min(pointer - EDGE, place));
            }
        }
        last = -1;
        slide.start();
    }

    /** One step of the way to where everything goes; false once it is there. */
    private boolean step(double part) {
        boolean moving = false;
        for (Side side : List.of(screens, tools)) {
            for (Way way : side.ways) {
                double wanted = way == pointed ? 1 : 0;
                double next = way.out + (wanted - way.out) * part;
                if (Math.abs(wanted - next) < 0.004) {
                    next = wanted;
                }
                moving |= next != wanted;
                way.out = next;
            }
            moving |= place(side, part);
        }
        return moving;
    }

    /** Where a side starts when nothing holds it, with one name out as far as this. */
    private double home(Side side, double open) {
        return side.right ? getWidth() - RIGHT - side.rest() - open + SEAT : pages.getLayoutX() + pages.getWidth() + APART * 2;
    }

    /** Stands the signs of a side next to each other around the one held; true while they are on their way. */
    private boolean place(Side side, double part) {
        if (side.ways.isEmpty()) {
            return false;
        }
        double start = pages.getLayoutX() + pages.getWidth() + APART * 2;
        double end = getWidth() - RIGHT;
        double home = side.right ? end - side.wide() : start;
        double lowest = side.right ? start + screens.rest() : start;
        double highest = (side.right ? end : end - tools.rest() - APART) - side.wide();
        boolean moving = false;
        double from;
        if (side.held != null) {
            double before = 0;
            for (Way way : side.ways) {
                if (way == side.held) {
                    break;
                }
                before += way.wide() + GAP;
            }
            double at = side.held.at + (side.holds - side.held.at) * part;
            if (Math.abs(side.holds - at) < 0.5) {
                at = side.holds;
            }
            moving = at != side.holds;
            from = at - before;
        } else if (Double.isNaN(side.from) || side.right) {
            from = home;
        } else {
            from = side.from + (home - side.from) * part;
            if (Math.abs(home - from) < 0.5) {
                from = home;
            }
            moving = from != home;
        }
        side.from = Math.max(lowest, Math.min(highest, from));
        double x = side.from;
        double y = (TALL - 1 - HIGH) / 2;
        for (Way way : side.ways) {
            way.at = x;
            way.clip.setWidth(way.wide());
            way.name.resizeRelocate(x, y, Math.max(SEAT, Math.ceil(way.name.prefWidth(HIGH))), HIGH);
            way.mark.relocate(x + (SEAT - way.mark.getWidth()) / 2, TALL - 4);
            x += way.wide() + GAP;
        }
        return moving;
    }

    @Override
    protected void layoutChildren() {
        double wide = Math.ceil(pages.prefWidth(-1));
        pages.resizeRelocate(LEFT, (TALL - 1 - HIGH) / 2, wide, HIGH);
        rule.relocate(LEFT + wide + APART, (TALL - 1 - rule.getHeight()) / 2);
        for (Side side : List.of(screens, tools)) {
            if (side.held == null) {
                side.from = Double.NaN;
            }
            place(side, 1);
        }
    }

    @Override
    protected double computeMinWidth(double height) {
        return 0;
    }
}
