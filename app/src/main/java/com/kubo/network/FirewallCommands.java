package com.kubo.network;

import com.kubo.model.network.Firewall;
import com.kubo.model.network.FirewallRule;
import com.kubo.model.network.FirewallRule.Place;
import com.kubo.model.network.FirewallRule.Way;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reading whichever firewall a Linux server happens to run.
 *
 * <p>There is no single answer: Debian and Ubuntu usually front iptables with UFW, Red Hat and its family run
 * firewalld, and many machines have nothing but raw nftables or iptables. Kubo looks for them in that order and
 * reads the first one it finds. Where a ruleset is in a shape it does not understand it returns
 * {@link Firewall.State#UNRECOGNISED} rather than an empty rule list, because an empty rule list reads on screen as
 * "nothing is filtered" and that would be a lie.
 *
 * <p>Every command here only reads.
 */
public final class FirewallCommands {

    /** Which firewall tools exist, most specific first. One line each, so the order of the answer is the order below. */
    public static final String DETECT = "for T in ufw firewall-cmd nft iptables; do "
            + "command -v \"$T\" >/dev/null 2>&1 && printf '%s\\n' \"$T\"; done; true";

    /** By which interface one comes from the internet: a rule bound to another one opens nothing to it. */
    private static final String OUTWARD = "ip -o route show default 2>/dev/null; ip -o -6 route show default 2>/dev/null; ";

    /** UFW's numbered rules. Needs root; the caller wraps it. */
    /**
     * The default policy line, then the numbered rules. {@code status numbered} alone does not print the
     * defaults, and they are the answer for every port no rule names. {@code LC_ALL=C} because UFW translates
     * its output, and this reads the English words.
     */
    public static final String UFW = OUTWARD + "LC_ALL=C ufw status verbose | grep -i '^default:'; LC_ALL=C ufw status numbered";

    /** firewalld: whether it is running, then all its zones. Needs root on most servers. */
    public static final String FIREWALLD = FirewalldReading.READ;

    /** The whole nftables ruleset. Needs root. */
    public static final String NFTABLES = OUTWARD + "nft list ruleset 2>/dev/null";

    /** The iptables filter table as rules. Needs root. */
    public static final String IPTABLES = OUTWARD + "iptables -S 2>/dev/null";

    /**
     * Whether a firewall is running, asked in the two ways that work without root.
     *
     * <p>The rules themselves live in root-only files and cannot be had any other way. But whether the thing is
     * switched on can be: systemd answers read-only queries to anyone, and Debian ships {@code /etc/ufw/ufw.conf}
     * world-readable. Knowing "it is running, I just cannot see its rules" is worth a great deal more to someone
     * than "I have no idea".
     */
    /**
     * Switches the firewall on.
     *
     * <p>{@code --force} is there because a session with no terminal cannot answer UFW's own
     * "this may disrupt existing ssh connections, proceed?". Skipping a question is only acceptable when
     * somebody else asks it, which is what {@link Firewall#ifSwitchedOn} is for.
     *
     * <p>firewalld goes through systemd with {@code --now}, so it starts and also comes back after a reboot.
     * Starting a firewall that will be gone at the next restart is worse than not starting it, because it looks
     * as though something was done.
     *
     * @throws IllegalArgumentException for a tool Kubo has no switch for
     */
    public static String switchOn(Firewall.Kind kind) {
        return switch (kind) {
            case UFW, WINDOWS, MAC -> "ufw --force enable";
            case FIREWALLD -> "systemctl enable --now firewalld";
            default -> throw new IllegalArgumentException("Kubo has no switch for " + kind);
        };
    }

    /**
     * Switches the firewall off. The rules stay written down; only the enforcing stops.
     *
     * @throws IllegalArgumentException for a tool Kubo has no switch for
     */
    public static String switchOff(Firewall.Kind kind) {
        return switch (kind) {
            case UFW, WINDOWS, MAC -> "ufw disable";
            case FIREWALLD -> "systemctl disable --now firewalld";
            default -> throw new IllegalArgumentException("Kubo has no switch for " + kind);
        };
    }

    public static String liveness(Firewall.Kind kind) {
        String service = switch (kind) {
            case UFW -> "ufw";
            case FIREWALLD -> "firewalld";
            case NFTABLES -> "nftables";
            default -> "";
        };
        if (service.isEmpty()) {
            return "echo UNKNOWN";
        }
        return "if command -v systemctl >/dev/null 2>&1; then "
                + "printf 'SERVICE %s\n' \"$(systemctl is-active " + service + " 2>/dev/null)\"; fi; "
                + "if [ -r /etc/ufw/ufw.conf ]; then grep -i '^ENABLED' /etc/ufw/ufw.conf | head -n1; fi";
    }

    /** What {@link #liveness} could tell. */
    public enum Liveness { RUNNING, STOPPED, UNKNOWN }

    /**
     * Reads {@link #liveness}. Two sources may disagree — the unit can be inactive while rules are still loaded in
     * the kernel — so anything short of both saying "off" is not treated as off.
     */
    public static Liveness parseLiveness(String output) {
        String text = output == null ? "" : output.toLowerCase(Locale.ROOT);
        boolean serviceOn = text.contains("service active");
        boolean serviceOff = text.contains("service inactive") || text.contains("service failed");
        boolean configOn = text.contains("enabled=yes");
        boolean configOff = text.contains("enabled=no");
        if (serviceOn || configOn) {
            return Liveness.RUNNING;
        }
        if (serviceOff && configOff) {
            return Liveness.STOPPED;
        }
        return Liveness.UNKNOWN;
    }

    private static final Pattern UFW_RULE = Pattern.compile("^\\[\\s*(\\d+)]\\s+(.*)$");
    private static final Pattern UFW_ACTION =
            Pattern.compile("\\b(ALLOW|DENY|REJECT|LIMIT)\\b(\\s+(?:IN|OUT|FWD))?", Pattern.CASE_INSENSITIVE);
    private static final Pattern PORTS_IN_RULE = Pattern.compile("(\\d{1,5})(?::(\\d{1,5}))?");
    private static final Pattern IPTABLES_DPORT = Pattern.compile("--dport[s]?\\s+(\\d{1,5})(?::(\\d{1,5}))?");
    private static final Pattern IPTABLES_POLICY = Pattern.compile("^-P\\s+INPUT\\s+(\\S+)");
    private static final Pattern NFT_DPORT = Pattern.compile("dport\\s*\\{?\\s*([0-9,\\s-]+)}?");
    private static final Pattern IPTABLES_FROM = Pattern.compile("(?<!! )-s (\\S+)");
    private static final Pattern IPTABLES_BY = Pattern.compile("(?<!! )-i (\\S+)");
    private static final Pattern NFT_FROM = Pattern.compile("\\bip6? saddr ([0-9A-Fa-f][^\\s{]*)");
    private static final Pattern NFT_BY = Pattern.compile("\\biif(?:name)? \"?([\\w.-]+)\"?");

    /**
     * The service names firewalld uses for the ports that matter on a server. A zone usually names services rather
     * than numbers, and "ssh" tells the user nothing about whether 22 is open.
     */
    static final Map<String, Integer> SERVICE_PORTS = Map.ofEntries(
            Map.entry("ssh", 22), Map.entry("http", 80), Map.entry("https", 443), Map.entry("dns", 53),
            Map.entry("smtp", 25), Map.entry("smtps", 465), Map.entry("submission", 587),
            Map.entry("imap", 143), Map.entry("imaps", 993), Map.entry("pop3", 110), Map.entry("pop3s", 995),
            Map.entry("ftp", 21), Map.entry("mysql", 3306), Map.entry("postgresql", 5432),
            Map.entry("redis", 6379), Map.entry("mongodb", 27017), Map.entry("memcache", 11211),
            Map.entry("cockpit", 9090), Map.entry("samba", 445), Map.entry("rdp", 3389),
            Map.entry("ntp", 123), Map.entry("http-alt", 8080), Map.entry("proxy-http", 8080),
            Map.entry("elasticsearch", 9200), Map.entry("nfs", 2049), Map.entry("tftp", 69));

    private FirewallCommands() {
    }

    /**
     * The firewall tools the server has, in the order Kubo should try them.
     */
    public static List<Firewall.Kind> parseTools(String output) {
        List<Firewall.Kind> kinds = new ArrayList<>();
        for (String raw : output == null ? List.<String>of() : output.lines().toList()) {
            switch (raw.strip()) {
                case "ufw" -> kinds.add(Firewall.Kind.UFW);
                case "firewall-cmd" -> kinds.add(Firewall.Kind.FIREWALLD);
                case "nft" -> kinds.add(Firewall.Kind.NFTABLES);
                case "iptables" -> kinds.add(Firewall.Kind.IPTABLES);
                default -> {
                }
            }
        }
        return List.copyOf(kinds);
    }

    // UFW

    /**
     * Reads {@code ufw status numbered}.
     */
    public static Firewall parseUfw(String output) {
        String text = output == null ? "" : output;
        String upper = text.toUpperCase(Locale.ROOT);
        // On the computer Kubo runs on, Windows answers in its place: each of its rules is for IPv4 and for IPv6 at once.
        boolean windows = upper.contains("KEEPER: WINDOWS");
        // That of a Mac lets programs in: what it would do of a port is not known.
        boolean mac = upper.contains("KEEPER: MACOS");
        Firewall.Kind kind = windows ? Firewall.Kind.WINDOWS : mac ? Firewall.Kind.MAC : Firewall.Kind.UFW;
        if (upper.contains("STATUS: INACTIVE")) {
            return Firewall.of(kind, Firewall.State.INACTIVE);
        }
        if (!upper.contains("STATUS: ACTIVE")) {
            return Firewall.of(kind, Firewall.State.UNREADABLE);
        }
        if (mac) {
            return Firewall.of(kind, Firewall.State.UNRECOGNISED);
        }
        Set<String> out = FirewalldReading.outward(text.lines().toList());
        List<FirewallRule> rules = new ArrayList<>();
        for (String raw : text.lines().toList()) {
            Matcher matcher = UFW_RULE.matcher(raw.strip());
            if (!matcher.matches()) {
                continue;
            }
            int index = Integer.parseInt(matcher.group(1));
            String rest = matcher.group(2).strip();
            // "22/tcp                     ALLOW IN    Anywhere". Splitting around the verb rather than on column
            // widths keeps this working whatever spacing UFW uses.
            Matcher verb = UFW_ACTION.matcher(rest);
            if (!verb.find()) {
                continue;
            }
            String to = rest.substring(0, verb.start()).strip();
            String from = rest.substring(verb.end()).strip();
            boolean v6 = to.contains("(v6)") || from.contains("(v6)");
            String way = verb.group(2) == null ? "" : verb.group(2).strip().toUpperCase(Locale.ROOT);
            Place place = Place.of(way.equals("OUT") ? Way.OUT : way.equals("FWD") ? Way.THROUGH : Way.IN, to, out);
            rules.add(new FirewallRule(index, to, FirewallRule.Action.parse(verb.group(1)), from, v6, portsIn(to),
                    windows ? new Place(place.way(), place.links(), place.outside(), "", "", place.protocol(), true) : place));
        }
        return new Firewall(kind, Firewall.State.ACTIVE, rules, ufwDefaults(text));
    }

    /**
     * "Default: deny (incoming), allow (outgoing), disabled (routed)" read into its three parts. Unknown parts are
     * left empty rather than guessed.
     */
    static Firewall.Defaults ufwDefaults(String output) {
        for (String line : output.lines().toList()) {
            String text = line.strip();
            if (!text.toLowerCase(Locale.ROOT).startsWith("default:")) {
                continue;
            }
            String incoming = "";
            String outgoing = "";
            String routed = "";
            for (String part : text.substring("default:".length()).split(",")) {
                String[] words = part.strip().split(BACKSLASH + "s+");
                if (words.length < 2) {
                    continue;
                }
                String policy = words[0];
                String direction = words[1].replace("(", "").replace(")", "").toLowerCase(Locale.ROOT);
                switch (direction) {
                    case "incoming" -> incoming = policy;
                    case "outgoing" -> outgoing = policy;
                    case "routed" -> routed = policy;
                    default -> {
                        // Nothing else is printed on this line.
                    }
                }
            }
            return new Firewall.Defaults(incoming, outgoing, routed);
        }
        return Firewall.Defaults.unknown();
    }

    private static final String BACKSLASH = String.valueOf((char) 92);

    /**
     * The ports UFW's application profiles stand for, for the ones every Ubuntu and Debian server ships. A rule
     * written as "OpenSSH" named no port, so Kubo could not tell it opened 22, which is the one rule nobody
     * should delete without knowing that.
     */
    private static final java.util.Map<String, List<Integer>> PROFILES = java.util.Map.ofEntries(
            java.util.Map.entry("openssh", List.of(22)),
            java.util.Map.entry("nginx full", List.of(80, 443)),
            java.util.Map.entry("nginx http", List.of(80)),
            java.util.Map.entry("nginx https", List.of(443)),
            java.util.Map.entry("nginx quic", List.of(443)),
            java.util.Map.entry("apache", List.of(80)),
            java.util.Map.entry("apache full", List.of(80, 443)),
            java.util.Map.entry("apache secure", List.of(443)),
            java.util.Map.entry("www", List.of(80)),
            java.util.Map.entry("www full", List.of(80, 443)),
            java.util.Map.entry("www secure", List.of(443)),
            java.util.Map.entry("postfix", List.of(25)),
            java.util.Map.entry("postfix smtps", List.of(465)),
            java.util.Map.entry("postfix submission", List.of(587)),
            java.util.Map.entry("dovecot imap", List.of(143)),
            java.util.Map.entry("dovecot secure imap", List.of(993)),
            java.util.Map.entry("bind9", List.of(53)),
            java.util.Map.entry("samba", List.of(137, 138, 139, 445)),
            java.util.Map.entry("cups", List.of(631)));

    /** The ports of a known application profile, or empty when this is not one. */
    static List<Integer> profilePorts(String destination) {
        String name = destination.replace("(v6)", "").strip().toLowerCase(Locale.ROOT);
        return PROFILES.getOrDefault(name, List.of());
    }

    // firewalld

    /** Reads {@link #FIREWALLD}: every zone, and by where one has to come for it to be about them. */
    public static Firewall parseFirewalld(String output) {
        return FirewalldReading.read(output);
    }

    // iptables and nftables

    /**
     * Reads {@code iptables -S}. A chain whose policy is ACCEPT and that drops nothing is not filtering, whatever
     * rules it carries; saying so is more useful than listing accept rules that change nothing.
     */
    public static Firewall parseIptables(String output) {
        Set<String> out = outward(output);
        String text = rules(output);
        if (text.isEmpty()) {
            return Firewall.of(Firewall.Kind.IPTABLES, Firewall.State.UNREADABLE);
        }
        String policy = "";
        boolean dropsAnything = false;
        List<FirewallRule> rules = new ArrayList<>();
        int index = 1;
        for (String raw : text.lines().toList()) {
            String line = raw.strip();
            Matcher policyMatch = IPTABLES_POLICY.matcher(line);
            if (policyMatch.find()) {
                policy = policyMatch.group(1).toUpperCase(Locale.ROOT);
                continue;
            }
            if (!line.startsWith("-A INPUT")) {
                continue;
            }
            String target = targetOf(line);
            if (target.equals("DROP") || target.equals("REJECT")) {
                dropsAnything = true;
            }
            Matcher dport = IPTABLES_DPORT.matcher(line);
            if (!dport.find()) {
                continue;
            }
            List<Integer> ports = range(dport.group(1), dport.group(2));
            FirewallRule.Action action = FirewallRule.Action.parse(target.equals("ACCEPT") ? "ALLOW" : target);
            rules.add(rule(index++, dport.group(1) + (line.contains("-p udp") ? "/udp" : "/tcp"), action, said(IPTABLES_FROM, line),
                    said(IPTABLES_BY, line), ports, out));
        }
        if (policy.equals("DROP") || policy.equals("REJECT")) {
            return new Firewall(Firewall.Kind.IPTABLES, Firewall.State.ACTIVE, rules);
        }
        if (!dropsAnything) {
            return Firewall.of(Firewall.Kind.IPTABLES, Firewall.State.INACTIVE);
        }
        // Accepting by default but dropping some things: real filtering Kubo cannot summarise per port.
        return Firewall.of(Firewall.Kind.IPTABLES, Firewall.State.UNRECOGNISED);
    }

    /**
     * Reads {@code nft list ruleset}. Only the common shape is understood — an input hook whose policy is drop,
     * with accept rules naming destination ports. Anything else is reported as unrecognised.
     */
    public static Firewall parseNftables(String output) {
        Set<String> out = outward(output);
        String text = rules(output);
        if (text.isEmpty()) {
            // No ruleset at all: nftables is installed and filtering nothing.
            return Firewall.of(Firewall.Kind.NFTABLES, Firewall.State.INACTIVE);
        }
        if (!text.contains("hook input")) {
            return Firewall.of(Firewall.Kind.NFTABLES, Firewall.State.INACTIVE);
        }
        boolean dropsByDefault = false;
        List<FirewallRule> rules = new ArrayList<>();
        int index = 1;
        boolean inInput = false;
        for (String raw : text.lines().toList()) {
            String line = raw.strip();
            if (line.contains("hook input")) {
                inInput = true;
                dropsByDefault |= line.contains("policy drop");
                continue;
            }
            if (line.startsWith("chain ") || line.startsWith("table ")) {
                inInput = false;
            }
            if (!inInput || !line.contains("accept")) {
                continue;
            }
            Matcher dport = NFT_DPORT.matcher(line);
            if (!dport.find()) {
                continue;
            }
            for (String part : dport.group(1).split(",")) {
                List<Integer> ports = spread(part.strip());
                if (ports.isEmpty()) {
                    continue;
                }
                rules.add(rule(index++, part.strip() + (line.contains("udp ") ? "/udp" : "/tcp"), FirewallRule.Action.ALLOW,
                        said(NFT_FROM, line), said(NFT_BY, line), ports, out));
            }
        }
        if (!dropsByDefault) {
            // An input chain that accepts by default filters nothing unless it drops explicitly, and working that
            // out from a ruleset in general is beyond what Kubo reads.
            return Firewall.of(Firewall.Kind.NFTABLES,
                    dropsWhatComesIn(text) ? Firewall.State.UNRECOGNISED : Firewall.State.INACTIVE);
        }
        return new Firewall(Firewall.Kind.NFTABLES, Firewall.State.ACTIVE, rules);
    }

    /** What Docker and Kubernetes put in for their own traffic: it filters no port of the server. */
    private static final Pattern NFT_PLUMBING = Pattern.compile("(DOCKER|KUBE|CNI|FLANNEL|cali)[-_].*|DOCKER");
    private static final Pattern NFT_JUMP = Pattern.compile("\\b(?:jump|goto)\\s+(\\S+)");

    /**
     * Whether something that comes in may be dropped: by the input hook itself, or by a chain it goes through. What
     * is dropped on the way from one container to another says nothing of the ports of the server.
     */
    private static boolean dropsWhatComesIn(String text) {
        java.util.Map<String, List<String>> chains = new java.util.HashMap<>();
        java.util.ArrayDeque<String> toRead = new java.util.ArrayDeque<>();
        String table = "";
        String chain = "";
        for (String raw : text.lines().toList()) {
            String line = raw.strip();
            if (line.startsWith("table ")) {
                table = line.substring(6).replace("{", "").strip();
            } else if (line.startsWith("chain ")) {
                chain = table + " " + line.substring(6).replace("{", "").strip();
            } else {
                chains.computeIfAbsent(chain, any -> new ArrayList<>()).add(line);
                if (line.contains("hook input")) {
                    toRead.add(chain);
                }
            }
        }
        java.util.Set<String> read = new java.util.HashSet<>();
        while (!toRead.isEmpty()) {
            String name = toRead.poll();
            if (!read.add(name)) {
                continue;
            }
            String home = name.substring(0, name.lastIndexOf(' '));
            for (String line : chains.getOrDefault(name, List.of())) {
                if (line.matches(".*\\bdrop\\b.*")) {
                    return true;
                }
                Matcher jump = NFT_JUMP.matcher(line);
                if (jump.find() && !NFT_PLUMBING.matcher(jump.group(1)).matches()) {
                    toRead.add(home + " " + jump.group(1));
                }
            }
        }
        return false;
    }

    // Small shared readings

    private static Set<String> outward(String output) {
        return output == null ? Set.of() : FirewalldReading.outward(output.lines().toList());
    }

    /** What the firewall printed, without the routes read before it. */
    private static String rules(String output) {
        return output == null ? "" : String.join("\n", output.lines().filter(line -> !line.startsWith("default ")).toList()).strip();
    }

    private static String said(Pattern what, String line) {
        Matcher said = what.matcher(line);
        return said.find() ? said.group(1) : "";
    }

    /** One of a firewall that has no numbers nor zones, written as UFW would. */
    private static FirewallRule rule(int index, String to, FirewallRule.Action action, String from, String by, List<Integer> ports,
                                     Set<String> out) {
        String where = by.isEmpty() ? to : to + " on " + by;
        return new FirewallRule(index, where, action, from.isEmpty() ? "Anywhere" : from, from.contains(":"), ports,
                Place.of(Way.IN, where, out));
    }

    private static String targetOf(String line) {
        int jump = line.lastIndexOf("-j ");
        if (jump < 0) {
            return "";
        }
        String rest = line.substring(jump + 3).strip();
        int space = rest.indexOf(' ');
        return (space < 0 ? rest : rest.substring(0, space)).toUpperCase(Locale.ROOT);
    }

    /**
     * "22" or "8000-8010".
     */
    static List<Integer> spread(String text) {
        int dash = text.indexOf('-');
        return dash < 0 ? range(text, null) : range(text.substring(0, dash), text.substring(dash + 1));
    }

    static List<Integer> range(String from, String to) {
        try {
            int first = Integer.parseInt(from.strip());
            if (first < 1 || first > 65535) {
                return List.of();
            }
            if (to == null || to.isBlank()) {
                return List.of(first);
            }
            int last = Integer.parseInt(to.strip());
            if (last < first || last > 65535 || last - first > 512) {
                // A range that wide names no port in particular; listing its first port would be a lie about the
                // rest, so the rule keeps only its own text.
                return List.of();
            }
            Set<Integer> ports = new LinkedHashSet<>();
            for (int port = first; port <= last; port++) {
                ports.add(port);
            }
            return List.copyOf(ports);
        } catch (NumberFormatException e) {
            return List.of();
        }
    }

    /**
     * The ports a UFW destination names: "22/tcp", "80,443/tcp", "8000:8010/tcp".
     */
    static List<Integer> portsIn(String destination) {
        List<Integer> profile = profilePorts(destination);
        if (!profile.isEmpty()) {
            return profile;
        }
        Set<Integer> ports = new LinkedHashSet<>();
        // "80 (v6)" is port 80 for IPv6, not ports 80 and 6; nor is the 1 of "22/tcp on eth1" a port.
        for (String token : destination.replace("(v6)", " ").replaceFirst("(^| )on .*", "").split(BACKSLASH + "s+")) {
            // An address is not a list of ports: "192.168.1.5 22/tcp" names one port, not five.
            if (token.indexOf('.') >= 0 || token.contains("::") || token.indexOf(',') < 0 && token.indexOf(':') != token.lastIndexOf(':')) {
                continue;
            }
            Matcher matcher = PORTS_IN_RULE.matcher(token);
            while (matcher.find()) {
                ports.addAll(range(matcher.group(1), matcher.group(2)));
            }
        }
        return List.copyOf(ports);
    }
}
