package com.kubo.machines;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.MissingNode;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The virtual machines a server runs, as Proxmox or libvirt describe them. Parsers keep what they can read and
 * never throw on what the server printed.
 */
public final class Vm {

    private Vm() {
    }

    /** What runs the machines. */
    public enum Platform {
        PROXMOX("proxmox"), LIBVIRT("kvm · libvirt");

        private final String word;

        Platform(String word) {
            this.word = word;
        }

        public String word() {
            return word;
        }
    }

    /** A full virtual machine, or a Proxmox container that shares the host's kernel. */
    public enum Kind { VM, CONTAINER }

    public enum State {
        RUNNING("running"), STOPPED("stopped"), PAUSED("paused"), OTHER("changing");

        private final String word;

        State(String word) {
            this.word = word;
        }

        public String word() {
            return word;
        }
    }

    /**
     * One machine.
     *
     * @param id     the Proxmox vmid, or the libvirt name; its uuid when the name is a number, which virsh would
     *               take for the running machine of that rank
     * @param cpu    the share of its processors in use, 0 to 1, or -1 when not measured
     * @param memory bytes in use, -1 when not measured
     * @param uptime seconds, -1 when not known
     * @param spent  processor time used since it started, in nanoseconds, -1 when that is not said: libvirt counts
     *               it and leaves the share to whoever asks twice
     */
    public record Machine(String id, String name, Kind kind, State state, String node, double cpu, int cpus,
                         long memory, long maxMemory, long disk, long maxDisk, long uptime, boolean template,
                         long spent) {

        /** What it is called, or its number when it has no name. */
        public String label() {
            return name.isEmpty() ? id : name;
        }

        /** Its processors have been this busy since the last reading. */
        public Machine busy(double share) {
            return new Machine(id, name, kind, state, node, share, cpus, memory, maxMemory, disk, maxDisk, uptime,
                    template, spent);
        }
    }

    /** A disk of the host, or one several hosts share, where machines are kept. */
    public record Storage(String name, String node, long used, long size) {
    }

    /** The state of a machine kept to come back to. */
    public record Snapshot(String name, Instant at) {
    }

    /** One disk of a machine, and the file or volume behind it. */
    public record Disk(String name, String source) {
    }

    /**
     * What is read of one machine when it is picked.
     *
     * @param starts it starts with the host; null when that was not said
     */
    public record Detail(Boolean starts, List<String> addresses, List<Snapshot> snapshots, List<Disk> disks) {
    }

    /** One physical machine the virtual ones run on. */
    public record Host(String name, boolean online, double cpu, int cpus, long memory, long maxMemory, long disk,
                       long maxDisk) {
    }

    public record Inventory(Platform platform, List<Host> hosts, List<Machine> machines, List<Storage> storages) {

        public List<Machine> on(Host host) {
            return machines.stream().filter(one -> one.node().equals(host.name())).toList();
        }
    }

    private static final ObjectMapper JSON = new ObjectMapper();

    /** The answer to pvesh get /cluster/resources. */
    public static Inventory parseProxmox(String output) {
        List<Host> hosts = new ArrayList<>();
        List<Machine> machines = new ArrayList<>();
        List<Storage> storages = new ArrayList<>();
        String text = output == null ? "" : output.strip();
        int start = text.indexOf('[');
        if (start >= 0) {
            try {
                for (JsonNode item : JSON.readTree(text.substring(start))) {
                    String type = item.path("type").asText("");
                    if (type.equals("node")) {
                        hosts.add(new Host(item.path("node").asText(""), item.path("status").asText("")
                                .equals("online"), item.path("cpu").asDouble(-1), item.path("maxcpu").asInt(0),
                                item.path("mem").asLong(-1), item.path("maxmem").asLong(0),
                                item.path("disk").asLong(-1), item.path("maxdisk").asLong(0)));
                    } else if (type.equals("qemu") || type.equals("lxc")) {
                        String status = item.path("status").asText("");
                        machines.add(new Machine(item.path("vmid").asText(""), item.path("name").asText(""),
                                type.equals("lxc") ? Kind.CONTAINER : Kind.VM, state(status),
                                item.path("node").asText(""), item.path("cpu").asDouble(-1),
                                item.path("maxcpu").asInt(0), item.path("mem").asLong(-1),
                                item.path("maxmem").asLong(0), item.path("disk").asLong(-1),
                                item.path("maxdisk").asLong(0), item.path("uptime").asLong(-1),
                                item.path("template").asInt(0) == 1, -1));
                    } else if (type.equals("storage") && item.path("maxdisk").asLong(0) > 0) {
                        storages.add(new Storage(item.path("storage").asText(""), item.path("node").asText(""),
                                item.path("disk").asLong(0), item.path("maxdisk").asLong(0)));
                    }
                }
            } catch (java.io.IOException unreadable) {
                // Shown as an empty inventory with the server's words.
            }
        }
        return new Inventory(Platform.PROXMOX, List.copyOf(hosts), List.copyOf(machines), List.copyOf(storages));
    }

    /** The answer to {@link VmCommands#libvirt()}. */
    public static Inventory parseLibvirt(String output) {
        String host = section(output, "host").strip();
        int cpus = 0;
        long memory = 0;
        for (String line : section(output, "node").split("\\R")) {
            if (line.startsWith("CPU(s):")) {
                cpus = (int) number(line.substring(7));
            } else if (line.startsWith("Memory size:")) {
                memory = number(line.substring(12).replace("KiB", "")) * 1024;
            }
        }
        long free = -1;
        long buffers = 0;
        long cached = 0;
        for (String line : section(output, "mem").split("\\R")) {
            String[] parts = line.split(":", 2);
            if (parts.length == 2) {
                long value = number(parts[1].replace("KiB", "")) * 1024;
                switch (parts[0].strip()) {
                    case "free" -> free = value;
                    case "buffers" -> buffers = value;
                    case "cached" -> cached = value;
                    default -> { }
                }
            }
        }
        long used = free < 0 ? -1 : Math.max(0, memory - free - buffers - cached);
        List<Host> hosts = List.of(new Host(host.isEmpty() ? "this server" : host, true, -1, cpus, used, memory,
                -1, 0));

        Map<String, String> uuids = new HashMap<>();
        for (String line : section(output, "names").split("\\R")) {
            String[] parts = line.strip().split("\\s+", 2);
            if (parts.length == 2) {
                uuids.put(parts[1], parts[0]);
            }
        }
        List<Machine> machines = new ArrayList<>();
        String name = null;
        int state = 0;
        long available = -1;
        long usable = -1;
        long maximum = 0;
        int vcpus = 0;
        int most = 0;
        String disc = "";
        long allocation = 0;
        long capacity = 0;
        long spent = -1;
        for (String raw : (section(output, "stats") + "\nDomain: '\u0000'").split("\\R")) {
            String line = raw.strip();
            if (line.startsWith("Domain: '") && line.endsWith("'")) {
                if (name != null) {
                    boolean runs = libvirtState(state) == State.RUNNING;
                    // What the balloon holds is what was given; only the guest says what it uses of it.
                    machines.add(new Machine(name.matches("\\d+") ? uuids.getOrDefault(name, name) : name, name,
                            Kind.VM, libvirtState(state), host, -1, vcpus > 0 ? vcpus : most,
                            runs && available > 0 && usable >= 0 ? Math.max(0, available - usable) : -1, maximum,
                            allocation, capacity, -1, false, runs ? spent : -1));
                }
                name = line.substring(9, line.length() - 1);
                if (name.equals("\u0000")) {
                    break;
                }
                state = 0;
                available = -1;
                usable = -1;
                maximum = 0;
                vcpus = 0;
                most = 0;
                disc = "";
                allocation = 0;
                capacity = 0;
                spent = -1;
                continue;
            }
            int equals = line.indexOf('=');
            if (equals < 0 || name == null) {
                continue;
            }
            String key = line.substring(0, equals);
            long value = number(line.substring(equals + 1));
            switch (key) {
                case "state.state" -> state = (int) value;
                case "balloon.available" -> available = value * 1024;
                case "balloon.usable" -> usable = value * 1024;
                case "balloon.maximum" -> maximum = value * 1024;
                case "cpu.time" -> spent = value;
                case "vcpu.current" -> vcpus = (int) value;
                case "vcpu.maximum" -> most = (int) value;
                default -> {
                    if (key.matches("block\\.\\d+\\.path") && line.toLowerCase(Locale.ROOT).endsWith(".iso")) {
                        disc = key.substring(0, key.length() - 4);
                    } else if (!disc.isEmpty() && key.startsWith(disc)) {
                        // An installation disc in its drive takes none of its disks.
                    } else if (key.matches("block\\.\\d+\\.allocation")) {
                        allocation += Math.max(0, value);
                    } else if (key.matches("block\\.\\d+\\.capacity")) {
                        capacity += Math.max(0, value);
                    }
                }
            }
        }
        return new Inventory(Platform.LIBVIRT, hosts, List.copyOf(machines), List.of());
    }

    private static final Pattern SNAPSHOT = Pattern.compile(
            "^\\s*(.+?)\\s+(\\d{4}-\\d\\d-\\d\\d \\d\\d:\\d\\d:\\d\\d [+-]\\d{4})\\s+\\S.*$");
    private static final Pattern ADDRESS = Pattern.compile("\\b(ipv4|ipv6)\\s+(\\S+?)/\\d+");
    private static final DateTimeFormatter VIRSH_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss Z", Locale.ROOT);

    /** The answer to {@link VmCommands#libvirtDetail(String)}. */
    public static Detail parseLibvirtDetail(String output) {
        Boolean starts = null;
        for (String line : section(output, "info").split("\\R")) {
            if (line.startsWith("Autostart:")) {
                starts = line.substring(10).strip().equals("enable");
            }
        }
        List<String> addresses = new ArrayList<>();
        Matcher found = ADDRESS.matcher(section(output, "addresses"));
        while (found.find()) {
            address(addresses, found.group(2));
        }
        List<Snapshot> snapshots = new ArrayList<>();
        for (String line : section(output, "snapshots").split("\\R")) {
            Matcher read = SNAPSHOT.matcher(line);
            if (read.matches()) {
                Instant at = null;
                try {
                    at = OffsetDateTime.parse(read.group(2), VIRSH_TIME).toInstant();
                } catch (DateTimeParseException undated) {
                    // Its name is enough to go back to it.
                }
                snapshots.add(new Snapshot(read.group(1), at));
            }
        }
        List<Disk> disks = new ArrayList<>();
        for (String line : section(output, "disks").split("\\R")) {
            String[] parts = line.strip().split("\\s+", 2);
            if (parts.length == 2 && !parts[0].equals("Target") && !parts[0].startsWith("---")
                    && !line.startsWith("error")) {
                disks.add(new Disk(parts[0], parts[1].equals("-") ? "" : parts[1]));
            }
        }
        return new Detail(starts, List.copyOf(addresses), newest(snapshots), List.copyOf(disks));
    }

    /** The answer to {@link VmCommands#proxmoxDetail}. */
    public static Detail parseProxmoxDetail(String output) {
        JsonNode config = json(section(output, "config"));
        List<Disk> disks = new ArrayList<>();
        config.fields().forEachRemaining(field -> {
            if (field.getKey().matches("(scsi|virtio|sata|ide|mp)\\d+|rootfs")
                    && !field.getValue().asText("").contains("media=cdrom")) {
                disks.add(new Disk(field.getKey(), field.getValue().asText("")));
            }
        });
        List<Snapshot> snapshots = new ArrayList<>();
        for (JsonNode one : json(section(output, "snapshots"))) {
            if (!one.path("name").asText("").equals("current")) {
                snapshots.add(new Snapshot(one.path("name").asText(""), one.has("snaptime")
                        ? Instant.ofEpochSecond(one.path("snaptime").asLong()) : null));
            }
        }
        List<String> addresses = new ArrayList<>();
        JsonNode interfaces = json(section(output, "addresses"));
        for (JsonNode one : interfaces.has("result") ? interfaces.path("result") : interfaces) {
            for (JsonNode address : one.path("ip-addresses")) {
                address(addresses, address.path("ip-address").asText(""));
            }
            // A container says them on the interface itself.
            address(addresses, one.path("inet").asText("").replaceFirst("/.*$", ""));
            address(addresses, one.path("inet6").asText("").replaceFirst("/.*$", ""));
        }
        return new Detail(config.isMissingNode() ? null : config.path("onboot").asInt(0) == 1,
                List.copyOf(addresses), newest(snapshots), List.copyOf(disks));
    }

    /** Its own loopback and the addresses only its neighbours see are nothing to connect to. */
    private static void address(List<String> into, String address) {
        if (!address.isBlank() && !address.startsWith("127.") && !address.equals("::1")
                && !address.toLowerCase(Locale.ROOT).startsWith("fe80") && !into.contains(address)) {
            into.add(address);
        }
    }

    private static List<Snapshot> newest(List<Snapshot> snapshots) {
        return snapshots.stream().sorted(Comparator.comparing(Snapshot::at,
                Comparator.nullsFirst(Comparator.naturalOrder())).reversed()).toList();
    }

    private static JsonNode json(String text) {
        int object = text.indexOf('{');
        int list = text.indexOf('[');
        int start = object < 0 ? list : list < 0 ? object : Math.min(object, list);
        if (start < 0) {
            return MissingNode.getInstance();
        }
        try {
            return JSON.readTree(text.substring(start));
        } catch (java.io.IOException unreadable) {
            return MissingNode.getInstance();
        }
    }

    /** The first line where the server says why it did not answer, or empty. */
    public static String problem(String output) {
        if (output == null) {
            return "";
        }
        String said = "";
        for (String line : output.split("\\R")) {
            String text = line.strip();
            if (!said.isEmpty()) {
                // virsh says first what failed, then why.
                return text.startsWith("error:") ? text.replaceFirst("^error:\\s*", "") : said;
            }
            if (text.startsWith("error:") || text.startsWith("ipcc_send_rec") || text.contains("permission denied")
                    || text.contains("Permission denied") || text.startsWith("failed to connect")) {
                said = text.replaceFirst("^error:\\s*", "");
            }
        }
        return said;
    }

    /** True when what the server said is that this account may not ask, rather than that nothing answers. */
    public static boolean refused(String output) {
        return output != null && REFUSED.matcher(output).find();
    }

    private static final Pattern REFUSED = Pattern.compile("authentication (unavailable|failed)|polkit|access denied|"
            + "permission denied|system bus connection", Pattern.CASE_INSENSITIVE);

    private static State state(String status) {
        return switch (status.toLowerCase(Locale.ROOT)) {
            case "running" -> State.RUNNING;
            case "stopped" -> State.STOPPED;
            case "paused", "suspended" -> State.PAUSED;
            default -> State.OTHER;
        };
    }

    /** virDomainState: 1 running, 2 blocked, 3 paused, 4 shutting down, 5 shut off, 6 crashed, 7 suspended. */
    private static State libvirtState(int code) {
        return switch (code) {
            case 1, 2 -> State.RUNNING;
            case 3, 7 -> State.PAUSED;
            case 5, 6 -> State.STOPPED;
            default -> State.OTHER;
        };
    }

    private static long number(String text) {
        try {
            return Long.parseLong(text.strip());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static String section(String output, String name) {
        return com.kubo.network.LinkCommands.section(output, name);
    }
}
