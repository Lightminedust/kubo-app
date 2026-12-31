package com.kubo.here.windows;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.kubo.here.Kept;
import com.kubo.here.sh.Bytes;
import com.kubo.here.sh.Call;
import com.kubo.here.system.Blocks;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** What this computer is made of: its disks, its heat and its battery, told in the files a Linux has them in. */
final class Parts {

    private record Disk(String number, String model, int kind, int bus, long size, String serial) {
    }

    private record Part(String disk, String number, String letter, long size) {
    }

    /**
     * What went through a disk since this computer is on.
     *
     * @param idle how long it had nothing to do, in ten-millionths of a second, as all its times
     * @param heat in degrees, or empty when it does not say
     */
    private record Drive(String number, long read, long written, long reading, long writing, long idle, long reads, long writes, long at,
                         String heat, String most, String much) {
    }

    private record Sensor(String chip, String label, String heat, String max, String crit, String disk) {
    }

    /** Something Windows takes seconds to say: what is known is told at once, and it is asked again meanwhile. */
    private final class Slow {
        private final String script;
        private final long every;
        private List<String> known = List.of();
        private long asked;
        private boolean asking;

        Slow(String script, Duration every) {
            this.script = script;
            this.every = every.toNanos();
        }

        synchronized List<String> get() {
            if (!asking && (asked == 0 || System.nanoTime() - asked > every)) {
                asking = true;
                Thread aside = new Thread(() -> {
                    List<String> said = null;
                    try {
                        said = windows.power().lines(script);
                    } catch (IOException notTold) {
                        // Not every computer says it.
                    } catch (InterruptedException stopped) {
                        Thread.currentThread().interrupt();
                    }
                    synchronized (Slow.this) {
                        known = said == null ? known : said;
                        asked = System.nanoTime();
                        asking = false;
                    }
                }, "kubo-here-" + script);
                aside.setDaemon(true);
                aside.start();
            }
            return known;
        }
    }

    private final Windows windows;
    private final Kept<List<String>> disks;
    private final Kept<Map<String, String>> board;
    private final Kept<List<Drive>> drives;
    private final Slow heat = new Slow("heat", Duration.ofSeconds(6));
    private final Slow battery = new Slow("battery", Duration.ofSeconds(20));
    private final Slow worn = new Slow("worn", Duration.ofHours(6));

    Parts(Windows windows) {
        this.windows = windows;
        this.disks = new Kept<>(Duration.ofSeconds(60), () -> windows.power().lines("disks"));
        this.board = new Kept<>(Duration.ofHours(12), () -> {
            Map<String, String> said = new HashMap<>();
            for (String line : windows.power().lines("board")) {
                int equal = line.indexOf('=');
                said.put(line.substring(0, equal), Bytes.in(line.substring(equal + 1).strip()));
            }
            return said;
        });
        this.drives = new Kept<>(Duration.ofMillis(900), this::readDrives);
    }

    private List<Drive> readDrives() throws IOException, InterruptedException {
        List<Drive> all = new ArrayList<>();
        for (String line : windows.power().lines("drives")) {
            String[] f = line.split("\t", -1);
            if (f.length >= 12) {
                all.add(new Drive(f[0], Windows.whole(f[1]), Windows.whole(f[2]), Windows.whole(f[3]), Windows.whole(f[4]), Windows.whole(f[5]),
                        Windows.whole(f[6]), Windows.whole(f[7]), Windows.whole(f[8]), f[9], f[10], f[11]));
            }
        }
        return all;
    }

    // As files

    String file(String path) throws IOException, InterruptedException {
        if (path.equals("/proc/diskstats")) {
            return counters();
        }
        String[] part = path.split("/");
        if (path.startsWith("/sys/class/dmi/id/") && part.length == 6) {
            String said = board.get().get(switch (part[5]) {
                case "sys_vendor" -> "SystemManufacturer";
                case "product_name" -> "SystemProductName";
                case "chassis_type" -> "EnclosureType";
                case "board_vendor" -> "BaseBoardManufacturer";
                case "board_name" -> "BaseBoardProduct";
                case "bios_vendor" -> "BIOSVendor";
                case "bios_version" -> "BIOSVersion";
                case "bios_date" -> "BIOSReleaseDate";
                default -> "";
            });
            return said == null ? null : said + "\n";
        }
        if (path.startsWith("/sys/class/hwmon/hwmon") && part.length >= 6) {
            List<Sensor> all = sensors();
            int number = (int) Windows.whole(part[4].substring(5));
            if (number >= all.size()) {
                return null;
            }
            Sensor one = all.get(number);
            String said = switch (path.substring(path.indexOf(part[5]))) {
                case "name" -> one.chip();
                case "temp1_input" -> one.heat();
                case "temp1_label" -> one.label();
                case "temp1_max" -> one.max();
                case "temp1_crit" -> one.crit();
                default -> !one.disk().isEmpty() && path.endsWith("/device/block/" + one.disk()) ? "" : null;
            };
            return said == null || said.isEmpty() && part.length == 6 ? null : said + "\n";
        }
        if (path.startsWith("/sys/class/power_supply/BAT0/") && part.length == 6) {
            return power(part[5]);
        }
        return null;
    }

    List<String> folder(String path) throws IOException, InterruptedException {
        switch (path) {
            case "/sys":
                return List.of("class");
            case "/sys/class":
                return List.of("dmi", "hwmon", "power_supply");
            case "/sys/class/dmi":
                return List.of("id");
            case "/sys/class/dmi/id":
                return List.of("bios_date", "bios_vendor", "bios_version", "board_name", "board_vendor", "chassis_type", "product_name", "sys_vendor");
            case "/sys/class/power_supply":
                return battery.get().isEmpty() ? List.of() : List.of("BAT0");
            case "/sys/class/power_supply/BAT0":
                return battery.get().isEmpty() ? null : List.of("capacity", "energy_full", "energy_full_design", "status");
            default:
        }
        if (!path.startsWith("/sys/class/hwmon")) {
            return null;
        }
        List<Sensor> all = sensors();
        if (path.equals("/sys/class/hwmon")) {
            List<String> names = new ArrayList<>();
            for (int i = 0; i < all.size(); i++) {
                names.add("hwmon" + i);
            }
            return names;
        }
        String[] part = path.split("/");
        int number = (int) Windows.whole(part[4].substring(5));
        if (number >= all.size()) {
            return null;
        }
        Sensor one = all.get(number);
        if (part.length == 5) {
            List<String> files = new ArrayList<>(List.of("name", "temp1_input"));
            if (!one.label().isEmpty()) {
                files.add("temp1_label");
            }
            if (!one.disk().isEmpty()) {
                files.add("device");
            }
            return files;
        }
        String rest = String.join("/", List.of(part).subList(5, part.length));
        return one.disk().isEmpty() ? null : rest.equals("device") ? List.of("block") : rest.equals("device/block") ? List.of(one.disk()) : null;
    }

    private List<Sensor> sensors() throws IOException, InterruptedException {
        List<Sensor> all = new ArrayList<>();
        for (String line : heat.get()) {
            String[] f = line.split("\t");
            // What nothing is plugged into stays at the freezing point.
            double celsius = f.length < 2 ? 0 : Windows.whole(f[1]) / 10.0 - 273.15;
            String name = f[0].substring(f[0].lastIndexOf('.') + 1);
            boolean processor = name.toUpperCase(Locale.ROOT).startsWith("CPU");
            if (celsius > 1 && celsius < 130 && processor) {
                all.add(new Sensor("cpu_zone", "CPU", Long.toString(Math.round(celsius * 1000)), "", "", ""));
            }
        }
        for (Drive drive : drives.get()) {
            if (!drive.heat().isEmpty()) {
                all.add(new Sensor("drivetemp", "", drive.heat() + "000", degrees(drive.much()), degrees(drive.most()), "disk" + drive.number()));
            }
        }
        return all;
    }

    private static String degrees(String said) {
        return Windows.whole(said) <= 0 ? "" : said + "000";
    }

    private String power(String what) {
        List<String> said = battery.get();
        String[] now = said.isEmpty() ? new String[0] : said.get(0).split("\t", -1);
        if (now.length < 3) {
            return null;
        }
        List<String> made = worn.get();
        String[] held = made.isEmpty() ? new String[0] : made.get(0).split("\t", -1);
        return switch (what) {
            case "capacity" -> Math.min(100, Windows.whole(now[1])) + "\n";
            // 1 is the only one that says it feeds the computer.
            case "status" -> (now[2].equals("1") || now[2].equals("4") || now[2].equals("5") ? "Discharging" : Windows.whole(now[1]) >= 99 ? "Full" : "Charging") + "\n";
            case "energy_full" -> held.length > 1 ? held[1] + "\n" : null;
            case "energy_full_design" -> held.length > 1 ? held[0] + "\n" : null;
            default -> null;
        };
    }

    private String counters() throws IOException, InterruptedException {
        StringBuilder all = new StringBuilder();
        long boot = (windows.boot() + 11_644_473_600_000L) * 10_000;
        for (Drive one : drives.get()) {
            if (one.at() == 0) {
                continue;
            }
            long busy = Math.max(0, one.at() - boot - one.idle()) / 10_000;
            all.append("   8       ").append(Windows.whole(one.number()) * 16).append(" disk").append(one.number()).append(' ').append(one.reads()).append(" 0 ")
                    .append(one.read() / 512).append(' ').append(one.reading() / 10_000).append(' ').append(one.writes()).append(" 0 ").append(one.written() / 512)
                    .append(' ').append(one.writing() / 10_000).append(" 0 ").append(busy).append(' ').append((one.reading() + one.writing()) / 10_000).append('\n');
        }
        return all.toString();
    }

    /** Whether something sets the clock of this computer. */
    boolean clocked() throws IOException, InterruptedException {
        return !board.get().getOrDefault("Clock", "").equalsIgnoreCase("NoSync");
    }

    // As lsblk

    private static String bus(int number) {
        return switch (number) {
            case 1, 10 -> "sas";
            case 3, 11 -> "sata";
            case 7 -> "usb";
            case 9 -> "iscsi";
            case 12, 13 -> "mmc";
            case 17 -> "nvme";
            default -> "";
        };
    }

    int lsblk(Call call) throws IOException, InterruptedException {
        List<Disk> whole = new ArrayList<>();
        Map<String, List<Part>> parts = new LinkedHashMap<>();
        for (String line : disks.get()) {
            String[] f = line.split("\t", -1);
            if (f[0].equals("disk") && f.length >= 8) {
                whole.add(new Disk(f[1], Bytes.in(f[2].strip()), (int) Windows.whole(f[3]), (int) Windows.whole(f[4]), Windows.whole(f[5]), Bytes.in(f[7].strip())));
            } else if (f[0].equals("part") && f.length >= 6) {
                parts.computeIfAbsent(f[1], none -> new ArrayList<>()).add(new Part(f[1], f[2], f[3], Windows.whole(f[4])));
            }
        }
        whole.sort(java.util.Comparator.comparingLong(one -> Windows.whole(one.number())));
        ArrayNode all = Blocks.none();
        for (Disk disk : whole) {
            ObjectNode one = all.addObject();
            String name = "disk" + disk.number();
            // Only what turns says so; a stick says nothing of itself.
            one.put("name", name).put("kname", name).put("type", "disk").put("size", disk.size()).put("rota", disk.kind() == 3)
                    .put("rm", bus(disk.bus()).equals("usb") && disk.kind() == 0).put("tran", bus(disk.bus())).putNull("vendor").put("model", Bytes.out(disk.model()))
                    .put("serial", Bytes.out(disk.serial())).putNull("fstype").putNull("label").putNull("uuid").putNull("mountpoint");
            ArrayNode children = one.putArray("children");
            for (Part part : parts.getOrDefault(disk.number(), List.of())) {
                String its = name + "p" + part.number();
                children.addObject().put("name", its).put("kname", its).put("type", "part").put("size", part.size()).put("rota", disk.kind() == 3)
                        .put("fstype", part.letter().isEmpty() ? null : format(part.letter())).put("mountpoint", part.letter().isEmpty() ? null : "/" + part.letter() + ":");
            }
        }
        return Blocks.tell(call, all);
    }

    private static String format(String letter) {
        try {
            return Files.getFileStore(Path.of(letter + ":\\")).type().toLowerCase(Locale.ROOT);
        } catch (IOException empty) {
            return null;
        }
    }

    int timedatectl(Call call) throws IOException, InterruptedException {
        String zone = java.time.ZoneId.systemDefault().getId();
        if (call.args().contains("--value")) {
            call.line(zone);
            return 0;
        }
        call.line("Timezone=" + zone);
        call.line("CanNTP=yes");
        call.line("NTP=" + (clocked() ? "yes" : "no"));
        return 0;
    }
}
