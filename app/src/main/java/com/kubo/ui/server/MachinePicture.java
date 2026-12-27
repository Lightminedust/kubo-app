package com.kubo.ui.server;

import com.kubo.ui.ClickMap;
import com.kubo.ui.Figures;
import com.kubo.ui.MapSigns;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

import java.util.List;
import java.util.function.Consumer;

import static com.kubo.i18n.Words.t;

/** What the machine has and how much of it is taken: its processors, its memory, its fullest disk, and what goes in and out. */
final class MachinePicture extends ClickMap {

    /** @param soon when it is full at the pace it fills, empty when that is far away */
    record Disk(String mount, double part, long free, String soon) {
    }

    /**
     * @param cpu    from 0 to 1
     * @param peak   the most it was in the last minutes
     * @param facts  what else there is to say of the processors, and {@code held} of the memory, the most telling first
     * @param disk   the fullest one, null when none was read
     */
    record Machine(double cpu, double peak, List<String> facts, long used, long total, List<String> held, Disk disk, String down,
                   String up) {
    }

    static final Color CPU = MapSigns.CYAN;
    static final Color MEMORY = Color.web("#b58cff");
    static final double TALL = 58;
    private static final double GAP = 24;
    /** A peak this close to what it is now is no news. */
    private static final double NEAR = 0.15;

    private Machine machine;
    private Consumer<String> onDisk = mount -> {
    };

    MachinePicture() {
        super(false);
    }

    /** Asked for with a click on the disk. */
    void setOnDisk(Consumer<String> onDisk) {
        this.onDisk = onDisk;
    }

    void show(Machine machine) {
        this.machine = machine;
        paint();
    }

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        if (machine == null) {
            return;
        }
        double wide = Math.floor((w - 3 * GAP) / 4);
        boolean higher = machine.peak() > machine.cpu() + NEAR;
        column(gc, 0, wide, t("processor"), higher ? t("peak {0}", Figures.percent(machine.peak() * 100)) : "", MUTED,
                Figures.percent(machine.cpu() * 100), machine.facts(), machine.cpu(), higher ? machine.peak() : 0, CPU);
        double part = machine.total() <= 0 ? 0 : machine.used() / (double) machine.total();
        column(gc, wide + GAP, wide, t("memory"), "", MUTED, Figures.bytes(machine.used()), machine.held(), part, 0, MEMORY);
        Disk disk = machine.disk();
        if (disk != null) {
            double x = 2 * (wide + GAP);
            if (hit(x - 8, -6, wide + 16, h + 6, () -> onDisk.accept(disk.mount()))) {
                gc.setFill(HOVER);
                gc.fillRect(x - 8, -6, wide + 16, h + 6);
            }
            column(gc, x, wide, t("disk {0}", disk.mount()), disk.soon(), MapSigns.AMBER, Figures.percent(disk.part() * 100),
                    List.of(t("{0} free", Figures.bytes(disk.free()))), disk.part(), 0, MapSigns.SAPPHIRE);
        }
        double x = 3 * (wide + GAP);
        write(gc, t("network"), x, 6, MUTED, SMALL);
        write(gc, "↓ " + machine.down(), x, 27, MapSigns.GREEN, LABEL);
        write(gc, "↑ " + machine.up(), x, 49, MapSigns.GREEN, LABEL);
    }

    private static void column(GraphicsContext gc, double x, double wide, String name, String aside, Color ink, String value,
                               List<String> facts, double part, double once, Color own) {
        Color colour = part > 0.9 ? MapSigns.ALERT : own;
        double room = aside.isEmpty() ? wide : wide - width(aside, SMALL) - 10;
        write(gc, cut(name, SMALL, room), x, 6, MUTED, SMALL);
        writeTo(gc, aside, x + wide, 6, ink, SMALL);
        double at = width(value, BIG) + 10;
        write(gc, value, x, 27, colour, BIG);
        write(gc, fitting(facts, wide - at), x + at, 29, MUTED, SMALL);
        Cells.draw(gc, x, 49, 9, Cells.in(wide), part, once, colour, false, 0);
    }

    /** As many of them as there is room for. */
    private static String fitting(List<String> facts, double room) {
        String said = "";
        for (String fact : facts) {
            String longer = said.isEmpty() ? fact : said + "  ·  " + fact;
            if (width(longer, SMALL) > room) {
                break;
            }
            said = longer;
        }
        return said;
    }
}
