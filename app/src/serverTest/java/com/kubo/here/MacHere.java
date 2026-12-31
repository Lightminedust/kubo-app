package com.kubo.here;

import com.kubo.command.CommandEntry;
import com.kubo.connection.ServerConnection;
import com.kubo.model.network.Firewall;
import com.kubo.network.FirewallCommands;
import com.kubo.privilege.Privilege;
import com.kubo.privilege.RootAccess;
import com.kubo.privilege.SudoAnswer;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * What Kubo makes of a Mac, without one: in a container where the programs only a Mac has say what they say there. It shows
 * that their words are read, not that a real Mac says them.
 */
public final class MacHere {

    private static final Path FAKE = Path.of("/tmp/mac");
    private static int passed;
    private static int failed;

    private MacHere() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length > 0 && args[0].equals(LinuxHere.INSIDE)) {
            within();
            System.out.println("  " + passed + " passed, " + failed + " failed");
            System.exit(failed == 0 ? 0 : 1);
        }
        System.exit(LinuxHere.outside(Path.of(args[0]), args[1], MacHere.class, "kubo-here-mac", List.of("-Dos.name=Mac OS X")));
    }

    private static void say(String name, String says) throws Exception {
        Path file = Files.writeString(FAKE.resolve(name), "#!/bin/sh\n" + says + "\n");
        file.toFile().setExecutable(true);
    }

    private static String told(String text) {
        return "cat <<'KUBO_END'\n" + text + "\nKUBO_END";
    }

    private static void programs() throws Exception {
        Files.createDirectories(FAKE);
        long boot = System.currentTimeMillis() / 1000 - 7200;
        say("sw_vers", told("ProductName:\t\tmacOS\nProductVersion:\t\t15.2\nBuildVersion:\t\t24C101"));
        say("sysctl", "case \"$2\" in machdep.cpu.brand_string) echo 'Apple M3 Pro';; hw.memsize) echo 38654705664;; hw.model) echo Mac15,6;; "
                + "kern.boottime) echo '{ sec = " + boot + ", usec = 431253 } Tue Dec  2 10:00:00 2025';; vm.loadavg) echo '{ 1.92 1.87 1.90 }';; "
                + "vm.swapusage) echo 'total = 2048.00M  used = 512.50M  free = 1535.50M  (encrypted)';; *) exit 1;; esac");
        say("vm_stat", told("""
                Mach Virtual Memory Statistics: (page size of 16384 bytes)
                Pages free:                               10234.
                Pages active:                            700000.
                Pages inactive:                          690000.
                Pages wired down:                        200000.
                Pages purgeable:                          10000.
                "Translation faults":                 123456789.
                File-backed pages:                       400000.
                Anonymous pages:                         900000.
                Pages stored in compressor:              300000.
                Pages occupied by compressor:            110000."""));
        say("ioreg", "case \"$*\" in *AppleSmartBattery*) " + told("  \"MaxCapacity\" = 100\n  \"AppleRawMaxCapacity\" = 5800\n  \"DesignCapacity\" = 6249") + "\n;; *) "
                + told("    | {\n    |   \"IOPlatformUUID\" = \"8C1F0A5B-1111-2222-3333-0123456789AB\"\n    |   \"model\" = <\"Mac15,6\">") + "\n;; esac");
        say("pmset", told("Now drawing from 'Battery Power'\n -InternalBattery-0 (id=4587619)\t83%; discharging; 6:05 remaining present: true"));
        say("dscl", "case \"$3\" in /Users) " + told("""
                NFSHomeDirectory: /var/root /private/var/root
                PrimaryGroupID: 0
                RealName:
                 System Administrator
                RecordName:
                 root
                 BUILTIN\\Local System
                UniqueID: 0
                UserShell: /bin/sh
                -
                NFSHomeDirectory: /home/nell
                PrimaryGroupID: 20
                RealName:
                 Nell Shore
                RecordName: nell
                UniqueID: 1001
                UserShell: /bin/zsh
                -
                NFSHomeDirectory: /var/empty
                PrimaryGroupID: 88
                RealName: WindowServer
                RecordName: _windowserver windowserver
                UniqueID: 88
                UserShell: /usr/bin/false""") + "\n;; *) " + told("""
                GroupMembership: root nell
                PrimaryGroupID: 80
                RecordName: admin BUILTIN\\Administrators
                -
                PrimaryGroupID: 20
                RecordName: staff""") + "\n;; esac");
        say("ps", "case \"$*\" in *args*) " + told("""
                    1 /sbin/launchd
                  321 /Applications/Shop Desk.app/Contents/MacOS/Shop Desk --open box
                  402 /opt/homebrew/opt/nginx/bin/nginx -g daemon off;""") + "\n;; *) " + told("""
                    1     0  21504 411002880  12:34.56 root   Tue Dec  2 10:00:01 2025     /sbin/launchd
                  321     1 204800 411900000   1:02.50 nell   Tue Dec  2 10:05:00 2025     /Applications/Shop Desk.app/Contents/MacOS/Shop Desk
                  402     1   8192 408000000   0:00.42 nell   Tue Dec  2 10:06:00 2025     /opt/homebrew/opt/nginx/bin/nginx""") + "\n;; esac");
        say("launchctl", """
                echo "$*" >> /tmp/told
                case "$1 $2" in
                'print system') cat <<'KUBO_END'
                com.apple.xpc.launchd.domain.system = {
                \ttype = system
                \tservices = {
                \t\t       0      - \tcom.apple.lskdd
                \t\t       1      - \tcom.shop.sync
                \t\t       0     78 \tcom.shop.broken
                \t\t       0      0 \tcom.shop.nightly
                \t}

                \tdisabled services = {
                \t\t"com.apple.ftpd" => disabled
                \t\t"com.shop.sync" => enabled
                \t}
                }
                KUBO_END
                ;;
                'print gui/1001') cat <<'KUBO_END'
                gui/1001 = {
                \tservices = {
                \t\t     402      - \thomebrew.mxcl.nginx
                \t\t       0      0 \tcom.apple.Finder.helper
                \t}
                }
                KUBO_END
                ;;
                *system/*) [ "$(id -u)" = 0 ] || { echo 'Could not kickstart service "x": 1: Operation not permitted' >&2; exit 1; };;
                esac""".replace("                ", ""));
        say("netstat", "case \"$1\" in -ibn) " + told("""
                Name       Mtu   Network       Address            Ipkts Ierrs     Ibytes    Opkts Oerrs     Obytes  Coll
                lo0        16384 <Link#1>                        500000     0  100000000   500000     0  100000000     0
                lo0        16384 127           127.0.0.1         500000     -  100000000   500000     -  100000000     -
                eth0       1500  <Link#11>   a4:83:e7:00:11:22  3000000     2 4000000000  1000000     1  900000000     0""") + "\n;; -rn) " + told("""
                Routing tables

                Internet:
                Destination        Gateway            Flags               Netif Expire
                default            192.168.1.1        UGScg                eth0
                127                127.0.0.1          UCS                   lo0
                172.17/16          link#11            UCS                  eth0      !
                192.168.1          link#11            UCS                  eth0      !
                192.168.1.20/32    link#11            UCS                  eth0      !
                224.0.0/4          link#11            UmCS                 eth0      !

                Internet6:
                Destination                             Gateway                                 Flags               Netif Expire
                default                                 fe80::1%eth0                            UGcg                 eth0""") + "\n;; *) " + told("""
                Active Internet connections (including servers)
                Proto Recv-Q Send-Q  Local Address          Foreign Address        (state)
                tcp4       0      0  127.0.0.1.8080         *.*                    LISTEN
                tcp46      0      0  *.3000                 *.*                    LISTEN
                tcp6       0      0  ::1.8080               *.*                    LISTEN
                tcp4       0      0  192.168.1.20.52011     93.184.216.34.443      ESTABLISHED
                udp4       0      0  *.5353                 *.*
                udp4       0      0  *.*                    *.*""") + "\n;; esac");
        say("lsof", told("p402\nPTCP\nn127.0.0.1:8080\nn[::1]:8080\np321\nPTCP\nn192.168.1.20:52011->93.184.216.34:443\nPUDP\nn*:5353"));
        say("last", told("nell  console                   " + at(3) + "   still logged in\nnell  ttys000                   " + at(30) + " - 10:45  (00:33)\nreboot time                                " + at(31)
                + "\n\nwtmp begins Mon Nov  3 09:00"));
        say("log", told("Filtering the log data using \"process == \\\"nginx\\\"\"\n{\"timestamp\":\"" + DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").format(LocalDateTime.now())
                + ".123456+0000\",\"processImagePath\":\"\\/opt\\/homebrew\\/bin\\/nginx\",\"processID\":402,\"eventMessage\":\"ready for connections\",\"messageType\":\"Default\"}\n{\"count\":1,\"finished\":1}"));
        say("networksetup", told("\nHardware Port: Wi-Fi\nDevice: eth0\nEthernet Address: a4:83:e7:00:11:22"));
        say("diskutil", "case \"$1 $3\" in 'list ') " + told(plist("<key>AllDisksAndPartitions</key><array>"
                + "<dict><key>Content</key><string>GUID_partition_scheme</string><key>DeviceIdentifier</key><string>disk0</string><key>Size</key><integer>500277792768</integer><key>Partitions</key><array>"
                + "<dict><key>Content</key><string>Apple_APFS</string><key>DeviceIdentifier</key><string>disk0s2</string><key>Size</key><integer>494384795648</integer></dict></array></dict>"
                + "<dict><key>DeviceIdentifier</key><string>disk3</string><key>APFSPhysicalStores</key><array><dict><key>DeviceIdentifier</key><string>disk0s2</string></dict></array>"
                + "<key>APFSVolumes</key><array><dict><key>DeviceIdentifier</key><string>disk3s1</string><key>MountPoint</key><string>/</string><key>VolumeName</key><string>Macintosh HD</string>"
                + "<key>Size</key><integer>494384795648</integer></dict></array></dict></array>")) + "\n;; *) "
                + told(plist("<key>MediaName</key><string>APPLE SSD AP0512Z</string><key>BusProtocol</key><string>Apple Fabric</string><key>SolidState</key><true/>")) + "\n;; esac");
        // Where what may do everything finds them too.
        Process kept = new ProcessBuilder("/bin/sh", "-c", "chmod 755 " + FAKE + "/* && echo word-of-nell | sudo -S cp " + FAKE + "/* /usr/local/bin/ && sudo -k").inheritIO().start();
        if (kept.waitFor() != 0) {
            throw new IllegalStateException("not kept");
        }
        Path agents = Files.createDirectories(Path.of("/home/nell/Library/LaunchAgents"));
        Files.writeString(agents.resolve("homebrew.mxcl.nginx.plist"), plist("<key>KeepAlive</key><true/><key>Label</key><string>homebrew.mxcl.nginx</string>"
                + "<key>ProgramArguments</key><array><string>/opt/homebrew/opt/nginx/bin/nginx</string><string>-g</string><string>daemon off;</string></array><key>RunAtLoad</key><true/>"));
        Files.writeString(agents.resolve("com.shop.count.plist"), plist("<key>Label</key><string>com.shop.count</string><key>ProgramArguments</key><array><string>/bin/date</string></array>"
                + "<key>StartCalendarInterval</key><dict><key>Hour</key><integer>3</integer><key>Minute</key><integer>15</integer></dict>"));
    }

    private static String at(int hours) {
        return LocalDateTime.now().minusHours(hours).format(DateTimeFormatter.ofPattern("EEE MMM ppd HH:mm", Locale.ENGLISH));
    }

    private static String plist(String inside) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<!DOCTYPE plist PUBLIC \"-//Apple//DTD PLIST 1.0//EN\" \"http://www.apple.com/DTDs/PropertyList-1.0.dtd\">\n<plist version=\"1.0\"><dict>"
                + inside + "</dict></plist>";
    }

    private static void within() throws Exception {
        programs();
        try (ServerConnection mac = HereConnection.open()) {
            has("what it is", mac.exec("uname -sr; . /etc/os-release; echo \"$PRETTY_NAME $ID\"; cat /etc/machine-id; grep -m1 'model name' /proc/cpuinfo"),
                    "Darwin 15.2", "macOS 15.2 macos", "8c1f0a5b111122223333", "Apple M3 Pro");
            // 900000 - 10000 + 200000 + 110000 pages of 16 kB are held.
            has("its memory", mac.exec("cat /proc/meminfo /proc/loadavg"), "MemTotal: 37748736 kB", "MemAvailable: " + (37748736 - 1200000 * 16) + " kB", "SwapTotal: 2097152 kB",
                    "SwapFree: 1572352 kB", "1.92 1.87 1.90 1/");
            has("since when", mac.exec("cut -d. -f1 /proc/uptime"), "720");
            has("its accounts", mac.exec("getent passwd nell; getent group sudo; cat /etc/passwd | wc -l; getent shadow nell; echo \"[$?]\""),
                    "nell:x:1001:20:Nell Shore:/home/nell:/bin/zsh", "sudo:x:80:root,nell", "\n3\n", "[2]");
            has("who came", mac.exec("last -F -n 1; who"), "nell         console", "still logged in", LocalDateTime.now().minusHours(3).format(DateTimeFormatter.ISO_LOCAL_DATE));
            has("its processes", mac.exec("ps -eo pid,user,rss,comm,args --no-headers"), "321 nell", "204800 Shop_Desk", "Shop_Desk --open box", "8192 nginx");
            has("whose they are", mac.exec("cat /proc/402/cgroup /proc/321/cgroup; readlink /proc/402/exe || true"), "/system.slice/homebrew.mxcl.nginx.service", "session-1.scope");
            has("its ports", mac.exec("ss -Hltnp; ss -Hltn; ss -Htnp state established"), "127.0.0.1:8080", "pid=402", "[::]:3000", "[::1]:8080", "93.184.216.34:443", "pid=321");
            has("its ways", mac.exec("ip route; ip -6 route show default"), "default via 192.168.1.1 dev eth0", "172.17.0.0/16 dev eth0", "192.168.1.0/24 dev eth0", "default via fe80::1 dev eth0");
            hasNot("no crowd among them", mac.exec("ip route"), "224.", "192.168.1.20 ");
            has("what went through", mac.exec("cat /proc/net/dev"), "eth0: 4000000000 3000000 2 0 0 0 0 0 900000000 1000000 1");
            has("its services", mac.exec("systemctl list-units --type=service --all; systemctl show homebrew.mxcl.nginx -p ActiveState,MainPID,ExecStart,UnitFileState,Restart,User"),
                    "homebrew.mxcl.nginx.service loaded active running", "com.shop.broken.service loaded inactive dead", "MainPID=402", "UnitFileState=enabled", "Restart=always",
                    "/opt/homebrew/opt/nginx/bin/nginx -g 'daemon off;'", "User=nell");
            has("its hours", mac.exec("systemctl list-unit-files --type=timer; systemctl show com.shop.count.timer -p TimersCalendar,NextElapseUSecRealtime,ActiveState"),
                    "com.shop.count.timer", "OnCalendar=*-*-* 03:15:00", " 03:15:00");
            has("what it wrote", mac.exec("journalctl -u homebrew.mxcl.nginx -n 5 --no-pager"), "nginx[402]: ready for connections");
            has("its disks", mac.exec("lsblk -J -b"), "\"name\":\"disk0\"", "APPLE SSD AP0512Z", "\"tran\":\"nvme\"", "\"mountpoint\":\"/\"", "Macintosh HD");
            hasNot("nothing made of another", mac.exec("lsblk -J -b"), "\"name\":\"disk3\"");
            has("its battery", mac.exec("cat /sys/class/power_supply/BAT0/capacity /sys/class/power_supply/BAT0/status /sys/class/power_supply/BAT0/energy_full /sys/class/dmi/id/chassis_type"), "83", "Discharging", "5800", "9");
            check("its firewall is on, and no rule is made up", FirewallCommands.parseUfw("Status: active\nKeeper: macOS").state() == Firewall.State.UNRECOGNISED);
            has("where files are kept", mac.exec("df -P / | tail -1"), "/");

            has("told to start again", mac.exec("systemctl restart homebrew.mxcl.nginx && tail -1 /tmp/told"), "kickstart -k gui/1001/homebrew.mxcl.nginx");
            has("told to stop what is kept alive", mac.exec("systemctl stop homebrew.mxcl.nginx && tail -1 /tmp/told"), "bootout gui/1001/homebrew.mxcl.nginx");
            CommandEntry shut = mac.exec("systemctl start com.shop.sync");
            check("not what belongs to all of it", !shut.success() && shut.error().contains("Operation not permitted"));

            rights(mac);
        }
        Thread.sleep(500);
        check("the rights went with the connection", !Twin.there());
    }

    private static void rights(ServerConnection mac) throws Exception {
        RootAccess access = RootAccess.parse(mac.read(RootAccess.DETECT).output());
        check("a password is asked: " + access, access == RootAccess.SUDO_PASSWORD);
        Privilege rights = new Privilege(access);
        rights.setPassword("not-that-one".toCharArray());
        SudoAnswer no = SudoAnswer.of(LinuxHere.verify(mac, rights));
        check("a wrong one is told: " + no, no == SudoAnswer.WRONG_PASSWORD);
        rights.setPassword("word-of-nell".toCharArray());
        SudoAnswer yes = SudoAnswer.of(LinuxHere.verify(mac, rights));
        check("the right one is taken: " + yes, yes == SudoAnswer.ACCEPTED);
        check("and nothing is started for it", !Twin.there());
        Privilege.Command all = rights.asRoot("id -u; systemctl start com.shop.sync && tail -1 /tmp/told; systemctl show homebrew.mxcl.nginx -p MainPID; echo \"$HOME\"");
        CommandEntry done = mac.exec(all.command(), all.input(), Duration.ofSeconds(40));
        has("what may do everything does it", done, "0\n", "kickstart system/com.shop.sync", "MainPID=402");
        check("by another Kubo", Twin.there());
        String shown = new String(new ProcessBuilder("/bin/ps", "-eo", "args").start().getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        check("nobody reads its secret where programs are listed", shown.lines().anyMatch(one -> one.matches(".*" + Twin.WORD + " \\d+ -$")));
        Privilege.Command file = rights.asRootReadingInput("cat > /root/kept && wc -c < /root/kept");
        has("what is given goes to the file, not the password", mac.exec(file.command(), (new String(file.input(), StandardCharsets.UTF_8) + "twelve bytes")
                .getBytes(StandardCharsets.UTF_8), Duration.ofSeconds(20)), "12");
        rights.wipe();
        Thread.sleep(300);
        check("forgetting the password gives them back", !Twin.there());
    }

    private static void has(String what, CommandEntry entry, String... wanted) {
        String said = "\n" + entry.output();
        for (String one : wanted) {
            if (!said.contains(one)) {
                check(what + ": no " + one.strip() + "\n" + said.indent(8) + entry.error().indent(8), false);
                return;
            }
        }
        check(what, true);
    }

    private static void hasNot(String what, CommandEntry entry, String... wanted) {
        for (String one : wanted) {
            if (entry.output().contains(one)) {
                check(what + ": " + one + "\n" + entry.output().indent(8), false);
                return;
            }
        }
        check(what, true);
    }

    private static void check(String what, boolean good) {
        if (good) {
            passed++;
        } else {
            failed++;
        }
        System.out.println((good ? "  [  OK  ] " : "  [FAILED] ") + what);
    }
}
