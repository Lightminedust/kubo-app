package com.kubo.ui.hardware;

import com.kubo.command.CommandEntry;
import com.kubo.hardware.Hardware;
import com.kubo.hardware.Hardware.Board;
import com.kubo.hardware.Hardware.Disk;
import com.kubo.hardware.Hardware.Kind;
import com.kubo.hardware.Hardware.Mount;
import com.kubo.hardware.Hardware.Pace;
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
import com.kubo.hardware.Smart;
import com.kubo.hardware.Smart.Clue;
import com.kubo.hardware.Smart.Sign;
import com.kubo.hardware.Smart.Verdict;
import com.kubo.i18n.Words;
import com.kubo.ui.look.Scenery;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Scene;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;

import javax.imageio.ImageIO;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.function.Consumer;

/**
 * Renders the page of the machine for several kinds of machines, without a server. Run it with:
 * gradlew previewHardware
 */
public final class HardwarePreview {

    private static final long GB = 1024L * 1024 * 1024;
    private static final long TB = 1024 * GB;

    private HardwarePreview() {
    }

    public static void main(String[] args) throws Exception {
        Path output = Path.of(args.length > 0 ? args[0] : "build/previews");
        Files.createDirectories(output);
        if (System.getProperty("kubo.language", "fr").equals("fr")) {
            Words.use(Words.Language.FRENCH);
        }
        CountDownLatch done = new CountDownLatch(1);
        Platform.startup(() -> {
            try {
                Hardware home = home(State.WHOLE);
                Map<String, Pace> paces = Map.of("sda", new Pace(24_000_000, 1_200_000, 0.34),
                        "sdb", new Pace(24_000_000, 1_200_000, 0.31));
                render(output, "hardware", home, uses(true), health(Verdict.GOOD), paces, "", true, 1365, 767);
                render(output, "hardware-disk", home, uses(true), health(Verdict.WEAK), paces, "disk:sdb", true, 1365,
                        767);
                render(output, "hardware-raid", home(State.DEGRADED), uses(true), health(Verdict.FAILING), paces,
                        "pool:md0", true, 1365, 767);
                render(output, "hardware-folder", home, uses(true), health(Verdict.GOOD), paces, "folder:/srv/media",
                        true, 1100, 700);
                render(output, "hardware-mains-cut", home(State.WHOLE, new Power(true, "Ellipse ECO 650", 64, 1140, 14, -1,
                        true, false)), uses(true), health(Verdict.WEAK), paces, "", true, 1365, 767);
                render(output, "hardware-no-root", home, uses(false), null, Map.of(), "", false, 1365, 767);
                render(output, "hardware-no-smartctl", home, uses(true), new Smart.Report(false, Map.of(), Map.of()),
                        Map.of(), "disk:sda", true, 1040, 700);
                render(output, "hardware-silent", home, null, Smart.Report.unanswered(
                        com.kubo.i18n.Words.t("the server did not answer")), Map.of(), "", true, 1365, 767);
                render(output, "hardware-silent-folder", home, null, health(Verdict.GOOD), Map.of(), "folder:/srv/media",
                        true, 1365, 767);
                render(output, "hardware-pi", pi(), new Uses(List.of(new Use("/mnt/usb", Who.CONTAINER, "homeassistant",
                        true, "/mnt/usb/ha", "/config"), new Use("/", Who.DOCKER, "docker", true, "/var/lib/docker",
                        "")), true, true), health(Verdict.GOOD), Map.of(), "", true, 1365, 767);
                render(output, "hardware-nas", nas(), new Uses(List.of(new Use("/tank/films", Who.SERVICE, "smbd", true,
                        "", ""), new Use("/tank/films", Who.CONTAINER, "jellyfin", false, "/tank/films", "/films")),
                        true, true), nasHealth(), Map.of(), "", true, 1365, 767);
            } catch (Throwable e) {
                e.printStackTrace();
            } finally {
                done.countDown();
            }
        });
        done.await();
        Platform.exit();
    }

    private static Hardware home(State raid) {
        return home(raid, new Power(true, "Ellipse ECO 650", 100, 1820, 14, -1, false, false));
    }

    private static Hardware home(State raid, Power power) {
        List<Sensor> heat = List.of(new Sensor("coretemp", "Package id 0", Part.PROCESSOR, "", 52, 100),
                new Sensor("nvme", "Composite", Part.DISK, "nvme0n1", 41.8, 84.8),
                new Sensor("drivetemp", "", Part.DISK, "sda", 38, 70),
                new Sensor("drivetemp", "", Part.DISK, "sdb", 40, 70),
                new Sensor("acpitz", "", Part.BOARD, "", 28, 119));
        return new Hardware(new Board("Dell OptiPlex 3060", "", Shape.SMALL), heat,
                List.of(new Hardware.Fan("Processor Fan", 1180)), Supply.UNKNOWN,
                List.of(power),
                List.of(new Disk("nvme0n1", Kind.NVME, "SAMSUNG MZVLW256HEHP", "S340NX0K", "nvme", 238 * GB, List.of()),
                        new Disk("sda", Kind.HDD, "ST4000VN008-2DR166", "ZGY0A1B2", "sata", 3726 * GB, List.of()),
                        new Disk("sdb", Kind.HDD, "WDC WD40EFRX-68N32N0", "WD-WCC7K0", "sata", 3726 * GB, List.of()),
                        new Disk("sdc", Kind.HDD, "WD Elements 25A2", "57583", "usb", 1863 * GB, List.of("ext4"))),
                List.of(new Pool("md0", PoolKind.MD, "raid1", raid, List.of("sda", "sdb"), 2,
                        raid == State.WHOLE ? 2 : 1, raid == State.WHOLE ? List.of() : List.of("sdb1"), "", -1, "", -1,
                        "", 3726 * GB, "/srv/media")),
                List.of(new Mount("/", "ubuntu--vg-ubuntu--lv", "ext4", 232 * GB, 61 * GB, 160 * GB,
                                List.of("nvme0n1"), "", true, ""),
                        new Mount("/boot/efi", "nvme0n1p1", "vfat", GB, GB / 100, GB, List.of("nvme0n1"), "", false, ""),
                        new Mount("/srv/media", "md0", "ext4", 3666 * GB, 3190 * GB, 290 * GB, List.of("sda", "sdb"),
                                "md0", false, ""),
                        new Mount("/mnt/photos", "192.168.1.20:/export/photos", "nfs4", 0, 0, 0, List.of(), "", false,
                                "192.168.1.20:/export/photos")),
                Map.of(), 0);
    }

    private static Uses uses(boolean root) {
        List<Use> all = new ArrayList<>(List.of(
                new Use("/srv/media", Who.CONTAINER, "jellyfin", false, "/srv/media/films", "/films"),
                new Use("/srv/media", Who.CONTAINER, "qbittorrent", true, "/srv/media/downloads", "/downloads"),
                new Use("/", Who.CONTAINER, "vaultwarden", true, "/srv/docker/vaultwarden", "/data"),
                new Use("/", Who.DOCKER, "docker", true, "/var/lib/docker", ""),
                new Use("/mnt/photos", Who.CONTAINER, "immich", true, "/mnt/photos", "/upload")));
        if (root) {
            all.add(new Use("/srv/media", Who.SERVICE, "smbd", true, "", ""));
            for (String one : List.of("cron", "rsyslog", "systemd-journald", "fail2ban", "tailscaled")) {
                all.add(new Use("/", Who.SERVICE, one, true, "", ""));
            }
        }
        return new Uses(all, root, true);
    }

    private static Smart.Report health(Verdict second) {
        Smart.Test fine = new Smart.Test(true, true, "Completed without error", 30_900);
        Smart good = new Smart(Verdict.GOOD, List.of(), 38, 31_000, -1, 48 * TB, -1, fine, 1, 612, "sat");
        Smart weak = new Smart(second, second == Verdict.GOOD ? List.of() : second == Verdict.WEAK
                ? List.of(new Sign(Clue.UNREADABLE, 8), new Sign(Clue.REPLACED, 24))
                : List.of(new Sign(Clue.SAYS_SO, 1), new Sign(Clue.UNREADABLE, 312), new Sign(Clue.KERNEL, 41)), 40,
                44_200, -1, 61 * TB, second == Verdict.WEAK ? 40 : -1, fine, 2, 500, "sat");
        return new Smart.Report(true, Map.of("sda", good, "sdb", weak, "nvme0n1", new Smart(Verdict.GOOD, List.of(), 41,
                12_000, 7, 21 * TB, -1, null, 2, 30, ""), "sdc", new Smart(Verdict.ASLEEP, List.of(), -1, -1, -1, -1, -1,
                null, -1, -1, "sat"), "mmcblk0", new Smart(Verdict.SILENT, List.of(), -1, -1, -1, -1, -1, null, -1, -1,
                "")), Map.of());
    }

    private static Hardware pi() {
        return new Hardware(new Board("Raspberry Pi 4 Model B Rev 1.4", "", Shape.BOARD),
                List.of(new Sensor("cpu_thermal", "", Part.PROCESSOR, "", 73, 0)), List.of(),
                new Supply(true, false, true, false, true), List.of(),
                List.of(new Disk("mmcblk0", Kind.CARD, "", "0x1", "mmc", 29 * GB, List.of()),
                        new Disk("sda", Kind.SSD, "Samsung Portable SSD T5", "S46", "usb", 465 * GB, List.of())),
                List.of(), List.of(new Mount("/", "root", "ext4", 28 * GB, 26 * GB, 2 * GB, List.of("mmcblk0"), "",
                        false, ""), new Mount("/mnt/usb", "sda1", "ext4", 458 * GB, 120 * GB, 315 * GB, List.of("sda"),
                        "", false, "")), Map.of(), 0);
    }

    private static Hardware nas() {
        List<Disk> disks = new ArrayList<>();
        List<Sensor> heat = new ArrayList<>(List.of(new Sensor("k10temp", "Tctl", Part.PROCESSOR, "", 61, 0)));
        List<String> names = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            String name = "sd" + (char) ('b' + i);
            names.add(name);
            disks.add(new Disk(name, Kind.HDD, "TOSHIBA HDWG480", "X" + i, "sata", 7452 * GB, List.of()));
            heat.add(new Sensor("drivetemp", "", Part.DISK, name, i == 5 ? 58 : 42 + i % 3, 0));
        }
        disks.add(0, new Disk("sda", Kind.SSD, "KINGSTON SA400S37120G", "50026", "sata", 111 * GB, List.of()));
        List<Mount> mounts = new ArrayList<>(List.of(new Mount("/", "sda2", "ext4", 109 * GB, 20 * GB, 84 * GB,
                List.of("sda"), "", false, "")));
        for (String one : List.of("films", "music", "photos", "backup", "vm", "iso", "docs")) {
            mounts.add(new Mount("/tank/" + one, "tank/" + one, "zfs", 40_000 * GB, one.length() * 900 * GB,
                    18_000 * GB, names, "tank", false, ""));
        }
        return new Hardware(new Board("Supermicro X11SSH-F", "", Shape.RACK), heat, List.of(new Hardware.Fan("fan1", 900),
                new Hardware.Fan("fan2", 1240)), Supply.UNKNOWN, List.of(), disks, List.of(new Pool("tank", PoolKind.ZFS,
                "raidz2", State.DEGRADED, names, 8, 7, List.of(), "rebuild", 26, "01:52:10", 0, "", 58_000 * GB,
                "/tank")), mounts, Map.of(), 0);
    }

    private static Smart.Report nasHealth() {
        Map<String, Smart> all = new java.util.HashMap<>();
        for (int i = 0; i < 8; i++) {
            all.put("sd" + (char) ('b' + i), new Smart(Verdict.GOOD, List.of(), 42, 9000, -1, -1, -1, null, 2, 700,
                    "sat"));
        }
        return new Smart.Report(true, all, Map.of());
    }

    private static void render(Path output, String name, Hardware machine, Uses uses, Smart.Report health,
                               Map<String, Pace> paces, String focus, boolean root, int wide, int tall)
            throws java.io.IOException {
        com.kubo.privilege.RootSession session = new com.kubo.privilege.RootSession(root
                ? com.kubo.privilege.RootAccess.ROOT : com.kubo.privilege.RootAccess.SUDO_PASSWORD);
        HardwareWatch watch = new HardwareWatch(new com.kubo.hardware.HardwareService(new com.kubo.command.RemoteRunner(
                (command, input, timeout) -> null, new com.kubo.command.CommandService(), session,
                com.kubo.command.CommandService.Origin.HARDWARE)), () -> false, new com.kubo.command.Pace());
        HardwareView view = new HardwareView(watch, new HardwareView.Hands() {
            @Override
            public void openFolder(String path) {
            }

            @Override
            public void openContainers() {
            }

            @Override
            public void openMachines() {
            }

            @Override
            public void openService(String name) {
            }

            @Override
            public void askRoot() {
            }

            @Override
            public CommandEntry installSmart(Consumer<String> onLine) {
                return null;
            }

            @Override
            public void show(Region card) {
            }

            @Override
            public void hide() {
            }
        });
        StackPane root1 = new StackPane(view);
        root1.getStyleClass().add("scope-view");
        Scene scene = new Scene(Scenery.behind(root1), wide, tall - 100, Color.web("#08080d"));
        watch.showForPreview(machine, uses, health, paces);
        root1.getScene().getRoot().applyCss();
        root1.getScene().getRoot().layout();
        view.previewOn(focus, 2.3);
        root1.getScene().getRoot().applyCss();
        root1.getScene().getRoot().layout();
        WritableImage image = scene.snapshot(null);
        ImageIO.write(SwingFXUtils.fromFXImage(image, null), "png", output.resolve(name + ".png").toFile());
        System.out.println(name);
    }
}
