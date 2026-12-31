package com.kubo.here.system;

import com.kubo.here.Here;
import com.kubo.here.sh.Bytes;
import com.kubo.here.sh.Disk;

import java.io.IOException;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** The files a Linux says things in, made when they are read. */
public abstract class Papers implements Disk.Extra {

    private static final List<String> PROC = List.of("cpuinfo", "diskstats", "loadavg", "meminfo", "mounts", "self", "stat", "uptime", "version");
    private static final List<String> ETC = List.of("group", "hostname", "machine-id", "os-release", "passwd", "resolv.conf", "shells", "timezone");
    private static final com.sun.management.OperatingSystemMXBean SYSTEM =
            java.lang.management.ManagementFactory.getPlatformMXBean(com.sun.management.OperatingSystemMXBean.class);
    private static final List<String> OF_ONE = List.of("cgroup", "cmdline", "comm", "stat", "statm", "status");

    private final Readings system;
    /** What the processors did since Kubo first asked, in hundredths of a second: all that is said is how busy they are now. */
    private double busy;
    private double idle;
    private long counted;
    private List<Task> known = List.of();
    private Map<String, Task> byNumber = Map.of();

    protected Papers(Readings system) {
        this.system = system;
    }

    @Override
    public byte[] file(String path) {
        try {
            String said = say(path);
            return said == null ? null : Bytes.raw(said);
        } catch (IOException notTold) {
            return null;
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    private String say(String path) throws IOException, InterruptedException {
        return switch (path) {
            case "/proc/stat" -> stat();
            case "/proc/meminfo" -> memory();
            case "/proc/net/dev" -> cards();
            case "/proc/loadavg" -> load() + " 1/" + ProcessHandle.allProcesses().count() + " 0\n";
            case "/proc/uptime" -> String.format(Locale.ROOT, "%.2f 0.00%n", (System.currentTimeMillis() - system.boot()) / 1000.0).replace("\r", "");
            case "/proc/cpuinfo" -> processors();
            case "/proc/version" -> system.machine("kernel") + " " + system.machine("version") + "\n";
            case "/proc/mounts", "/proc/self/mounts" -> mounts();
            case "/proc/self/cgroup" -> "0::/user.slice/user-1000.slice/session-1.scope\n";
            case "/proc/sys/kernel/random/boot_id" -> boot() + "\n";
            case "/proc/sys/kernel/hostname", "/etc/hostname" -> Bytes.in(Here.name()) + "\n";
            case "/etc/os-release" -> release();
            case "/etc/machine-id" -> system.machine("id").replace("-", "").toLowerCase(Locale.ROOT) + "\n";
            case "/etc/timezone" -> ZoneId.systemDefault().getId() + "\n";
            case "/etc/passwd" -> passwd();
            case "/etc/group" -> group();
            case "/etc/shells" -> "/bin/sh\n";
            case "/etc/resolv.conf" -> resolvers();
            case "/proc/diskstats" -> part(path);
            default -> path.startsWith("/proc/") ? process(path) : path.startsWith("/sys/") ? part(path) : null;
        };
    }

    @Override
    public List<String> folder(String path) {
        try {
            return switch (path) {
                case "/proc" -> {
                    List<String> all = new ArrayList<>(PROC);
                    all.add("net");
                    all.add("sys");
                    for (Task task : system.tasks()) {
                        all.add(Long.toString(task.pid()));
                    }
                    yield all;
                }
                case "/proc/net" -> List.of("dev");
                case "/proc/self" -> List.of("cgroup", "mounts");
                case "/proc/sys" -> List.of("kernel");
                case "/proc/sys/kernel" -> List.of("hostname", "random");
                case "/proc/sys/kernel/random" -> List.of("boot_id");
                case "/etc" -> {
                    List<String> all = new ArrayList<>(ETC);
                    all.add("hosts");
                    if (link("/etc/ssh") != null) {
                        all.add("ssh");
                    }
                    yield all;
                }
                case "/run" -> List.of("systemd");
                case "/run/systemd" -> List.of("system");
                case "/run/systemd/system" -> List.of();
                default -> path.startsWith("/sys") ? parts(path) : path.matches("/proc/\\d+") && task(path.substring(6)) != null ? OF_ONE : null;
            };
        } catch (IOException notTold) {
            return null;
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    @Override
    public String link(String path) {
        return switch (path) {
            case "/etc/hosts", "/etc/ssh" -> kept(path);
            default -> {
                if (path.startsWith("/proc/") && path.endsWith("/exe")) {
                    try {
                        Task task = task(path.substring(6, path.length() - 4));
                        yield task == null || task.path().isEmpty() ? null : task.path();
                    } catch (IOException notTold) {
                        yield null;
                    } catch (InterruptedException stopped) {
                        Thread.currentThread().interrupt();
                        yield null;
                    }
                }
                yield null;
            }
        };
    }

    // What each system says in its own way

    /** What {@code /proc/meminfo} holds. */
    protected abstract String memory() throws IOException, InterruptedException;

    /** The three numbers of {@code /proc/loadavg}, {@code NaN} where nobody keeps them. */
    protected abstract String load() throws IOException, InterruptedException;

    protected abstract String mounts() throws IOException, InterruptedException;

    protected abstract String passwd() throws IOException, InterruptedException;

    protected abstract String group() throws IOException, InterruptedException;

    /** What it is made of, in the files under {@code /sys}. */
    protected abstract String part(String path) throws IOException, InterruptedException;

    protected abstract List<String> parts(String path) throws IOException, InterruptedException;

    /** Where a file of {@code /etc} really is when it is somewhere else, or null. */
    protected abstract String kept(String path);

    // Each of them

    private synchronized String stat() {
        double load = SYSTEM.getCpuLoad();
        long now = System.nanoTime();
        int cores = Runtime.getRuntime().availableProcessors();
        if (counted != 0 && load >= 0) {
            double all = (now - counted) / 1e7 * cores;
            busy += all * Math.min(1, load);
            idle += all * (1 - Math.min(1, load));
        }
        counted = now;
        return String.format(Locale.ROOT, "cpu  %d 0 0 %d 0 0 0 0 0 0\n", Math.round(busy), Math.round(idle));
    }

    private String cards() throws IOException, InterruptedException {
        StringBuilder all = new StringBuilder("Inter-|   Receive                                                |  Transmit\n"
                + " face |bytes    packets errs drop fifo frame compressed multicast|bytes    packets errs drop fifo colls carrier compressed\n");
        for (Card card : system.cards()) {
            all.append(String.format(Locale.ROOT, "%6s: %d %d %d %d 0 0 0 0 %d %d %d %d 0 0 0 0\n", card.loopback() ? "lo" : card.name(), card.in(), card.packetsIn(),
                    card.badIn(), card.lostIn(), card.out(), card.packetsOut(), card.badOut(), card.lostOut()));
        }
        return all.toString();
    }

    private String processors() throws IOException, InterruptedException {
        StringBuilder all = new StringBuilder();
        for (int i = 0; i < Runtime.getRuntime().availableProcessors(); i++) {
            all.append("processor\t: ").append(i).append("\nmodel name\t: ").append(Bytes.in(system.machine("cpu"))).append("\ncpu MHz\t\t: ")
                    .append(system.machine("mhz")).append(".000\n\n");
        }
        return all.toString();
    }

    private String release() throws IOException, InterruptedException {
        String kernel = system.machine("kernel");
        String name = kernel.equals("Darwin") ? "macOS" : kernel;
        return "PRETTY_NAME=\"" + Bytes.in(system.machine("name")) + "\"\nNAME=\"" + name + "\"\nID=" + name.toLowerCase(Locale.ROOT) + "\nVERSION_ID=\""
                + system.machine("version") + "\"\nVERSION=\"" + system.machine("release") + "\"\n";
    }

    /** One for each time it was started, as a Linux has. */
    private String boot() throws IOException, InterruptedException {
        // It may be worked out again each time it is asked, and is a few milliseconds off.
        return java.util.UUID.nameUUIDFromBytes(Bytes.raw(system.machine("id") + system.boot() / 60_000)).toString();
    }

    private String resolvers() throws IOException, InterruptedException {
        Set<String> all = new LinkedHashSet<>();
        for (Card card : system.cards()) {
            if (card.up() && !card.gates().isEmpty()) {
                all.addAll(card.dns());
            }
        }
        StringBuilder said = new StringBuilder();
        all.forEach(one -> said.append("nameserver ").append(one).append('\n'));
        return said.toString();
    }

    private synchronized Task task(String pid) throws IOException, InterruptedException {
        List<Task> now = system.tasks();
        if (now != known) {
            // A script opens the files of every process, one after the other.
            Map<String, Task> all = new HashMap<>();
            now.forEach(one -> all.put(Long.toString(one.pid()), one));
            byNumber = all;
            known = now;
        }
        return byNumber.get(pid);
    }

    private String process(String path) throws IOException, InterruptedException {
        String[] part = path.split("/");
        Task task = part.length == 4 && OF_ONE.contains(part[3]) ? task(part[2]) : null;
        if (task == null) {
            return null;
        }
        return switch (part[3]) {
            case "comm" -> task.name() + "\n";
            case "cmdline" -> task.line().replace(' ', '\0') + "\0";
            // What belongs to no service was started by somebody who sat down at this computer.
            case "cgroup" -> "0::" + (task.unit().isEmpty() ? "/user.slice/user-1000.slice/session-1.scope" : "/system.slice/" + task.unit()) + "\n";
            case "stat" -> task.pid() + " (" + task.name() + ") S " + task.parent() + " 0 " + task.session() + " 0 -1 0 0 0 0 0 " + task.busy() / 10
                    + " 0 0 0 20 0 " + task.threads() + " 0 " + Math.max(0, (task.born() - system.boot()) / 10) + " " + task.virtual() + " "
                    + task.resident() / 4096 + "\n";
            case "statm" -> task.virtual() / 4096 + " " + task.resident() / 4096 + " 0 0 0 0 0\n";
            default -> {
                int number = com.kubo.here.system.Ids.of(task.user());
                yield "Name:\t" + task.name() + "\nState:\tS (sleeping)\nPid:\t" + task.pid() + "\nPPid:\t" + task.parent() + "\nUid:\t" + (number + "\t").repeat(4).strip()
                        + "\nVmRSS:\t" + task.resident() / 1024 + " kB\nThreads:\t" + task.threads() + "\n";
            }
        };
    }
}
