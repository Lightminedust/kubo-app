package com.kubo.hardware;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * A server as a machine: what it is, how hot it runs, its disks, what they are joined into and where they are
 * mounted. What it does not say is absent, never supposed.
 *
 * @param disks    the physical disks, in the kernel's order
 * @param pools    disks working together: a RAID, a ZFS or btrfs pool, folders joined by mergerfs
 * @param mounts   where they are used, the root first
 * @param counters what each disk has carried since the start, by name
 * @param at       seconds since the start when it was read
 */
public record Hardware(Board board, List<Sensor> sensors, List<Fan> fans, Supply supply, List<Power> powers,
                       List<Disk> disks, List<Pool> pools, List<Mount> mounts, Map<String, Counter> counters,
                       double at) {

    public Hardware {
        sensors = List.copyOf(sensors);
        fans = List.copyOf(fans);
        powers = List.copyOf(powers);
        disks = List.copyOf(disks);
        pools = List.copyOf(pools);
        mounts = List.copyOf(mounts);
        counters = Map.copyOf(counters);
    }

    /**
     * @param name    the maker and the model, or empty
     * @param virtual the hypervisor it runs under, "yes" when it does not say which, or empty for a real machine
     */
    public record Board(String name, String virtual, Shape shape) {

        public boolean real() {
            return virtual.isEmpty();
        }
    }

    /** What it looks like, for the drawing. */
    public enum Shape { TOWER, RACK, SMALL, LAPTOP, BOARD, VIRTUAL }

    /** Which part of the machine a sensor sits on. */
    public enum Part { PROCESSOR, GRAPHICS, MEMORY, DISK, BOARD, NETWORK, OTHER }

    /** How a figure stands against its limit. */
    public enum Level { GOOD, WARM, HOT }

    /**
     * @param label   what the sensor calls itself, empty when it does not
     * @param disk    the disk it is in, or empty
     * @param celsius what it reads
     * @param limit   the heat its maker gives as critical, or 0 when it gives none
     */
    public record Sensor(String chip, String label, Part part, String disk, double celsius, double limit) {

        /** Against its own limit when it has one; the usual ones of its kind otherwise. */
        public Level level() {
            double hot = limit > 0 ? limit - 5 : usual();
            double warm = limit > 0 ? limit - 15 : usual() - 10;
            return celsius >= hot ? Level.HOT : celsius >= warm ? Level.WARM : Level.GOOD;
        }

        /** Where a part of this kind is hot when it does not say so itself. */
        public double usual() {
            return switch (part) {
                // A Raspberry Pi slows down from 80 on.
                case PROCESSOR -> chip.equals("cpu_thermal") || chip.startsWith("cpu-thermal") ? 80 : 90;
                case DISK -> chip.equals("nvme") ? 75 : 55;
                case GRAPHICS -> 95;
                default -> 85;
            };
        }

        /** The end of its scale in a drawing. */
        public double scale() {
            return limit > 0 ? limit : usual() + 5;
        }
    }

    public record Fan(String label, int rpm) {
    }

    /** What a Raspberry Pi says of its power supply. */
    public record Supply(boolean known, boolean weakNow, boolean weakSince, boolean slowedNow, boolean slowedSince) {
        public static final Supply UNKNOWN = new Supply(false, false, false, false, false);
    }

    /**
     * What keeps it on when the mains go: a UPS, or the battery of a laptop.
     *
     * @param charge  0 to 100, or -1 when unknown
     * @param seconds how long it would hold, or -1
     * @param load    how much of the UPS is used, 0 to 100, or -1
     * @param worn    what is left of the battery's first capacity, 0 to 100, or -1
     */
    public record Power(boolean ups, String name, int charge, long seconds, int load, int worn, boolean onBattery,
                        boolean low) {
    }

    public enum Kind { HDD, SSD, NVME, CARD, USB, VIRTUAL }

    /**
     * @param name   as the kernel names it: sda, nvme0n1
     * @param bus    sata, sas, nvme, usb, mmc, or empty when it does not say
     * @param formats what is written on it when nothing mounts it: a filesystem, a member of an array; may be empty
     */
    public record Disk(String name, Kind kind, String model, String serial, String bus, long size,
                       List<String> formats) {
    }

    public enum PoolKind { MD, ZFS, BTRFS, LVM, MERGERFS }

    /** Whether everything a pool is made of is there. */
    public enum State { WHOLE, DEGRADED, BROKEN, UNKNOWN }

    /**
     * @param level   how the disks work together: raid1, raidz1, single, empty when it does not say
     * @param members how many disks it is made for
     * @param present how many of them it works with
     * @param missing the disks it lost or set aside, by the name it gives them
     * @param doing   what it is busy with: rebuild, check, scrub, or empty
     * @param done    how far that is, 0 to 100, or -1
     * @param left    what it says about when it ends, or empty
     * @param errors  what it read or wrote wrong, or -1 when it does not say
     * @param checked what it says of its last check, or empty
     * @param mount   where it is mounted when it is one thing only, or empty
     */
    public record Pool(String name, PoolKind kind, String level, State state, List<String> disks, int members,
                       int present, List<String> missing, String doing, double done, String left, long errors,
                       String checked, long size, String mount) {

        /** What people call it. */
        public String title() {
            return kind == PoolKind.MERGERFS ? "mergerfs" : name;
        }

        /** Whether losing one disk loses nothing. */
        public boolean spared() {
            String how = level.toLowerCase(Locale.ROOT);
            return how.contains("raid1") || how.contains("raid5") || how.contains("raid6") || how.contains("raid10")
                    || how.contains("raidz") || how.contains("mirror");
        }
    }

    /**
     * @param device the block device or dataset
     * @param disks  the physical disks behind it, empty when the server does not say
     * @param pool   the pool it comes from, or empty
     * @param total  bytes, or 0 when not measured
     * @param remote the machine and folder a network share comes from, or empty
     */
    public record Mount(String path, String device, String format, long total, long used, long free,
                        List<String> disks, String pool, boolean encrypted, String remote) {

        public double share() {
            return total <= 0 ? -1 : Math.max(0, Math.min(1, used / (double) (used + free <= 0 ? total : used + free)));
        }
    }

    /** Bytes read and written, and how long it was busy, in seconds. */
    public record Counter(long read, long written, double busy) {
    }

    /** What a disk carries now, in bytes a second, and how busy it is, 0 to 1. */
    public record Pace(double read, double written, double busy) {
        public static final Pace STILL = new Pace(0, 0, 0);

        public boolean moving() {
            return read + written >= 1024;
        }
    }

    /** Who uses a mount. */
    public enum Who { CONTAINER, DOCKER, SERVICE, MACHINE, PROGRAM }

    /**
     * @param folder the folder given to a container, or empty
     * @param inside where the container sees it, or empty
     */
    public record Use(String mount, Who who, String name, boolean writes, String folder, String inside) {
    }

    /**
     * @param programs true when every program was looked at, which takes root
     * @param docker   false when docker is there and did not answer
     */
    public record Uses(List<Use> all, boolean programs, boolean docker) {
        public static final Uses NONE = new Uses(List.of(), false, true);

        public Uses {
            all = List.copyOf(all);
        }

        public List<Use> of(String mount) {
            return all.stream().filter(one -> one.mount().equals(mount)).toList();
        }
    }

    public Disk disk(String name) {
        return disks.stream().filter(one -> one.name().equals(name)).findFirst().orElse(null);
    }

    public Pool pool(String name) {
        return pools.stream().filter(one -> one.name().equals(name)).findFirst().orElse(null);
    }

    public Mount mount(String path) {
        return mounts.stream().filter(one -> one.path().equals(path)).findFirst().orElse(null);
    }

    /** The heat in this disk, or null. */
    public Sensor heat(String disk) {
        return sensors.stream().filter(one -> one.disk().equals(disk)).findFirst().orElse(null);
    }

    /** Where it is the hottest, in degrees, or null. */
    public Sensor hottest() {
        return sensors.stream().max(java.util.Comparator.comparingDouble(Sensor::celsius)).orElse(null);
    }

    /** A disk with nothing on it in use: no mount, no pool. */
    public boolean idle(Disk disk) {
        return mounts.stream().noneMatch(one -> one.disks().contains(disk.name()))
                && pools.stream().noneMatch(one -> one.disks().contains(disk.name()));
    }

    /** The makers of disks one can hold, by how their models begin. */
    private static final Pattern MAKERS = Pattern.compile("(?i)(ata )?(wdc|wd[ _-]?|st\\d|seagate|samsung|mz|sandisk|"
            + "sdssd|ct\\d|crucial|kingston|toshiba|hgst|hitachi|intel ssd|intel|micron|mtfd|sk ?hynix|corsair|"
            + "adata|lexar|pny|sabrent|kioxia|solidigm|patriot|transcend|teamgroup|apacer|silicon ?power).*");
    /** A guest that shares the kernel of its host sees the host's disks, which are not its own. */
    private static final Set<String> SHARED = Set.of("lxc", "lxc-libvirt", "docker", "podman", "openvz",
            "systemd-nspawn", "container-other", "wsl", "rkt");

    /**
     * Whether the machine has something of its own to show: a real one, or a virtual one that was handed real disks
     * or keeps an array. A rented server with its one virtual disk has not.
     */
    public boolean worthShowing() {
        if (SHARED.contains(board.virtual())) {
            return false;
        }
        boolean disks = this.disks.stream().anyMatch(one -> one.kind() != Kind.VIRTUAL
                && (board.real() || MAKERS.matcher(one.model()).matches()));
        return disks || board.real() && !sensors.isEmpty()
                || pools.stream().anyMatch(one -> one.kind() != PoolKind.LVM);
    }

    /** What each disk carried between an earlier reading and this one. */
    public Map<String, Pace> since(Hardware before) {
        Map<String, Pace> all = new java.util.HashMap<>();
        if (before == null || at - before.at < 0.5) {
            return all;
        }
        double seconds = at - before.at;
        counters.forEach((disk, now) -> {
            Counter then = before.counters.get(disk);
            if (then != null && now.read() >= then.read() && now.written() >= then.written()) {
                all.put(disk, new Pace((now.read() - then.read()) / seconds,
                        (now.written() - then.written()) / seconds,
                        Math.max(0, Math.min(1, (now.busy() - then.busy()) / seconds))));
            }
        });
        return all;
    }

    /** This machine with what a light reading brought: its heat, fans, mains and counters, and how its arrays go. */
    public Hardware with(Hardware live) {
        List<Sensor> heat = new java.util.ArrayList<>(live.sensors);
        // The light reading leaves the sleeping disks alone: theirs is the last one known.
        for (Sensor old : sensors) {
            if (old.part() == Part.DISK && heat.stream().noneMatch(one -> one.disk().equals(old.disk())
                    && one.label().equals(old.label()))) {
                heat.add(old);
            }
        }
        List<Pool> all = pools.stream().map(old -> {
            Pool now = old.kind() == PoolKind.MD ? live.pool(old.name()) : null;
            return now == null ? old : new Pool(old.name(), old.kind(), now.level(), now.state(), old.disks(),
                    now.members(), now.present(), now.missing(), now.doing(), now.done(), now.left(), old.errors(),
                    old.checked(), old.size(), old.mount());
        }).toList();
        return new Hardware(board, heat, live.fans, supply, live.powers.isEmpty() ? powers : live.powers, disks, all,
                mounts, live.counters, live.at);
    }
}
