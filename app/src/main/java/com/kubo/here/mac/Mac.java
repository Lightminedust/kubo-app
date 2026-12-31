package com.kubo.here.mac;

import com.kubo.here.Here;
import com.kubo.here.Kept;
import com.kubo.here.Local;
import com.kubo.here.Twin;
import com.kubo.here.sh.Bytes;
import com.kubo.here.sh.Call;
import com.kubo.here.sh.Disk;
import com.kubo.here.sh.Facts;
import com.kubo.here.sh.Tool;
import com.kubo.here.system.Card;
import com.kubo.here.system.Hole;
import com.kubo.here.system.Ids;
import com.kubo.here.system.Ip;
import com.kubo.here.system.Names;
import com.kubo.here.system.Ps;
import com.kubo.here.system.Readings;
import com.kubo.here.system.Ss;
import com.kubo.here.system.Task;
import com.kubo.here.system.Way;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What a Mac answers in the words of a Linux. It has most of the programs of one: only what it says another way is here. */
public final class Mac implements Local, Readings {

    private static final Duration LONG = Duration.ofSeconds(20);
    private static final DateTimeFormatter BORN = DateTimeFormatter.ofPattern("EEE MMM d HH:mm:ss yyyy", Locale.ENGLISH);
    private static final Pattern SECONDS = Pattern.compile("sec = (\\d+)");
    private static final Pattern SAID = Pattern.compile("\"(\\w+)\" = <?\"([^\"]*)\"");
    private static final Pattern PORT = Pattern.compile("(?m)^Hardware Port: (.+)\\nDevice: (\\S+)");

    private final Kept<Map<String, String>> machine = Kept.always(this::readMachine);
    private final Kept<Map<String, String>> ports = Kept.always(this::readPorts);
    private final Kept<List<Task>> tasks = new Kept<>(Duration.ofMillis(1500), this::readTasks);
    private final Kept<List<Hole>> holes = new Kept<>(Duration.ofMillis(2000), this::readHoles);
    private final Kept<List<Card>> cards = new Kept<>(Duration.ofMillis(900), this::readCards);
    private final Kept<List<Way>> ways = new Kept<>(Duration.ofSeconds(3), this::readWays);
    private final Launchd launchd = new Launchd(this);
    private final People people = new People(this);
    private final Parts parts = new Parts(this);
    private final Sheets sheets = new Sheets(this);
    private final Map<String, Tool> tools = new HashMap<>();

    public Mac() {
        Names names = new Names(this);
        put(names::hostname, "hostname");
        put(names::uname, "uname", "arch");
        put(names::nproc, "nproc");
        put(names::getconf, "getconf");
        put(names::virtual, "systemd-detect-virt");
        put(people::getent, "getent");
        put(people::sudo, "sudo");
        put(people::last, "last");
        put(people::who, "who");
        put(this::ps, "ps");
        put(new Ss(this), "ss");
        put(new Ip(this), "ip");
        put(launchd::systemctl, "systemctl");
        put(new Logs(this)::journalctl, "journalctl");
        put(parts::lsblk, "lsblk");
        put(parts::timedatectl, "timedatectl");
        put(this::ufw, "ufw");
    }

    private void put(Tool tool, String... names) {
        for (String name : names) {
            tools.put(name, tool);
        }
    }

    @Override
    public Tool tool(String name) {
        return tools.get(name);
    }

    @Override
    public Disk.Extra files() {
        return sheets;
    }

    @Override
    public Map<String, String> environment() {
        String me = Bytes.in(Here.account());
        String shell = System.getenv("SHELL");
        return Map.of("HOME", Bytes.in(System.getProperty("user.home")), "USER", me, "LOGNAME", me, "SHELL", shell == null ? "/bin/sh" : shell, "LANG", "C.UTF-8",
                "PATH", "/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin");
    }

    /** Starts it by sudo, which is told the password and leaves it running behind. */
    @Override
    public void rise(List<String> command, char[] password) throws IOException, InterruptedException {
        List<String> words = new ArrayList<>(sudo(password));
        // Every account sees how a program was started: the secret is read, not written there.
        words.addAll(List.of("/bin/sh", "-c", "read -r " + Twin.GIVEN_IN + "; export " + Twin.GIVEN_IN + "; nohup \"$@\" </dev/null >/dev/null 2>&1 &", "kubo"));
        words.addAll(command.subList(0, command.size() - 1));
        words.add(Twin.GIVEN);
        String said = tell(((password == null ? "" : new String(password) + "\n") + command.get(command.size() - 1) + "\n").toCharArray(), words.toArray(String[]::new));
        if (!said.isEmpty()) {
            throw new IOException(said);
        }
    }

    static List<String> sudo(char[] password) {
        return password == null ? List.of("/usr/bin/sudo", "-n", "--") : List.of("/usr/bin/sudo", "-k", "-S", "-p", "", "--");
    }

    @Override
    public void close() {
        // Nothing was left open.
    }

    // What it is asked with

    Process start(String... command) throws IOException {
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectError(ProcessBuilder.Redirect.DISCARD);
        // In that one its programs write their numbers and their days the same way everywhere.
        builder.environment().put("LC_ALL", "C");
        Process program = builder.start();
        program.getOutputStream().close();
        return program;
    }

    /** What a program of this Mac says, or nothing when it has none of that name. */
    String say(String... command) throws InterruptedException {
        Process program;
        try {
            program = start(command);
        } catch (IOException none) {
            return "";
        }
        return heard(program, LONG);
    }

    private static String heard(Process program, Duration most) throws InterruptedException {
        CompletableFuture<Void> late = CompletableFuture.runAsync(program::destroyForcibly, CompletableFuture.delayedExecutor(most.toMillis(), TimeUnit.MILLISECONDS));
        try {
            String said = new String(program.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            program.waitFor();
            return said;
        } catch (IOException cut) {
            return "";
        } finally {
            late.cancel(false);
            program.destroy();
        }
    }

    /** Has a program of this Mac do something: why it did not, or nothing. */
    String tell(String... command) throws IOException, InterruptedException {
        return tell(null, command);
    }

    /** @param given what it reads, a password for one */
    String tell(char[] given, String... command) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true);
        builder.environment().put("LC_ALL", "C");
        Process program = builder.start();
        try (OutputStream in = program.getOutputStream()) {
            if (given != null) {
                in.write(new String(given).getBytes(StandardCharsets.UTF_8));
            }
        } catch (IOException unread) {
            // It had no use for it.
        }
        String said = heard(program, Duration.ofMinutes(1)).strip().replaceAll("\\s+", " ");
        return program.exitValue() == 0 ? "" : said.isEmpty() ? "exit " + program.exitValue() : Bytes.in(said);
    }

    Launchd launchd() {
        return launchd;
    }

    People people() {
        return people;
    }

    Parts parts() {
        return parts;
    }

    /** Something was changed: what is asked next is read again. */
    void changed() {
        tasks.forget();
        holes.forget();
        launchd.forget();
    }

    /** The number of whoever sits here, down to a Kubo that may do everything for them. */
    String owner() throws IOException, InterruptedException {
        return machine("owner");
    }

    String name() {
        String by = System.getenv("SUDO_USER");
        return Bytes.in(Here.account().equals("root") && by != null ? by : Here.account());
    }

    /** Where the files of whoever sits here are. */
    String home() throws IOException, InterruptedException {
        String kept = Here.account().equals("root") ? people.home(name()) : "";
        return kept.isEmpty() ? System.getProperty("user.home") : kept;
    }

    // Readings

    private Map<String, String> readMachine() throws InterruptedException {
        Map<String, String> all = new HashMap<>();
        Map<String, String> version = new HashMap<>();
        for (String line : say("sw_vers").split("\n")) {
            int colon = line.indexOf(':');
            if (colon > 0) {
                version.put(line.substring(0, colon).strip(), line.substring(colon + 1).strip());
            }
        }
        all.put("kernel", "Darwin");
        all.put("version", version.getOrDefault("ProductVersion", ""));
        all.put("release", version.getOrDefault("BuildVersion", ""));
        all.put("name", (version.getOrDefault("ProductName", "macOS") + " " + all.get("version")).strip());
        all.put("cpu", say("sysctl", "-n", "machdep.cpu.brand_string").strip());
        // Those of Apple's own processors say none.
        all.put("mhz", Long.toString(whole(say("sysctl", "-n", "hw.cpufrequency").strip()) / 1_000_000));
        all.put("maker", "Apple");
        all.put("model", say("sysctl", "-n", "hw.model").strip());
        Matcher one = SAID.matcher(say("ioreg", "-rd1", "-c", "IOPlatformExpertDevice"));
        while (one.find()) {
            if (one.group(1).equals("IOPlatformUUID")) {
                all.put("id", one.group(2));
            }
        }
        Matcher boot = SECONDS.matcher(say("sysctl", "-n", "kern.boottime"));
        all.put("boot", (boot.find() ? boot.group(1) : "0") + "000");
        String me = say("id", "-u").strip();
        String by = System.getenv("SUDO_UID");
        all.put("owner", me.equals("0") && by != null ? by : me);
        int number = (int) whole(me);
        Ids.mine(number);
        Facts.me(number);
        return all;
    }

    @Override
    public String machine(String key) throws IOException, InterruptedException {
        return machine.get().getOrDefault(key, "");
    }

    @Override
    public long boot() throws IOException, InterruptedException {
        return whole(machine("boot"));
    }

    @Override
    public List<Task> tasks() throws IOException, InterruptedException {
        return tasks.get();
    }

    @Override
    public List<Hole> holes() throws IOException, InterruptedException {
        return holes.get();
    }

    @Override
    public List<Card> cards() throws IOException, InterruptedException {
        return cards.get();
    }

    @Override
    public List<Way> ways() throws IOException, InterruptedException {
        return ways.get();
    }

    private int ps(Call call) throws IOException, InterruptedException {
        return new Ps(this, whole(say("sysctl", "-n", "hw.memsize").strip())).run(call);
    }

    private List<Task> readTasks() throws IOException, InterruptedException {
        people.known();
        Map<Long, String> held = launchd.byProcess();
        Map<Long, String> lines = new HashMap<>();
        for (String line : say("ps", "-axww", "-o", "pid=", "-o", "args=").split("\n")) {
            String[] part = line.strip().split("\\s+", 2);
            lines.put(whole(part[0]), part.length > 1 ? part[1] : "");
        }
        List<Task> all = new ArrayList<>();
        for (String line : say("ps", "-axww", "-o", "pid=", "-o", "ppid=", "-o", "rss=", "-o", "vsz=", "-o", "time=", "-o", "user=", "-o", "lstart=", "-o", "comm=").split("\n")) {
            Task task = task(line, lines, held);
            if (task != null) {
                all.add(task);
            }
        }
        return all;
    }

    /** One line of its {@code ps}: a moment takes five words of it, and the name of the program may have spaces. */
    static Task task(String line, Map<Long, String> lines, Map<Long, String> held) {
        String[] part = line.strip().split("\\s+", 12);
        if (part.length < 12) {
            return null;
        }
        long pid = whole(part[0]);
        long born;
        try {
            born = LocalDateTime.parse(String.join(" ", List.of(part).subList(6, 11)), BORN).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        } catch (java.time.DateTimeException odd) {
            born = 0;
        }
        String program = part[11].strip();
        String name = program.substring(program.lastIndexOf('/') + 1).replace(' ', '_');
        String said = lines.getOrDefault(pid, "").strip();
        // Its own name stands for where it is when that has spaces in it.
        String how = said.isEmpty() ? name : program.indexOf(' ') >= 0 && said.startsWith(program) ? name + said.substring(program.length()) : said;
        return new Task(pid, whole(part[1]), Bytes.in(part[5]), Bytes.in(name), Bytes.in(how), program.startsWith("/") ? Bytes.in(program) : "", born,
                whole(part[2]) * 1024, whole(part[3]) * 1024, busy(part[4]), 0, 0, held.getOrDefault(pid, ""));
    }

    /** {@code 12:34.56}, or {@code 1:12:34.56} and {@code 2-01:12:34}, in milliseconds. */
    static long busy(String said) {
        long days = 0;
        String text = said;
        int dash = text.indexOf('-');
        if (dash > 0) {
            days = whole(text.substring(0, dash));
            text = text.substring(dash + 1);
        }
        double seconds = 0;
        for (String part : text.split(":")) {
            try {
                seconds = seconds * 60 + Double.parseDouble(part.replace(',', '.'));
            } catch (NumberFormatException odd) {
                return 0;
            }
        }
        return days * 86_400_000 + Math.round(seconds * 1000);
    }

    // Its network

    private List<Hole> readHoles() throws InterruptedException {
        Map<String, Long> by = Sockets.holders(say("lsof", "-nP", "-iTCP", "-iUDP", "-F", "pPn"));
        String said = say("netstat", "-anW");
        return Sockets.read(said.contains("tcp") || said.contains("udp") ? said : say("netstat", "-an"), by);
    }

    /** What its cards are called by the settings, such as Wi-Fi. */
    private Map<String, String> readPorts() throws InterruptedException {
        Map<String, String> all = new HashMap<>();
        Matcher one = PORT.matcher(say("networksetup", "-listallhardwareports"));
        while (one.find()) {
            all.put(one.group(2), one.group(1).strip());
        }
        return all;
    }

    private List<Card> readCards() throws IOException, InterruptedException {
        Map<String, long[]> counted = Sockets.counters(say("netstat", "-ibn"));
        Map<String, String> gates = new HashMap<>();
        for (String line : say("netstat", "-rn").split("\n")) {
            String[] part = line.strip().split("\\s+");
            if (part[0].equals("default") && part.length > 3) {
                for (int i = 3; i < part.length; i++) {
                    if (part[i].matches("[a-z]+\\d+")) {
                        gates.merge(part[i], part[1].replaceFirst("%.*", ""), (before, more) -> before + "," + more);
                        break;
                    }
                }
            }
        }
        List<String> dns = new ArrayList<>();
        String domain = "";
        for (String line : Files.isReadable(Path.of("/etc/resolv.conf")) ? Files.readAllLines(Path.of("/etc/resolv.conf")) : List.<String>of()) {
            String[] part = line.strip().split("\\s+");
            if (part.length > 1 && part[0].equals("nameserver")) {
                dns.add(part[1]);
            } else if (part.length > 1 && (part[0].equals("search") || part[0].equals("domain"))) {
                domain = part[1];
            }
        }
        List<Card> all = new ArrayList<>();
        try {
            for (NetworkInterface one : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                String name = one.getName();
                List<String> addresses = new ArrayList<>();
                for (InterfaceAddress address : one.getInterfaceAddresses()) {
                    addresses.add(address.getAddress().getHostAddress().replaceFirst("%.*", "") + "/" + address.getNetworkPrefixLength());
                }
                // It has a dozen of its own that carry nothing.
                if (addresses.isEmpty() || !one.isLoopback() && !gates.containsKey(name) && addresses.stream().allMatch(each -> each.startsWith("fe80:"))) {
                    continue;
                }
                String says = ports.get().getOrDefault(name, "");
                long[] n = counted.getOrDefault(name, new long[6]);
                String kind = one.isLoopback() ? "Loopback" : says.equals("Wi-Fi") ? "Wireless80211" : name.startsWith("utun") || name.startsWith("ipsec") ? "Tunnel" : "Ethernet";
                byte[] mac = one.getHardwareAddress();
                List<String> letters = new ArrayList<>();
                for (byte b : mac == null ? new byte[0] : mac) {
                    letters.add(String.format("%02x", b));
                }
                String by = gates.get(name);
                all.add(new Card(one.getIndex(), Bytes.in(name), Bytes.in(says), kind, one.isUp(), String.join(":", letters), one.getMTU(), 0, n[2], n[0], n[1], 0,
                        n[5], n[3], n[4], 0, addresses, by == null ? List.of() : List.of(by.split(",")), by == null ? List.of() : dns, Bytes.in(domain)));
            }
        } catch (SocketException none) {
            throw new IOException(none.getMessage(), none);
        }
        all.sort(Comparator.comparingInt(Card::index));
        return all;
    }

    private List<Way> readWays() throws IOException, InterruptedException {
        return Sockets.ways(say("netstat", "-rn"), cards());
    }

    // Its firewall

    /**
     * The firewall of a Mac lets programs in, not ports: whether it is at work is told, never what it would do of a port.
     */
    private int ufw(Call call) throws IOException, InterruptedException {
        String wall = "/usr/libexec/ApplicationFirewall/socketfilterfw";
        List<String> words = new ArrayList<>(call.args());
        words.removeIf(word -> word.startsWith("--"));
        String verb = words.isEmpty() ? "" : words.get(0);
        switch (verb) {
            case "status" -> {
                String said = say(wall, "--getglobalstate");
                Matcher state = Pattern.compile("State = (\\d)").matcher(said);
                if (!state.find()) {
                    return call.fail("ERROR: " + (said.isBlank() ? "no answer" : Bytes.in(said.strip())));
                }
                call.line("Status: " + (state.group(1).equals("0") ? "inactive" : "active") + "\nKeeper: macOS");
                return 0;
            }
            case "enable", "disable" -> {
                String why = tell(wall, "--setglobalstate", verb.equals("enable") ? "on" : "off");
                return why.isEmpty() ? 0 : call.fail("ERROR: " + why);
            }
            default -> {
                return call.fail("ERROR: the firewall of macOS lets programs in, not ports");
            }
        }
    }

    static long whole(String number) {
        try {
            return number.isEmpty() ? 0 : Long.parseLong(number.strip());
        } catch (NumberFormatException odd) {
            return 0;
        }
    }
}
