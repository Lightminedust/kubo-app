package com.kubo.hardware;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kubo.hardware.Hardware.Board;
import com.kubo.hardware.Hardware.Counter;
import com.kubo.hardware.Hardware.Disk;
import com.kubo.hardware.Hardware.Fan;
import com.kubo.hardware.Hardware.Kind;
import com.kubo.hardware.Hardware.Mount;
import com.kubo.hardware.Hardware.Part;
import com.kubo.hardware.Hardware.Pool;
import com.kubo.hardware.Hardware.PoolKind;
import com.kubo.hardware.Hardware.Power;
import com.kubo.hardware.Hardware.Sensor;
import com.kubo.hardware.Hardware.Shape;
import com.kubo.hardware.Hardware.State;
import com.kubo.hardware.Hardware.Supply;
import com.kubo.hardware.Hardware.Use;
import com.kubo.hardware.Hardware.Uses;
import com.kubo.hardware.Hardware.Who;
import com.kubo.monitor.parse.Sections;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads what {@link HardwareCommands} print. A piece that cannot be read is left out; the others stay. */
public final class HardwareParser {

    private static final ObjectMapper JSON = new ObjectMapper();
    /** Not disks: memory, images, network blocks, the boot areas of a card. */
    private static final Pattern NOT_A_DISK = Pattern.compile(
            "(ram|zram|loop|nbd|zd|fd|sr|rbd|dm-|mtdblock).*|mmcblk\\d+(boot\\d+|rpmb)");
    private static final Pattern VIRTUAL_DISK = Pattern.compile("(?i).*(qemu|virtual|vbox|vmware|virtio|"
            + "elastic block store|ec2 nvme|persistentdisk|nvme_card|msft|microsoft|blockvolume|do volume|"
            + "b_ssd|scaleway).*|volume");
    /** What sensors read when nothing is plugged into them. */
    private static final double COLDEST = 1;
    private static final double HOTTEST = 130;

    private HardwareParser() {
    }

    /** @throws IllegalArgumentException when the script did not get to its end */
    public static Hardware parse(String output) {
        Map<String, List<String>> sections = Sections.split(output == null ? "" : output);
        if (!sections.containsKey("end")) {
            throw new IllegalArgumentException("not the answer of the hardware script");
        }
        Board board = board(lines(sections, "board"));
        Blocks blocks = blocks(lines(sections, "blocks"), !board.real());
        List<Mount> mounts = new ArrayList<>();
        List<Pool> pools = new ArrayList<>(md(lines(sections, "md"), blocks));
        zfs(lines(sections, "zfs"), lines(sections, "zpool"), blocks, pools);
        btrfs(lines(sections, "btrfs"), blocks, pools);
        mounts(lines(sections, "usage"), blocks, pools, mounts);
        merged(lines(sections, "merged"), pools, mounts);
        shares(lines(sections, "shares"), mounts);
        mounts.sort(java.util.Comparator.comparing((Mount one) -> !one.path().equals("/")).thenComparing(Mount::path));
        List<Sensor> sensors = new ArrayList<>();
        List<Fan> fans = new ArrayList<>();
        sensors(lines(sections, "sensors"), sensors, fans);
        return new Hardware(board, sensors, fans, supply(lines(sections, "supply")),
                powers(lines(sections, "power")), blocks.disks, homes(pools, mounts), mounts,
                counters(lines(sections, "io"), blocks.disks), clock(lines(sections, "clock")));
    }

    private static List<String> lines(Map<String, List<String>> sections, String name) {
        return sections.getOrDefault(name, List.of());
    }

    // The machine

    private static Board board(List<String> lines) {
        Map<String, String> said = new HashMap<>();
        for (String line : lines) {
            int bar = line.indexOf('|');
            if (bar > 0) {
                said.put(line.substring(0, bar), line.substring(bar + 1).strip());
            }
        }
        String tree = said.getOrDefault("tree", "");
        String vendor = named(said.getOrDefault("sys_vendor", ""));
        String product = named(said.getOrDefault("product_name", ""));
        String name = !tree.isEmpty() ? tree : product.toLowerCase(Locale.ROOT).startsWith(
                vendor.toLowerCase(Locale.ROOT)) ? product : (vendor + " " + product).strip();
        String virtual = said.getOrDefault("virt", "");
        if (virtual.equals("none")) {
            virtual = "";
        } else if (virtual.isEmpty() && (said.containsKey("hypervisor")
                || VIRTUAL_DISK.matcher(vendor + " " + product).matches())) {
            virtual = "yes";
        }
        for (Map.Entry<String, String> one : Map.of("Microsoft Corporation Virtual", "Hyper-V", "QEMU", "QEMU",
                "VMware", "VMware", "innotek", "VirtualBox").entrySet()) {
            if (name.startsWith(one.getKey())) {
                name = one.getValue();
            }
        }
        return new Board(name, virtual, virtual.isEmpty() ? shape(tree, said.getOrDefault("chassis_type", ""))
                : Shape.VIRTUAL);
    }

    /** Makers leave the form they were sent as it is. */
    private static String named(String words) {
        String low = words.toLowerCase(Locale.ROOT);
        return low.contains("to be filled") || low.contains("o.e.m") || low.equals("system manufacturer")
                || low.equals("system product name") || low.equals("default string") || low.equals("not specified")
                ? "" : words.strip();
    }

    /** The numbers of the SMBIOS standard. */
    private static Shape shape(String tree, String chassis) {
        if (!tree.isEmpty()) {
            return Shape.BOARD;
        }
        return switch (chassis) {
            case "8", "9", "10", "14", "31", "32" -> Shape.LAPTOP;
            case "17", "23", "28", "29" -> Shape.RACK;
            case "4", "15", "16", "33", "34", "35", "36" -> Shape.SMALL;
            default -> Shape.TOWER;
        };
    }

    // Heat

    private static void sensors(List<String> lines, List<Sensor> sensors, List<Fan> fans) {
        List<Sensor> zones = new ArrayList<>();
        for (String line : lines) {
            String[] cells = line.split("\\|", -1);
            if (cells.length < 7) {
                continue;
            }
            double value = number(cells[4], Double.NaN);
            if (Double.isNaN(value)) {
                continue;
            }
            if (cells[2].startsWith("fan")) {
                // A connector with no fan reads 0, exactly as a fan that stopped does.
                if (value > 0) {
                    fans.add(new Fan(cells[3], (int) value));
                }
                continue;
            }
            double celsius = value / 1000;
            if (celsius < COLDEST || celsius > HOTTEST) {
                continue;
            }
            boolean zone = cells[0].startsWith("zone:");
            String chip = zone ? cells[0].substring(5) : cells[0];
            Part part = part(chip, cells[3]);
            // nvme disks give the warning as max, and the point of no return as crit: both are their maker's.
            // The small boards say 110 and slow down from 80 on: theirs is not a limit to go by.
            double limit = chip.startsWith("cpu_thermal") || chip.startsWith("cpu-thermal") ? 0
                    : sane(cells[6]) > 0 ? sane(cells[6]) : part == Part.PROCESSOR ? sane(cells[5]) : 0;
            (zone ? zones : sensors).add(new Sensor(chip, cells[3], part, part == Part.DISK ? cells[1] : "",
                    celsius, limit));
        }
        // The same heat is often said twice: the kernel's zones only fill in for parts nothing else reads.
        for (Sensor zone : zones) {
            if (zone.part() != Part.OTHER && sensors.stream().noneMatch(one -> one.part() == zone.part())) {
                sensors.add(zone);
            }
        }
        sensors.sort(java.util.Comparator.comparing(Sensor::part));
    }

    private static double sane(String raw) {
        double limit = number(raw, 0) / 1000;
        return limit >= 40 && limit <= HOTTEST ? limit : 0;
    }

    static Part part(String chip, String label) {
        String name = chip.toLowerCase(Locale.ROOT);
        if (name.equals("nvme") || name.equals("drivetemp")) {
            return Part.DISK;
        }
        if (name.contains("cpu") || name.equals("coretemp") || name.startsWith("k10temp") || name.equals("k8temp")
                || name.equals("zenpower") || name.equals("x86_pkg_temp") || name.equals("soc_thermal")
                || name.equals("soc-thermal") || label.toLowerCase(Locale.ROOT).startsWith("cpu")) {
            return Part.PROCESSOR;
        }
        if (name.equals("amdgpu") || name.equals("nouveau") || name.equals("radeon") || name.contains("gpu")
                || name.equals("i915") || name.equals("xe")) {
            return Part.GRAPHICS;
        }
        if (name.equals("jc42") || name.equals("spd5118")) {
            return Part.MEMORY;
        }
        if (name.startsWith("iwlwifi") || name.startsWith("ath") || name.startsWith("mt7") || name.startsWith("r8169")
                || name.startsWith("enp") || name.startsWith("eth")) {
            return Part.NETWORK;
        }
        return name.startsWith("acpitz") || name.startsWith("pch") || name.startsWith("nct") || name.startsWith("it8")
                || name.startsWith("w83") || name.startsWith("asus") || name.startsWith("dell") ? Part.BOARD
                : Part.OTHER;
    }

    private static Supply supply(List<String> lines) {
        boolean known = false;
        boolean weak = false;
        long bits = 0;
        for (String line : lines) {
            if (line.startsWith("throttled=0x")) {
                known = true;
                bits = Long.parseLong(line.substring(12).strip(), 16);
            } else if (line.startsWith("volt|") && line.length() > 5) {
                known = true;
                weak = line.endsWith("1");
            }
        }
        return known ? new Supply(true, weak || (bits & 1) != 0, weak || (bits & 0x10001) != 0, (bits & 0xE) != 0,
                (bits & 0xE000E) != 0) : Supply.UNKNOWN;
    }

    private static List<Power> powers(List<String> lines) {
        List<Power> all = new ArrayList<>();
        String head = "";
        Map<String, String> said = new HashMap<>();
        for (String line : lines) {
            if (line.startsWith("ups|") || line.startsWith("battery|")) {
                power(head, said, all);
                head = line;
                said.clear();
            } else if (line.indexOf(':') > 0) {
                said.put(line.substring(0, line.indexOf(':')).strip().toLowerCase(Locale.ROOT),
                        line.substring(line.indexOf(':') + 1).strip());
            }
        }
        power(head, said, all);
        return all;
    }

    private static void power(String head, Map<String, String> said, List<Power> all) {
        if (head.isEmpty() || said.isEmpty()) {
            return;
        }
        if (head.startsWith("battery|")) {
            double full = number(said.getOrDefault("energy_full", said.get("charge_full")), -1);
            double made = number(said.getOrDefault("energy_full_design", said.get("charge_full_design")), -1);
            int charge = (int) number(said.get("capacity"), -1);
            String status = said.getOrDefault("status", "");
            all.add(new Power(false, head.substring(8), charge, -1, -1, full > 0 && made > 0
                    ? (int) Math.min(100, Math.round(100 * full / made)) : -1, status.equals("Discharging"),
                    status.equals("Discharging") && charge >= 0 && charge <= 20));
            return;
        }
        if (said.containsKey("battery.charge") || said.containsKey("ups.status")) {
            String status = " " + said.getOrDefault("ups.status", "") + " ";
            all.add(new Power(true, said.getOrDefault("device.model", said.getOrDefault("ups.model",
                    head.substring(4))), (int) number(said.get("battery.charge"), -1),
                    (long) number(said.get("battery.runtime"), -1), (int) number(said.get("ups.load"), -1), -1,
                    status.contains(" OB "), status.contains(" LB ")));
        } else if (said.containsKey("status")) {
            String status = said.get("status");
            double minutes = number(said.get("timeleft"), -1);
            all.add(new Power(true, said.getOrDefault("model", "apc"), (int) number(said.get("bcharge"), -1),
                    minutes < 0 ? -1 : Math.round(minutes * 60), (int) number(said.get("loadpct"), -1), -1,
                    status.contains("ONBATT"), status.contains("LOWBATT")));
        }
    }

    // Disks

    /** The block devices: the physical disks, and which of them each other device stands on. */
    private static final class Blocks {
        final List<Disk> disks = new ArrayList<>();
        /** A device by its kernel name, its mapper name or where it is mounted → the disks behind it. */
        final Map<String, Set<String>> behind = new LinkedHashMap<>();
        final Set<String> encrypted = new java.util.HashSet<>();
        final Map<String, Long> sizes = new HashMap<>();
        /** A btrfs, by its identity → its devices. */
        final Map<String, List<String>> btrfs = new HashMap<>();
        final Map<String, String> labels = new HashMap<>();
        final Map<String, Set<String>> volumes = new LinkedHashMap<>();

        Set<String> of(String device) {
            String name = device.startsWith("/dev/mapper/") ? device.substring(12)
                    : device.startsWith("/dev/") ? device.substring(5) : device;
            return behind.getOrDefault(name, Set.of());
        }

        void stands(String name, String disk) {
            if (name != null && !name.isEmpty()) {
                behind.computeIfAbsent(name, key -> new LinkedHashSet<>()).add(disk);
            }
        }
    }

    private static Blocks blocks(List<String> lines, boolean guest) {
        Blocks blocks = new Blocks();
        try {
            for (JsonNode one : JSON.readTree(String.join("\n", lines.isEmpty() ? List.of("{}") : lines))
                    .path("blockdevices")) {
                String name = one.path("name").asText("");
                long size = one.path("size").asLong(0);
                if (!one.path("type").asText("").equals("disk") || NOT_A_DISK.matcher(name).matches() || size <= 0) {
                    continue;
                }
                List<String> formats = new ArrayList<>();
                walk(one, name, false, blocks, formats);
                String model = one.path("model").asText("").replace("null", "").replace('_', ' ').strip();
                String vendor = one.path("vendor").asText("").replace("null", "").strip();
                String bus = one.path("tran").asText("").replace("null", "").strip();
                String full = vendor.isEmpty() || vendor.equalsIgnoreCase("ATA") || vendor.startsWith("0x")
                        || model.toLowerCase(Locale.ROOT).startsWith(vendor.toLowerCase(Locale.ROOT))
                        ? model : (vendor + " " + model).strip();
                blocks.disks.add(new Disk(name, kind(name, bus, full, yes(one.path("rota")), yes(one.path("rm")),
                        guest), full, one.path("serial").asText("").replace("null", "").strip(),
                        name.startsWith("mmcblk") ? "mmc" : bus.isEmpty() && name.startsWith("nvme") ? "nvme" : bus,
                        size, List.copyOf(formats)));
            }
        } catch (java.io.IOException unread) {
            // No lsblk, or one too old for JSON: the disks stay unknown.
        }
        return blocks;
    }

    /** "1", true, "true": each version of lsblk has its own. */
    private static boolean yes(JsonNode node) {
        return node.asBoolean(false) || node.asText("").equals("1") || node.asInt(0) == 1;
    }

    private static Kind kind(String name, String bus, String model, boolean turns, boolean removable, boolean guest) {
        if (name.startsWith("vd") || name.startsWith("xvd") || VIRTUAL_DISK.matcher(model).matches()
                || guest && model.isEmpty()) {
            return Kind.VIRTUAL;
        }
        if (name.startsWith("mmcblk")) {
            return Kind.CARD;
        }
        if (name.startsWith("nvme") || bus.equals("nvme")) {
            return Kind.NVME;
        }
        if (bus.equals("usb")) {
            // A disk in a USB case is a disk; a stick is what one can pull out without thinking.
            return removable ? Kind.USB : turns ? Kind.HDD : Kind.SSD;
        }
        return turns ? Kind.HDD : Kind.SSD;
    }

    private static void walk(JsonNode node, String disk, boolean encrypted, Blocks blocks, List<String> formats) {
        String name = node.path("name").asText("");
        String kernel = node.path("kname").asText(name);
        String format = node.path("fstype").asText("").replace("null", "");
        String type = node.path("type").asText("");
        boolean locked = encrypted || type.equals("crypt");
        blocks.stands(name, disk);
        blocks.stands(kernel, disk);
        blocks.sizes.put(kernel, node.path("size").asLong(0));
        String at = node.path("mountpoint").asText("").replace("null", "");
        if (at.startsWith("/")) {
            blocks.stands("at:" + at, disk);
            if (locked) {
                blocks.encrypted.add("at:" + at);
            }
        }
        if (locked) {
            blocks.encrypted.add(name);
            blocks.encrypted.add(kernel);
        }
        String uuid = node.path("uuid").asText("").replace("null", "");
        if (format.equals("btrfs") && !uuid.isEmpty()) {
            List<String> all = blocks.btrfs.computeIfAbsent(uuid, key -> new ArrayList<>());
            if (!all.contains(kernel)) {
                all.add(kernel);
            }
            blocks.labels.putIfAbsent(uuid, node.path("label").asText("").replace("null", ""));
        }
        if (type.equals("lvm") && name.contains("-")) {
            blocks.volumes.computeIfAbsent(group(name), key -> new LinkedHashSet<>()).add(disk);
        }
        if (!format.isEmpty() && at.isEmpty() && !formats.contains(format)) {
            formats.add(format);
        }
        for (JsonNode child : node.path("children")) {
            walk(child, disk, locked, blocks, formats);
        }
    }

    /** The volume group of a mapper name: a single dash parts it from the volume, a double one is a dash. */
    static String group(String mapper) {
        Matcher parts = Pattern.compile("((?:[^-]|--)+)-(?:[^-]|--)+").matcher(mapper);
        return parts.matches() ? parts.group(1).replace("--", "-") : mapper;
    }

    private static void mounts(List<String> lines, Blocks blocks, List<Pool> pools, List<Mount> mounts) {
        for (String line : lines) {
            String[] cells = line.strip().split("\\s+", 7);
            if (cells.length < 7 || !cells[2].matches("\\d+") || cells[6].startsWith("/etc/")
                    || cells[6].startsWith("/var/lib/docker/") && !cells[1].equals("zfs")
                    || cells[1].startsWith("fuse")) {
                continue;
            }
            long total = Long.parseLong(cells[2]);
            if (total <= 0) {
                continue;
            }
            Pool pool = home(cells[0], cells[1], blocks, pools);
            Set<String> disks = pool != null ? new LinkedHashSet<>(pool.disks()) : !blocks.of(cells[0]).isEmpty()
                    ? blocks.of(cells[0]) : blocks.behind.getOrDefault("at:" + cells[6], Set.of());
            String device = cells[0].startsWith("/dev/mapper/") ? cells[0].substring(12)
                    : cells[0].startsWith("/dev/") ? cells[0].substring(5) : cells[0];
            mounts.add(new Mount(cells[6], device, cells[1], total, Long.parseLong(cells[3]),
                    Long.parseLong(cells[4]), List.copyOf(disks), pool == null ? "" : pool.name(),
                    blocks.encrypted.contains(device) || blocks.encrypted.contains("at:" + cells[6]), ""));
        }
        // Volumes on several disks are a pool of their own; on one disk they are only a way to cut it.
        blocks.volumes.forEach((group, disks) -> {
            if (disks.size() > 1 && pools.stream().noneMatch(one -> one.disks().containsAll(disks))) {
                pools.add(new Pool(group, PoolKind.LVM, "", State.UNKNOWN, List.copyOf(disks), disks.size(),
                        disks.size(), List.of(), "", -1, "", -1, "", 0, ""));
                mounts.replaceAll(one -> one.pool().isEmpty() && group.equals(group(one.device())) ? new Mount(
                        one.path(), one.device(), one.format(), one.total(), one.used(), one.free(),
                        List.copyOf(disks), group, one.encrypted(), "") : one);
            }
        });
    }

    /** The pool a mount comes from, or null when it stands on a disk directly. */
    private static Pool home(String device, String format, Blocks blocks, List<Pool> pools) {
        for (Pool pool : pools) {
            boolean here = switch (pool.kind()) {
                case ZFS -> format.equals("zfs") && (device.equals(pool.name())
                        || device.startsWith(pool.name() + "/"));
                case BTRFS -> format.equals("btrfs") && !blocks.of(device).isEmpty()
                        && pool.disks().containsAll(blocks.of(device));
                case MD -> !blocks.of(device).isEmpty() && blocks.of(device).equals(new LinkedHashSet<>(pool.disks()))
                        && !blocks.of("md:" + pool.name()).isEmpty()
                        || device.equals("/dev/" + pool.name());
                default -> false;
            };
            if (here) {
                return pool;
            }
        }
        return null;
    }

    /** Where each pool is mounted, once the mounts are known: its shortest folder. */
    private static List<Pool> homes(List<Pool> pools, List<Mount> mounts) {
        return pools.stream().map(one -> {
            String at = !one.mount().isEmpty() ? one.mount() : mounts.stream()
                    .filter(mount -> mount.pool().equals(one.name())).map(Mount::path)
                    .min(java.util.Comparator.comparingInt(String::length)).orElse("");
            return new Pool(one.name(), one.kind(), one.level(), one.state(), one.disks(), one.members(),
                    one.present(), one.missing(), one.doing(), one.done(), one.left(), one.errors(), one.checked(),
                    one.size(), at);
        }).toList();
    }

    // Pools

    private static final Pattern MD = Pattern.compile("(md\\S*) : (\\S+)(?: \\([^)]*\\))? (?:(\\S+) )?(.*)");
    private static final Pattern MEMBER = Pattern.compile("([A-Za-z0-9/!-]+)\\[(\\d+)](\\([A-Z]\\))*");
    private static final Pattern WORK = Pattern.compile(
            "(recovery|resync|reshape|check|repair)\\s*=\\s*([\\d.]+)%.*?(?:finish=(\\S+))?(?: speed=\\S+)?$");

    static List<Pool> md(List<String> lines, Blocks blocks) {
        List<Pool> all = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            Matcher head = MD.matcher(lines.get(i));
            if (!head.matches()) {
                continue;
            }
            String level = head.group(3) == null ? "" : head.group(3);
            Set<String> disks = new LinkedHashSet<>();
            List<String> lost = new ArrayList<>();
            int listed = 0;
            Matcher members = MEMBER.matcher(head.group(4));
            while (members.find()) {
                boolean failed = members.group().contains("(F)");
                boolean spare = members.group().contains("(S)");
                Set<String> behind = blocks == null ? Set.of() : blocks.of(members.group(1));
                disks.addAll(behind.isEmpty() ? Set.of(members.group(1)) : behind);
                if (failed) {
                    lost.add(members.group(1));
                } else if (!spare) {
                    listed++;
                }
            }
            int wanted = listed + lost.size();
            int present = listed;
            long size = 0;
            String doing = "";
            double done = -1;
            String left = "";
            for (int j = i + 1; j < lines.size() && lines.get(j).startsWith(" "); j++) {
                String line = lines.get(j).strip();
                Matcher count = Pattern.compile("\\[(\\d+)/(\\d+)]").matcher(line);
                if (count.find()) {
                    wanted = Integer.parseInt(count.group(1));
                    present = Integer.parseInt(count.group(2));
                }
                if (line.matches("\\d+ blocks.*")) {
                    size = Long.parseLong(line.split(" ")[0]) * 1024;
                }
                Matcher work = WORK.matcher(line);
                if (work.find()) {
                    doing = switch (work.group(1)) {
                        case "recovery", "reshape" -> "rebuild";
                        case "resync" -> "sync";
                        default -> "check";
                    };
                    done = Double.parseDouble(work.group(2));
                    left = work.group(3) == null ? "" : work.group(3);
                }
            }
            if (blocks != null) {
                disks.forEach(disk -> blocks.stands("md:" + head.group(1), disk));
            }
            State state = !head.group(2).equals("active") ? State.BROKEN : present < wanted ? State.DEGRADED
                    : State.WHOLE;
            all.add(new Pool(head.group(1), PoolKind.MD, level, state, List.copyOf(disks), wanted, present, lost,
                    doing, done, left, -1, "", size, ""));
        }
        return all;
    }

    private static final Pattern DEVICE = Pattern.compile("(\\s*)(\\S+)\\s+(ONLINE|DEGRADED|FAULTED|OFFLINE|UNAVAIL|"
            + "REMOVED|AVAIL|INUSE)(?:\\s+(\\S+)\\s+(\\S+)\\s+(\\S+))?.*");

    private static void zfs(List<String> list, List<String> status, Blocks blocks, List<Pool> pools) {
        Map<String, Long> sizes = new HashMap<>();
        for (String line : list) {
            String[] cells = line.strip().split("\\s+");
            if (cells.length >= 5) {
                sizes.put(cells[0], (long) number(cells[1], 0));
            }
        }
        String name = "";
        State state = State.UNKNOWN;
        Set<String> disks = new LinkedHashSet<>();
        Set<String> levels = new LinkedHashSet<>();
        List<String> lost = new ArrayList<>();
        int members = 0;
        int present = 0;
        long errors = 0;
        String scan = "";
        boolean scanning = false;
        boolean aside = false;
        String done = "";
        for (String line : status) {
            String text = line.strip();
            if (text.startsWith("pool:")) {
                zpool(name, state, disks, levels, lost, members, present, errors, scan, done, sizes, pools);
                name = text.substring(5).strip();
                state = State.UNKNOWN;
                disks = new LinkedHashSet<>();
                levels = new LinkedHashSet<>();
                lost = new ArrayList<>();
                members = 0;
                present = 0;
                errors = 0;
                scan = "";
                done = "";
                aside = false;
            } else if (text.startsWith("state:")) {
                state = switch (text.substring(6).strip()) {
                    case "ONLINE" -> State.WHOLE;
                    case "DEGRADED" -> State.DEGRADED;
                    default -> State.BROKEN;
                };
            } else if (text.startsWith("scan:")) {
                scan = text.substring(5).strip();
                scanning = true;
            } else if (text.startsWith("config:") || text.startsWith("errors:")) {
                scanning = false;
            } else if (scanning) {
                if (text.contains("% done")) {
                    done = text;
                }
            } else if (text.equals("logs") || text.equals("cache") || text.equals("spares") || text.equals("special")
                    || text.equals("dedup")) {
                // Helpers of the pool: its data does not stand on them, special and dedup excepted.
                aside = !text.equals("special") && !text.equals("dedup");
            } else {
                Matcher device = DEVICE.matcher(line);
                if (!device.matches() || device.group(2).equals("NAME") || device.group(2).equals(name)) {
                    continue;
                }
                String what = device.group(2);
                if (what.matches("(mirror|raidz\\d?|draid\\S*|spare|replacing)-\\d+")) {
                    String how = what.replaceAll("-\\d+$", "");
                    if (!aside && !how.equals("spare") && !how.equals("replacing")) {
                        levels.add(how);
                    }
                    continue;
                }
                Set<String> behind = blocks.of(what);
                disks.addAll(behind);
                if (aside) {
                    continue;
                }
                members++;
                if (device.group(3).equals("ONLINE") || device.group(3).equals("DEGRADED")) {
                    present++;
                } else {
                    lost.add(what.startsWith("/dev/") ? what.substring(5) : what);
                }
                for (int i = 4; i <= 6; i++) {
                    errors += device.group(i) == null ? 0 : count(device.group(i));
                }
            }
        }
        zpool(name, state, disks, levels, lost, members, present, errors, scan, done, sizes, pools);
    }

    /** ZFS shortens large counts: 1.2K. */
    private static long count(String text) {
        Matcher parts = Pattern.compile("([\\d.]+)([KMGT]?)").matcher(text);
        if (!parts.matches()) {
            return 0;
        }
        double unit = switch (parts.group(2)) {
            case "K" -> 1e3;
            case "M" -> 1e6;
            case "G" -> 1e9;
            case "T" -> 1e12;
            default -> 1;
        };
        return Math.round(Double.parseDouble(parts.group(1)) * unit);
    }

    private static void zpool(String name, State state, Set<String> disks, Set<String> levels, List<String> lost,
                              int members, int present, long errors, String scan, String done,
                              Map<String, Long> sizes, List<Pool> pools) {
        if (name.isEmpty()) {
            return;
        }
        boolean busy = scan.contains("in progress");
        Matcher how = Pattern.compile("([\\d.]+)% done(?:, (\\S+ ?\\S*) to go)?").matcher(done);
        boolean known = how.find();
        Matcher last = Pattern.compile("scrub repaired .* on (.*)").matcher(scan);
        pools.add(new Pool(name, PoolKind.ZFS, levels.isEmpty() ? members > 1 ? "stripe" : "" : String.join(" + ",
                levels), state, List.copyOf(disks), members, present, lost, !busy ? "" : scan.startsWith("resilver")
                ? "rebuild" : "check", busy && known ? Double.parseDouble(how.group(1)) : -1,
                busy && known && how.group(2) != null ? how.group(2) : "", errors, last.find() ? last.group(1) : "",
                sizes.getOrDefault(name, 0L), ""));
    }

    private static void btrfs(List<String> lines, Blocks blocks, List<Pool> pools) {
        Map<String, String> levels = new HashMap<>();
        Map<String, List<String>> members = new LinkedHashMap<>();
        Map<String, Long> errors = new HashMap<>();
        Map<String, List<String>> missing = new HashMap<>();
        for (String line : lines) {
            String[] cells = line.split("\\|", -1);
            if (cells[0].equals("fs") && cells.length >= 4) {
                members.put(cells[1], cells[2].isBlank() ? List.of() : List.of(cells[2].strip().split("\\s+")));
                levels.put(cells[1], java.util.Arrays.stream(cells[3].strip().split("\\s+"))
                        .filter(one -> one.matches("raid.*|single|dup")).findFirst().orElse(""));
            } else if (cells[0].equals("dev") && cells.length >= 5) {
                if (cells[3].equals("1")) {
                    missing.computeIfAbsent(cells[1], key -> new ArrayList<>()).add("#" + cells[2]);
                }
                Matcher counts = Pattern.compile("\\w+_errs (\\d+)").matcher(cells[4]);
                while (counts.find()) {
                    errors.merge(cells[1], Long.parseLong(counts.group(1)), Long::sum);
                }
            }
        }
        // One not mounted is still seen by lsblk, disk by disk.
        blocks.btrfs.forEach((uuid, devices) -> members.putIfAbsent(uuid, devices));
        members.forEach((uuid, devices) -> {
            List<String> lost = missing.getOrDefault(uuid, List.of());
            Set<String> disks = new LinkedHashSet<>();
            devices.forEach(one -> disks.addAll(blocks.of(one)));
            if (disks.size() < 2 && lost.isEmpty()) {
                return;
            }
            String label = blocks.labels.getOrDefault(uuid, "");
            pools.add(new Pool(label.isEmpty() ? "btrfs-" + uuid.substring(0, Math.min(4, uuid.length())) : label,
                    PoolKind.BTRFS, levels.getOrDefault(uuid, ""), !lost.isEmpty() ? State.DEGRADED
                    : levels.containsKey(uuid) ? State.WHOLE : State.UNKNOWN, List.copyOf(disks),
                    devices.size(), devices.size() - lost.size(), lost, "", -1, "",
                    errors.getOrDefault(uuid, -1L), "",
                    devices.stream().mapToLong(one -> blocks.sizes.getOrDefault(one, 0L)).sum(), ""));
        });
    }

    private static void merged(List<String> lines, List<Pool> pools, List<Mount> mounts) {
        for (String line : lines) {
            String[] cells = line.split("\\|", -1);
            if (cells.length < 3) {
                continue;
            }
            List<String> folders = List.of(cells[2].split(";"));
            Set<String> disks = new LinkedHashSet<>();
            for (String folder : folders) {
                Mount under = holding(folder, mounts);
                if (under != null) {
                    disks.addAll(under.disks());
                }
            }
            String[] sizes = cells[1].strip().split(" ");
            long total = sizes.length == 3 ? (long) number(sizes[0], 0) : 0;
            pools.add(new Pool(cells[0], PoolKind.MERGERFS, "", State.UNKNOWN, List.copyOf(disks), folders.size(),
                    folders.size(), List.of(), "", -1, "", -1, "", total, cells[0]));
            mounts.add(new Mount(cells[0], "mergerfs", "mergerfs", total, total == 0 ? 0 : (long) number(sizes[1], 0),
                    total == 0 ? 0 : (long) number(sizes[2], 0), List.copyOf(disks), cells[0], false, ""));
        }
    }

    private static void shares(List<String> lines, List<Mount> mounts) {
        for (String line : lines) {
            String[] cells = line.split("\\|", -1);
            if (cells.length == 3) {
                String at = cells[1].replace("\\040", " ");
                mounts.removeIf(one -> one.path().equals(at));
                mounts.add(new Mount(at, cells[0].replace("\\040", " "), cells[2], 0, 0, 0, List.of(), "", false,
                        cells[0].replace("\\040", " ")));
            }
        }
    }

    /** The mount a folder is in: the deepest one above it. */
    static Mount holding(String folder, Collection<Mount> mounts) {
        Mount best = null;
        for (Mount one : mounts) {
            boolean in = one.path().equals("/") ? folder.startsWith("/") : folder.equals(one.path())
                    || folder.startsWith(one.path() + "/");
            if (in && (best == null || one.path().length() > best.path().length())) {
                best = one;
            }
        }
        return best;
    }

    // What moves

    /** /proc/diskstats: sectors of 512 bytes whatever the disk, and milliseconds. */
    private static Map<String, Counter> counters(List<String> lines, List<Disk> disks) {
        Map<String, Counter> all = new HashMap<>();
        for (String line : lines) {
            String[] cells = line.strip().split("\\s+");
            if (cells.length >= 13 && (disks == null ? !NOT_A_DISK.matcher(cells[2]).matches()
                    : disks.stream().anyMatch(one -> one.name().equals(cells[2])))) {
                all.put(cells[2], new Counter((long) number(cells[5], 0) * 512, (long) number(cells[9], 0) * 512,
                        number(cells[12], 0) / 1000));
            }
        }
        return all;
    }

    private static double clock(List<String> lines) {
        return lines.isEmpty() ? 0 : number(lines.get(0).strip().split("\\s+")[0], 0);
    }

    /** The light reading: only the heat, the fans, the mains, the counters and the arrays are filled. */
    public static Hardware live(String output) {
        Map<String, List<String>> sections = Sections.split(output == null ? "" : output);
        if (!sections.containsKey("end")) {
            throw new IllegalArgumentException("not the answer of the light hardware script");
        }
        List<Sensor> sensors = new ArrayList<>();
        List<Fan> fans = new ArrayList<>();
        sensors(lines(sections, "sensors"), sensors, fans);
        return new Hardware(new Board("", "", Shape.TOWER), sensors, fans, Supply.UNKNOWN,
                powers(lines(sections, "power")), List.of(), md(lines(sections, "md"), null), List.of(),
                counters(lines(sections, "io"), null), clock(lines(sections, "clock")));
    }

    /** What {@link HardwareCommands#HEAT} answered. */
    public static List<Sensor> heat(List<String> lines) {
        List<Sensor> sensors = new ArrayList<>();
        sensors(lines, sensors, new ArrayList<>());
        return List.copyOf(sensors);
    }

    /** The arrays that miss a disk, by name, from what {@link HardwareCommands#ARRAYS} answered. */
    public static List<String> broken(List<String> lines) {
        List<String> names = new ArrayList<>();
        for (Pool one : md(lines, null)) {
            if (one.state() != State.WHOLE) {
                names.add(one.name());
            }
        }
        for (String line : lines) {
            String[] cells = line.strip().split("\\s+");
            if (cells.length == 3 && cells[0].equals("zfs") && !cells[2].equals("ONLINE")) {
                names.add(cells[1]);
            }
        }
        return List.copyOf(names);
    }

    // Who uses them

    /** Who writes on which mount. What a container is given is said by Docker; the rest by the files held open. */
    public static Uses uses(String output, List<Mount> mounts) {
        Map<String, List<String>> sections = Sections.split(output == null ? "" : output);
        Map<String, Use> all = new LinkedHashMap<>();
        List<String> home = lines(sections, "docker");
        boolean docker = !home.contains("!");
        if (docker && !home.isEmpty()) {
            Mount at = holding(home.get(0).strip(), mounts);
            if (at != null) {
                put(all, new Use(at.path(), Who.DOCKER, "docker", true, home.get(0).strip(), ""));
            }
        }
        // Two that would be called alike keep their whole names.
        Map<String, Integer> alike = new java.util.HashMap<>();
        lines(sections, "containers").forEach(line -> alike.merge(called(line), 1, Integer::sum));
        for (String line : lines(sections, "containers")) {
            int space = line.indexOf(' ');
            if (space < 2) {
                continue;
            }
            String name = alike.get(called(line)) == 1 ? called(line) : container(line)[0];
            try {
                for (JsonNode one : JSON.readTree(line.substring(space + 1))) {
                    String source = one.path("Source").asText("");
                    // A socket or a file of the system lent to a container is not where it keeps things.
                    if (!one.path("Type").asText("").equals("bind") || source.isEmpty()
                            || source.matches("/(var/run|run|dev|proc|sys|etc)(/.*)?")) {
                        continue;
                    }
                    Mount at = holding(source, mounts);
                    if (at != null) {
                        put(all, new Use(at.path(), Who.CONTAINER, name, one.path("RW").asBoolean(false), source,
                                one.path("Destination").asText("")));
                    }
                }
            } catch (java.io.IOException unread) {
                // One container that cannot be read leaves the others.
            }
        }
        for (String line : lines(sections, "files")) {
            String[] cells = line.split("\\|", 3);
            Mount at = cells.length == 3 ? mounts.stream().filter(one -> one.path().equals(cells[2])).findFirst()
                    .orElse(null) : null;
            Use use = at == null ? null : program(cells[0], cells[1], at.path());
            if (use != null) {
                put(all, use);
            }
        }
        List<Use> sorted = new ArrayList<>(all.values());
        sorted.sort(java.util.Comparator.comparing(Use::who).thenComparing(one -> !one.writes())
                .thenComparing(Use::name));
        return new Uses(sorted, lines(sections, "root").contains("0"), docker);
    }

    /** The name of the container a line speaks of, its project and its service, both empty without Compose. */
    private static String[] container(String line) {
        int end = line.indexOf(' ');
        String[] cells = end < 2 ? new String[]{line} : line.substring(line.startsWith("/") ? 1 : 0, end)
                .split("\\|", -1);
        return cells.length == 3 ? cells : new String[]{cells[0], "", ""};
    }

    private static String called(String line) {
        String[] cells = container(line);
        return com.kubo.model.docker.DockerContainer.shortName(cells[0], cells[1], cells[2]);
    }

    /** Several folders of one mount given to the same container are one line, which writes if any does. */
    private static void put(Map<String, Use> all, Use use) {
        all.merge(use.mount() + "\n" + use.who() + "\n" + use.name(), use, (old, now) -> now.writes() && !old.writes()
                ? now : old);
    }

    private static final Pattern GUEST = Pattern.compile(".*/(?:qemu\\.slice/(\\d+)\\.scope|"
            + "machine\\.slice/machine-qemu\\S*?-([^/]+)\\.scope|lxc(?:\\.payload)?[./](\\d+)).*");
    private static final Pattern UNIT = Pattern.compile(".*/([^/]+)\\.service(?:/.*)?");

    /** A program by the service that runs it. One inside a container is left out: Docker says what it was given. */
    private static Use program(String command, String cgroup, String mount) {
        String where = cgroup.contains(":") ? cgroup.substring(cgroup.lastIndexOf(':') + 1) : cgroup;
        if (where.contains("docker-") || where.contains("/docker/") || where.contains("libpod")
                || where.contains("kubepods")) {
            return null;
        }
        Matcher guest = GUEST.matcher(where);
        if (guest.matches()) {
            String id = guest.group(1) != null ? guest.group(1) : guest.group(3) != null ? guest.group(3)
                    : guest.group(2).replaceFirst("^(x2d)?\\d+(\\\\x2d|-)", "").replace("\\x2d", "-");
            return new Use(mount, Who.MACHINE, id, true, "", "");
        }
        Matcher unit = UNIT.matcher(where);
        if (unit.matches() && !unit.group(1).startsWith("user@")) {
            return new Use(mount, Who.SERVICE, unit.group(1).replace("\\x2d", "-"), true, "", "");
        }
        return command.isEmpty() ? null : new Use(mount, Who.PROGRAM, command, true, "", "");
    }

    private static double number(String text, double unknown) {
        if (text == null) {
            return unknown;
        }
        Matcher parts = Pattern.compile("\\s*(-?\\d+(?:\\.\\d+)?).*").matcher(text);
        return parts.matches() ? Double.parseDouble(parts.group(1)) : unknown;
    }
}
