package com.kubo.here.mac;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.kubo.here.Kept;
import com.kubo.here.sh.Bytes;
import com.kubo.here.sh.Call;
import com.kubo.here.system.Blocks;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What this Mac is made of: its disks and its battery. */
final class Parts {

    private static final Pattern CHARGE = Pattern.compile("InternalBattery.*?\\s(\\d+)%;\\s*([^;]+);");
    private static final Pattern HELD = Pattern.compile("\"(\\w+)\" = (\\d+)");

    private final Mac mac;
    private final Kept<ArrayNode> disks = new Kept<>(Duration.ofSeconds(60), this::readDisks);
    private final Kept<Map<String, String>> battery = new Kept<>(Duration.ofSeconds(20), this::readBattery);

    Parts(Mac mac) {
        this.mac = mac;
    }

    // As files

    String file(String path) throws IOException, InterruptedException {
        String name = path.substring(path.lastIndexOf('/') + 1);
        if (path.startsWith("/sys/class/dmi/id/")) {
            String model = mac.machine("model");
            return switch (name) {
                case "sys_vendor" -> "Apple\n";
                case "product_name" -> model + "\n";
                // 9 is one that is carried, 3 one that stays where it is.
                case "chassis_type" -> model.isEmpty() ? null : battery.get().isEmpty() ? "3\n" : "9\n";
                default -> null;
            };
        }
        String said = path.startsWith("/sys/class/power_supply/BAT0/") ? battery.get().get(name) : null;
        return said == null ? null : said + "\n";
    }

    List<String> folder(String path) throws IOException, InterruptedException {
        return switch (path) {
            case "/sys" -> List.of("class");
            case "/sys/class" -> List.of("dmi", "power_supply");
            case "/sys/class/dmi" -> List.of("id");
            case "/sys/class/dmi/id" -> List.of("chassis_type", "product_name", "sys_vendor");
            case "/sys/class/power_supply" -> battery.get().isEmpty() ? List.of() : List.of("BAT0");
            case "/sys/class/power_supply/BAT0" -> battery.get().isEmpty() ? null : battery.get().keySet().stream().sorted().toList();
            default -> null;
        };
    }

    private Map<String, String> readBattery() throws IOException, InterruptedException {
        Matcher now = CHARGE.matcher(mac.say("pmset", "-g", "batt"));
        Map<String, String> all = new HashMap<>();
        if (!now.find()) {
            return all;
        }
        all.put("capacity", now.group(1));
        String state = now.group(2).strip();
        all.put("status", state.equals("discharging") ? "Discharging" : state.equals("charged") || now.group(1).equals("100") ? "Full"
                : state.equals("charging") || state.equals("finishing charge") ? "Charging" : "Not charging");
        Map<String, Long> held = new HashMap<>();
        Matcher one = HELD.matcher(mac.say("ioreg", "-rn", "AppleSmartBattery"));
        while (one.find()) {
            held.putIfAbsent(one.group(1), Mac.whole(one.group(2)));
        }
        // Those of Apple's own processors say a part of a hundred there, and what it really is beside.
        long most = held.getOrDefault("AppleRawMaxCapacity", held.getOrDefault("MaxCapacity", 0L));
        long made = held.getOrDefault("DesignCapacity", 0L);
        if (most > 100 && made > 100) {
            all.put("energy_full", Long.toString(most));
            all.put("energy_full_design", Long.toString(made));
        }
        return all;
    }

    // As lsblk

    private Map<String, Object> asked(String... words) throws IOException, InterruptedException {
        String said = mac.say(words);
        try {
            return said.isBlank() ? Map.of() : Plist.map(said.getBytes(StandardCharsets.UTF_8));
        } catch (IOException unread) {
            return Map.of();
        }
    }

    private ArrayNode readDisks() throws IOException, InterruptedException {
        ArrayNode all = Blocks.none();
        List<?> whole = Plist.list(asked("diskutil", "list", "-plist").get("AllDisksAndPartitions"));
        // The disks a Mac makes out of a part of a real one, by that part.
        Map<String, Map<String, Object>> made = new HashMap<>();
        for (Object one : whole) {
            for (Object store : Plist.list(Plist.map(one).get("APFSPhysicalStores"))) {
                made.put(Plist.word(Plist.map(store).get("DeviceIdentifier")), Plist.map(one));
            }
        }
        for (Object one : whole) {
            Map<String, Object> disk = Plist.map(one);
            String name = Plist.word(disk.get("DeviceIdentifier"));
            if (name.isEmpty() || made.containsValue(disk)) {
                continue;
            }
            Map<String, Object> says = asked("diskutil", "info", "-plist", name);
            String bus = Plist.word(says.get("BusProtocol"));
            if (Plist.word(says.get("VirtualOrPhysical")).equals("Virtual") || bus.equals("Disk Image")) {
                continue;
            }
            // Only what is told to be without a plate is.
            boolean turns = Boolean.FALSE.equals(says.get("SolidState"));
            ObjectNode node = all.addObject();
            node.put("name", name).put("kname", name).put("type", "disk").put("size", Plist.whole(disk.get("Size"))).put("rota", turns)
                    .put("rm", Plist.yes(says.get("RemovableMedia"))).put("tran", bus(bus)).putNull("vendor").put("model", Plist.word(says.get("MediaName")))
                    .putNull("serial").putNull("fstype").putNull("label").putNull("uuid").putNull("mountpoint");
            ArrayNode children = node.putArray("children");
            for (Object cut : Plist.list(disk.get("Partitions"))) {
                Map<String, Object> part = Plist.map(cut);
                String its = Plist.word(part.get("DeviceIdentifier"));
                ObjectNode child = part(children, part, Plist.word(part.get("Content")), turns);
                for (Object volume : Plist.list(made.getOrDefault(its, Map.of()).get("APFSVolumes"))) {
                    part(child.withArray("children"), Plist.map(volume), "apfs", turns);
                }
            }
        }
        return all;
    }

    private static ObjectNode part(ArrayNode into, Map<String, Object> part, String kind, boolean turns) {
        String name = Plist.word(part.get("DeviceIdentifier"));
        String at = Plist.word(part.get("MountPoint"));
        return into.addObject().put("name", name).put("kname", name).put("type", "part").put("size", Plist.whole(part.get("Size"))).put("rota", turns)
                .put("fstype", kind.isEmpty() ? null : kind.toLowerCase(Locale.ROOT)).put("label", Plist.word(part.get("VolumeName"))).put("mountpoint", at.isEmpty() ? null : at);
    }

    private static String bus(String said) {
        return switch (said) {
            case "USB" -> "usb";
            case "SATA" -> "sata";
            case "PCI-Express", "Apple Fabric" -> "nvme";
            default -> said.toLowerCase(Locale.ROOT);
        };
    }

    int lsblk(Call call) throws IOException, InterruptedException {
        return Blocks.tell(call, disks.get());
    }

    int timedatectl(Call call) throws IOException {
        String zone = Bytes.in(java.time.ZoneId.systemDefault().getId());
        call.line(call.args().contains("--value") ? zone : "Timezone=" + zone);
        return 0;
    }
}
