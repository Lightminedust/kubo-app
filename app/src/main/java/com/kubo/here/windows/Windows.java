package com.kubo.here.windows;

import com.kubo.here.Here;
import com.kubo.here.Kept;
import com.kubo.here.Local;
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
import com.kubo.here.system.Netstat;
import com.kubo.here.system.Ps;
import com.kubo.here.system.Readings;
import com.kubo.here.system.Ss;
import com.kubo.here.system.Task;
import com.kubo.here.system.Way;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.charset.Charset;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** What a Windows answers in the words of a Linux. */
public final class Windows implements Local, Readings {

    private static final Charset CONSOLE = Charset.forName(System.getProperty("stdout.encoding", System.getProperty("native.encoding", "UTF-8")));

    private final com.sun.management.OperatingSystemMXBean system =
            ManagementFactory.getPlatformMXBean(com.sun.management.OperatingSystemMXBean.class);
    private final Power power = new Power();
    private final Kept<Map<String, String>> machine = Kept.always(this::readMachine);
    private final Kept<List<Task>> tasks = new Kept<>(Duration.ofMillis(1500), this::readTasks);
    private final Kept<List<Hole>> holes = new Kept<>(Duration.ofMillis(1500), this::readHoles);
    private final Kept<List<Card>> cards = new Kept<>(Duration.ofMillis(900), this::readCards);
    private final Kept<List<Way>> ways = new Kept<>(Duration.ofSeconds(3), this::readWays);
    private final Kept<long[]> pages = new Kept<>(Duration.ofSeconds(30), this::readPages);
    private final Services services = new Services(this);
    private final People people = new People(this);
    private final Wall wall = new Wall(this);
    private final Parts parts = new Parts(this);
    private final Jobs jobs = new Jobs(this);
    private final Events journal = new Events(this);
    private final Sheets papers = new Sheets(this);
    private final Map<String, Tool> tools = new HashMap<>();

    public Windows() {
        Names names = new Names(this);
        put(names::hostname, "hostname");
        put(names::uname, "uname", "arch");
        put(names::nproc, "nproc");
        put(names::getconf, "getconf");
        put(names::virtual, "systemd-detect-virt");
        put(people::id, "id");
        put(people::whoami, "whoami", "logname");
        put(people::groups, "groups");
        put(people::getent, "getent");
        put(people::sudo, "sudo");
        put(people::last, "last", "lastb");
        put(people::who, "who");
        put(new Ps(this, system.getTotalMemorySize()), "ps");
        put(new Ss(this), "ss");
        put(new Ip(this), "ip");
        put(services::systemctl, "systemctl");
        put(wall::ufw, "ufw");
        put(wall::late, "systemd-run");
        put(journal::journalctl, "journalctl");
        put(jobs::crontab, "crontab");
        put(new Runs(Runs.folder())::tell, "kubo-runs");
        put(parts::lsblk, "lsblk");
        put(parts::timedatectl, "timedatectl");
        put(call -> 0, "logger");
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
        return papers;
    }

    @Override
    public Map<String, String> environment() {
        String home = Disk.named(Path.of(System.getProperty("user.home")));
        String me = Bytes.in(Here.account());
        return Map.of("HOME", home, "USER", me, "LOGNAME", me, "SHELL", "/bin/sh", "LANG", "C.UTF-8",
                "PATH", "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin");
    }

    @Override
    public void rise(List<String> command, char[] password) throws IOException, InterruptedException {
        StringBuilder given = new StringBuilder();
        for (String word : command.subList(1, command.size())) {
            given.append(given.isEmpty() ? "" : " ").append(word.matches("[^\\s\"]+") ? word : '"' + word.replace("\"", "\\\"") + '"');
        }
        String said = power.ask("rise", Duration.ofMinutes(5), command.get(0), given.toString()).strip();
        if (!said.isEmpty()) {
            throw new IOException(said.equals("refused") ? com.kubo.here.Twin.REFUSED : said);
        }
    }

    @Override
    public void close() {
        power.close();
    }

    // What its parts ask

    Power power() {
        return power;
    }

    com.sun.management.OperatingSystemMXBean system() {
        return system;
    }

    Services services() {
        return services;
    }

    Parts parts() {
        return parts;
    }

    Jobs jobs() {
        return jobs;
    }

    People people() {
        return people;
    }

    @Override
    public String machine(String key) throws IOException, InterruptedException {
        return machine.get().getOrDefault(key, "");
    }

    @Override
    public long boot() throws IOException, InterruptedException {
        return Long.parseLong(machine("boot"));
    }

    boolean elevated() throws IOException, InterruptedException {
        return machine("elevated").equalsIgnoreCase("true");
    }

    /** What Windows may put on the disk when memory runs short, and what it put there. */
    long[] pages() throws IOException, InterruptedException {
        return pages.get();
    }

    /** Something was changed: what is asked next is read again. */
    void changed() {
        tasks.forget();
        holes.forget();
        services.forget();
        jobs.forget();
    }

    // Readings

    private Map<String, String> readMachine() throws IOException, InterruptedException {
        Map<String, String> all = new HashMap<>();
        for (String line : power.lines("machine")) {
            int equal = line.indexOf('=');
            if (equal > 0) {
                all.put(line.substring(0, equal), line.substring(equal + 1).strip());
            }
        }
        all.put("kernel", "Windows");
        String sid = all.getOrDefault("sid", "");
        int number = number(sid);
        Ids.mine(all.getOrDefault("elevated", "").equalsIgnoreCase("true") ? 0 : number);
        Facts.me(number);
        return all;
    }

    /** The number an account has among those of its computer: the last part of what Windows knows it by. */
    static int number(String sid) {
        try {
            return (int) (Long.parseLong(sid.substring(sid.lastIndexOf('-') + 1)) & 0x7fffffff);
        } catch (NumberFormatException odd) {
            return 1000;
        }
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

    private List<Way> readWays() throws IOException, InterruptedException {
        Map<String, Card> held = new HashMap<>();
        List<Way> all = new ArrayList<>();
        for (Card card : cards()) {
            card.addresses().forEach(one -> held.put(one.replaceFirst("/.*", ""), card));
            for (String gate : card.gates()) {
                if (card.up() && gate.indexOf(':') >= 0) {
                    all.add(new Way("default", gate, card.name(), "", 0));
                }
            }
        }
        // Its titles are in the language of this computer, not its numbers: where to, how much of it, who by, which card, what it costs.
        for (String line : native_("route", "print", "-4").split("\\r?\\n")) {
            String[] part = line.strip().split("\\s+");
            if (part.length < 5 || !part[0].matches("[\\d.]+") || !part[1].matches("[\\d.]+") || !held.containsKey(part[part.length - 2])) {
                continue;
            }
            int bits = Wall.bits(part[1]);
            if (bits == 32 || part[0].startsWith("127.") || part[0].startsWith("224.")) {
                continue;
            }
            String by = part[part.length - 2];
            all.add(new Way(bits == 0 ? "default" : part[0] + "/" + bits, part[2].matches("[\\d.]+") ? part[2] : "", held.get(by).name(), by,
                    (int) whole(part[part.length - 1])));
        }
        all.sort(java.util.Comparator.comparing((Way one) -> !one.to().equals("default")).thenComparingInt(Way::cost));
        return all;
    }

    /** How each process was started, by its number and when: that does not change, and takes Windows long to say. */
    private Map<String, String[]> started = Map.of();

    private synchronized List<Task> readTasks() throws IOException, InterruptedException {
        machine.get();
        Map<Long, List<Services.Service>> held = services.byProcess();
        List<String[]> now = new ArrayList<>();
        List<String> strangers = new ArrayList<>();
        for (String line : power.lines("processes")) {
            String[] part = line.split("\t", -1);
            if (part.length >= 11) {
                now.add(part);
                if (!started.containsKey(part[0] + "|" + part[3])) {
                    strangers.add(part[0]);
                }
            }
        }
        Map<String, String[]> told = new HashMap<>();
        if (!strangers.isEmpty()) {
            for (String line : power.lines("commands", strangers.size() > 30 ? new String[0] : strangers.toArray(String[]::new))) {
                String[] part = line.split("\t", 3);
                told.put(part[0], part);
            }
        }
        Map<String, String[]> known = new HashMap<>();
        List<Task> all = new ArrayList<>();
        for (String[] part : now) {
            String key = part[0] + "|" + part[3];
            // One that ended meanwhile left nothing to say of itself.
            String[] how = started.containsKey(key) ? started.get(key) : told.getOrDefault(part[0], new String[]{part[0], "", ""});
            known.put(key, how);
            long pid = whole(part[0]);
            String name = Bytes.in(part[2].toLowerCase(java.util.Locale.ROOT).endsWith(".exe") ? part[2].substring(0, part[2].length() - 4) : part[2])
                    .replace(' ', '_');
            List<Services.Service> of = held.getOrDefault(pid, List.of());
            String command = how[2].strip();
            String from = part[9].isEmpty() ? how[1] : part[9];
            String path = from.isEmpty() || from.startsWith("\\") ? "" : Disk.named(Path.of(from));
            all.add(new Task(pid, whole(part[1]), whose(pid, part[10], (int) whole(part[7]), of), name, command.isEmpty() ? name : said(command, name), path,
                    whole(part[3]), whole(part[4]), whole(part[5]), whole(part[6]) / 10_000, (int) whole(part[8]), (int) whole(part[7]),
                    of.isEmpty() ? "" : of.get(0).unit()));
        }
        started = known;
        return all;
    }

    /** Whose a process is: Windows only says it for those this account may look at. */
    private static String whose(long pid, String said, int session, List<Services.Service> services) {
        if (!said.isEmpty()) {
            String name = Bytes.in(said.substring(said.lastIndexOf('\\') + 1).replace(' ', '_'));
            // The system's own accounts have a name in each language.
            return said.startsWith("NT \\") ? services.isEmpty() ? name : services.get(0).account() : name;
        }
        if (!services.isEmpty()) {
            return services.get(0).account();
        }
        return pid == 4 || session == 0 ? "SYSTEM" : "-";
    }

    /** How a program was started, with its name in the place of where it is when that has spaces in it. */
    private static String said(String command, String name) {
        String program;
        String rest;
        if (command.startsWith("\"")) {
            int end = command.indexOf('"', 1);
            program = end < 0 ? command.substring(1) : command.substring(1, end);
            rest = end < 0 ? "" : command.substring(end + 1);
        } else {
            int end = command.indexOf(' ');
            program = end < 0 ? command : command.substring(0, end);
            rest = end < 0 ? "" : command.substring(end);
        }
        boolean whole = program.indexOf('\\') >= 0 && program.indexOf(' ') < 0;
        return (whole ? Disk.named(program.replace("\\\\?\\", "")) : name) + Bytes.in(rest);
    }

    private List<Hole> readHoles() throws IOException, InterruptedException {
        return Netstat.read(native_("netstat", "-ano"));
    }

    private long[] readPages() throws IOException, InterruptedException {
        long[] all = new long[2];
        for (String line : power.ask("Get-CimInstance Win32_PageFileUsage | ForEach-Object { '{0} {1}' -f $_.AllocatedBaseSize, $_.CurrentUsage }",
                Duration.ofSeconds(20)).lines().toList()) {
            String[] part = line.strip().split(" ");
            all[0] += whole(part[0]) << 20;
            all[1] += whole(part[1]) << 20;
        }
        return all;
    }

    private List<Card> readCards() throws IOException, InterruptedException {
        List<Card> all = new ArrayList<>();
        for (String line : power.lines("cards")) {
            String[] part = line.split("\t", -1);
            // Windows keeps some for itself, which carry nothing and are shown nowhere.
            if (part.length < 20 || part[15].contains("Wi-Fi Direct Virtual Adapter") || part[1].equals("Tunnel") && !part[2].equals("Up")) {
                continue;
            }
            all.add(new Card((int) whole(part[12]), Bytes.in(part[0]), Bytes.in(part[15]), part[1], part[2].equals("Up"), mac(part[3]),
                    (int) Math.max(0, whole(part[13])), Math.max(0, whole(part[14])), whole(part[4]), whole(part[5]), whole(part[6]), whole(part[7]),
                    whole(part[8]), whole(part[9]), whole(part[10]), whole(part[11]), list(part[16]), list(part[17]), list(part[18]), Bytes.in(part[19])));
        }
        return all;
    }

    private static List<String> list(String text) {
        return text.isBlank() ? List.of() : List.of(text.replaceAll("%\\d+", "").split(","));
    }

    private static String mac(String text) {
        return text.length() < 12 ? "" : text.substring(0, 12).replaceAll("(..)(?!$)", "$1:").toLowerCase(java.util.Locale.ROOT);
    }

    static long whole(String number) {
        try {
            return number.isEmpty() ? 0 : Long.parseLong(number);
        } catch (NumberFormatException odd) {
            return 0;
        }
    }

    /** What a program of Windows itself says. */
    static String native_(String... command) throws IOException, InterruptedException {
        Process program = new ProcessBuilder(command).redirectErrorStream(true).start();
        try {
            program.getOutputStream().close();
            String said = new String(program.getInputStream().readAllBytes(), CONSOLE);
            program.waitFor();
            return said;
        } finally {
            program.destroy();
        }
    }

    /** What somebody without the rights is told, as a Linux tells it. */
    static int refused(Call call, String why) {
        return call.fail(oneLine(why));
    }

    static String oneLine(String why) {
        return Bytes.in(why.strip().replaceAll("\\s+", " "));
    }
}
