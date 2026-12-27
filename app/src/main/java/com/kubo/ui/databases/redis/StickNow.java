package com.kubo.ui.databases.redis;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.Flaw;
import com.kubo.databases.redis.RedisFacts;
import com.kubo.databases.redis.RedisTalk.Client;
import com.kubo.i18n.Words;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.databases.DataWords;
import com.kubo.ui.docker.BoxSigns;
import com.kubo.ui.drawn.SidePane;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/** A Redis now: what to put right, what it is asked, who is connected to it. */
final class StickNow extends SidePane {

    interface Hands {
        void cure(Flaw flaw);

        /** Goes on listening to what is asked, as it comes. */
        void listen();

        void end(List<Client> clients);
    }

    /** Those that come from the same place under the same name. */
    private record Group(String name, String address, List<Client> clients) {
        long quiet() {
            return clients.stream().mapToLong(Client::quiet).min().orElse(0);
        }

        String last() {
            return clients.stream().min(Comparator.comparingLong(Client::quiet)).map(Client::last).orElse("");
        }
    }

    private static final double FLAW = 36;
    private static final double LINE = 21;
    private static final int MOST = 60;

    private Room room;
    private List<Group> groups = List.of();
    private final List<Long> rates = new ArrayList<>();
    private Hands hands;

    void setHands(Hands hands) {
        this.hands = hands;
    }

    void show(Room room, List<Client> clients) {
        this.room = room;
        Map<String, Group> all = new LinkedHashMap<>();
        for (Client one : clients) {
            String address = one.address().contains(":") ? one.address().substring(0, one.address().lastIndexOf(':')) : one.address();
            String called = room.callers().stream().filter(its -> its.address().equals(address)).map(DataWords::who).findFirst().orElse(
                    address.startsWith("127.") || address.isEmpty() ? t("the server") : address);
            String name = one.name().isEmpty() ? called : one.name();
            all.computeIfAbsent(address + " " + one.name(), key -> new Group(name, called, new ArrayList<>())).clients().add(one);
        }
        groups = all.values().stream().sorted(Comparator.comparingInt((Group one) -> one.clients().size()).reversed()).toList();
        paint();
    }

    /** One more reading of how many commands a second there are. */
    void rate(long rate) {
        if (rate < 0) {
            return;
        }
        rates.add(rate);
        while (rates.size() > MOST) {
            rates.remove(0);
        }
    }

    private int commands() {
        return Math.min(6, room.facts().asked().size());
    }

    @Override
    protected double content(double width) {
        return room == null ? 0 : 6 + TITLE + Math.max(0.5, room.flaws().size()) * FLAW + 12 + TITLE + 86 + commands() * LINE + 14 + TITLE
                + Math.max(1, groups.size()) * LINE + 8;
    }

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        if (room == null) {
            return;
        }
        double y = 6 - Math.round(offset());
        List<Flaw> flaws = room.flaws();
        head(gc, flaws.isEmpty() ? t("nothing to fix") : t("to fix"),
                flaws.isEmpty() ? MapSigns.GREEN : flaws.stream().anyMatch(Flaw::grave) ? FineSigns.FAULT
                : MapSigns.AMBER, flaws.isEmpty() ? "" : String.valueOf(flaws.size()), w, y);
        y += TITLE;
        for (Flaw flaw : flaws) {
            FineSigns.dot(gc, 5, y - 7, DataWords.ink(flaw), 3);
            String cure = DataWords.cure(flaw);
            double end = w - wordTo(gc, cure, w, y - 7, MapSigns.DIM, hands == null ? null : () -> hands.cure(flaw)) - 12;
            write(gc, cut(DataWords.said(flaw), FineSigns.LINE, end - 18), 18, y - 7, DataWords.ink(flaw), FineSigns.LINE);
            write(gc, cut(DataWords.detail(flaw), FineSigns.SAID, w - 18), 18, y + 8, QUIET, FineSigns.SAID);
            y += FLAW;
        }
        y += flaws.isEmpty() ? FLAW * 0.5 : 0;
        y = asked(gc, w, y + 12);
        connected(gc, w, y + 14);
    }

    private double asked(GraphicsContext gc, double w, double y) {
        RedisFacts facts = room.facts();
        head(gc, t("what it is asked"), MapSigns.CYAN, rates.isEmpty() ? "" : t("{0} a second", DataWords.brief(rates.get(rates.size() - 1))), w, y);
        wordTo(gc, t("listen"), w, y, MUTED, hands == null ? null : hands::listen);
        y += TITLE;
        // How many commands a second, one bar for each reading, the last one now.
        double tall = 30;
        double step = w / MOST;
        long most = Math.max(1, rates.stream().mapToLong(Long::longValue).max().orElse(1));
        for (int i = 0; i < MOST; i++) {
            int at = rates.size() - MOST + i;
            double high = at < 0 ? 0 : Math.max(1.5, (double) rates.get(at) / most * tall);
            gc.setFill(at < 0 ? Color.rgb(255, 255, 255, 0.06) : MapSigns.faded(MapSigns.CYAN, i == MOST - 1 ? 1 : 0.55));
            gc.fillRect(i * step, y + tall - 8 - (at < 0 ? 1.5 : high), step - 2, at < 0 ? 1.5 : high);
        }
        y += tall + 10;
        double found = facts.found();
        if (found >= 0) {
            Color ink = found < 0.5 ? MapSigns.AMBER : MapSigns.GREEN;
            double said = write(gc, t("{0} % found", Math.round(found * 100)), 0, y, ink, FineSigns.LINE) + 14;
            BoxSigns.ribs(gc, said, y - 4, w - said, 8, List.of(new BoxSigns.Part(found, ink, 0.85, "", ink, false)), 1, 6);
        }
        y += 24;
        List<RedisFacts.Asked> all = facts.asked();
        double total = all.stream().mapToDouble(RedisFacts.Asked::total).sum();
        for (RedisFacts.Asked one : all.subList(0, commands())) {
            write(gc, cut(one.name(), FineSigns.LINE, 100), 0, y, "KEYS".equals(one.name()) ? MapSigns.AMBER : MapSigns.DIM, FineSigns.LINE);
            int full = (int) Math.max(1, Math.round(one.total() / total * 12));
            for (int i = 0; i < 12; i++) {
                gc.setFill(i < full ? MapSigns.faded(MapSigns.CYAN, 0.8) : Color.rgb(255, 255, 255, 0.06));
                gc.fillRect(106 + i * 6, y - 4, 3.6, 8);
            }
            write(gc, t("{0} % of its time", Math.round(one.total() / total * 100)), 190, y, QUIET, FineSigns.SMALLEST);
            writeTo(gc, DataWords.brief(one.times()), w, y, MUTED, FineSigns.LINE);
            y += LINE;
        }
        return y;
    }

    private void connected(GraphicsContext gc, double w, double y) {
        int many = groups.stream().mapToInt(one -> one.clients().size()).sum();
        head(gc, Words.context("redis", "connected"), MapSigns.AMBER, many == 0 ? "" : String.valueOf(many), w, y);
        y += TITLE;
        if (groups.isEmpty()) {
            write(gc, t("nobody"), 0, y, QUIET, FineSigns.LINE);
            return;
        }
        for (Group one : groups) {
            String count = String.valueOf(one.clients().size());
            double x = write(gc, count, 0, y, TEXT, FineSigns.STRONG);
            x = Math.max(28, x + 8);
            x += write(gc, fit(one.name(), FineSigns.LINE, 130), x, y, MapSigns.DIM, FineSigns.LINE) + 10;
            String said = one.quiet() < 60 ? one.last() : t("silent for {0}", DataWords.lasts(one.quiet()));
            double end = w - wordTo(gc, Words.context("redis", "end"), w, y, QUIET, hands == null ? null : () -> hands.end(one.clients())) - 12;
            write(gc, cut(said, FineSigns.SAID, end - Math.max(x, 168)), Math.max(x, 168), y, QUIET, FineSigns.SAID);
            y += LINE;
        }
    }

    void ratesForPreview(Consumer<List<Long>> fill) {
        fill.accept(rates);
        paint();
    }
}
