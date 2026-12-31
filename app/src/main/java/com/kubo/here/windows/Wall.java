package com.kubo.here.windows;

import com.kubo.here.Kept;
import com.kubo.here.sh.Bytes;
import com.kubo.here.sh.Call;
import com.kubo.here.sh.Disk;
import com.kubo.here.system.Card;
import com.kubo.here.system.Hole;
import com.kubo.here.system.Task;

import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The firewall of Windows, asked and told as {@code ufw} is.
 *
 * <p>Most of its rules let a program in rather than a port. What is said here is what they come to: the ports they name,
 * and those the programs they name answer on now. One that lets in a program which answers nowhere opens nothing.
 */
final class Wall {

    private static final int TCP = 6;
    private static final int UDP = 17;
    /** The name Kubo gives to what closes a port: it ends with the moment. */
    private static final Pattern LATE = Pattern.compile("kubo-close-.*-(\\d{9,11})");

    /**
     * @param ports as Windows writes them: {@code *}, {@code 80,443}, {@code 5000-5010} or a word such as {@code RPC}
     * @param from  who it is about: {@code *}, {@code LocalSubnet} or addresses
     */
    record Rule(boolean lets, int protocol, String ports, String app, String service, String from, String profiles, String name, String says) {

        /** All that tells it from another: Windows lets several bear the same name. */
        String mark() {
            return (lets ? 1 : 0) + "|" + protocol + "|" + ports + "|" + app + "|" + service + "|" + from + "|" + profiles;
        }

        boolean anyPort() {
            return ports.isEmpty() || ports.equals("*");
        }
    }

    private record State(boolean on, boolean shut, boolean out, List<Rule> rules) {
    }

    private final Windows windows;
    private final Kept<State> state;
    /** The number each rule was given the first time it was told: it keeps it, whatever comes and goes meanwhile. */
    private final Map<String, Integer> numbers = new HashMap<>();
    private final Map<Integer, Rule> numbered = new HashMap<>();

    Wall(Windows windows) {
        this.windows = windows;
        this.state = new Kept<>(Duration.ofSeconds(4), this::read);
    }

    private State read() throws IOException, InterruptedException {
        boolean on = false;
        boolean shut = true;
        boolean out = true;
        List<Rule> rules = new ArrayList<>();
        for (String line : windows.power().lines("wall")) {
            String[] part = line.split("\t", -1);
            if (part[0].equals("now") && part.length >= 6) {
                on = part[2].equals("1");
                shut = part[3].equals("0") || part[5].equals("1");
                out = part[4].equals("1");
            } else if (part[0].equals("rule") && part.length >= 10) {
                rules.add(new Rule(part[1].equals("1"), (int) Windows.whole(part[2]), part[3].replaceAll(",$", ""), part[4], part[5], part[6], part[7],
                        part[8], part[9]));
            }
        }
        return new State(on, shut, out, rules);
    }

    int ufw(Call call) throws IOException, InterruptedException {
        List<String> words = new ArrayList<>(call.args());
        words.removeIf(word -> word.equals("--force"));
        String verb = words.isEmpty() ? "" : words.remove(0);
        if (verb.equals("insert") && words.size() > 1) {
            words.remove(0);
            verb = words.remove(0);
        } else if (verb.equals("prepend") && !words.isEmpty()) {
            // Windows looks at what it refuses first, wherever it is written.
            verb = words.remove(0);
        }
        try {
            return switch (verb) {
                case "status" -> status(call, words.contains("verbose"));
                case "enable", "disable" -> {
                    windows.power().read("wall-do", verb.equals("enable") ? "on" : "off");
                    call.line("Firewall " + (verb.equals("enable") ? "is active and enabled on system startup" : "stopped and disabled on system startup"));
                    yield 0;
                }
                case "reload" -> 0;
                case "allow", "deny", "reject" -> add(call, !verb.equals("allow"), words);
                case "delete" -> delete(call, words);
                case "version", "--version" -> {
                    call.line("ufw 0 (Windows " + windows.machine("version") + ")");
                    yield 0;
                }
                default -> call.fail("ERROR: Invalid syntax");
            };
        } catch (Power.Refused refused) {
            return Windows.refused(call, windows.elevated() ? "ERROR: " + refused.getMessage() : "ERROR: You need to be root to run this script");
        } finally {
            if (!verb.equals("status")) {
                state.forget();
            }
        }
    }

    // What it lets in

    private int status(Call call, boolean verbose) throws IOException, InterruptedException {
        State now = state.get();
        call.line("Status: " + (now.on() ? "active" : "inactive"));
        call.line("Keeper: Windows");
        if (!now.on()) {
            return 0;
        }
        if (verbose) {
            call.line("Default: " + (now.shut() ? "deny" : "allow") + " (incoming), " + (now.out() ? "allow" : "deny") + " (outgoing), disabled (routed)");
        }
        call.line("");
        List<Hole> holes = windows.holes();
        Map<Long, Task> tasks = new HashMap<>();
        windows.tasks().forEach(one -> tasks.put(one.pid(), one));
        // What is refused wins over what is let in: it is said first, as the first that speaks of a port decides.
        for (boolean lets : new boolean[]{false, true}) {
            for (Rule rule : now.rules()) {
                if (rule.lets() == lets) {
                    tell(call, rule, holes, tasks);
                }
            }
        }
        return 0;
    }

    private void tell(Call call, Rule rule, List<Hole> holes, Map<Long, Task> tasks) throws IOException, InterruptedException {
        Set<String> to = new LinkedHashSet<>();
        boolean one = rule.app().isEmpty() && rule.service().isEmpty();
        for (int protocol : new int[]{TCP, UDP}) {
            if (rule.protocol() != protocol && rule.protocol() != 256) {
                continue;
            }
            String kind = protocol == TCP ? "/tcp" : "/udp";
            if (one && !rule.anyPort()) {
                String numbers = rule.ports().replace(" ", "").replace('-', ':');
                if (numbers.matches("[\\d,:]+")) {
                    to.add(numbers + kind);
                }
                continue;
            }
            if (one) {
                to.add(rule.protocol() == 256 ? "Anywhere" : "Anywhere" + kind);
                continue;
            }
            Set<Integer> open = new TreeSet<>();
            for (Hole hole : holes) {
                if (hole.tcp() == (protocol == TCP) && (hole.state().equals("LISTEN") || hole.state().equals("UNCONN")) && !own(hole.local())
                        && named(rule.ports(), hole.port()) && its(rule, tasks.get(hole.pid()), hole.pid())) {
                    open.add(hole.port());
                }
            }
            // One line for each few: a program may answer on a great many.
            List<Integer> all = new ArrayList<>(open);
            for (int i = 0; i < all.size(); i += 8) {
                to.add(String.join(",", all.subList(i, Math.min(all.size(), i + 8)).stream().map(String::valueOf).toList()) + kind);
            }
        }
        if (to.isEmpty()) {
            return;
        }
        int number = number(rule);
        for (String where : to) {
            for (String from : from(rule.from())) {
                call.line(String.format(Locale.ROOT, "[%2d] %-26s %-10s %s", number, where, rule.lets() ? "ALLOW IN" : "DENY IN",
                        Bytes.in(String.format("%-26s # %s", from, rule.says().startsWith("kubo ") ? rule.says() : rule.name().replace('#', ' ')))));
            }
        }
    }

    private synchronized int number(Rule rule) {
        String mark = rule.name() + "|" + rule.mark();
        Integer known = numbers.get(mark);
        if (known == null) {
            known = numbers.size() + 1;
            numbers.put(mark, known);
        }
        numbered.put(known, rule);
        return known;
    }

    private static boolean own(String address) {
        return address.startsWith("127.") || address.equals("::1");
    }

    private static boolean named(String ports, int port) {
        if (ports.isEmpty() || ports.equals("*")) {
            return true;
        }
        for (String one : ports.split(",")) {
            String[] ends = one.strip().split("-", 2);
            if (ends[0].matches("\\d{1,5}") && Integer.parseInt(ends[0]) <= port && port <= Integer.parseInt(ends.length > 1 && ends[1].matches("\\d{1,5}")
                    ? ends[1] : ends[0])) {
                return true;
            }
            // The ports Windows gives by itself to what is called from afar.
            if (one.strip().equals("RPC") && port >= 49152 || one.strip().equals("RPC-EPMap") && port == 135) {
                return true;
            }
        }
        return false;
    }

    private boolean its(Rule rule, Task task, long pid) throws IOException, InterruptedException {
        if (rule.app().equalsIgnoreCase("System")) {
            return pid == 4;
        }
        if (task == null) {
            return false;
        }
        if (!rule.service().isEmpty() && !rule.service().equals("*") && windows.services().byProcess().getOrDefault(pid, List.of()).stream()
                .noneMatch(one -> one.name().equalsIgnoreCase(rule.service()))) {
            return false;
        }
        if (rule.service().equals("*") && task.unit().isEmpty()) {
            return false;
        }
        if (rule.app().isEmpty()) {
            return true;
        }
        if (task.path().isEmpty()) {
            // Windows does not say where the programs of others are: their name is all there is.
            String name = rule.app().substring(rule.app().lastIndexOf('\\') + 1).replaceFirst("(?i)\\.exe$", "").replace(' ', '_');
            return Bytes.in(name).equalsIgnoreCase(task.name());
        }
        try {
            return Disk.named(Path.of(rule.app())).equalsIgnoreCase(task.path());
        } catch (InvalidPathException odd) {
            return false;
        }
    }

    /** Who a rule is about, as many lines as it names. */
    private List<String> from(String said) throws IOException, InterruptedException {
        if (said.isEmpty() || said.equals("*")) {
            return List.of("Anywhere");
        }
        Set<String> all = new LinkedHashSet<>();
        for (String one : said.split(",")) {
            String who = one.strip();
            if (who.equalsIgnoreCase("LocalSubnet") || who.equalsIgnoreCase("LocalSubnet4")) {
                all.addAll(around());
            } else if (who.contains("/255.")) {
                String[] part = who.split("/", 2);
                all.add(part[0] + (bits(part[1]) == 32 ? "" : "/" + bits(part[1])));
            } else if (!who.isEmpty()) {
                all.add(who.replaceFirst("/(32|128)$", ""));
            }
        }
        return List.copyOf(all);
    }

    /** The network of the card this computer goes out by. */
    private List<String> around() throws IOException, InterruptedException {
        for (Card card : windows.cards()) {
            if (card.up() && !card.gates().isEmpty()) {
                for (String address : card.addresses()) {
                    if (address.indexOf(':') < 0) {
                        return List.of(com.kubo.here.system.Ip.network(address));
                    }
                }
            }
        }
        return List.of("LocalSubnet");
    }

    static int bits(String mask) {
        int count = 0;
        for (String one : mask.split("\\.")) {
            count += Integer.bitCount((int) Windows.whole(one));
        }
        return count;
    }

    // What it is told

    /** What somebody asks for: {@code 80/tcp}, or {@code from 10.0.0.4 to any port 80 proto tcp comment 'why'}. */
    private record Order(String ports, int protocol, String from, String why) {
    }

    private static Order order(List<String> words) {
        String ports = "";
        String from = "";
        String why = "";
        int protocol = 0;
        for (int i = 0; i < words.size(); i++) {
            String word = words.get(i);
            String next = i + 1 < words.size() ? words.get(i + 1) : "";
            switch (word) {
                case "in" -> { }
                case "from" -> {
                    from = next.equals("any") ? "" : next;
                    i++;
                }
                case "to" -> i++;
                case "port" -> {
                    ports = next;
                    i++;
                }
                case "proto" -> {
                    protocol = next.equals("udp") ? UDP : TCP;
                    i++;
                }
                case "comment" -> {
                    why = next;
                    i++;
                }
                default -> {
                    if (!word.matches("[\\d,:]+(/(tcp|udp))?")) {
                        return null;
                    }
                    ports = word.replaceFirst("/.*", "");
                    protocol = word.endsWith("/udp") ? UDP : word.endsWith("/tcp") ? TCP : protocol;
                }
            }
        }
        boolean sound = ports.matches("[\\d,:]*") && from.matches("[0-9a-fA-F.:/]*") && !(ports.isEmpty() && from.isEmpty());
        return sound ? new Order(ports.replace(':', '-'), protocol, from, why) : null;
    }

    private int add(Call call, boolean refuse, List<String> words) throws IOException, InterruptedException {
        Order order = order(words);
        if (order == null) {
            return call.fail("ERROR: Could not find a profile matching '" + String.join(" ", words) + "'");
        }
        for (int protocol : order.ports().isEmpty() ? new int[]{256} : order.protocol() == 0 ? new int[]{TCP, UDP} : new int[]{order.protocol()}) {
            String name = name(refuse, protocol, order);
            windows.power().read("wall-do", "add", refuse ? "0" : "1", Integer.toString(protocol), order.ports(), order.from(), Bytes.out(order.why()), name);
        }
        call.line("Rule added");
        return 0;
    }

    private static String name(boolean refuse, int protocol, Order order) {
        String kind = protocol == TCP ? "tcp" : protocol == UDP ? "udp" : "";
        return String.join(" ", ("Kubo " + (refuse ? "deny" : "allow") + " " + kind + " " + order.ports() + (order.from().isEmpty() ? "" : " from " + order.from()))
                .strip().split("\\s+"));
    }

    /**
     * Has Windows close by itself, at its hour, a port that was opened for a time. It is asked as a server is, in the words
     * of {@code systemd-run}, and nothing else is taken.
     */
    int late(Call call) throws IOException, InterruptedException {
        List<String> words = call.args();
        int unit = words.indexOf("--unit");
        Matcher end = unit < 0 || unit + 1 >= words.size() ? null : LATE.matcher(words.get(unit + 1));
        if (end == null || !end.matches()) {
            return call.fail("Failed to start transient timer unit: only what closes a port is set here");
        }
        long at = Long.parseLong(end.group(1));
        try {
            state.forget();
            int set = 0;
            for (Rule rule : state.get().rules()) {
                if (rule.lets() && rule.says().equals("kubo until " + at) && rule.name().startsWith("Kubo allow ")) {
                    windows.power().read("wall-do", "late", closer(rule.name()), closing(rule.name(), at));
                    set++;
                }
            }
            return set > 0 ? 0 : call.fail("Failed to start transient timer unit: no port is open until then");
        } catch (Power.Refused refused) {
            return Windows.refused(call, refused.getMessage());
        } finally {
            windows.jobs().forget();
        }
    }

    /** The name of the task that closes what a rule opened: wall-do.ps1 finds it the same way. */
    private static String closer(String name) {
        return "close-" + name.replaceFirst("^Kubo allow ", "").replaceAll("[^A-Za-z0-9]+", "-");
    }

    /**
     * The task that closes it. It comes back each minute from its hour on, until it is done: the computer may be off then,
     * or asleep. Only the rule that says this very end is taken away: one written since for good stays.
     */
    static String closing(String name, long at) {
        String script = "$ErrorActionPreference='Stop'; $ProgressPreference='SilentlyContinue'\n"
                + "if ([DateTimeOffset]::UtcNow.ToUnixTimeSeconds() -lt " + at + ") { exit }\n"
                + "Get-NetFirewallRule -Group 'Kubo' -ErrorAction SilentlyContinue | Where-Object { $_.DisplayName -eq '" + name + "' -and $_.Description -eq 'kubo until "
                + at + "' } | Remove-NetFirewallRule\n"
                + "$s=New-Object -ComObject Schedule.Service; $s.Connect(); $d=$s.GetFolder('\\Kubo'); $d.DeleteTask('" + closer(name) + "',0)\n"
                + "if (-not @($d.GetTasks(1)).Count -and -not @($d.GetFolders(0)).Count) { $s.GetFolder('\\').DeleteFolder('Kubo',0) }";
        Instant then = Instant.ofEpochSecond(at);
        return "<Task version=\"1.2\" xmlns=\"http://schemas.microsoft.com/windows/2004/02/mit/task\"><RegistrationInfo><Author>Kubo</Author><Description>"
                + name.replaceFirst("^Kubo allow", "Kubo closes") + "</Description></RegistrationInfo><Triggers><TimeTrigger><Repetition><Interval>PT1M</Interval></Repetition>"
                + "<StartBoundary>" + then + "</StartBoundary><EndBoundary>" + then.plus(Duration.ofDays(365)) + "</EndBoundary></TimeTrigger></Triggers>"
                + "<Principals><Principal id=\"Author\"><UserId>S-1-5-18</UserId><RunLevel>HighestAvailable</RunLevel></Principal></Principals>"
                + "<Settings><MultipleInstancesPolicy>IgnoreNew</MultipleInstancesPolicy><DisallowStartIfOnBatteries>false</DisallowStartIfOnBatteries>"
                + "<StopIfGoingOnBatteries>false</StopIfGoingOnBatteries><StartWhenAvailable>true</StartWhenAvailable><ExecutionTimeLimit>PT5M</ExecutionTimeLimit>"
                + "<DeleteExpiredTaskAfter>PT0S</DeleteExpiredTaskAfter></Settings><Actions Context=\"Author\"><Exec>"
                + "<Command>%SystemRoot%\\System32\\WindowsPowerShell\\v1.0\\powershell.exe</Command><Arguments>" + Runs.told(script) + "</Arguments></Exec></Actions></Task>";
    }

    private int delete(Call call, List<String> words) throws IOException, InterruptedException {
        List<Rule> gone = new ArrayList<>();
        if (words.size() == 1 && words.get(0).matches("\\d+") && numbered.containsKey(Integer.parseInt(words.get(0)))) {
            gone.add(numbered.get(Integer.parseInt(words.get(0))));
        } else if (words.size() > 1 && List.of("allow", "deny", "reject").contains(words.get(0))) {
            Order order = order(words.subList(1, words.size()));
            boolean lets = words.get(0).equals("allow");
            for (Rule rule : order == null ? List.<Rule>of() : state.get().rules()) {
                boolean same = rule.lets() == lets && rule.app().isEmpty() && rule.service().isEmpty()
                        && (rule.anyPort() ? "" : rule.ports().replace(" ", "")).equals(order.ports())
                        && (order.protocol() == 0 || rule.protocol() == order.protocol())
                        && (order.from().isEmpty() ? from(rule.from()).equals(List.of("Anywhere")) : from(rule.from()).equals(List.of(order.from())));
                if (same) {
                    gone.add(rule);
                }
            }
        }
        if (gone.isEmpty()) {
            return call.fail("ERROR: Could not delete non-existent rule");
        }
        for (Rule rule : gone) {
            windows.power().read("wall-do", "out", rule.name(), rule.mark());
        }
        call.line("Rule deleted");
        return 0;
    }
}
