package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.model.docker.Box;
import com.kubo.model.docker.BoxFacts;
import com.kubo.model.docker.DockerNetwork;
import com.kubo.model.docker.PortMapping;
import com.kubo.model.docker.Yard;
import com.kubo.model.server.ListeningPort.Exposure;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.look.Brush;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import javafx.scene.paint.Color;

/** The networks Docker made, each a cable its containers hang on, with their addresses and the ports that lead in from outside. */
final class NetMap extends SideMap {

    interface Hands {
        void open(Box box);

        void join(DockerNetwork network);

        void unplug(Box box, String network);

        void remove(DockerNetwork network);

        void create();

        /** Where all of them are drawn again. */
        void wire();
    }

    private static final double TOP = 34;
    private static final double HEAD = 36;
    private static final double ROW = 46;
    private static final double AFTER = 20;
    private static final int ACROSS = 3;
    private static final double RAIL = 12;

    private Yard yard = Yard.EMPTY;
    private List<DockerNetwork> networks = List.of();
    private boolean read;
    private String chosen = "";
    private String picked = "";
    private boolean all;
    private Hands hands;

    void setHands(Hands hands) {
        this.hands = hands;
    }

    void show(Yard yard, List<DockerNetwork> networks, boolean read) {
        this.yard = yard;
        this.read = read;
        // The one of everybody last: nobody finds another by its name there.
        this.networks = networks.stream().sorted(Comparator.comparing(DockerNetwork::isBuiltIn).thenComparing((DockerNetwork one) -> -on(one).size())
                .thenComparing(DockerNetwork::name)).toList();
        paint();
    }

    void choose(Box box) {
        chosen = box == null ? "" : box.id();
        paint();
    }

    /** Brings this network in sight and keeps it lit. */
    void pick(String network) {
        picked = network;
        follow();
        paint();
    }

    int count() {
        return (int) networks.stream().filter(one -> !one.isBuiltIn()).count();
    }

    private List<Box> on(DockerNetwork network) {
        return yard.boxes().stream().filter(box -> plug(box, network) != null || network.name().equals("host")
                && box.facts().rights().onHostNetwork()).toList();
    }

    private static BoxFacts.Plug plug(Box box, DockerNetwork network) {
        return box.facts().plugs().stream().filter(one -> one.network().equals(network.name())).findFirst().orElse(null);
    }

    /** Docker's own are left out while nothing is on them. */
    private List<DockerNetwork> shown() {
        return networks.stream().filter(one -> all || !one.isBuiltIn() || !on(one).isEmpty()).toList();
    }

    private double tall(DockerNetwork network) {
        return HEAD + Math.max(1, (on(network).size() + ACROSS - 1) / ACROSS) * ROW + AFTER;
    }

    @Override
    protected double content(double width) {
        return TOP + shown().stream().mapToDouble(this::tall).sum() + (hidden() > 0 || all ? 30 : 0);
    }

    private int hidden() {
        return networks.size() - shown().size();
    }

    @Override
    protected double[] picked() {
        double y = TOP;
        for (DockerNetwork one : shown()) {
            if (one.name().equals(picked)) {
                return new double[]{y, y + tall(one)};
            }
            y += tall(one);
        }
        return null;
    }

    private Runnable can(Runnable act) {
        return hands == null ? null : act;
    }

    @Override
    protected void draw(Brush gc, double w, double h, double t) {
        double y = -offset();
        double right = w - wordTo(gc, t("new network"), w, y + 10, MapSigns.CYAN, can(() -> hands.create())) - 18;
        wordTo(gc, t("network editor"), right, y + 10, MapSigns.CYAN, can(() -> hands.wire()));
        write(gc, read ? shown().isEmpty() ? t("no network but docker's own") : "" : t("reading"), 0, y + 10, QUIET, FineSigns.LINE);
        y += TOP;
        for (DockerNetwork one : shown()) {
            double tall = tall(one);
            if (y + tall > 0 && y < h) {
                network(gc, one, w, y, tall, t);
            }
            y += tall;
        }
        if (hidden() > 0 || all) {
            String words = all ? t("hide docker's own") : hidden() == 1 ? t("1 of docker's own") : t("{0} of docker's own", hidden());
            double wide = FineSigns.chip(words);
            boolean hot = hit(w - wide, y, wide, 22, () -> {
                all = !all;
                paint();
            });
            FineSigns.chip(gc, w - wide, y + 11, wide, 22, words, hot ? TEXT : MUTED, false);
        }
    }

    private void network(Brush gc, DockerNetwork network, double w, double y, double tall, double t) {
        List<Box> on = on(network);
        boolean bridge = network.name().equals("bridge");
        boolean host = network.name().equals("host");
        Color colour = on.isEmpty() ? FineSigns.DEAD : network.isBuiltIn() ? MapSigns.AMBER : MapSigns.CYAN;
        if (network.name().equals(picked)) {
            gc.setFill(PICKED);
            gc.fillRoundRect(-6, y - 4, w + 12, tall - AFTER + 8, 6, 6);
        }
        double middle = y + 14;
        double end = RAIL + 18;
        double right = w;
        if (!network.isBuiltIn()) {
            if (on.isEmpty()) {
                right -= wordTo(gc, t("delete"), right, middle, MUTED, can(() -> hands.remove(network))) + 16;
            }
        }
        if (!host && !network.name().equals("none")) {
            right -= wordTo(gc, t("add a container"), right, middle, MUTED, can(() -> hands.join(network))) + 16;
        }
        end += write(gc, cut(network.name(), FineSigns.HEAD, right - end), end, middle, on.isEmpty() ? MUTED : colour, FineSigns.HEAD) + 9;
        end += write(gc, String.valueOf(on.size()), end, middle, QUIET, FineSigns.LINE) + 14;
        for (String said : facts(network, bridge, host)) {
            boolean warns = bridge || host || network.internal() && said.equals(t("no way out to the internet"));
            if (end + width(said, FineSigns.SAID) < right) {
                end += write(gc, said, end, middle, warns && !said.contains("/") ? host || bridge ? MapSigns.AMBER : MapSigns.GREEN : QUIET,
                        FineSigns.SAID) + 14;
            }
        }
        int rows = (on.size() + ACROSS - 1) / ACROSS;
        double first = y + HEAD + ROW / 2;
        if (rows > 0) {
            gc.setStroke(MapSigns.faded(colour, 0.8));
            gc.setLineWidth(1.5);
            gc.strokeLine(RAIL, middle, RAIL, first + (rows - 1) * ROW);
        }
        BoxSigns.hub(gc, RAIL, middle, 9, colour);
        double cell = (w - 34) / ACROSS;
        for (int row = 0; row < rows; row++) {
            double at = first + row * ROW;
            int last = Math.min(ACROSS, on.size() - row * ACROSS) - 1;
            Strand cable = Strand.line(RAIL, at, 34 + last * cell + 2, at);
            gc.setStroke(MapSigns.faded(colour, 0.8));
            gc.setLineWidth(1.5);
            gc.strokeLine(RAIL, at, 34 + last * cell, at);
            light(gc, cable, colour, 1, t, row * 0.27 + network.name().length() * 0.13);
        }
        if (rows == 0) {
            write(gc, t("nobody"), 34, first, QUIET, FineSigns.SAID);
        }
        for (int i = 0; i < on.size(); i++) {
            member(gc, network, on.get(i), 34 + (i % ACROSS) * cell, first + (i / ACROSS) * ROW, cell - 14, colour);
        }
    }

    private static List<String> facts(DockerNetwork network, boolean bridge, boolean host) {
        List<String> all = new ArrayList<>();
        if (!network.subnet().isEmpty()) {
            all.add(network.subnet());
        }
        if (network.internal()) {
            all.add(t("no way out to the internet"));
        }
        if (bridge) {
            all.add(t("by address only, not by name"));
        }
        if (host) {
            all.add(t("the network of the server itself"));
        }
        if (!network.isBuiltIn() && !network.driver().equals("bridge") && !network.driver().isEmpty()) {
            all.add(network.driver());
        }
        return all;
    }

    private void member(Brush gc, DockerNetwork network, Box box, double x, double y, double wide, Color cable) {
        boolean its = box.id().equals(chosen);
        boolean hot = hands != null && hit(x, y - 17, wide, 34, () -> hands.open(box));
        // The cable stops where the box is.
        gc.setFill(WELL);
        gc.fillRect(x + 1, y - 12, wide, 24);
        if (its) {
            gc.setFill(PICKED);
            gc.fillRoundRect(x + 1, y - 19, wide, 38, 6, 6);
        }
        BoxSigns.small(gc, x + 4, y, BoxWords.colour(box), BoxWords.share(yard, box), BoxWords.look(box, hot || its));
        double at = x + 46;
        double right = x + wide - 4;
        List<PortMapping> doors = box.doors();
        double chips = right;
        for (int i = 0; i < doors.size() && i < 2; i++) {
            PortMapping one = doors.get(i);
            String port = String.valueOf(one.hostPort());
            double room = FineSigns.chip(port);
            if (chips - room < at + 60) {
                break;
            }
            FineSigns.chip(gc, chips - room, y - 8, room, 16, port, one.exposure() == Exposure.PUBLIC ? MapSigns.AMBER : MapSigns.GREEN, false);
            chips -= room + 5;
        }
        write(gc, cut(BoxWords.among(yard, box), FineSigns.STRONG, chips - at - 6), at, y - 8, hot || its ? Color.WHITE : TEXT, FineSigns.STRONG);
        BoxFacts.Plug plug = plug(box, network);
        double word = right;
        if (plug != null && !network.isBuiltIn()) {
            word -= wordTo(gc, t("unplug"), right, y + 9, MUTED, can(() -> hands.unplug(box, network.name()))) + 8;
        }
        double end = at + write(gc, plug == null ? "" : plug.address(), at, y + 9, QUIET, FineSigns.SAID) + 10;
        List<String> others = box.facts().plugs().stream().map(BoxFacts.Plug::network).filter(one -> !one.equals(network.name())).toList();
        if (!others.isEmpty()) {
            String said = "+ " + String.join(", ", others);
            if (end + 24 < word) {
                write(gc, cut(said, FineSigns.SAID, word - end), end, y + 9, MapSigns.CYAN, FineSigns.SAID);
            }
        }
    }
}
