package com.kubo.machines;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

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
     * @param id     the Proxmox vmid, or the libvirt name
     * @param cpu    the share of its processors in use, 0 to 1, or -1 when not measured
     * @param memory bytes in use, -1 when not measured
     * @param uptime seconds, -1 when not known
     */
    public record Machine(String id, String name, Kind kind, State state, String node, double cpu, int cpus,
                         long memory, long maxMemory, long disk, long maxDisk, long uptime, boolean template) {
    }

    /** One physical machine the virtual ones run on. */
    public record Host(String name, boolean online, double cpu, int cpus, long memory, long maxMemory, long disk,
                       long maxDisk) {
    }

    public record Inventory(Platform platform, List<Host> hosts, List<Machine> machines) {
    }

    private static final ObjectMapper JSON = new ObjectMapper();

    /** The answer to pvesh get /cluster/resources. */
    public static Inventory parseProxmox(String output) {
        List<Host> hosts = new ArrayList<>();
        List<Machine> machines = new ArrayList<>();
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
                                item.path("template").asInt(0) == 1));
                    }
                }
            } catch (java.io.IOException unreadable) {
                // Shown as an empty inventory with the server's words.
            }
        }
        return new Inventory(Platform.PROXMOX, List.copyOf(hosts), List.copyOf(machines));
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

        List<Machine> machines = new ArrayList<>();
        String name = null;
        int state = 0;
        long current = -1;
        long maximum = 0;
        int vcpus = 0;
        long allocation = 0;
        long capacity = 0;
        for (String raw : (section(output, "stats") + "\nDomain: '\u0000'").split("\\R")) {
            String line = raw.strip();
            if (line.startsWith("Domain: '") && line.endsWith("'")) {
                if (name != null) {
                    machines.add(new Machine(name, name, Kind.VM, libvirtState(state), host, -1, vcpus,
                            state == 1 ? current : -1, maximum, allocation, capacity, -1, false));
                }
                name = line.substring(9, line.length() - 1);
                if (name.equals("\u0000")) {
                    break;
                }
                state = 0;
                current = -1;
                maximum = 0;
                vcpus = 0;
                allocation = 0;
                capacity = 0;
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
                case "balloon.current" -> current = value * 1024;
                case "balloon.maximum" -> maximum = value * 1024;
                case "vcpu.current", "vcpu.maximum" -> vcpus = Math.max(vcpus, (int) value);
                default -> {
                    if (key.matches("block\\.\\d+\\.allocation")) {
                        allocation += Math.max(0, value);
                    } else if (key.matches("block\\.\\d+\\.capacity")) {
                        capacity += Math.max(0, value);
                    }
                }
            }
        }
        return new Inventory(Platform.LIBVIRT, hosts, List.copyOf(machines));
    }

    /** The first line where the server says why it did not answer, or empty. */
    public static String problem(String output) {
        if (output == null) {
            return "";
        }
        for (String line : output.split("\\R")) {
            String text = line.strip();
            if (text.startsWith("error:") || text.startsWith("ipcc_send_rec") || text.contains("permission denied")
                    || text.contains("Permission denied") || text.startsWith("failed to connect")) {
                return text.replaceFirst("^error:\\s*", "");
            }
        }
        return "";
    }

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
