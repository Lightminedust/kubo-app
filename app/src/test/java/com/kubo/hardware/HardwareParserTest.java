package com.kubo.hardware;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.hardware.Hardware.Kind;
import com.kubo.hardware.Hardware.Level;
import com.kubo.hardware.Hardware.Part;
import com.kubo.hardware.Hardware.PoolKind;
import com.kubo.hardware.Hardware.Shape;
import com.kubo.hardware.Hardware.State;
import com.kubo.hardware.Hardware.Who;
import org.junit.jupiter.api.Test;

import java.util.List;

public class HardwareParserTest {

    /** A home server: a small NVMe disk for the system, two disks in a RAID 1, one alone in a USB case. */
    public static final String HOME = """
            @@board
            sys_vendor|Dell Inc.
            product_name|OptiPlex 3060
            chassis_type|35
            virt|none
            @@sensors
            coretemp||temp1|Package id 0|52000|82000|100000
            coretemp||temp2|Core 0|50000|82000|100000
            nvme|nvme0n1|temp1|Composite|41850|81850|84850
            drivetemp|sda|temp1||38000|60000|70000
            drivetemp|sdb|temp1||57000||
            acpitz||temp1||27800||119000
            nct6775||temp3|AUXTIN0|-128000||
            dell_smm||fan1|Processor Fan|1180||
            dell_smm||fan2||0||
            zone:x86_pkg_temp||temp1||52000||
            zone:acpitz||temp1||27800||
            @@supply
            @@power
            ups|eaton
            battery.charge: 100
            battery.runtime: 1820
            device.model: Ellipse ECO 650
            ups.load: 14
            ups.status: OL
            @@blocks
            {"blockdevices": [
              {"name":"loop0","kname":"loop0","type":"loop","size":4096,"rota":false,"rm":false,"tran":null,"vendor":null,"model":null,"serial":null,"fstype":"squashfs","label":null,"uuid":null,"mountpoint":"/snap/core"},
              {"name":"sda","kname":"sda","type":"disk","size":4000787030016,"rota":true,"rm":false,"tran":"sata","vendor":"ATA     ","model":"ST4000VN008-2DR166","serial":"ZGY00001","fstype":null,"label":null,"uuid":null,"mountpoint":null,
                "children":[{"name":"sda1","kname":"sda1","type":"part","size":4000785981440,"rota":true,"rm":false,"tran":null,"vendor":null,"model":null,"serial":null,"fstype":"linux_raid_member","label":"nas:0","uuid":"aa","mountpoint":null,
                  "children":[{"name":"md0","kname":"md0","type":"raid1","size":4000650887168,"rota":true,"rm":false,"tran":null,"vendor":null,"model":null,"serial":null,"fstype":"ext4","label":null,"uuid":"bb","mountpoint":"/srv/media"}]}]},
              {"name":"sdb","kname":"sdb","type":"disk","size":4000787030016,"rota":true,"rm":false,"tran":"sata","vendor":"ATA     ","model":"WDC_WD40EFRX-68N32N0","serial":"WD-0001","fstype":null,"label":null,"uuid":null,"mountpoint":null,
                "children":[{"name":"sdb1","kname":"sdb1","type":"part","size":4000785981440,"rota":true,"rm":false,"tran":null,"vendor":null,"model":null,"serial":null,"fstype":"linux_raid_member","label":"nas:0","uuid":"aa","mountpoint":null,
                  "children":[{"name":"md0","kname":"md0","type":"raid1","size":4000650887168,"rota":true,"rm":false,"tran":null,"vendor":null,"model":null,"serial":null,"fstype":"ext4","label":null,"uuid":"bb","mountpoint":"/srv/media"}]}]},
              {"name":"sdc","kname":"sdc","type":"disk","size":2000398934016,"rota":true,"rm":false,"tran":"usb","vendor":"WD      ","model":"Elements 25A2","serial":"57","fstype":null,"label":null,"uuid":null,"mountpoint":null,
                "children":[{"name":"sdc1","kname":"sdc1","type":"part","size":2000398934000,"rota":true,"rm":false,"tran":null,"vendor":null,"model":null,"serial":null,"fstype":"ext4","label":"backup","uuid":"cc","mountpoint":null}]},
              {"name":"nvme0n1","kname":"nvme0n1","type":"disk","size":256060514304,"rota":false,"rm":false,"tran":"nvme","vendor":null,"model":"SAMSUNG MZVLW256HEHP-000H1","serial":"S340","fstype":null,"label":null,"uuid":null,"mountpoint":null,
                "children":[{"name":"nvme0n1p1","kname":"nvme0n1p1","type":"part","size":536870912,"rota":false,"rm":false,"tran":"nvme","vendor":null,"model":null,"serial":null,"fstype":"vfat","label":null,"uuid":"dd","mountpoint":"/boot/efi"},
                  {"name":"nvme0n1p3","kname":"nvme0n1p3","type":"part","size":254000000000,"rota":false,"rm":false,"tran":"nvme","vendor":null,"model":null,"serial":null,"fstype":"crypto_LUKS","label":null,"uuid":"ee","mountpoint":null,
                    "children":[{"name":"dm_crypt-0","kname":"dm-0","type":"crypt","size":253000000000,"rota":false,"rm":false,"tran":null,"vendor":null,"model":null,"serial":null,"fstype":"LVM2_member","label":null,"uuid":"ff","mountpoint":null,
                      "children":[{"name":"ubuntu--vg-ubuntu--lv","kname":"dm-1","type":"lvm","size":253000000000,"rota":false,"rm":false,"tran":null,"vendor":null,"model":null,"serial":null,"fstype":"ext4","label":null,"uuid":"gg","mountpoint":"/"}]}]}]}
            ]}
            @@usage
            Filesystem                        Type 1-blocks Used Available Capacity Mounted on
            /dev/mapper/ubuntu--vg-ubuntu--lv ext4 248000000000 62000000000 173000000000 27% /
            /dev/nvme0n1p1 vfat 535805952 6000000 529805952 2% /boot/efi
            /dev/md0 ext4 3936000000000 3400000000000 336000000000 91% /srv/media
            @@md
            Personalities : [raid1]
            md0 : active raid1 sdb1[2] sda1[0]
                  3906885632 blocks super 1.2 [2/1] [U_]
                  [==>..................]  recovery = 12.6% (492267/3906885632) finish=312.4min speed=182000K/sec
                  bitmap: 3/30 pages [12KB], 65536KB chunk

            unused devices: <none>
            @@zfs
            @@zpool
            @@btrfs
            @@merged
            @@shares
            192.168.1.20:/export/photos|/mnt/photos|nfs4
            @@clock
            1000.50 3000.00
            @@io
             259 0 nvme0n1 1000 0 20000 100 500 0 40000 200 0 500 300 0 0 0 0 0 0
               8 0 sda 1000 0 20000 100 500 0 40000 200 0 4000 300 0 0 0 0 0 0
               8 1 sda1 1000 0 20000 100 500 0 40000 200 0 500 300 0 0 0 0 0 0
            @@end
            """;

    @Test
    void readsAHomeServerFromItsDisksToItsFolders() {
        Hardware read = HardwareParser.parse(HOME);

        assertEquals("Dell Inc. OptiPlex 3060", read.board().name());
        assertEquals(Shape.SMALL, read.board().shape());
        assertTrue(read.board().real());
        assertTrue(read.worthShowing());

        assertEquals(List.of("sda", "sdb", "sdc", "nvme0n1"), read.disks().stream().map(Hardware.Disk::name).toList());
        assertEquals(Kind.HDD, read.disk("sda").kind());
        assertEquals("ST4000VN008-2DR166", read.disk("sda").model());
        assertEquals("WDC WD40EFRX-68N32N0", read.disk("sdb").model());
        assertEquals("WD Elements 25A2", read.disk("sdc").model());
        assertEquals("usb", read.disk("sdc").bus());
        assertEquals(Kind.HDD, read.disk("sdc").kind());
        assertEquals(List.of("ext4"), read.disk("sdc").formats());
        assertTrue(read.idle(read.disk("sdc")));
        assertFalse(read.idle(read.disk("sda")));

        assertEquals(List.of("/", "/boot/efi", "/mnt/photos", "/srv/media"),
                read.mounts().stream().map(Hardware.Mount::path).toList());
        Hardware.Mount root = read.mount("/");
        assertEquals(List.of("nvme0n1"), root.disks());
        assertTrue(root.encrypted());
        assertEquals("", root.pool());
        assertFalse(read.mount("/boot/efi").encrypted());
        assertEquals("192.168.1.20:/export/photos", read.mount("/mnt/photos").remote());
        assertEquals(-1, read.mount("/mnt/photos").share());

        Hardware.Pool raid = read.pool("md0");
        assertEquals(PoolKind.MD, raid.kind());
        assertEquals("raid1", raid.level());
        assertEquals(State.DEGRADED, raid.state());
        assertEquals("rebuild", raid.doing());
        assertEquals(12.6, raid.done());
        assertEquals("312.4min", raid.left());
        assertEquals(List.of("sdb", "sda"), raid.disks());
        assertEquals("/srv/media", raid.mount());
        assertEquals("md0", read.mount("/srv/media").pool());
        assertTrue(raid.spared());
    }

    @Test
    void placesEachHeatAndDropsWhatNoSensorCanRead() {
        Hardware read = HardwareParser.parse(HOME);

        assertEquals(41.85, read.heat("nvme0n1").celsius());
        assertEquals(84.85, read.heat("nvme0n1").limit());
        assertEquals(Level.GOOD, read.heat("sda").level());
        // No limit of its own: 57 is hot for a disk that turns.
        assertEquals(Level.HOT, read.heat("sdb").level());
        assertEquals("sdb", read.hottest().disk());
        assertNull(read.heat("sdc"));
        assertTrue(read.sensors().stream().noneMatch(one -> one.celsius() < 0));
        // The processor is read by its own chip: the zone that says it again is left out.
        assertEquals(2, read.sensors().stream().filter(one -> one.part() == Part.PROCESSOR).count());
        assertEquals(List.of(new Hardware.Fan("Processor Fan", 1180)), read.fans());

        Hardware.Power ups = read.powers().get(0);
        assertTrue(ups.ups());
        assertEquals("Ellipse ECO 650", ups.name());
        assertEquals(100, ups.charge());
        assertEquals(1820, ups.seconds());
        assertFalse(ups.onBattery());
    }

    @Test
    void measuresWhatADiskCarriesBetweenTwoReadings() {
        Hardware first = HardwareParser.parse(HOME);
        Hardware live = HardwareParser.live("""
                @@sensors
                coretemp||temp1|Package id 0|96000|82000|100000
                @@power
                ups|eaton
                battery.charge: 97
                battery.runtime: 1700
                device.model: Ellipse ECO 650
                ups.load: 14
                ups.status: OB DISCHRG
                @@clock
                1004.50 3000.00
                @@io
                   8 0 sda 1000 0 28192 100 500 0 48192 200 0 6000 300 0 0 0 0 0 0
                @@md
                md0 : active raid1 sdb1[2] sda1[0]
                      3906885632 blocks super 1.2 [2/2] [UU]
                @@end
                """);
        Hardware now = first.with(live);

        Hardware.Pace pace = now.since(first).get("sda");
        assertEquals(8192 * 512 / 4.0, pace.read());
        assertEquals(8192 * 512 / 4.0, pace.written());
        assertEquals(0.5, pace.busy());
        assertTrue(pace.moving());
        assertFalse(now.since(first).containsKey("nvme0n1"));
        // The disks were not asked for their heat, so they can sleep: the last one read stays.
        assertEquals(57, now.heat("sdb").celsius());
        assertEquals(Part.PROCESSOR, now.hottest().part());
        assertEquals(Level.HOT, now.hottest().level());
        assertEquals(State.WHOLE, now.pool("md0").state());
        assertEquals("", now.pool("md0").doing());
        assertEquals(List.of("sdb", "sda"), now.pool("md0").disks());
        assertEquals("/srv/media", now.pool("md0").mount());
        // The mains went between the two.
        assertFalse(first.powers().get(0).onBattery());
        assertEquals(new Hardware.Power(true, "Ellipse ECO 650", 97, 1700, 14, -1, true, false), now.powers().get(0));
        assertEquals(now.powers(), now.with(HardwareParser.live("@@sensors\n@@power\n@@clock\n1009.5 1\n@@end\n"))
                .powers(), "a UPS that does not answer once is the last one known");
    }

    @Test
    void readsARaidThatLostADisk() {
        List<Hardware.Pool> pools = HardwareParser.md(List.of("Personalities : [raid6] [raid5] [raid4]",
                "md127 : active (auto-read-only) raid5 sdd1[3](F) sdc1[1] sdb1[0] sde1[4](S)",
                "      7813771264 blocks super 1.2 level 5, 512k chunk, algorithm 2 [3/2] [UU_]",
                "md1 : inactive sdf1[0](S)",
                "      976630464 blocks super 1.2"), null);

        assertEquals(State.DEGRADED, pools.get(0).state());
        assertEquals("raid5", pools.get(0).level());
        assertEquals(List.of("sdd1"), pools.get(0).missing());
        assertEquals(3, pools.get(0).members());
        assertEquals(2, pools.get(0).present());
        assertEquals(State.BROKEN, pools.get(1).state());
    }

    private static final String POOLS = """
            @@board
            virt|none
            @@blocks
            {"blockdevices":[
             {"name":"sda","kname":"sda","type":"disk","size":8001563222016,"rota":true,"tran":"sata","model":"ST8000","serial":"1","children":[{"name":"sda1","kname":"sda1","type":"part","size":8001552,"fstype":"zfs_member","uuid":"9"}]},
             {"name":"sdb","kname":"sdb","type":"disk","size":8001563222016,"rota":true,"tran":"sata","model":"ST8000","serial":"2","children":[{"name":"sdb1","kname":"sdb1","type":"part","size":8001552,"fstype":"zfs_member","uuid":"9"}]},
             {"name":"sdc","kname":"sdc","type":"disk","size":1000,"rota":"0","tran":"sata","model":"CT1000","serial":"3","fstype":"btrfs","label":"pond","uuid":"11111111-2222"},
             {"name":"sdd","kname":"sdd","type":"disk","size":1000,"rota":"0","tran":"sata","model":"CT1000","serial":"4","fstype":"btrfs","label":"pond","uuid":"11111111-2222","mountpoint":"/srv/pond"},
             {"name":"sde","kname":"sde","type":"disk","size":2000,"rota":"1","tran":"sata","model":"WDC","serial":"5","fstype":"ext4","mountpoint":"/mnt/disk1"},
             {"name":"sdf","kname":"sdf","type":"disk","size":2000,"rota":"1","tran":"sata","model":"WDC","serial":"6","fstype":"ext4","mountpoint":"/mnt/disk2"}
            ]}
            @@usage
            tank      zfs   100 40 60 40% /tank
            tank/media zfs  90 30 60 34% /tank/media
            /dev/sdc  btrfs 2000 500 1500 25% /srv/pond
            /dev/sde  ext4  2000 100 1900 5% /mnt/disk1
            /dev/sdf  ext4  2000 100 1900 5% /mnt/disk2
            disk1:disk2 fuse.mergerfs 4000 200 3800 5% /mnt/storage
            @@zfs
            tank\t7999999999\t40\t60\tDEGRADED
            @@zpool
              pool: tank
             state: DEGRADED
            status: One or more devices could not be used because the label is missing or invalid.
              scan: scrub repaired 0B in 05:12:33 with 0 errors on Sun Dec 13 05:36:34 2026
            config:

            \tNAME                      STATE     READ WRITE CKSUM
            \ttank                      DEGRADED     0     0     0
            \t  mirror-0                DEGRADED     0     0     0
            \t    /dev/sda1             ONLINE       0     0     3
            \t    /dev/sdb1             ONLINE       0     0     0
            \t    1234567890123456789   UNAVAIL      0     0     0  was /dev/sdz1
            \tcache
            \t  /dev/sdq1               ONLINE       0     0     0

            errors: No known data errors
            @@btrfs
            fs|11111111-2222|sdc sdd | raid1
            dev|11111111-2222|1|0|write_errs 0 read_errs 2 flush_errs 0 corruption_errs 1 generation_errs 0\s
            dev|11111111-2222|2|0|write_errs 0 read_errs 0 flush_errs 0 corruption_errs 0 generation_errs 0\s
            @@merged
            /mnt/storage|4000 200 3800|/mnt/disk1;/mnt/disk2;
            @@end
            """;

    @Test
    void joinsDisksIntoTheirPools() {
        Hardware read = HardwareParser.parse(POOLS);

        Hardware.Pool tank = read.pool("tank");
        assertEquals(State.DEGRADED, tank.state());
        assertEquals("mirror", tank.level());
        assertEquals(List.of("sda", "sdb"), tank.disks());
        assertEquals(3, tank.members());
        assertEquals(2, tank.present());
        assertEquals(List.of("1234567890123456789"), tank.missing());
        assertEquals(3, tank.errors());
        assertEquals("Sun Dec 13 05:36:34 2026", tank.checked());
        assertEquals("/tank", tank.mount());
        assertEquals("tank", read.mount("/tank/media").pool());

        Hardware.Pool pond = read.pool("pond");
        assertEquals(PoolKind.BTRFS, pond.kind());
        assertEquals("raid1", pond.level());
        assertEquals(State.WHOLE, pond.state());
        assertEquals(3, pond.errors());
        assertEquals(List.of("sdc", "sdd"), read.mount("/srv/pond").disks());

        assertEquals(PoolKind.MERGERFS, read.pool("/mnt/storage").kind());
        assertEquals(List.of("sde", "sdf"), read.mount("/mnt/storage").disks());
        assertEquals(1, read.mounts().stream().filter(one -> one.path().equals("/mnt/storage")).count());
    }

    @Test
    void followsAZfsPoolThatRebuilds() {
        Hardware read = HardwareParser.parse(POOLS.replace("  scan: scrub repaired 0B in 05:12:33 with 0 errors on Sun "
                + "Dec 13 05:36:34 2026", """
                  scan: resilver in progress since Mon Dec 14 10:00:00 2026
                \t1.20T / 3.01T scanned at 512M/s, 800G / 3.01T issued at 350M/s
                \t790G resilvered, 25.95% done, 01:52:10 to go"""));

        assertEquals("rebuild", read.pool("tank").doing());
        assertEquals(25.95, read.pool("tank").done());
        assertEquals("01:52:10 to", read.pool("tank").left() + " to");
    }

    @Test
    void aRentedServerHasNothingOfItsOwnToShow() {
        String rented = """
                @@board
                sys_vendor|%s
                product_name|vServer
                virt|kvm
                hypervisor|yes
                @@blocks
                {"blockdevices":[{"name":"%s","kname":"sda","type":"disk","size":40000000000,"rota":true,"tran":"%s","vendor":"%s","model":"%s","serial":"%s"}]}
                @@end
                """;
        assertFalse(HardwareParser.parse(rented.formatted("Hetzner", "sda", "", "QEMU", "QEMU HARDDISK", "drive-scsi0"))
                .worthShowing());
        assertFalse(HardwareParser.parse(rented.formatted("Amazon EC2", "nvme0n1", "nvme", "",
                "Amazon Elastic Block Store", "vol0a1b")).worthShowing());
        assertFalse(HardwareParser.parse(rented.formatted("OVH", "vda", "virtio", "", "", "")).worthShowing());
        // A virtual machine that was handed a real disk keeps an eye on it.
        assertTrue(HardwareParser.parse(rented.formatted("QEMU", "sdb", "sata", "ATA", "ST4000VN008-2DR166", "ZGY"))
                .worthShowing());
        // A container sees the disks of its host.
        assertFalse(HardwareParser.parse(rented.formatted("Dell", "sda", "sata", "ATA", "ST4000VN008-2DR166", "ZGY")
                .replace("virt|kvm", "virt|lxc")).worthShowing());
    }

    @Test
    void aRaspberryPiSaysItsPowerIsWeak() {
        Hardware read = HardwareParser.parse("""
                @@board
                sys_vendor|
                product_name|
                chassis_type|
                tree|Raspberry Pi 4 Model B Rev 1.4
                virt|none
                @@sensors
                cpu_thermal||temp1||81200||110000
                @@supply
                throttled=0x50005
                volt|1
                @@blocks
                {"blockdevices":[{"name":"mmcblk0","kname":"mmcblk0","type":"disk","size":31914983424,"rota":false,"rm":false,"tran":null,"vendor":null,"model":null,"serial":"0x1","mountpoint":null,"children":[{"name":"mmcblk0p2","kname":"mmcblk0p2","type":"part","size":31,"fstype":"ext4","mountpoint":"/"}]},
                 {"name":"mmcblk0boot0","kname":"mmcblk0boot0","type":"disk","size":4194304}]}
                @@usage
                /dev/root ext4 31000000000 9000000000 21000000000 30% /
                @@end
                """);

        assertEquals("Raspberry Pi 4 Model B Rev 1.4", read.board().name());
        assertEquals(Shape.BOARD, read.board().shape());
        assertEquals(1, read.disks().size());
        assertEquals(Kind.CARD, read.disk("mmcblk0").kind());
        // The root is on /dev/root, which no disk is called: where it is mounted says which one it is.
        assertEquals(List.of("mmcblk0"), read.mount("/").disks());
        assertTrue(read.supply().weakNow());
        assertTrue(read.supply().slowedNow());
        assertTrue(read.worthShowing());
        // Its limit is said to be 110, and it slows down from 80 on: what it does counts.
        assertEquals(Level.HOT, read.sensors().get(0).level());
    }

    @Test
    void namesWhoWritesWhere() {
        Hardware home = HardwareParser.parse(HOME);
        Hardware.Uses uses = HardwareParser.uses("""
                @@root
                0
                @@docker
                /var/lib/docker
                @@containers
                /jellyfin|| [{"Type":"bind","Source":"/srv/media/films","Destination":"/films","Mode":"ro","RW":false,"Propagation":"rprivate"},{"Type":"bind","Source":"/srv/docker/jellyfin","Destination":"/config","Mode":"","RW":true},{"Type":"volume","Name":"c","Source":"/var/lib/docker/volumes/c/_data","Destination":"/cache","RW":true}]
                /immich [{"Type":"bind","Source":"/srv/media/photos","Destination":"/upload","RW":true},{"Type":"bind","Source":"/srv/media/import","Destination":"/import","RW":false},{"Type":"bind","Source":"/var/run/docker.sock","Destination":"/var/run/docker.sock","RW":true}]
                @@files
                smbd|0::/system.slice/smbd.service|/srv/media
                rsync|0::/user.slice/user-1000.slice/session-4.scope|/srv/media
                kvm|0::/qemu.slice/101.scope|/srv/media
                postgres|0::/system.slice/docker-0123.scope|/
                journald|0::/system.slice/systemd-journald.service|/
                @@end
                """, home.mounts());

        assertTrue(uses.programs());
        assertTrue(uses.docker());
        List<Hardware.Use> media = uses.of("/srv/media");
        assertEquals(List.of("immich", "jellyfin", "smbd", "101", "rsync"),
                media.stream().map(Hardware.Use::name).toList());
        assertEquals(List.of(Who.CONTAINER, Who.CONTAINER, Who.SERVICE, Who.MACHINE, Who.PROGRAM),
                media.stream().map(Hardware.Use::who).toList());
        assertTrue(media.get(0).writes());
        assertFalse(media.get(1).writes());
        assertEquals("/srv/media/films", media.get(1).folder());
        // The files a container holds open are already said by the folders it was given.
        assertEquals(List.of("jellyfin", "docker", "systemd-journald"),
                uses.of("/").stream().map(Hardware.Use::name).toList());
    }

    @Test
    void aContainerMadeByComposeIsCalledByItsServiceUnlessTwoWouldBeAlike() {
        String mounts = "[{\"Type\":\"bind\",\"Source\":\"/srv/media/x\",\"Destination\":\"/x\",\"RW\":true}]";
        Hardware.Uses uses = HardwareParser.uses("@@root\n0\n@@docker\n/var/lib/docker\n@@containers\n"
                + "/home-jellyfin-1|home|jellyfin " + mounts + "\n/home-db-1|home|db " + mounts + "\n/shop-db-1|shop|db "
                + mounts + "\n/my-own|home|immich " + mounts + "\n@@end\n", HardwareParser.parse(HOME).mounts());

        assertEquals(List.of("home-db-1", "jellyfin", "my-own", "shop-db-1"),
                uses.of("/srv/media").stream().map(Hardware.Use::name).toList());
    }

    @Test
    void aDockerThatDoesNotAnswerIsNotOneWithoutContainers() {
        assertFalse(HardwareParser.uses("@@root\n1000\n@@docker\n!\n@@containers\n@@files\n@@end\n", List.of()).docker());
        assertFalse(HardwareParser.uses("@@root\n1000\n@@docker\n!\n@@end\n", List.of()).programs());
        assertTrue(HardwareParser.uses("@@root\n1000\n@@docker\n@@end\n", List.of()).docker());
    }

    @Test
    void refusesAnAnswerCutShort() {
        assertThrows(IllegalArgumentException.class, () -> HardwareParser.parse("@@board\nvirt|none\n"));
        assertThrows(IllegalArgumentException.class, () -> HardwareCommands.health(List.of("sda; reboot")));
        assertThrows(IllegalArgumentException.class, () -> HardwareCommands.test("../sda", "", false));
    }

    @Test
    void aVolumeGroupKeepsItsDashes() {
        assertEquals("ubuntu-vg", HardwareParser.group("ubuntu--vg-ubuntu--lv"));
        assertEquals("pve", HardwareParser.group("pve-root"));
    }
}
