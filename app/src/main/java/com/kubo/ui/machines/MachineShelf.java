package com.kubo.ui.machines;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.machines.Vm;
import com.kubo.ui.ClickMap;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Parts;
import com.kubo.ui.look.Brush;
import com.kubo.ui.scope.Format;
import javafx.scene.paint.Color;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * The memory of a host as a shelf as long as it has memory, and on it each machine that runs: a tank as wide as what
 * it was given, and never too narrow to be read, filled as high as it uses it, with a chip for each of its processors,
 * lit as far as they work. Given more than there is, the tanks run past the end of the shelf. The machines that are off wait under it, as wide as
 * they would be on it: whether one more fits is seen before it is started.
 */
final class MachineShelf extends ClickMap {

    private static final double HEAD = 40;
    private static final double TITLE = 34;
    /** How tall a tank is: as much as the tile has, between these. */
    private static final double LEAST = 112;
    private static final double MOST = 300;
    private static final double SCALE = 44;
    /** Between two boards of a shelf that holds many. */
    private static final double BETWEEN = 8;
    private static final double OFF = 42;
    private static final double GAP = 10;
    private static final double LEFT = 2;
    private static final double CHIP = 13;
    private static final Color EMPTY = Color.web("#33333f");

    /** Where a machine that is off waits: its box, and its words in it, or after it when it is too narrow. */
    private record Waiting(Vm.Machine machine, double x, int row, double box, boolean inside, double whole) {
    }

    private final Consumer<Vm.Machine> onMachine;
    private final Consumer<Vm.Host> onHost;
    private Vm.Inventory inventory;
    private String filter = "";
    private String machine = "";
    private String host = "";

    MachineShelf(Consumer<Vm.Machine> onMachine, Consumer<Vm.Host> onHost) {
        super(false);
        this.onMachine = onMachine;
        this.onHost = onHost;
    }

    /** @param machine the id of the one picked, or empty; {@code host} the name of the host picked, or empty */
    void show(Vm.Inventory inventory, String filter, String machine, String host) {
        this.inventory = inventory;
        this.filter = filter.strip().toLowerCase(Locale.ROOT);
        this.machine = machine;
        this.host = host;
        paint();
    }

    private List<Vm.Machine> up(Vm.Host host) {
        return inventory.on(host).stream().filter(one -> !off(one))
                .sorted(Comparator.comparingLong(Vm.Machine::maxMemory).reversed()).toList();
    }

    /** Holding none of the memory of its host. */
    static boolean off(Vm.Machine one) {
        return one.template() || one.state() == Vm.State.STOPPED;
    }

    private boolean faint(Vm.Machine one) {
        return !filter.isEmpty() && !(one.label() + " " + one.id()).toLowerCase(Locale.ROOT).contains(filter);
    }

    // Where things stand

    private static double shelf(double w) {
        return w - LEFT - 14;
    }

    private ShelfRoom room(Vm.Host host, double w) {
        return ShelfRoom.of(up(host).stream().mapToLong(Vm.Machine::maxMemory).toArray(), host.maxMemory(), shelf(w));
    }

    private List<Waiting> down(Vm.Host host, double w) {
        List<Waiting> waiting = new ArrayList<>();
        double scale = room(host, w).scale();
        double x = LEFT;
        int row = 0;
        for (Vm.Machine one : inventory.on(host).stream().filter(MachineShelf::off)
                .sorted(Comparator.comparing(Vm.Machine::template).thenComparing(Comparator.comparingLong(
                        Vm.Machine::maxMemory).reversed()).thenComparing(Vm.Machine::label)).toList()) {
            double words = Math.max(width(one.label(), NAME), width(said(one), SMALL));
            double box = one.template() ? 12 : Math.max(8, Math.min(shelf(w), one.maxMemory() * scale));
            boolean inside = box >= words + 18;
            double whole = inside ? box : box + 9 + words;
            if (x > LEFT && x + whole > LEFT + shelf(w)) {
                x = LEFT;
                row++;
            }
            waiting.add(new Waiting(one, x, row, box, inside, whole));
            x += whole + (inside ? 6 : 20);
        }
        return waiting;
    }

    private static String said(Vm.Machine one) {
        return one.template() ? t("template") : Format.bytes(one.maxMemory());
    }

    /** All a host takes except its tanks. */
    private double around(Vm.Host host, double w) {
        List<Waiting> waiting = down(host, w);
        return TITLE + SCALE + (waiting.isEmpty() ? 0 : 18 + (waiting.get(waiting.size() - 1).row() + 1) * (OFF + GAP))
                + 14;
    }

    private double tank(double w) {
        if (inventory.hosts().isEmpty()) {
            return LEAST;
        }
        int boards = inventory.hosts().stream().mapToInt(one -> room(one, w).rows()).sum();
        double taken = HEAD + inventory.hosts().stream().mapToDouble(one -> around(one, w)).sum()
                + (boards - inventory.hosts().size()) * BETWEEN;
        return Math.round(Math.max(LEAST, Math.min(MOST, (getHeight() - taken) / boards)));
    }

    /** All the boards of a host, one under the other. */
    private double boards(Vm.Host host, double w, double tank) {
        int rows = room(host, w).rows();
        return rows * tank + (rows - 1) * BETWEEN;
    }

    @Override
    protected double head() {
        return HEAD;
    }

    @Override
    protected double content(double width) {
        return inventory == null ? 0 : HEAD + inventory.hosts().stream().mapToDouble(one -> around(one, width)
                + boards(one, width, tank(width))).sum();
    }

    // Drawing

    @Override
    protected void draw(Brush gc, double w, double h, double t) {
        if (inventory == null) {
            return;
        }
        List<Vm.Machine> all = inventory.machines().stream().filter(one -> !one.template()).toList();
        long up = all.stream().filter(one -> one.state() == Vm.State.RUNNING).count();
        double x = LEFT + write(gc, up + " / " + all.size(), LEFT, 14, TEXT, BIG) + 14;
        write(gc, t("machines run"), x, 15, MUTED, SMALL);
        clipUnderHead(gc, w, h);
        double tank = tank(w);
        double y = HEAD - offset();
        for (Vm.Host one : inventory.hosts()) {
            double tall = around(one, w) + boards(one, w, tank);
            if (y > -tall && y < h) {
                host(gc, one, y, w, tank);
            }
            y += tall;
        }
        if (all.isEmpty()) {
            write(gc, t("no machine was made here yet"), LEFT, y + 14, QUIET, SMALL);
        }
        gc.restore();
    }

    private void host(Brush gc, Vm.Host one, double top, double w, double tank) {
        boolean on = one.name().equals(host);
        boolean hot = hit(0, top, w - 6, TITLE - 6, () -> onHost.accept(one));
        if (on || hot) {
            gc.setFill(on ? PICKED : HOVER);
            gc.fillRect(0, top, w - 6, TITLE - 6);
        }
        List<Vm.Machine> up = up(one);
        double y = top + 14;
        double x = LEFT + 6 + write(gc, one.name(), LEFT + 6, y, TEXT, NAME) + 14;
        if (!one.online()) {
            write(gc, Words.context("machines", "off"), x, y, KuboCard.RED, SMALL);
        }
        int cpus = up.stream().mapToInt(Vm.Machine::cpus).sum();
        long given = up.stream().mapToLong(Vm.Machine::maxMemory).sum();
        double end = w - 12;
        String shared = one.cpus() <= 0 ? t("{0} processors given", cpus)
                : t("{0} processors given of {1}", cpus, one.cpus());
        end -= writeTo(gc, shared, end, y, MUTED, SMALL) + 18;
        if (one.cpu() >= 0) {
            writeTo(gc, t("processor {0} busy", Math.round(one.cpu() * 100) + " %"), end, y, one.cpu() >= 0.9
                    ? KuboCard.RED : one.cpu() >= 0.75 ? KuboCard.AMBER : MUTED, SMALL);
        }

        double shelf = Math.round(top + TITLE);
        double wide = shelf(w);
        ShelfRoom room = room(one, w);
        for (int i = 0; i < up.size(); i++) {
            ShelfRoom.Spot spot = room.spots().get(i);
            tank(gc, up.get(i), LEFT + spot.x(), shelf + spot.row() * (tank + BETWEEN), spot.size() - 4, tank);
        }
        double last = shelf + (room.rows() - 1) * (tank + BETWEEN);
        if (room.freeWide() > 6) {
            double at = LEFT + room.free();
            gc.setStroke(EMPTY);
            gc.setLineWidth(1);
            gc.setLineDashes(2, 4);
            gc.strokeRoundRect(Math.round(at) + 0.5, last + 0.5, Math.round(room.freeWide()) - 1, tank - 1, 9, 9);
            gc.setLineDashes();
            String left = t("{0} left to give", Format.bytes(one.maxMemory() - given));
            if (room.freeWide() > width(left, SMALL) + 16) {
                write(gc, left, at + (room.freeWide() - width(left, SMALL)) / 2, last + tank / 2, MUTED, SMALL);
            } else if (room.freeWide() >= 15 && tank > width(left, SMALL) + 20) {
                upright(gc, at + room.freeWide() / 2, last + tank - 10, () -> write(gc, left, 0, 0, MUTED, SMALL));
            }
        }
        boolean over = room.wallRow() >= 0;
        if (over) {
            double from = shelf + room.wallRow() * (tank + BETWEEN);
            line(gc, LEFT + room.wall(), from - 6, LEFT + room.wall(), from + tank + (room.wallRow() == room.rows() - 1 ? 17 : 4), KuboCard.RED);
        }
        double wall = LEFT + (!over ? wide : room.rows() == 1 ? room.wall() : wide * one.maxMemory() / given);
        board(gc, one, given, last + tank + 8, wall, wide);
        waiting(gc, down(one, w), last + tank + SCALE);
    }

    /** The shelf itself: what the host really uses of its memory, and where it ends. */
    private static void board(Brush gc, Vm.Host one, long given, double y, double wall, double wide) {
        gc.setFill(RULE);
        gc.fillRect(LEFT, y, wall - LEFT, 4);
        if (one.memory() >= 0 && one.maxMemory() > 0) {
            double share = one.memory() / (double) one.maxMemory();
            gc.setFill(share >= 0.9 ? KuboCard.RED : share >= 0.75 ? KuboCard.AMBER : KuboCard.GREEN);
            gc.fillRect(LEFT, y, (wall - LEFT) * Math.min(1, share), 4);
            write(gc, t("{0} used of {1}", Format.bytes(one.memory()), Format.bytes(one.maxMemory())), LEFT, y + 17,
                    MUTED, SMALL);
        }
        if (one.maxMemory() > 0 && given > one.maxMemory()) {
            writeTo(gc, t("{0} given over what it has", Format.bytes(given - one.maxMemory())), LEFT + wide, y + 17,
                    KuboCard.RED, SMALL);
        } else {
            writeTo(gc, t("{0} given", Format.bytes(given)), LEFT + wide, y + 17, MUTED, SMALL);
        }
    }

    private void waiting(Brush gc, List<Waiting> all, double top) {
        if (all.isEmpty()) {
            return;
        }
        write(gc, Words.context("machines", "off"), LEFT, top + 4, MUTED, SMALL);
        for (Waiting one : all) {
            Vm.Machine machine = one.machine();
            double y = Math.round(top + 18 + one.row() * (OFF + GAP));
            double x = Math.round(one.x());
            boolean picked = machine.id().equals(this.machine);
            boolean under = hit(x, y, one.whole(), OFF, () -> onMachine.accept(machine));
            boolean faint = faint(machine);
            if (picked || under) {
                gc.setFill(picked ? PICKED : HOVER);
                gc.fillRoundRect(x, y, one.whole() + (one.inside() ? 0 : 6), OFF, 9, 9);
            }
            gc.setStroke(picked ? Color.WHITE : faint ? EMPTY : QUIET);
            gc.setLineWidth(1);
            gc.setLineDashes(4, 4);
            gc.strokeRoundRect(x + 0.5, y + 0.5, Math.round(one.box()) - 1, OFF - 1, 9, 9);
            gc.setLineDashes();
            double words = one.inside() ? x + 9 : x + one.box() + 9;
            write(gc, machine.label(), words, y + 14, faint ? QUIET : TEXT, NAME);
            write(gc, said(machine), words, y + 30, faint ? QUIET : MUTED, SMALL);
        }
    }

    private void tank(Brush gc, Vm.Machine one, double left, double top, double size, double tall) {
        double x = Math.round(left);
        double wide = Math.max(2, Math.round(size));
        boolean on = one.id().equals(machine);
        boolean hot = hit(x, top, wide, tall, () -> onMachine.accept(one));
        boolean faint = faint(one);
        Color colour = faint ? EMPTY : MachinesScope.colour(one);
        double round = wide >= 24 ? 9 : 0;
        if (on || hot) {
            gc.setFill(on ? PICKED : HOVER);
            gc.fillRoundRect(x, top, wide, tall, round, round);
        }
        double share = one.memory() < 0 || one.maxMemory() <= 0 ? -1
                : Math.min(1, one.memory() / (double) one.maxMemory());
        double level = top + tall - Math.max(2, (tall - 2) * share);
        if (share >= 0) {
            Color full = faint ? colour : share >= 0.95 ? KuboCard.RED : share >= 0.85 ? KuboCard.AMBER : colour;
            gc.save();
            gc.beginPath();
            gc.rect(x, level, wide, top + tall - level);
            gc.clip();
            gc.setFill(faded(full, 0.2));
            gc.fillRoundRect(x + 1, top + 1, wide - 2, tall - 2, round, round);
            gc.restore();
            // Of a name that stands up, no letter is cut by it.
            double side = wide >= 66 || wide < 15 ? wide / 2 : wide / 2 - 8;
            line(gc, x + 1, level, x + side, level, faded(full, 0.9));
            line(gc, x + wide - side, level, x + wide - 1, level, faded(full, 0.9));
        }
        gc.setStroke(on ? Color.WHITE : colour);
        gc.setLineWidth(1);
        if (one.state() == Vm.State.PAUSED) {
            gc.setLineDashes(4, 4);
        }
        gc.strokeRoundRect(x + 0.5, top + 0.5, wide - 1, tall - 1, round, round);
        gc.setLineDashes();
        if (wide >= 66) {
            words(gc, one, x + 9, top, wide - 18, colour, faint);
            String percent = share < 0 ? "" : t("{0} %", Math.round(share * 100));
            double beside = level - 9 > top + 88 ? level - 9 : top + tall - 11;
            if (share >= 0 && beside > top + 88 && wide - 18 > width(percent, SMALL)) {
                writeTo(gc, percent, x + wide - 9, beside, faint ? QUIET : KuboCard.LIGHT, SMALL);
            }
        } else if (wide >= 15) {
            // Too narrow to write across: its name stands up.
            String name = cut(one.label(), NAME, tall - 20);
            String memory = Format.bytes(one.maxMemory());
            upright(gc, x + wide / 2, top + tall - 10, () -> {
                write(gc, name, 0, 0, faint ? QUIET : TEXT, NAME);
                if (width(name, NAME) + width(memory, SMALL) + 30 < tall) {
                    write(gc, memory, width(name, NAME) + 10, 0, faint ? QUIET : MUTED, SMALL);
                }
            });
        }
    }

    /** Words that go up from a point. */
    private static void upright(Brush gc, double x, double y, Runnable words) {
        gc.save();
        gc.translate(x, y);
        gc.rotate(-90);
        words.run();
        gc.restore();
    }

    private static void words(Brush gc, Vm.Machine one, double x, double top, double room, Color colour,
                              boolean faint) {
        write(gc, cut(one.label(), NAME, room), x, top + 17, faint ? QUIET : TEXT, NAME);
        String memory = (one.memory() < 0 ? "" : Format.bytes(one.memory()) + " / ") + Format.bytes(one.maxMemory());
        write(gc, cut(width(memory, SMALL) > room ? Format.bytes(one.maxMemory()) : memory, SMALL, room), x, top + 35,
                MUTED, SMALL);
        double y = top + 51;
        if (one.state() != Vm.State.RUNNING) {
            write(gc, cut(MachinesScope.state(one), SMALL, room), x, y, colour, SMALL);
            y += 16;
        } else if (one.uptime() > 0) {
            write(gc, cut(t("for {0}", Parts.duration(one.uptime())), SMALL, room), x, y, MUTED, SMALL);
            y += 16;
        }
        processors(gc, one, x, y - 4, room, faint);
    }

    /** One chip for each processor it was given, lit as far as they work; marks when there are too many. */
    private static void processors(Brush gc, Vm.Machine one, double x, double top, double room,
                                   boolean faint) {
        double lit = one.cpu() < 0 ? 0 : one.cpu() * one.cpus();
        Color colour = faint ? EMPTY : one.cpu() >= 0.9 ? KuboCard.RED : KuboCard.CYAN;
        boolean marks = one.cpus() * (CHIP + 6) - 6 > room;
        double step = marks ? Math.min(7, room / Math.max(1, one.cpus())) : CHIP + 6;
        for (int i = 0; i < one.cpus(); i++) {
            double share = Math.max(0, Math.min(1, lit - i));
            double left = Math.round(x + i * step);
            double y = Math.round(top);
            if (marks) {
                gc.setFill(EMPTY);
                gc.fillRect(left, y, Math.max(1, step - 3), 10);
                gc.setFill(colour);
                gc.fillRect(left, y + 10 * (1 - share), Math.max(1, step - 3), 10 * share);
                continue;
            }
            gc.setFill(faded(colour, 0.5));
            for (int pin = 0; pin < 3; pin++) {
                gc.fillRect(left - 2, y + 2 + pin * 4, 2, 1);
                gc.fillRect(left + CHIP, y + 2 + pin * 4, 2, 1);
            }
            gc.setFill(faded(colour, 0.6));
            gc.fillRect(left + 1, y + 1 + (CHIP - 2) * (1 - share), CHIP - 2, (CHIP - 2) * share);
            gc.setStroke(faded(colour, 0.8));
            gc.setLineWidth(1);
            gc.strokeRect(left + 0.5, y + 0.5, CHIP - 1, CHIP - 1);
        }
    }
}
