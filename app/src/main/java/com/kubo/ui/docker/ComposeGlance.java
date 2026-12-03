package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.DockerService;
import com.kubo.model.docker.DockerContainer;
import com.kubo.model.docker.DockerStatus;
import com.kubo.model.docker.PortMapping;
import com.kubo.model.server.ListeningPort.Exposure;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.Heart;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Parts;
import javafx.application.Platform;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;

import java.util.List;

/**
 * A folder Compose starts containers from, looked at where it was found: the containers it made, stacked like the
 * pile they are, each with how it is doing and what it opens. Docker's own screen is a click further.
 */
public final class ComposeGlance extends KuboCard {

    /** What the card hands back to the screen it stands on. */
    public interface Hands {
        void openDocker();

        /** A look at the folder's code, or null when the screen offers none. */
        default Runnable code() {
            return null;
        }
    }

    private final DockerService docker;
    private final String folder;
    private final Hands hands;
    private final Runnable onClose;
    private final Pile pile = new Pile();

    /** @param docker null for the previews, which hand the containers in with {@link #show} */
    public ComposeGlance(DockerService docker, String folder, Hands hands, Runnable onClose) {
        super(Glyph.Kind.BOX, CYAN, name(folder), "", onClose);
        this.docker = docker;
        this.folder = folder;
        this.hands = hands;
        this.onClose = onClose == null ? () -> { } : onClose;
        setMark("docker");
        setPrefWidth(600);
        add(Parts.muted(folder));
        secondary(t("close"), this.onClose);
        read();
    }

    private static String name(String folder) {
        int slash = folder.lastIndexOf('/');
        return slash < 0 || slash == folder.length() - 1 ? folder : folder.substring(slash + 1);
    }

    private void read() {
        if (docker == null) {
            return;
        }
        say(Tone.WORKING, t("reading"));
        Thread thread = new Thread(() -> {
            DockerStatus status = docker.detect();
            List<DockerContainer> found = status.usable() ? docker.containersIn(folder) : List.of();
            Platform.runLater(() -> {
                if (status.usable()) {
                    show(found);
                } else {
                    refused(status);
                }
            });
        }, "kubo-compose-glance");
        thread.setDaemon(true);
        thread.start();
    }

    /** Why Docker could not be asked, in the words the Docker screen uses. */
    private void refused(DockerStatus status) {
        setAccent(Glyph.Kind.LOCK, AMBER);
        setMark("docker");
        say(Tone.PROBLEM, switch (status.availability()) {
            case NO_PERMISSION -> t("not in the docker group");
            case STOPPED -> t("docker does not run");
            case ABSENT -> t("no docker on this server");
            case NO_ANSWER -> t("the server does not answer");
            default -> status.said().isEmpty() ? t("docker refused") : status.said();
        });
        primary(t("open docker"), this::openDocker);
    }

    /** The containers Compose made from the folder. */
    public void show(List<DockerContainer> containers) {
        clearBody();
        clearActions();
        secondary(t("close"), onClose);
        add(Parts.muted(folder));
        if (!containers.isEmpty() && containers.get(0).inStack()) {
            setTitle(containers.get(0).project());
        }
        long broken = containers.stream().filter(DockerWords::broken).count();
        setAccent(Glyph.Kind.BOX, broken > 0 ? RED : containers.isEmpty() ? GREY : CYAN);
        setMark("docker");
        if (containers.isEmpty()) {
            say(Tone.NOTE, t("nothing started from this folder"));
        } else {
            pile.show(containers);
            pin(pile);
            long up = containers.stream().filter(one -> one.state().isRunning()).count();
            say(broken > 0 ? Tone.PROBLEM : Tone.NOTE, broken > 0 ? broken == 1 ? t("1 in trouble")
                    : t("{0} in trouble", broken) : t("{0} of {1} up", up, containers.size()));
        }
        Runnable code = hands.code();
        if (code != null) {
            secondary(t("its code"), () -> {
                onClose.run();
                code.run();
            });
        }
        primary(t("open docker"), this::openDocker);
    }

    private void openDocker() {
        onClose.run();
        hands.openDocker();
    }

    /** The containers as plates on a pile, the first on top. */
    private static final class Pile extends Flow {

        private static final double PLATE = 34;
        private static final Font NAME = Font.font("Consolas", FontWeight.BOLD, 12);
        private List<DockerContainer> containers = List.of();

        Pile() {
            super(80, false);
        }

        void show(List<DockerContainer> shown) {
            containers = List.copyOf(shown);
            double height = 22 + containers.size() * PLATE;
            setMinHeight(height);
            setPrefHeight(height);
            paint();
        }

        @Override
        protected void paint(GraphicsContext gc, double w, double h, double t) {
            int count = containers.size();
            for (int i = count - 1; i >= 0; i--) {
                DockerContainer one = containers.get(i);
                // Each plate a little further in than the one above it: a pile seen from the side.
                double inset = 8 + (count - 1 - i) * 3;
                double y = 10 + i * PLATE;
                Color colour = DockerWords.colour(one);
                boolean runs = one.state().isRunning();
                gc.setFill(WELL);
                gc.fillRoundRect(inset, y, w - inset * 2, PLATE - 6, 8, 8);
                gc.setStroke((runs ? Heart.LILAC : QUIET).deriveColor(0, 1, 1, 0.7));
                gc.setLineWidth(1);
                if (!runs) {
                    gc.setLineDashes(3, 4);
                }
                gc.strokeRoundRect(inset + 0.5, y + 0.5, w - inset * 2 - 1, PLATE - 7, 8, 8);
                gc.setLineDashes();
                double mid = y + (PLATE - 6) / 2;
                gc.setFill(colour);
                gc.fillOval(inset + 12, mid - 3, 6, 6);
                gc.setFont(NAME);
                gc.setFill(runs ? TEXT : MUTED);
                String name = one.service().isEmpty() ? one.name() : one.service();
                gc.fillText(fit(name, NAME, w * 0.32), inset + 26, mid);
                double x = inset + 26 + Math.min(width(name, NAME), w * 0.32) + 14;
                text(gc, DockerWords.word(one), x, mid, colour);
                double right = w - inset - 12;
                for (PortMapping port : one.publishedPorts().reversed()) {
                    String said = ":" + port.hostPort();
                    double wide = width(said, SMALL);
                    if (right - wide < x + 110) {
                        break;
                    }
                    right -= wide;
                    text(gc, said, right, mid, !runs ? QUIET : port.exposure() == Exposure.PUBLIC ? KuboCard.RED
                            : Heart.ROSE);
                    right -= 10;
                }
            }
        }
    }
}
