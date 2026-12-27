package com.kubo.ui.hardware;

import com.kubo.hardware.Hardware;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Where each piece of a machine stands: the machine, its disks, what they are joined into, the folders they are
 * mounted on, who uses them. What belongs together makes one band; the bands follow each other from top to bottom.
 */
final class DiskPlan {

    /** How wide each column is at least, and at most, in the order of {@link Column}. */
    private static final double[] LEAST = {136, 174, 110, 156, 134};
    private static final double[] MOST = {160, 206, 132, 200, 176};
    static final double HEAD = 26;
    static final double DISK_TALL = 62;
    /** Many disks, or a low window: each on two lines. */
    static final double DISK_SHORT = 40;
    static final double POOL_TALL = 62;
    static final double FOLDER_TALL = 52;
    /** A folder that says itself who uses it, in a window too narrow for their column. */
    static final double FOLDER_MORE = 67;
    static final double USER_TALL = 22;
    private static final double LEAST_GAP = 30;
    /** In the narrowest windows everything gives a little rather than leave the last column outside. */
    private static final double TIGHT_GAP = 22;
    private static final double TIGHTEST = 0.9;
    /** The lines get this much before the boxes grow. */
    private static final double GOOD_GAP = 46;
    private static final double MOST_GAP = 100;
    /** Past these, what is left is one line that says how many. */
    static final int MOST_FOLDERS = 6;

    /**
     * How tightly things stand, the most at ease first.
     *
     * <p>{@code disk} is how tall a disk is, {@code step} what is left between two things of one band, {@code band}
     * what is left between two bands, and {@code users} how many of who uses a folder are named.
     */
    private enum Room {
        EASY(DISK_TALL, 10, 22, 4), CLOSE(DISK_TALL, 8, 14, 4), FEWER(DISK_TALL, 8, 12, 3), FEWEST(DISK_TALL, 6, 10, 2),
        SHORT(DISK_SHORT, 10, 18, 4), SHORTEST(DISK_SHORT, 6, 10, 2);

        final double disk;
        final double step;
        final double band;
        final int users;

        Room(double disk, double step, double band, int users) {
            this.disk = disk;
            this.step = step;
            this.band = band;
            this.users = users;
        }
    }

    enum Column { MACHINE, DISKS, POOLS, FOLDERS, USERS }

    /**
     * One box.
     *
     * @param id    the disk, the pool, the folder; for a user the folder and its place in the list; empty for the
     *              line that stands for the rest
     * @param index which user of the folder it is, -1 for the rest
     * @param rest  how many the line stands for, 0 otherwise
     */
    record Box(Column column, String id, int index, int rest, double x, double y, double wide, double tall) {
        double right() {
            return x + wide;
        }

        double middle() {
            return y + tall / 2;
        }
    }

    record Wire(Box from, Box to) {
    }

    private final List<Box> boxes = new ArrayList<>();
    private final List<Wire> wires = new ArrayList<>();
    private final Map<Column, Double> columns = new LinkedHashMap<>();
    private final Map<Column, Double> widths = new LinkedHashMap<>();
    private final Room room;
    private final boolean told;
    private double tall;
    private double wide;

    /** The one most at ease that is seen whole in its window; when none is, one that scrolls. */
    static DiskPlan of(Hardware machine, Hardware.Uses uses, double w, double h) {
        for (Room room : Room.values()) {
            DiskPlan plan = new DiskPlan(machine, uses, w, room);
            if (plan.tall() <= h) {
                return plan;
            }
        }
        return new DiskPlan(machine, uses, w, machine.disks().size() > 6 ? Room.SHORT : Room.CLOSE);
    }

    private DiskPlan(Hardware machine, Hardware.Uses uses, double w, Room room) {
        this.room = room;
        boolean pools = !machine.pools().isEmpty();
        boolean users = !uses.all().isEmpty();
        List<Column> there = new ArrayList<>(List.of(Column.MACHINE, Column.DISKS));
        if (pools) {
            there.add(Column.POOLS);
        }
        there.add(Column.FOLDERS);
        double across = w - 6;
        double needed = there.stream().mapToDouble(one -> LEAST[one.ordinal()]).sum() + LEAST[Column.USERS.ordinal()]
                + there.size() * LEAST_GAP;
        told = users && across < needed;
        if (users && !told) {
            there.add(Column.USERS);
        }
        double least = there.stream().mapToDouble(one -> LEAST[one.ordinal()]).sum();
        double most = there.stream().mapToDouble(one -> MOST[one.ordinal()]).sum();
        int gaps = there.size() - 1;
        double grown = Math.max(0, Math.min(1, (across - least - gaps * GOOD_GAP) / (most - least)));
        double gap = Math.max(LEAST_GAP, Math.min(MOST_GAP, (across - least - grown * (most - least)) / gaps));
        double shrunk = 1;
        if (across < least + gaps * LEAST_GAP) {
            shrunk = Math.max(TIGHTEST, Math.min(1, (across - gaps * TIGHT_GAP) / least));
            gap = Math.max(TIGHT_GAP, (across - least * shrunk) / gaps);
        }
        double x = 2;
        for (Column column : there) {
            double width = shrunk * (LEAST[column.ordinal()] + grown * (MOST[column.ordinal()]
                    - LEAST[column.ordinal()]));
            columns.put(column, x);
            widths.put(column, width);
            x += width + gap;
        }
        wide = x - gap + 4;

        double y = HEAD + 6;
        for (Band band : bands(machine)) {
            y = place(machine, uses, band, y) + room.band;
        }
        tall = y - room.band + 10;
    }

    /** What holds together: disks, the pools they make, the folders on them. */
    private static final class Band {
        final Set<String> disks = new LinkedHashSet<>();
        final List<Hardware.Pool> pools = new ArrayList<>();
        final List<Hardware.Mount> folders = new ArrayList<>();
    }

    private static List<Band> bands(Hardware machine) {
        List<Band> bands = new ArrayList<>();
        for (Hardware.Disk disk : machine.disks()) {
            Band band = new Band();
            band.disks.add(disk.name());
            bands.add(band);
        }
        for (Hardware.Pool pool : machine.pools()) {
            join(bands, pool.disks()).pools.add(pool);
        }
        for (Hardware.Mount mount : machine.mounts()) {
            if (shown(mount)) {
                join(bands, mount.disks()).folders.add(mount);
            }
        }
        // The disk the system stands on first, the ones nothing uses last.
        bands.sort(java.util.Comparator.comparing((Band band) -> band.folders.stream()
                .noneMatch(one -> one.path().equals("/"))).thenComparing(band -> band.folders.isEmpty()
                && band.pools.isEmpty()));
        return bands;
    }

    /** The one band all these disks are in, made of several when it takes several. */
    private static Band join(List<Band> bands, List<String> disks) {
        List<Band> touched = bands.stream().filter(band -> disks.stream().anyMatch(band.disks::contains)).toList();
        if (touched.isEmpty()) {
            Band alone = new Band();
            bands.add(alone);
            return alone;
        }
        Band first = touched.get(0);
        for (Band other : touched.subList(1, touched.size())) {
            first.disks.addAll(other.disks);
            first.pools.addAll(other.pools);
            first.folders.addAll(other.folders);
            bands.remove(other);
        }
        return first;
    }

    /** The partitions a machine starts from are of no interest until they fill up. */
    static boolean shown(Hardware.Mount mount) {
        return !mount.path().equals("/boot") && !mount.path().startsWith("/boot/") && !mount.path().startsWith("/efi")
                || mount.share() >= 0.85;
    }

    private double place(Hardware machine, Hardware.Uses uses, Band band, double top) {
        double step = room.step;
        List<Hardware.Mount> folders = band.folders;
        int rest = 0;
        if (folders.size() > MOST_FOLDERS) {
            // The ones somebody uses first, then the largest.
            List<Hardware.Mount> kept = folders.stream().sorted(java.util.Comparator
                    .comparing((Hardware.Mount one) -> uses.of(one.path()).isEmpty())
                    .thenComparing(one -> -one.used())).limit(MOST_FOLDERS - 1).toList();
            rest = folders.size() - kept.size();
            folders = folders.stream().filter(kept::contains).toList();
        }
        double[] talls = new double[folders.size()];
        double right = 0;
        for (int i = 0; i < talls.length; i++) {
            int lines = Math.min(room.users + 1, uses.of(folders.get(i).path()).size());
            talls[i] = Math.max(folderTall(uses, folders.get(i)), columns.containsKey(Column.USERS) ? lines * (USER_TALL + 4) - 4 : 0);
            right += talls[i] + (i > 0 ? step : 0);
        }
        right += rest > 0 ? step + USER_TALL : 0;
        double left = band.disks.size() * (room.disk + step) - (band.disks.isEmpty() ? 0 : step);
        double middle = band.pools.size() * (POOL_TALL + step) - (band.pools.isEmpty() ? 0 : step);
        double height = Math.max(left, Math.max(middle, right));

        Map<String, Box> disks = new LinkedHashMap<>();
        double y = top + (height - left) / 2;
        for (String disk : band.disks) {
            Box box = new Box(Column.DISKS, disk, 0, 0, columns.get(Column.DISKS), y, width(Column.DISKS), room.disk);
            boxes.add(box);
            disks.put(disk, box);
            y += room.disk + step;
        }
        Map<String, Box> pools = new LinkedHashMap<>();
        y = top + (height - middle) / 2;
        for (Hardware.Pool pool : band.pools) {
            Box box = new Box(Column.POOLS, pool.name(), 0, 0, columns.get(Column.POOLS), y,
                    width(Column.POOLS), POOL_TALL);
            boxes.add(box);
            pools.put(pool.name(), box);
            pool.disks().stream().map(disks::get).filter(java.util.Objects::nonNull)
                    .forEach(disk -> wires.add(new Wire(disk, box)));
            y += POOL_TALL + step;
        }
        y = top + (height - right) / 2;
        for (int i = 0; i < talls.length; i++) {
            Hardware.Mount mount = folders.get(i);
            Box box = new Box(Column.FOLDERS, mount.path(), 0, 0, columns.get(Column.FOLDERS),
                    y + (talls[i] - folderTall(uses, mount)) / 2, width(Column.FOLDERS), folderTall(uses, mount));
            boxes.add(box);
            Box pool = pools.get(mount.pool());
            if (pool != null) {
                wires.add(new Wire(pool, box));
            } else {
                mount.disks().stream().map(disks::get).filter(java.util.Objects::nonNull)
                        .forEach(disk -> wires.add(new Wire(disk, box)));
            }
            users(uses.of(mount.path()).size(), box, y, talls[i]);
            y += talls[i] + step;
        }
        if (rest > 0) {
            boxes.add(new Box(Column.FOLDERS, "", -1, rest, columns.get(Column.FOLDERS), y,
                    width(Column.FOLDERS), USER_TALL));
        }
        return top + height;
    }

    private double folderTall(Hardware.Uses uses, Hardware.Mount mount) {
        return told && !uses.of(mount.path()).isEmpty() ? FOLDER_MORE : FOLDER_TALL;
    }

    private void users(int count, Box folder, double top, double height) {
        if (count == 0 || !columns.containsKey(Column.USERS)) {
            return;
        }
        int lines = Math.min(room.users + 1, count);
        double y = top + (height - (lines * (USER_TALL + 4) - 4)) / 2;
        for (int i = 0; i < lines; i++) {
            boolean last = i == room.users && count > room.users + 1;
            Box box = new Box(Column.USERS, folder.id(), last ? -1 : i, last ? count - room.users : 0,
                    columns.get(Column.USERS), y, width(Column.USERS), USER_TALL);
            boxes.add(box);
            wires.add(new Wire(folder, box));
            y += USER_TALL + 4;
        }
    }

    List<Box> boxes() {
        return boxes;
    }

    List<Wire> wires() {
        return wires;
    }

    /** Where each column begins; one with nothing in it is not there. */
    Map<Column, Double> columns() {
        return columns;
    }

    double width(Column column) {
        return widths.getOrDefault(column, 0.0);
    }

    double tall() {
        return tall;
    }

    double wide() {
        return wide;
    }

    Box box(Column column, String id) {
        return boxes.stream().filter(one -> one.column() == column && one.id().equals(id) && one.index() == 0)
                .findFirst().orElse(null);
    }
}
