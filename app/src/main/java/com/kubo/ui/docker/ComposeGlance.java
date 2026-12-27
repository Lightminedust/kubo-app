package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.DockerService;
import com.kubo.i18n.Words;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.DockerContainer;
import com.kubo.model.docker.DockerStatus;
import com.kubo.model.docker.PortMapping;
import com.kubo.model.server.ListeningPort.Exposure;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import java.util.List;
import javafx.application.Platform;
import javafx.geometry.VPos;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/**
 * A folder Compose starts containers from, looked at where it was found: the containers it made, each with how it is doing and what it
 * opens. Docker's own screen is a click further.
 */
public final class ComposeGlance extends Sheet {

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
    private final Rows rows = new Rows();

    /** @param docker null for the previews, which hand the containers in with {@link #show} */
    public ComposeGlance(DockerService docker, String folder, Hands hands, Runnable onClose) {
        super(lastOf(folder), onClose);
        this.docker = docker;
        this.folder = folder;
        this.hands = hands;
        this.onClose = onClose == null ? () -> { } : onClose;
        setSubtitle(folder);
        read();
    }

    private static String lastOf(String folder) {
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
            List<DockerContainer> found = null;
            try {
                found = status.usable() ? docker.containersIn(folder) : null;
            } catch (com.kubo.command.NoAnswer unsaid) {
                status = new DockerStatus(DockerStatus.Availability.NO_ANSWER, "", false);
            }
            DockerStatus last = status;
            List<DockerContainer> containers = found;
            Platform.runLater(() -> {
                if (containers != null) {
                    show(containers);
                } else {
                    refused(last);
                }
            });
        }, "kubo-compose-glance");
        thread.setDaemon(true);
        thread.start();
    }

    /** Why Docker could not be asked, in the words the Docker screen uses. */
    private void refused(DockerStatus status) {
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
        if (!containers.isEmpty() && containers.get(0).inStack()) {
            setTitle(containers.get(0).project());
        }
        long broken = containers.stream().filter(DockerWords::broken).count();
        if (containers.isEmpty()) {
            say(Tone.NOTE, t("nothing started from this folder"));
        } else {
            rows.show(containers);
            add(rows);
            long up = containers.stream().filter(one -> one.state().isRunning()).count();
            say(broken > 0 ? Tone.PROBLEM : Tone.NOTE, broken > 0 ? broken == 1 ? Words.context("containers", "1 in trouble")
                    : Words.context("containers", "{0} in trouble", broken) : t("{0} of {1} up", up, containers.size()));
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

    /** One line each: the container, what is in it, how it is and the ports it opens. */
    private static final class Rows extends Flow {

        private static final double ROW = 40;
        private List<DockerContainer> containers = List.of();

        Rows() {
            super(ROW, false);
            getStyleClass().remove("kdiagram");
        }

        void show(List<DockerContainer> shown) {
            containers = List.copyOf(shown);
            double height = containers.size() * ROW;
            setMinHeight(height);
            setPrefHeight(height);
            paint();
        }

        @Override
        protected void paint(GraphicsContext gc, double w, double h, double t) {
            gc.setTextBaseline(VPos.CENTER);
            double names = containers.stream().mapToDouble(one -> Math.max(width(called(one), FineSigns.STRONG), width(what(one), FineSigns.SAID)))
                    .max().orElse(0);
            double states = 54 + Math.min(w * 0.42, names) + 30;
            for (int i = 0; i < containers.size(); i++) {
                DockerContainer one = containers.get(i);
                double y = i * ROW + ROW / 2;
                boolean runs = one.state().isRunning();
                Color colour = DockerWords.colour(one);
                BoxSigns.box(gc, 0, y, 40, 26, colour, 0, runs ? BoxSigns.Look.PLAIN : BoxSigns.Look.OFF, BoxSigns.Cut.SMALL);
                FineSigns.text(gc, fit(called(one), FineSigns.STRONG, states - 80), 54, y - 7, runs ? TEXT : MUTED, FineSigns.STRONG);
                FineSigns.text(gc, fit(what(one), FineSigns.SAID, states - 80), 54, y + 8, QUIET, FineSigns.SAID);
                FineSigns.text(gc, DockerWords.word(one), states, y, colour, FineSigns.LINE);
                double right = w;
                double from = states + width(DockerWords.word(one), FineSigns.LINE) + 20;
                for (PortMapping port : one.publishedPorts().reversed()) {
                    String said = String.valueOf(port.hostPort());
                    double wide = FineSigns.chip(said);
                    if (right - wide < from) {
                        break;
                    }
                    FineSigns.chip(gc, right - wide, y, wide, 20, said, port.exposure() == Exposure.PUBLIC ? MapSigns.AMBER : MapSigns.GREEN, runs);
                    right -= wide + 8;
                }
            }
        }

        private static String called(DockerContainer one) {
            return one.service().isEmpty() ? one.name() : one.service();
        }

        private static String what(DockerContainer one) {
            return (BoxWords.program(one.image()) + " " + Box.tag(one.image())).strip();
        }
    }
}
