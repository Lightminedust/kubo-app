package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.DockerCommands;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.LiveTimer;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.geometry.VPos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.TextAlignment;

import java.util.List;
import java.util.Optional;
import java.util.function.BiConsumer;

/**
 * A small card to start a new container: the image, an optional name and one optional published port. Kubo runs
 * {@code docker run -d}; Docker pulls the image first when the server does not have it, and the card shows the
 * layers coming in while it does, since a pull can take a while.
 */
final class RunDialog extends KuboCard {

    private final Field image = Field.text(t("image"), "nginx:alpine", "");
    private final Field name = Field.text(t("name"), t("optional"), "");
    private final Field hostPort = Field.text(t("on the server"), "", "");
    private final Field containerPort = Field.text(t("in the container"), "", "");
    private final Canvas pulling = new Canvas(460, 46);
    private final Reach reach = new Reach();
    private final Choice<Boolean> local = new Choice<>(List.of(
            new Option<>(false, Glyph.Kind.GLOBE, t("everyone"), t("past the firewall"), AMBER),
            new Option<>(true, Glyph.Kind.SERVER, t("this server"), "127.0.0.1", CYAN)), false, chosen -> redraw());
    private final LiveTimer animation;
    private final Button run;
    private double clock;

    /**
     * @param onRun    receives the image, the name and the port mappings; the second argument reports the outcome
     * @param onCancel closes the card
     */
    RunDialog(BiConsumer<RunRequest, java.util.function.Consumer<String>> onRun, Runnable onCancel) {
        super(Glyph.Kind.BOX, CYAN, t("run a container"), "", onCancel);
        setMark(t("container"));
        setPrefWidth(600);
        add(reach);
        HBox names = new HBox(10, image, name);
        HBox.setHgrow(image, Priority.ALWAYS);
        name.setPrefWidth(170);
        section(t("what to run"), names);
        Label arrow = line("→");
        HBox ports = new HBox(10, hostPort, arrow, containerPort);
        ports.setAlignment(Pos.BOTTOM_LEFT);
        HBox.setHgrow(hostPort, Priority.ALWAYS);
        HBox.setHgrow(containerPort, Priority.ALWAYS);
        section(t("a port"), new javafx.scene.layout.VBox(10, ports, local));
        for (Field field : List.of(image, hostPort, containerPort)) {
            field.input().textProperty().addListener((observable, before, now) -> redraw());
        }
        image.input().textProperty().addListener((observable, before, now) -> suggest());
        suggest();
        redraw();
        pulling.setVisible(false);
        pulling.setManaged(false);
        add(pulling);
        run = primary(t("run it"), () -> submit(onRun));
        if (image.input() instanceof TextField field) {
            field.setOnAction(event -> submit(onRun));
        }
        image.input().textProperty().addListener((observable, previous, value) -> image.say("", true));
        Platform.runLater(() -> image.input().requestFocus());

        animation = new LiveTimer(this, LiveTimer.AMBIENT, time -> {
            clock = time;
            drawPulling();
        });
    }

    /**
     * The pull-and-start animation: a stream of layers flowing into a growing image block, endlessly, since a pull
     * can take a while.
     */
    private void drawPulling() {
        GraphicsContext gc = pulling.getGraphicsContext2D();
        double w = pulling.getWidth();
        double h = pulling.getHeight();
        gc.clearRect(0, 0, w, h);
        double cy = h / 2;
        Color cyan = Color.web("#35e8ff");
        Color teal = Color.web("#6ee0c8");

        // The image block on the right filling up in layers.
        double boxX = w - 60;
        double boxW = 44;
        gc.setStroke(cyan);
        gc.setLineWidth(1);
        gc.setGlobalAlpha(0.8);
        gc.strokeRoundRect(boxX, cy - 16, boxW, 32, 6, 6);
        int layers = 6;
        double lit = (clock * 1.5) % (layers + 2);
        for (int i = 0; i < layers; i++) {
            gc.setFill(i < lit ? teal : Color.web("#1c1c24"));
            gc.setGlobalAlpha(i < lit ? 0.9 : 1);
            gc.fillRect(boxX + 3, cy + 13 - (i + 1) * 4.6, boxW - 6, 3.4);
        }

        // Particles streaming from the left into the block.
        for (int i = 0; i < 26; i++) {
            double t = (clock * 0.6 + i / 26.0 + (i * 7 % 5) * 0.03) % 1;
            double x = 4 + t * (boxX - 8);
            double y = cy + Math.sin(i * 1.7 + clock * 2) * 10 * (1 - t);
            double size = 1.4 + 2.2 * t;
            gc.setFill(i % 4 == 0 ? cyan : teal);
            gc.setGlobalAlpha(Math.sin(Math.PI * t) * 0.85);
            gc.fillOval(x - size / 2, y - size / 2, size, size);
        }

        gc.setGlobalAlpha(1);
        gc.setFill(Color.web("#8d8d9b"));
        gc.setFont(Font.font("Consolas", 10));
        gc.setTextAlign(TextAlignment.LEFT);
        gc.setTextBaseline(VPos.CENTER);
        gc.fillText(t("pulling the layers"), 4, cy - 16);
    }

    record RunRequest(String image, String name, List<String> ports) {
    }

    private void redraw() {
        reach.show(image.text().strip(), number(hostPort.text()), number(containerPort.text()),
                Boolean.TRUE.equals(local.chosen()));
    }

    /** The port an image usually answers on, shown where it would be typed; nothing for one Kubo does not know. */
    private void suggest() {
        String typed = image.text().strip();
        int usual = UsualPorts.of(typed.isEmpty() ? image.input().getPromptText() : typed);
        containerPort.input().setPromptText(usual == 0 ? "" : String.valueOf(usual));
        hostPort.input().setPromptText(usual == 0 ? "" : String.valueOf(usual < 1024 ? 8000 + usual : usual));
    }

    private static int number(String text) {
        try {
            int value = Integer.parseInt(text.strip());
            return value < 1 || value > 65535 ? 0 : value;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** Only for the previews: the drawing frozen, with a port and a reach chosen. */
    void typeForPreview(String imageText) {
        image.input().setText(imageText);
        reach.freeze(1.4);
    }

    /** Only for the previews: the drawing frozen, with a port and a reach chosen. */
    void fillForPreview(String imageText, String host, String inside, boolean onlyHere) {
        image.input().setText(imageText);
        hostPort.input().setText(host);
        containerPort.input().setText(inside);
        local.pick(onlyHere, false);
        redraw();
        reach.freeze(1.4);
    }

    /**
     * Who reaches the container, drawn: the internet and this server on the left, the firewall, the port Docker
     * opens on the server and the container behind it. A port published to everyone is drawn going over the
     * firewall, because Docker writes its own rules ahead of UFW's: that is what happens, and the reason
     * "this server only" exists. With no port, nothing outside reaches it.
     */
    private static final class Reach extends com.kubo.ui.Flow {
        private String image = "";
        private int host;
        private int inside;
        private boolean local;

        Reach() {
            super(150);
        }

        void show(String image, int host, int inside, boolean local) {
            this.image = image;
            this.host = host;
            this.inside = inside;
            this.local = local;
            paint();
        }

        @Override
        protected void paint(GraphicsContext gc, double w, double h, double t) {
            double worldY = 58;
            double hereY = h - 24;
            double wallX = w * 0.36;
            double portX = w * 0.44;
            double portWide = 92;
            double boxX = w - 154;
            double boxWide = 142;
            double mid = h / 2;
            boolean published = host > 0;
            boolean open = published && !local;
            Color world = open ? AMBER : QUIET;

            source(gc, Glyph.Kind.GLOBE, 16, worldY, world, t("the internet"));
            source(gc, Glyph.Kind.SERVER, 16, hereY, CYAN, t("this server"));

            // The firewall stands between the internet and the server, not between the server and itself: local
            // traffic passes under it. Docker's own rules sit in front of it for a published port.
            wall(gc, wallX, 42, mid + 12, GREEN, Glyph.Kind.SHIELD, false);
            if (open) {
                arc(gc, 128, worldY, portX - 4, mid, -42, AMBER, true, t, 0);
                text(gc, t("docker goes around it"), portX, mid + 32, AMBER);
            } else {
                path(gc, 128, worldY, wallX, worldY, QUIET, false, t, 0);
                stop(gc, wallX - 12, worldY, QUIET);
            }

            // This server reaches the port whenever there is one.
            if (published) {
                path(gc, 128, hereY, portX - 4, mid, CYAN, true, t, 0.4);
            } else {
                path(gc, 128, hereY, boxX, mid + 10, QUIET, false, t, 0);
                stop(gc, boxX - 12, mid + 10, QUIET);
            }

            // The port Docker opens, then the container.
            if (published) {
                Color portColour = open ? AMBER : CYAN;
                box(gc, portX, mid - 20, portWide, 40, portColour, ":" + host, local ? "127.0.0.1" : "0.0.0.0");
                path(gc, portX + portWide, mid, boxX, mid, portColour, true, t, 0.7);
            } else {
                gc.setLineDashes(4, 4);
                box(gc, portX, mid - 20, portWide, 40, QUIET, t("no port"), "");
                gc.setLineDashes();
            }
            box(gc, boxX, mid - 26, boxWide, 52, published ? (open ? AMBER : CYAN) : VIOLET,
                    image.isEmpty() ? t("container") : shortName(image, boxWide - 42), inside > 0 ? t("port {0}", inside) : "");
            sign(gc, Glyph.Kind.BOX, boxX + 6, mid - 22, 12, VIOLET);
        }

        /** Without its registry, then without its tag, when that is what it takes to stay whole. */
        private static String shortName(String image, double room) {
            if (width(image, LABEL) <= room) {
                return image;
            }
            String last = image.substring(image.lastIndexOf('/') + 1);
            int colon = last.indexOf(':');
            return width(last, LABEL) <= room || colon < 0 ? last : last.substring(0, colon);
        }
    }

    private void submit(BiConsumer<RunRequest, java.util.function.Consumer<String>> onRun) {
        Optional<String> imageProblem = DockerCommands.imageProblem(image.text());
        if (imageProblem.isPresent()) {
            image.say(image.text().isBlank() ? t("an image first") : t("letters, digits and . _ - / : @"), false);
            return;
        }
        List<String> ports = List.of();
        if (!hostPort.text().isBlank() || !containerPort.text().isBlank()) {
            Optional<String> mapping = DockerCommands.portMapping(hostPort.text(), containerPort.text(),
                    Boolean.TRUE.equals(local.chosen()));
            if (mapping.isEmpty()) {
                containerPort.say(t("1 to 65535"), false);
                return;
            }
            ports = List.of(mapping.get());
        }
        setBusy(true);
        onRun.accept(new RunRequest(image.text().strip(), name.text().strip(), ports), error -> {
            setBusy(false);
            if (error != null) {
                say(Tone.PROBLEM, error);
            }
        });
    }

    private void setBusy(boolean busy) {
        run.setDisable(busy);
        image.input().setDisable(busy);
        name.input().setDisable(busy);
        pulling.setVisible(busy);
        pulling.setManaged(busy);
        if (busy) {
            animation.start();
            say(Tone.WORKING, t("pulling and starting"));
        } else {
            animation.stop();
            say(Tone.NOTE, "");
        }
    }

    /**
     * Stops the animation; call when the card closes.
     */
    void stopAnimation() {
        animation.stop();
    }

    /**
     * Shows the busy state on a fixed frame; for previews.
     */
    void previewBusy(double time, String imageText) {
        image.input().setText(imageText);
        run.setDisable(true);
        say(Tone.WORKING, t("pulling and starting"));
        pulling.setVisible(true);
        pulling.setManaged(true);
        clock = time;
        drawPulling();
    }
}
