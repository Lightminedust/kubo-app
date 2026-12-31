package com.kubo.ui;


import com.kubo.connection.ssh.LineState;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import com.kubo.ui.Flow.Strand;
import com.kubo.ui.look.Brush;
import com.kubo.ui.look.Looks;
import com.kubo.ui.look.Style;
import com.kubo.ui.look.Worn;
import javafx.beans.InvalidationListener;
import javafx.beans.WeakInvalidationListener;
import javafx.geometry.Insets;
import javafx.geometry.Point2D;
import javafx.geometry.Pos;
import javafx.geometry.VPos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The bar on top of a screen, drawn as the way to what is on it: Kubo, the line to the server, the server and the account it is
 * read as, then the screen. It is the only bar: in a window of Kubo's the buttons of the window stand at its end.
 */
public final class HeadBar extends HBox {

    public static final double TALL = 42;
    private static final double LEFT = 24;
    private static final double END = 28;
    private static final Pattern ACCOUNT = Pattern.compile("([^\\s@/]+)@([^\\s@]+?)(?::\\d+)?");

    private final Way way;
    private final Region seat = new Region();
    private final Label facts;
    private KuboWindow frame;

    /**
     * @param sign  the screen's, or null on the page of the server itself
     * @param name  its name, or everything its window holds
     * @param facts what is known of it in a few words; an address of the server is drawn with the server instead
     * @param end   what stands at the end: tools, root
     */
    public HeadBar(ScreenSigns.Sign sign, Node name, Label facts, Node... end) {
        super(9);
        this.facts = facts == null ? new Label() : facts;
        way = new Way(sign);
        getStyleClass().add("term-bar");
        setAlignment(Pos.CENTER_LEFT);
        setMinHeight(TALL);
        setPrefHeight(TALL);
        setMaxHeight(TALL);
        this.facts.setMinWidth(0);
        seat.setMinWidth(0);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        getChildren().add(way);
        if (name != null) {
            getChildren().add(name);
        }
        getChildren().addAll(this.facts, seat, gap);
        getChildren().addAll(end);
        HBox.setMargin(this.facts, new Insets(0, 0, 0, 5));
        setPadding(new Insets(0, END, 0, 0));
        this.facts.textProperty().addListener((observable, before, now) -> told());
        told();
        RootWatch.follow(this, on -> {
            way.root(on);
            getStyleClass().remove("head-root");
            if (on) {
                getStyleClass().add("head-root");
            }
        });
        sceneProperty().addListener((observable, before, scene) -> placed());
        placed();
    }

    /** It follows the look the user chose, with what is under it. */
    public HeadBar dressed() {
        way.dressed = true;
        way.draw();
        return this;
    }

    /** In a window of Kubo's the bar is the window's own. */
    private void placed() {
        KuboWindow now = getScene() != null && getScene().getRoot() instanceof KuboWindow window ? window : null;
        if (now == frame) {
            return;
        }
        if (frame != null) {
            frame.headed(this, false);
        }
        frame = now;
        if (now != null) {
            now.headed(this, true);
            way.of(now.stage());
        }
    }

    /** What the buttons of the window take at the end, and the other servers after the screen's name. */
    void room(double buttons, double chips) {
        Insets wanted = new Insets(0, buttons + 14, 0, 0);
        if (!wanted.equals(getPadding())) {
            setPadding(wanted);
        }
        if (seat.getPrefWidth() != chips) {
            seat.setMinWidth(chips);
            seat.setPrefWidth(chips);
        }
    }

    /** Where the other servers stand, in the window. */
    Point2D seat() {
        return seat.localToScene(0, 0);
    }

    /** Whether it is the one in sight: a window may hold several screens. */
    boolean inSight() {
        for (Node up = this; up != null; up = up.getParent()) {
            if (!up.isVisible()) {
                return false;
            }
        }
        return true;
    }

    @Override
    protected void layoutChildren() {
        super.layoutChildren();
        if (frame != null) {
            frame.seated(this);
        }
    }

    /** An address among the facts belongs to the server on the way. */
    private void told() {
        Matcher account = ACCOUNT.matcher(facts.getText() == null ? "" : facts.getText().strip());
        boolean address = account.matches();
        way.told(address ? account.group(2) : "", address ? account.group(1) : "");
        boolean shown = !address && facts.getText() != null && !facts.getText().isBlank();
        facts.setVisible(shown);
        facts.setManaged(shown);
    }

    /** Kubo, the line, the server, the account, and the sign of the screen. */
    static final class Way extends Region {

        private static final double RACK = 26;
        private static final double LINE = 34;
        private static final double MOST = 210;

        private final Canvas canvas = new Canvas();
        private final ScreenSigns.Sign sign;
        private final InvalidationListener changed = observable -> draw();
        private final WeakInvalidationListener weak = new WeakInvalidationListener(changed);
        private Stage stage;
        private Server server;
        private String saidHost = "";
        private String saidAccount = "";
        private boolean root;
        private double from;
        private double to;
        private boolean hot;
        private boolean dressed;

        Way(ScreenSigns.Sign sign) {
            this.sign = sign;
            getChildren().add(canvas);
            setMinWidth(USE_PREF_SIZE);
            setMinHeight(TALL - 2);
            Looks.shared().nowProperty().addListener(new WeakInvalidationListener(changed));
            setOnMouseMoved(event -> over(event.getX() >= from && event.getX() <= to && server != null));
            setOnMouseExited(event -> over(false));
            setOnMouseClicked(event -> {
                if (hot && event.isStillSincePress() && event.getClickCount() == 1) {
                    home();
                }
            });
            Worn.follow(this, style -> draw());
        }

        private void over(boolean on) {
            if (on != hot) {
                hot = on;
                setCursor(on ? Cursor.HAND : Cursor.DEFAULT);
                draw();
            }
        }

        /** The window of the server itself comes to the front, on this server. */
        private void home() {
            for (Window window : Window.getWindows()) {
                if (Servers.isMain(window) && window instanceof Stage main) {
                    if (server != null && Servers.all().contains(server)) {
                        Servers.show(server);
                    }
                    main.toFront();
                    main.requestFocus();
                    return;
                }
            }
        }

        void root(boolean on) {
            root = on;
            draw();
        }

        void told(String host, String account) {
            saidHost = host;
            saidAccount = account;
            draw();
        }

        void of(Stage window) {
            if (stage == null) {
                stage = window;
                window.getProperties().addListener((javafx.collections.MapChangeListener<Object, Object>) change -> {
                    if (change.getKey() == Server.class) {
                        bind();
                    }
                });
            }
            bind();
        }

        private void bind() {
            Server now = Servers.of(stage);
            if (now != server) {
                if (server != null) {
                    server.nameProperty().removeListener(weak);
                    server.lineProperty().removeListener(weak);
                    server.stateProperty().removeListener(weak);
                }
                server = now;
                if (now != null) {
                    now.nameProperty().addListener(weak);
                    now.lineProperty().addListener(weak);
                    now.stateProperty().addListener(weak);
                    Tips.later(this, now.connection() == null ? now.name() : now.connection().target().toString());
                }
            }
            draw();
        }

        private String host() {
            return server != null ? server.name() : saidHost;
        }

        private String account() {
            return server != null && server.connection() != null ? server.connection().target().username() : saidAccount;
        }

        private Style style() {
            return dressed ? Looks.shared().style() : Style.KUBO;
        }

        private void draw() {
            Worn.as(this, this::drawn);
        }

        private void drawn() {
            Style style = style();
            Font head = style.bold(13);
            Font plain = style.plain(12);
            String host = ClickMap.cut(host(), head, MOST);
            String account = root ? "root" : account();
            double brand = brand();
            double wide = LEFT + brand;
            if (!host.isEmpty()) {
                wide += 12 + LINE + 6 + RACK + 9 + Flow.width(host, head) + (account.isEmpty() ? 0 : 9 + Flow.width(account, plain) + (root ? 14 : 0));
            }
            if (sign != null) {
                wide += (host.isEmpty() ? 12 + LINE : 10 + LINE) + 6 + RACK;
            }
            wide = Math.ceil(wide) + 2;
            if (canvas.getWidth() != wide) {
                canvas.setWidth(wide);
                canvas.setHeight(TALL - 2);
                setPrefWidth(wide);
            }
            Brush gc = Brush.of(canvas);
            gc.clearRect(0, 0, wide, TALL);
            gc.setTextBaseline(VPos.CENTER);
            double middle = (TALL - 2) / 2;
            brand(gc, LEFT, middle);
            double x = LEFT + brand + 12;
            if (!host.isEmpty()) {
                line(gc, x, middle);
                x += LINE + 6;
                from = x - 4;
                LineState now = server == null ? null : server.line();
                boolean up = now == null || now.up();
                Color ink = !up ? now.stage() == LineState.Stage.QUIET ? MapSigns.AMBER : FineSigns.FAULT : root ? MapSigns.ALERT : MapSigns.GREEN;
                MapSigns.rack(gc, x, middle, RACK, 22, ink, hot || up, !up);
                x += RACK + 9;
                x += FineSigns.text(gc, host, x, middle, hot ? Color.WHITE : dressed ? style.text() : Flow.TEXT, head);
                if (!account.isEmpty()) {
                    x += 9;
                    double its = Flow.width(account, plain);
                    if (root) {
                        // The one state that has to be impossible to miss.
                        gc.setFill(MapSigns.ALERT);
                        gc.fillRoundRect(x, middle - 9, its + 14, 18, 5, 5);
                        FineSigns.text(gc, account, x + 7, middle, Color.web("#08080d"), style.bold(12));
                        x += its + 14;
                    } else {
                        FineSigns.text(gc, account, x, middle, style.quiet(), plain);
                        x += its;
                    }
                }
                to = x + 4;
                x += 10;
            }
            if (sign != null) {
                Color wire = MapSigns.faded(root ? MapSigns.ALERT : sign.ink(), 0.55);
                FineSigns.cable(gc, Strand.line(x, middle, x + LINE - 4, middle), wire, 1.2);
                MapSigns.arrow(gc, x + LINE, middle, 1, wire);
                x += LINE + 6;
                FineSigns.sign(gc, x, middle, RACK, 22, sign.kind(), sign.ink(), true);
            }
        }

        /** The line to the server, as whole as it is. */
        private void line(Brush gc, double x, double y) {
            LineState now = server == null ? null : server.line();
            if (now == null || now.up()) {
                FineSigns.cable(gc, Strand.line(x, y, x + LINE, y), MapSigns.faded(root ? MapSigns.ALERT : MapSigns.GREEN, 0.7), 1.2);
                return;
            }
            boolean quiet = now.stage() == LineState.Stage.QUIET;
            FineSigns.dashed(gc, Strand.line(x, y, x + LINE, y), quiet ? MapSigns.AMBER : FineSigns.FAULT, 1.2);
            if (!quiet) {
                double at = x + LINE / 2;
                gc.setFill(Flow.WELL);
                gc.fillRect(at - 6, y - 6, 12, 12);
                gc.setStroke(FineSigns.FAULT);
                gc.setLineWidth(1.4);
                gc.strokeLine(at - 3.5, y - 3.5, at + 3.5, y + 3.5);
                gc.strokeLine(at - 3.5, y + 3.5, at + 3.5, y - 3.5);
            }
        }

        private Font title() {
            return style().bold(dressed ? 18 : 17);
        }

        private double brand() {
            return Flow.width("Kubo", title()) + 12;
        }

        /** The name and its cursor. */
        private void brand(Brush gc, double x, double y) {
            Style style = style();
            double wide = FineSigns.text(gc, "Kubo", x, y, style.text(), title());
            boolean dots = (dressed ? style : gc.style()).frame() == Style.Frame.DOTS;
            Brush its = gc.plain();
            its.setFill(Looks.shared().style().accent());
            its.fillRect(Math.round(x + wide + 2), Math.round(y + (dots ? 6 : 5)), 9, dots ? 3 : 2.5);
        }
    }
}
