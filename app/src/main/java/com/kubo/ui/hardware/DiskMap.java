package com.kubo.ui.hardware;

import static com.kubo.i18n.Words.t;

import com.kubo.hardware.Hardware;
import com.kubo.hardware.Smart;
import com.kubo.i18n.Words;
import com.kubo.ui.ClickMap;
import com.kubo.ui.Glyph;
import com.kubo.ui.Heart;
import com.kubo.ui.KuboCard;
import com.kubo.ui.scope.Format;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The machine opened up, read from left to right: what it is and how hot it runs, each disk drawn as the thing it
 * is, what the disks are joined into, the folders they are mounted on, and who writes there. Light runs along the
 * line of a disk only while it reads or writes.
 */
final class DiskMap extends ClickMap {

    private static final Font TITLE = Font.font("Consolas", FontWeight.BOLD, 13);
    private static final Font TINY = Font.font("Consolas", 9.5);
    private static final Color RED = KuboCard.terminal(KuboCard.RED);
    private static final Color AMBER = KuboCard.terminal(KuboCard.AMBER);
    private static final Color GREEN = KuboCard.terminal(KuboCard.GREEN);

    /**
     * What is picked.
     *
     * @param id the disk, the pool or the folder; empty for the machine
     */
    record Pick(DiskPlan.Column column, String id, int index) {
        static final Pick MACHINE = new Pick(DiskPlan.Column.MACHINE, "", 0);
    }

    private final Consumer<Pick> pick;
    private Hardware machine;
    private Hardware.Uses uses = Hardware.Uses.NONE;
    private Smart.Report health;
    private Map<String, Hardware.Pace> paces = Map.of();
    private boolean root;
    private Pick picked = Pick.MACHINE;
    private DiskPlan plan;
    private double planWide = -1;
    private double planTall = -1;

    DiskMap(Consumer<Pick> pick) {
        super(true);
        this.pick = pick;
    }

    /**
     * @param uses   who writes where, or null while it is not read
     * @param health what the disks say of themselves, or null while it is not read
     */
    void show(Hardware machine, Hardware.Uses uses, Smart.Report health, Map<String, Hardware.Pace> paces,
              boolean root, Pick picked) {
        this.machine = machine;
        this.uses = uses == null ? Hardware.Uses.NONE : uses;
        this.health = health;
        this.paces = paces;
        this.root = root;
        this.picked = picked;
        planWide = -1;
        paint();
    }

    private DiskPlan plan(double w) {
        if (w != planWide || getHeight() != planTall || plan == null) {
            plan = DiskPlan.of(machine, uses, w, getHeight());
            planWide = w;
            planTall = getHeight();
        }
        return plan;
    }

    @Override
    protected double head() {
        return DiskPlan.HEAD;
    }

    @Override
    protected double content(double width) {
        return machine == null ? 0 : plan(width).tall();
    }

    @Override
    protected double across(double width) {
        return machine == null ? 0 : plan(width).wide();
    }

    // Drawing

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        if (machine == null) {
            return;
        }
        DiskPlan at = plan(w);
        double dx = -slide();
        double free = Math.round(Math.max(0, (h - at.tall()) / 2));
        double dy = -offset() + free;
        hit(0, 0, w, h, () -> pick.accept(Pick.MACHINE));
        heads(gc, at, dx);
        clipUnderHead(gc, w, h);
        Set<DiskPlan.Box> near = near(at);
        boolean chosen = !near.isEmpty();
        // The machine stays in sight while its disks scroll: its lines leave from it.
        double space = h - DiskPlan.HEAD - 8;
        boolean fed = !machine.powers().isEmpty() && machineTall(1) + PowerLine.TALL <= space;
        double tall = Math.min(space, machineTall(fed ? 1 : 0));
        double top = DiskPlan.HEAD + (h - DiskPlan.HEAD - tall - (fed ? PowerLine.TALL : 0)) / 2;
        List<DiskPlan.Box> disks = at.boxes().stream().filter(one -> one.column() == DiskPlan.Column.DISKS).toList();
        for (int i = 0; i < disks.size(); i++) {
            DiskPlan.Box box = disks.get(i);
            Hardware.Pace pace = paces.getOrDefault(box.id(), Hardware.Pace.STILL);
            double x1 = at.width(DiskPlan.Column.MACHINE) + 2 + dx;
            double y1 = top + tall * (i + 1) / (disks.size() + 1);
            double y2 = box.middle() + dy;
            double middle = (x1 + box.x() + dx) / 2;
            gc.setGlobalAlpha(chosen && !near.contains(box) ? 0.3 : 1);
            cord(gc, Strand.cubic(x1, y1, middle, y1, middle, y2, box.x() + dx, y2), cable(box.id()), pace.moving(),
                    t, i * 0.37 % 1);
            gc.setGlobalAlpha(1);
        }
        for (DiskPlan.Wire wire : at.wires()) {
            wire(gc, wire, dx, dy, t, chosen && !(near.contains(wire.from()) && near.contains(wire.to())));
        }
        for (DiskPlan.Box box : at.boxes()) {
            double y = box.y() + dy;
            if (y > h || y + box.tall() < 0) {
                continue;
            }
            gc.setGlobalAlpha(chosen && !near.contains(box) ? 0.38 : 1);
            switch (box.column()) {
                case DISKS -> disk(gc, box, machine.disk(box.id()), box.x() + dx, y, t);
                case POOLS -> pool(gc, box, machine.pool(box.id()), box.x() + dx, y, t);
                case FOLDERS -> folder(gc, box, box.x() + dx, y);
                case USERS -> user(gc, box, box.x() + dx, y);
                default -> { }
            }
            gc.setGlobalAlpha(1);
        }
        if (fed) {
            double wide = at.width(DiskPlan.Column.MACHINE);
            hit(2 + dx, top + tall, wide, PowerLine.TALL, () -> pick.accept(Pick.MACHINE));
            PowerLine.draw(gc, machine.powers().get(0), 2 + dx, top + tall, wide, t);
        }
        machine(gc, 2 + dx, top, at.width(DiskPlan.Column.MACHINE), tall, fed ? 1 : 0);
        for (int i = 0; i < disks.size(); i++) {
            gc.setGlobalAlpha(chosen && !near.contains(disks.get(i)) ? 0.38 : 1);
            gc.setFill(cable(disks.get(i).id()));
            gc.fillRoundRect(Math.round(at.width(DiskPlan.Column.MACHINE) + dx),
                    Math.round(top + tall * (i + 1) / (disks.size() + 1) - 5), 4, 10, 2, 2);
        }
        gc.setGlobalAlpha(1);
        gc.restore();
    }

    private void heads(GraphicsContext gc, DiskPlan at, double dx) {
        at.columns().forEach((column, x) -> {
            String words = switch (column) {
                case MACHINE -> t("machine");
                case DISKS -> t("disks");
                case POOLS -> t("joined");
                case FOLDERS -> t("folders");
                case USERS -> t("used by");
            };
            Color colour = switch (column) {
                case MACHINE -> Heart.ROSE;
                case DISKS -> Heart.LILAC;
                case POOLS -> Heart.BLUE;
                case FOLDERS -> Heart.ICE;
                case USERS -> KuboCard.LIGHT;
            };
            write(gc, words, x + dx, 10, colour, TITLE);
        });
    }

    /** What stays bright when something is picked: everything on its way, from the disks to who uses them. */
    private Set<DiskPlan.Box> near(DiskPlan at) {
        Set<DiskPlan.Box> all = new HashSet<>();
        if (picked.column() == DiskPlan.Column.MACHINE) {
            return all;
        }
        at.boxes().stream().filter(box -> box.column() == picked.column() && box.id().equals(picked.id())
                && (box.column() != DiskPlan.Column.USERS || box.index() == picked.index())).forEach(all::add);
        if (all.isEmpty()) {
            return all;
        }
        Set<DiskPlan.Box> before = new HashSet<>(all);
        Set<DiskPlan.Box> after = new HashSet<>(all);
        for (int i = 0; i < 4; i++) {
            at.wires().stream().filter(wire -> before.contains(wire.to())).forEach(wire -> before.add(wire.from()));
            at.wires().stream().filter(wire -> after.contains(wire.from())).forEach(wire -> after.add(wire.to()));
        }
        all.addAll(before);
        all.addAll(after);
        return all;
    }

    // The machine

    /** @param under how many of its batteries are drawn under it rather than in it */
    private double machineTall(int under) {
        return 118 + parts().size() * 17 + (machine.fans().isEmpty() ? 0 : 17)
                + (machine.powers().size() - under) * 32 + (machine.supply().weakSince() ? 17 : 0);
    }

    /** One line for each part that has a sensor: its hottest. The disks say theirs themselves. */
    private List<Hardware.Sensor> parts() {
        return java.util.Arrays.stream(Hardware.Part.values())
                .filter(part -> part != Hardware.Part.DISK && part != Hardware.Part.OTHER)
                .map(part -> machine.sensors().stream().filter(one -> one.part() == part)
                        .max(java.util.Comparator.comparingDouble(Hardware.Sensor::celsius)).orElse(null))
                .filter(java.util.Objects::nonNull).toList();
    }

    private void machine(GraphicsContext gc, double x, double y, double wide, double tall, int under) {
        boolean on = picked.column() == DiskPlan.Column.MACHINE;
        boolean hot = hit(x, y, wide, tall, () -> pick.accept(Pick.MACHINE));
        body(gc, x, y, wide, tall, Heart.ROSE, on || hot, false);
        MachineArt.draw(gc, machine.board().shape(), x + wide / 2, y + 40, hot || on ? TEXT : KuboCard.LIGHT);
        String name = machine.board().name().isEmpty() ? t("this machine") : machine.board().name();
        double at = y + 80;
        List<String> lines = split(name, wide - 16);
        for (String line : lines) {
            write(gc, line, x + (wide - width(line, SMALL)) / 2, at, TEXT, SMALL);
            at += 13;
        }
        at = y + 118;
        for (Hardware.Sensor one : parts()) {
            heat(gc, word(one.part()), one, x + 9, x + wide - 9, at);
            at += 17;
        }
        if (!machine.fans().isEmpty()) {
            Hardware.Fan fan = machine.fans().stream().max(java.util.Comparator.comparingInt(Hardware.Fan::rpm)).get();
            both(gc, machine.fans().size() == 1 ? t("fan") : t("{0} fans", machine.fans().size()),
                    t("{0} rpm", Format.count(fan.rpm())), x + 9, x + wide - 9, at, KuboCard.LIGHT);
            at += 17;
        }
        if (machine.supply().weakSince()) {
            write(gc, cut(machine.supply().weakNow() ? t("power too weak") : t("power was too weak"), SMALL, wide - 18),
                    x + 9, at, machine.supply().weakNow() ? RED : AMBER, SMALL);
            at += 17;
        }
        for (Hardware.Power power : machine.powers().subList(under, machine.powers().size())) {
            Color colour = PowerLine.colour(power);
            both(gc, power.ups() ? t("ups") : t("battery"), PowerLine.words(power), x + 9, x + wide - 9, at, colour);
            double share = power.charge() < 0 ? 0 : power.charge() / 100.0;
            gc.setFill(RULE);
            gc.fillRect(x + 9, at + 9, wide - 50, 5);
            gc.setFill(colour);
            gc.fillRect(x + 9, at + 9, (wide - 50) * share, 5);
            writeTo(gc, power.charge() < 0 ? "—" : t("{0} %", power.charge()), x + wide - 9, at + 11.5,
                    KuboCard.LIGHT, SMALL);
            at += 32;
        }
    }

    /** A name and what it says on one line; what it says alone when there is no room for both. */
    private static void both(GraphicsContext gc, String name, String says, double x, double right, double y,
                             Color colour) {
        if (width(name, SMALL) + width(says, SMALL) + 6 > right - x) {
            write(gc, says, x, y, colour, SMALL);
            return;
        }
        write(gc, name, x, y, MUTED, SMALL);
        writeTo(gc, says, right, y, colour, SMALL);
    }

    /** A thermometer lying down: how far to where this part is in danger. */
    private static void heat(GraphicsContext gc, String name, Hardware.Sensor one, double x, double right, double y) {
        Color colour = colour(one.level(), Heart.ICE);
        write(gc, name, x, y, one.level() == Hardware.Level.GOOD ? MUTED : colour, SMALL);
        double from = x + 64;
        double wide = right - 30 - from;
        gc.setFill(RULE);
        gc.fillRect(from, y - 2.5, wide, 5);
        gc.setFill(colour);
        gc.fillRect(from, y - 2.5, Math.max(2, Math.min(1, one.celsius() / one.scale()) * wide), 5);
        writeTo(gc, degrees(one.celsius()), right, y, one.level() == Hardware.Level.GOOD ? KuboCard.LIGHT : colour,
                SMALL);
    }

    static String degrees(double celsius) {
        return Math.round(celsius) + "°";
    }

    static String word(Hardware.Part part) {
        return switch (part) {
            case PROCESSOR -> t("processor");
            case GRAPHICS -> t("graphics");
            case MEMORY -> t("memory");
            case DISK -> t("disk");
            case BOARD -> Words.context("part", "board");
            case NETWORK -> t("network");
            case OTHER -> t("sensor");
        };
    }

    private static Color colour(Hardware.Level level, Color good) {
        return level == Hardware.Level.HOT ? RED : level == Hardware.Level.WARM ? AMBER : good;
    }

    // The disks

    /** Its box is its case: what it has inside on the left, its label on the right. */
    private void disk(GraphicsContext gc, DiskPlan.Box box, Hardware.Disk disk, double x, double y, double t) {
        Pick me = new Pick(DiskPlan.Column.DISKS, disk.name(), 0);
        boolean on = me.equals(picked);
        boolean hot = hit(x, y, box.wide(), box.tall(), () -> pick.accept(me));
        Color edge = colour(disk.name(), Heart.LILAC);
        boolean idle = machine.idle(disk);
        caseOf(gc, disk.kind(), x, y, box.wide(), box.tall(), edge, on || hot, idle);
        boolean small = box.tall() < DiskPlan.DISK_TALL;
        // Each at its own moment: two disks side by side never turn as one.
        DiskArt.draw(gc, disk.kind(), x, y, box.tall(), edge, life(disk.name()),
                t + Math.floorMod(disk.name().hashCode(), 97) * 0.61);
        double text = x + DiskArt.wide(box.tall());
        double right = x + box.wide() - 8;
        double first = y + (small ? 13 : 15);
        double room = right - text - writeTo(gc, Format.bytes(disk.size()), right, first, KuboCard.LIGHT, SMALL) - 8;
        write(gc, cut(disk.name(), NAME, room), text, first, TEXT, NAME);
        double last = y + (small ? 28 : 47);
        double model = right;
        Said said = said(disk, health, root);
        Smart smart = health == null ? null : health.disks().get(disk.name());
        Hardware.Sensor heat = machine.heat(disk.name());
        double degrees = heat != null ? heat.celsius() : smart == null ? -1 : smart.celsius();
        if (degrees > 0) {
            Color level = colour(level(disk, heat, degrees), KuboCard.LIGHT);
            double wide = width(degrees(degrees), SMALL) + 8;
            if (small || text + width(said.words(), SMALL) + wide <= right) {
                writeTo(gc, degrees(degrees), right, last, level, SMALL);
                right -= wide;
            } else {
                // How it is comes first: its heat goes up, beside the model.
                writeTo(gc, degrees(degrees), right, y + 31, level, SMALL);
                model -= wide;
            }
        }
        if (!small) {
            write(gc, cut(disk.model().isEmpty() ? word(disk.kind()) : disk.model(), SMALL, model - text), text, y + 31,
                    MUTED, SMALL);
        }
        write(gc, cut(said.words(), SMALL, right - text), text, last, said.colour(), SMALL);
    }

    private DiskArt.Life life(String disk) {
        return DiskArt.Life.of(paces.getOrDefault(disk, Hardware.Pace.STILL),
                health == null ? null : health.disks().get(disk));
    }

    /** The colour of the way to a disk: its own, unless the errors are on the way. */
    private Color cable(String disk) {
        return life(disk).cable() ? AMBER : colour(disk, Heart.LILAC);
    }

    /** A memory card has a corner cut off, to go in one way only. */
    static void caseOf(GraphicsContext gc, Hardware.Kind kind, double x, double y, double wide, double tall,
                       Color edge, boolean lit, boolean dashed) {
        if (kind != Hardware.Kind.CARD) {
            body(gc, x, y, wide, tall, edge, lit, dashed);
            return;
        }
        double cut = tall * 0.24;
        double left = Math.round(x) + 0.5;
        double top = Math.round(y) + 0.5;
        double right = left + Math.round(wide) - 1;
        double bottom = top + Math.round(tall) - 1;
        double[] xs = {left + cut, right - 2, right, right, right - 2, left + 2, left, left};
        double[] ys = {top, top, top + 2, bottom - 2, bottom, bottom, bottom - 2, top + cut};
        gc.setFill(WELL);
        gc.fillPolygon(xs, ys, xs.length);
        gc.setFill(faded(edge, lit ? 0.13 : 0.05));
        gc.fillPolygon(xs, ys, xs.length);
        gc.setStroke(faded(edge, lit ? 1 : 0.7));
        gc.setLineWidth(1);
        if (dashed) {
            gc.setLineDashes(4, 4);
        }
        gc.strokePolygon(xs, ys, xs.length);
        gc.setLineDashes();
    }

    static Hardware.Level level(Hardware.Disk disk, Hardware.Sensor heat, double degrees) {
        return heat != null ? heat.level() : new Hardware.Sensor(disk.kind() == Hardware.Kind.NVME ? "nvme" : "", "",
                Hardware.Part.DISK, disk.name(), degrees, 0).level();
    }

    record Said(String words, Color colour) {
    }

    /** How a disk is, in a word or two. */
    static Said said(Hardware.Disk disk, Smart.Report health, boolean root) {
        if (disk.kind() == Hardware.Kind.VIRTUAL) {
            return new Said(t("virtual"), MUTED);
        }
        if (health == null) {
            return root ? new Said(t("asking it"), MUTED) : new Said(t("health needs root"), MUTED);
        }
        Smart smart = health.disks().get(disk.name());
        if (smart == null) {
            Long errors = health.errors().get(disk.name());
            return errors != null ? new Said(errors == 1 ? t("1 error") : t("{0} errors", errors), AMBER)
                    : new Said(t("health unknown"), MUTED);
        }
        return switch (smart.verdict()) {
            case FAILING -> new Said(t("failing"), RED);
            case WEAK -> new Said(t("getting worse"), AMBER);
            case GOOD -> new Said(t("healthy"), GREEN);
            case ASLEEP -> new Said(t("asleep"), Heart.BLUE);
            case SILENT -> new Said(t("does not say"), MUTED);
        };
    }

    static String word(Hardware.Kind kind) {
        return switch (kind) {
            case HDD -> t("hard disk");
            case SSD -> "ssd";
            case NVME -> "nvme";
            case CARD -> t("memory card");
            case USB -> t("usb stick");
            case VIRTUAL -> t("virtual disk");
        };
    }

    /** The colour of a disk: its own while it is well. */
    private Color colour(String name, Color well) {
        Smart smart = health == null ? null : health.disks().get(name);
        Hardware.Sensor heat = machine.heat(name);
        if (smart != null && smart.verdict() == Smart.Verdict.FAILING
                || heat != null && heat.level() == Hardware.Level.HOT) {
            return RED;
        }
        boolean errors = health != null && health.errors().containsKey(name);
        return smart != null && smart.verdict() == Smart.Verdict.WEAK || errors
                || heat != null && heat.level() == Hardware.Level.WARM ? AMBER : well;
    }

    // What they are joined into

    private void pool(GraphicsContext gc, DiskPlan.Box box, Hardware.Pool pool, double x, double y, double t) {
        Pick me = new Pick(DiskPlan.Column.POOLS, pool.name(), 0);
        boolean on = me.equals(picked);
        boolean hot = hit(x, y, box.wide(), box.tall(), () -> pick.accept(me));
        Color edge = colour(pool);
        body(gc, x, y, box.wide(), box.tall(), edge, on || hot, false);
        double text = x + 10;
        double room = box.wide() - 20;
        write(gc, cut(pool.title(), NAME, room), text, y + 15, TEXT, NAME);
        write(gc, cut(how(pool), SMALL, room), text, y + 31, MUTED, SMALL);
        if (!pool.doing().isEmpty()) {
            double share = Math.max(0, pool.done() / 100);
            double bar = pool.done() < 0 ? room : room - 30;
            gc.setFill(RULE);
            gc.fillRect(text, y + 53, bar, 3);
            gc.setFill(edge);
            gc.fillRect(text, y + 53, bar * share, 3);
            if (pool.done() >= 0) {
                writeTo(gc, t("{0} %", Math.round(pool.done())), text + room, y + 54, KuboCard.LIGHT, SMALL);
            }
        }
        write(gc, cut(state(pool), SMALL, room), text, y + (pool.doing().isEmpty() ? 47 : 44),
                pool.state() == Hardware.State.WHOLE && pool.errors() <= 0 ? GREEN
                        : pool.state() == Hardware.State.UNKNOWN ? MUTED : edge, SMALL);
    }

    static Color colour(Hardware.Pool pool) {
        return switch (pool.state()) {
            case BROKEN -> RED;
            case DEGRADED -> pool.spared() && !pool.doing().equals("rebuild") ? RED : AMBER;
            default -> pool.errors() > 0 ? AMBER : Heart.BLUE;
        };
    }

    /** True for a disk the pool was made with and works without now; what is missing may be named by its part. */
    static boolean out(Hardware.Pool pool, String disk) {
        return pool != null && pool.missing().stream().anyMatch(one -> one.equals(disk)
                || one.startsWith(disk) && one.substring(disk.length()).matches("p?\\d+"));
    }

    /** How the disks work together: raid1, mirror, or only what made them one. */
    static String how(Hardware.Pool pool) {
        return switch (pool.kind()) {
            case ZFS -> ("zfs " + pool.level()).strip();
            case BTRFS -> ("btrfs " + pool.level()).strip();
            case LVM -> "lvm";
            case MERGERFS -> pool.members() == 1 ? t("1 folder") : t("{0} folders", pool.members());
            case MD -> pool.level().isEmpty() ? "md" : pool.level();
        };
    }

    static String state(Hardware.Pool pool) {
        if (!pool.doing().isEmpty()) {
            return switch (pool.doing()) {
                case "rebuild" -> t("rebuilding");
                case "sync" -> t("syncing");
                default -> t("checking");
            };
        }
        return switch (pool.state()) {
            case WHOLE -> pool.errors() > 0 ? pool.errors() == 1 ? t("1 error") : t("{0} errors", pool.errors())
                    : pool.members() == 1 ? t("whole") : t("{0} of {1} disks", pool.present(), pool.members());
            case DEGRADED -> t("{0} of {1} disks", pool.present(), pool.members());
            case BROKEN -> Words.context("pool", "stopped");
            case UNKNOWN -> pool.disks().size() == 1 ? t("1 disk") : t("{0} disks", pool.disks().size());
        };
    }

    // The folders

    private void folder(GraphicsContext gc, DiskPlan.Box box, double x, double y) {
        if (box.rest() > 0) {
            write(gc, box.rest() == 1 ? t("1 more") : t("{0} more", box.rest()), x + 10, y + box.tall() / 2, MUTED,
                    SMALL);
            return;
        }
        Hardware.Mount mount = machine.mount(box.id());
        Pick me = new Pick(DiskPlan.Column.FOLDERS, mount.path(), 0);
        boolean on = me.equals(picked);
        boolean hot = hit(x, y, box.wide(), box.tall(), () -> pick.accept(me));
        double share = mount.share();
        Color level = share >= 0.95 ? RED : share >= 0.85 ? AMBER : Heart.ICE;
        body(gc, x, y, box.wide(), box.tall(), level, on || hot, false);
        double text = x + 10;
        double room = box.wide() - 20;
        sign(gc, Glyph.Kind.FOLDER, text, y + 7, 13, level);
        double name = room - 19;
        if (mount.encrypted()) {
            sign(gc, Glyph.Kind.LOCK, x + box.wide() - 21, y + 7, 12, MUTED);
            name -= 16;
        }
        write(gc, tail(mount.path(), NAME, name), text + 19, y + 14, TEXT, NAME);
        if (!mount.remote().isEmpty()) {
            write(gc, cut(t("from {0}", mount.remote()), SMALL, room), text, y + 35, MUTED, SMALL);
            told(gc, box, mount, text, room, y);
            return;
        }
        gc.setFill(RULE);
        gc.fillRect(text, y + 26, room, 5);
        if (share >= 0) {
            gc.setFill(level);
            gc.fillRect(text, y + 26, Math.max(2, room * share), 5);
        }
        String left = t("{0} free of {1}", Format.bytes(mount.free()), Format.bytes(mount.total()));
        write(gc, width(left, SMALL) <= room ? left : t("{0} free", Format.bytes(mount.free())), text, y + 42,
                share >= 0.85 ? level : MUTED, SMALL);
        told(gc, box, mount, text, room, y);
    }

    /** Who uses it, by name for the first: only where their column has no room. */
    private void told(GraphicsContext gc, DiskPlan.Box box, Hardware.Mount mount, double x, double room, double y) {
        if (box.tall() > DiskPlan.FOLDER_TALL) {
            List<Hardware.Use> all = uses.of(mount.path());
            String more = all.size() > 1 ? " +" + (all.size() - 1) : "";
            sign(gc, sign(all.get(0).who()), x, y + 50, 11, colour(all.get(0).who()));
            write(gc, cut(name(all.get(0)), SMALL, room - 16 - width(more, SMALL)) + more, x + 16, y + 56,
                    KuboCard.LIGHT, SMALL);
        }
    }

    /** A path too long keeps its end, which is what tells it from the others. */
    static String tail(String path, Font font, double room) {
        String kept = path;
        while (kept.length() > 2 && width(kept.length() < path.length() ? "…" + kept : kept, font) > room) {
            kept = kept.substring(1);
        }
        return kept.length() < path.length() ? "…" + kept : kept;
    }

    // Who uses them

    private void user(GraphicsContext gc, DiskPlan.Box box, double x, double y) {
        Pick folder = new Pick(DiskPlan.Column.FOLDERS, box.id(), 0);
        double middle = y + box.tall() / 2;
        if (box.rest() > 0) {
            boolean hot = hit(x, y, box.wide(), box.tall(), () -> pick.accept(folder));
            write(gc, t("{0} more", box.rest()), x + 10, middle, hot ? TEXT : MUTED, SMALL);
            return;
        }
        Hardware.Use use = uses.of(box.id()).get(box.index());
        Pick me = new Pick(DiskPlan.Column.USERS, box.id(), box.index());
        boolean hot = hit(x, y, box.wide(), box.tall(), () -> pick.accept(me));
        Color colour = colour(use.who());
        body(gc, x, y, box.wide(), box.tall(), colour, hot || me.equals(picked), false);
        sign(gc, sign(use.who()), x + 7, middle - 6.5, 13, colour);
        write(gc, cut(name(use), SMALL, box.wide() - 34), x + 26, middle, TEXT, SMALL);
    }

    static String name(Hardware.Use use) {
        return switch (use.who()) {
            case MACHINE -> t("machine {0}", use.name());
            case DOCKER -> t("docker files");
            default -> use.name();
        };
    }

    static Color colour(Hardware.Who who) {
        return switch (who) {
            case CONTAINER, DOCKER -> Heart.ICE;
            case SERVICE -> Heart.LILAC;
            case MACHINE -> Heart.BLUE;
            case PROGRAM -> MUTED;
        };
    }

    static Glyph.Kind sign(Hardware.Who who) {
        return switch (who) {
            case CONTAINER, DOCKER -> Glyph.Kind.BOX;
            case SERVICE -> Glyph.Kind.PULSE;
            case MACHINE -> Glyph.Kind.SERVER;
            case PROGRAM -> Glyph.Kind.TERMINAL;
        };
    }

    // The lines

    private void wire(GraphicsContext gc, DiskPlan.Wire wire, double dx, double dy, double t, boolean dim) {
        double x1 = wire.from().right() + dx;
        double x2 = wire.to().x() + dx;
        double y1 = wire.from().middle() + dy;
        double y2 = wire.to().middle() + dy;
        double middle = (x1 + x2) / 2;
        gc.setGlobalAlpha(dim ? 0.3 : 1);
        boolean disk = wire.from().column() == DiskPlan.Column.DISKS;
        Color colour = disk ? colour(wire.from().id(), Heart.LILAC)
                : wire.from().column() == DiskPlan.Column.POOLS ? colour(machine.pool(wire.from().id())) : Heart.ICE;
        if (wire.to().column() == DiskPlan.Column.POOLS && out(machine.pool(wire.to().id()), wire.from().id())) {
            // It is still in the machine, and no longer holds anything of the pool.
            gc.setLineDashes(3, 5);
            gc.setStroke(RED);
            gc.setLineWidth(1);
            gc.beginPath();
            gc.moveTo(x1, y1);
            gc.bezierCurveTo(middle, y1, middle, y2, x2, y2);
            gc.stroke();
            gc.setLineDashes();
            gc.setGlobalAlpha(1);
            return;
        }
        cord(gc, Strand.cubic(x1, y1, middle, y1, middle, y2, x2, y2), colour,
                disk && paces.getOrDefault(wire.from().id(), Hardware.Pace.STILL).moving(), t, y2 * 0.013 % 1);
        if (wire.to().column() == DiskPlan.Column.USERS && wire.to().rest() == 0) {
            // An arrow into the folder for who writes there, out of it for who only reads.
            Hardware.Use use = uses.of(wire.to().id()).get(wire.to().index());
            arrow(gc, use.writes() ? x1 + 1 : x2 - 1, use.writes() ? y1 : y2, use.writes() ? -1 : 1, colour);
        }
        gc.setGlobalAlpha(1);
    }

    private static void arrow(GraphicsContext gc, double x, double y, int way, Color colour) {
        gc.setFill(colour);
        gc.fillPolygon(new double[]{x, x - way * 7, x - way * 7}, new double[]{y, y - 3.5, y + 3.5}, 3);
    }

    private static void cord(GraphicsContext gc, Strand strand, Color colour, boolean moves, double t, double offset) {
        gc.setStroke(faded(colour, moves ? 0.75 : 0.5));
        gc.setLineWidth(1.2);
        strand.stroke(gc);
        if (moves) {
            light(gc, strand, colour, 1, t, offset);
        }
    }

    private static void body(GraphicsContext gc, double x, double y, double wide, double tall, Color edge, boolean lit,
                             boolean dashed) {
        double left = Math.round(x) + 0.5;
        double top = Math.round(y) + 0.5;
        double w = Math.round(wide) - 1;
        double h = Math.round(tall) - 1;
        gc.setFill(WELL);
        gc.fillRoundRect(left, top, w, h, 9, 9);
        gc.setFill(faded(edge, lit ? 0.13 : 0.05));
        gc.fillRoundRect(left, top, w, h, 9, 9);
        gc.setStroke(faded(edge, lit ? 1 : 0.7));
        gc.setLineWidth(1);
        if (dashed) {
            gc.setLineDashes(4, 4);
        }
        gc.strokeRoundRect(left, top, w, h, 9, 9);
        gc.setLineDashes();
    }

    /** On two lines at most, cut at a space. */
    private static List<String> split(String words, double room) {
        if (width(words, SMALL) <= room) {
            return List.of(words);
        }
        int end = words.length();
        while (end > 0 && width(words.substring(0, end), SMALL) > room) {
            end = words.lastIndexOf(' ', end - 1);
        }
        return end <= 0 ? List.of(cut(words, SMALL, room))
                : List.of(words.substring(0, end), cut(words.substring(end + 1), SMALL, room));
    }
}
