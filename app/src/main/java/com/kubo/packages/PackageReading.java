package com.kubo.packages;

import com.kubo.command.Script;
import com.kubo.model.packages.AptCost;
import com.kubo.model.packages.AptLists;
import com.kubo.model.packages.AptSource;
import com.kubo.model.packages.Habits;
import com.kubo.model.packages.Machine;
import com.kubo.model.packages.Offer;
import com.kubo.model.packages.Own;
import com.kubo.model.packages.Pack;
import com.kubo.model.packages.PackageLook;
import com.kubo.model.packages.PackageLook.From;
import com.kubo.model.packages.PackageLook.Kept;
import com.kubo.model.packages.PackageLook.Put;
import com.kubo.model.packages.PackageLook.Version;
import com.kubo.model.packages.PackageSheet;
import com.kubo.model.packages.PackagesReport;
import com.kubo.model.packages.PackagesReport.Aside;
import com.kubo.model.packages.PackagesReport.Busy;
import com.kubo.model.packages.Past;
import com.kubo.model.packages.Past.Did;
import com.kubo.model.packages.Past.Step;
import com.kubo.model.packages.Plan;
import com.kubo.model.packages.Room;
import com.kubo.model.packages.Room.Disk;
import com.kubo.model.packages.SigningKey;
import com.kubo.model.packages.Support;
import com.kubo.model.packages.Trust;
import com.kubo.model.packages.Uses;
import com.kubo.model.services.UnitFacts;
import com.kubo.model.tools.PackageManager;
import com.kubo.services.ServiceReading;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What the server prints of its packages, read back: {@code read.sh} says all of them, {@code uses.sh} who has them in memory. */
public final class PackageReading {

    static final String READ = PackageCommands.HELD + PackageCommands.MIRRORS + Script.of(PackageReading.class, "read.sh");
    static final String USES = Script.of(PackageReading.class, "uses.sh");

    private static final Pattern MARKER = Pattern.compile("^@@([a-z]+)$");
    /** {@code curl/noble-updates,noble-security 8.5.0-2ubuntu10.6 amd64 [upgradable from: 8.5.0-2ubuntu10.1]} */
    private static final Pattern LISTED = Pattern.compile("^([^/\\s]+)/(\\S+) (\\S+) (\\S+)(?: \\[(.*)])?$");
    /** {@code 'http://…/pool/main/c/curl/curl_8.5.0-2_amd64.deb' curl_8.5.0-2_amd64.deb 226712 SHA256:…} */
    private static final Pattern FETCHED = Pattern.compile("^'([^']+)' (\\S+)_([^_\\s]+)_([^_\\s]+)\\.deb (\\d+)( .*)?$");
    private static final Pattern HOST = Pattern.compile("^[a-z+]+://(?:[^@/]*@)?([^/:]+)");
    private static final Pattern FOLDER = Pattern.compile("^(?:file|copy|mirror\\+file):/*(/.*?)(?:/(?:[.]?|pool|dists)/.*)?$");
    private static final Pattern POOL = Pattern.compile("/pool/(?:[^/]+/)+(?:lib)?[a-z0-9]/([a-z0-9][a-z0-9+.-]+)/[^/]+$");
    /** {@code nginx:amd64 (1.24.0-2, 1.24.0-3)}, with one version for what was not there before or is not any more. */
    private static final Pattern CHANGED = Pattern.compile("([a-z0-9][a-z0-9+.-]*)(?::([a-z0-9-]+))? \\(([^)]*)\\)");
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private PackageReading() {
    }

    // All of them

    public static PackagesReport report(String output) {
        Map<String, List<String>> parts = parts(output);
        if (parts.containsKey("manager")) {
            return PackagesReport.none(parts.get("manager").stream().map(String::strip).map(PackageManager::of)
                    .filter(PackageManager::known).findFirst().orElse(PackageManager.NONE));
        }
        Machine machine = machine(parts.getOrDefault("now", List.of()));
        Map<String, Long> downloads = downloads(parts.getOrDefault("downloads", List.of()));
        Listed listed = listed(parts.getOrDefault("apt", List.of()));
        List<Pack> packs = packs(parts, machine.arch(), listed);
        UnaryOperator<String> mirrors = mirrors(parts);
        List<String> containers = parts.getOrDefault("containers", List.of());
        List<String> asked = parts.getOrDefault("restart", List.of()).stream().map(String::strip).filter(line -> !line.isEmpty()).toList();
        return new PackagesReport(PackageManager.APT, machine, support(parts.getOrDefault("support", List.of())),
                new Room(disks(parts.getOrDefault("room", List.of())), downloads), packs,
                plan(parts.getOrDefault("apt", List.of()), listed, packs, downloads, mirrors), listed.former(), own(parts),
                containers.isEmpty() ? 0 : (int) Math.max(0, number(containers.get(0))), containers.contains("kept"),
                ServiceReading.doors(parts, new ArrayList<>()), asked.isEmpty() ? null : asked.stream().skip(1).distinct().sorted()
                .toList(), asides(parts.getOrDefault("aside", List.of())), busy(parts.getOrDefault("busy", List.of())),
                index(parts.getOrDefault("index", List.of())), habits(parts.getOrDefault("habits", List.of())),
                AptSource.parse(String.join("\n", parts.getOrDefault("sources", List.of()))).stream().map(source -> source.through(mirrors))
                        .toList(),
                history(parts.getOrDefault("history", List.of()), machine.arch()));
    }

    private static Machine machine(List<String> lines) {
        Map<String, String> said = new HashMap<>();
        for (String line : lines) {
            int space = line.indexOf(' ');
            if (space > 0) {
                said.putIfAbsent(line.substring(0, space), line.substring(space + 1).strip());
            }
        }
        String[] clock = lines.isEmpty() ? new String[0] : lines.get(0).split("\\s+");
        ZoneOffset zone = ZoneOffset.UTC;
        try {
            zone = clock.length < 2 ? zone : ZoneOffset.of(clock[1]);
        } catch (DateTimeException e) {
            // A server that does not say how far it is from UTC is taken as being on it.
        }
        return new Machine(clock.length == 0 ? null : instant(clock[0]), zone, said.getOrDefault("os", ""), said.getOrDefault("id", ""),
                said.getOrDefault("code", ""), said.getOrDefault("arch", ""), said.getOrDefault("kernel", ""), said.getOrDefault("apt", ""),
                Math.max(0, number(said.get("up"))),
                instant(said.get("born")), said.containsKey("systemd"), said.containsKey("kubo"));
    }

    /** The first line names the columns; what comes for free ends first, what is paid for or done by volunteers after it. */
    private static Support support(List<String> lines) {
        if (lines.size() < 2 || lines.get(1).isBlank()) {
            return null;
        }
        List<String> names = Arrays.asList(lines.get(0).split(",", -1));
        String[] values = lines.get(1).split(",", -1);
        LocalDate until = null;
        LocalDate longer = null;
        for (String name : List.of("eol-server", "eol", "eol-esm", "eol-lts")) {
            int at = names.indexOf(name);
            LocalDate day = at < 0 || at >= values.length ? null : day(values[at]);
            if (name.length() > 3 && !name.equals("eol-server")) {
                longer = day != null && (longer == null || day.isAfter(longer)) ? day : longer;
            } else {
                until = until == null ? day : until;
            }
        }
        return until == null ? null : new Support(until, longer != null && longer.isAfter(until) ? longer : null);
    }

    private static List<Disk> disks(List<String> lines) {
        List<Disk> disks = new ArrayList<>();
        for (String line : lines) {
            String[] words = line.strip().split("\\s+", 4);
            if (words.length == 4 && number(words[1]) > 0) {
                disks.add(new Disk(words[0], number(words[1]) << 10, Math.max(0, number(words[2])) << 10, words[3]));
            }
        }
        return disks;
    }

    private static Map<String, Long> downloads(List<String> lines) {
        Map<String, Long> found = new HashMap<>();
        for (String line : lines) {
            String[] words = line.strip().split(" ", 2);
            if (words.length == 2 && number(words[0]) >= 0) {
                found.put(words[1], number(words[0]));
            }
        }
        return found;
    }

    // What apt lists of what is there

    /** @param former the versions of a package its sources still have, the one that is there and the newest left out */
    private record Listed(Map<String, Offer> offers, Set<String> local, Map<String, List<String>> former) {
    }

    private static Listed listed(List<String> lines) {
        Map<String, Offer> offers = new LinkedHashMap<>();
        Set<String> local = new HashSet<>();
        Map<String, List<String>> former = new HashMap<>();
        for (String line : lines) {
            Matcher one = LISTED.matcher(line.startsWith("L ") ? line.substring(2) : "");
            if (!one.matches()) {
                continue;
            }
            String name = one.group(1);
            String status = one.group(5) == null ? "" : one.group(5);
            List<String> suites = Arrays.stream(one.group(2).split(",")).filter(suite -> !suite.equals("now")
                        && !suite.equals("unknown")).toList();
            if (status.startsWith("upgradable from: ")) {
                offers.put(name, new Offer(name, status.substring("upgradable from: ".length()), one.group(3), "", suites,
                        suites.stream().anyMatch(suite -> suite.contains("security")), "", 0));
            } else if (status.startsWith("installed")) {
                if (status.contains("local")) {
                    local.add(name);
                }
            } else if (status.isEmpty()) {
                former.computeIfAbsent(name, any -> new ArrayList<>()).add(one.group(3));
            }
        }
        return new Listed(offers, local, former);
    }

    private static List<Pack> packs(Map<String, List<String>> parts, String arch, Listed listed) {
        Map<String, Instant> written = new HashMap<>();
        for (String line : parts.getOrDefault("written", List.of())) {
            String[] words = line.split(" ", 2);
            if (words.length == 2) {
                written.put(words[1], instant(words[0]));
            }
        }
        Set<String> automatic = new HashSet<>();
        for (String line : parts.getOrDefault("automatic", List.of())) {
            String[] words = line.split(" ");
            if (words.length == 2) {
                automatic.add(name(words[0], words[1], arch));
            }
        }
        List<Pack> packs = new ArrayList<>();
        for (String line : parts.getOrDefault("packages", List.of())) {
            String[] fields = line.split("\t", -1);
            if (fields.length < 14) {
                continue;
            }
            String plain = fields[0].replaceFirst(":.*$", "");
            String name = name(plain, fields[1], arch);
            List<List<String>> needs = new ArrayList<>(choices(fields[9]));
            needs.addAll(choices(fields[10]));
            packs.add(new Pack(name, fields[2], Math.max(0, number(fields[3])), fields[4], fields[5], fields[6].equals("yes"),
                    fields[7].stripTrailing(), fields[8], needs, choices(fields[11]), choices(fields[12]).stream()
                    .flatMap(List::stream).toList(), fields[13].strip(), written.getOrDefault(fields[0], written.get(plain)),
                    !automatic.contains(name), listed.local().contains(name)));
        }
        return packs;
    }

    /** As apt says it: a package of another architecture than that of the server is told by it. */
    private static String name(String plain, String its, String arch) {
        return its.isEmpty() || its.equals("all") || its.equals(arch) ? plain : plain + ":" + its;
    }

    /** "libc6, debconf | debconf-2.0": each of the things wanted, with what can stand for it. */
    private static List<List<String>> choices(String field) {
        List<List<String>> wanted = new ArrayList<>();
        for (String part : field.split(",")) {
            List<String> choices = Arrays.stream(part.split("\\|")).map(name -> name.strip().replaceFirst(":(any|native)$", ""))
                    .filter(name -> !name.isEmpty()).distinct().toList();
            if (!choices.isEmpty() && !wanted.contains(choices)) {
                wanted.add(choices);
            }
        }
        return wanted;
    }

    // What apt would do

    private static Plan plan(List<String> lines, Listed listed, List<Pack> packs, Map<String, Long> downloads,
                             UnaryOperator<String> mirrors) {
        List<String> said = lines.stream().filter(line -> line.startsWith("P ")).map(line -> line.substring(2)).toList();
        AptLists named = AptLists.read(said);
        Map<String, Offer> fetched = new HashMap<>();
        String problem = "";
        for (String line : said) {
            Matcher deb = FETCHED.matcher(line);
            if (deb.matches()) {
                fetched.put(deb.group(2), new Offer(deb.group(2), "", version(deb.group(3)), source(deb.group(1), deb.group(2)),
                        List.of(), false, host(mirrors.apply(deb.group(1))), number(deb.group(5))));
            } else if (problem.isEmpty() && line.startsWith("E: ")) {
                problem = line.substring(3).strip();
            }
        }
        // What was fetched before is not to be fetched again, and apt does not name it: its file says how big it is.
        downloads.forEach((file, bytes) -> {
            String[] words = file.replaceFirst("\\.deb$", "").split("_");
            if (words.length == 3) {
                fetched.putIfAbsent(words[0] + " " + version(words[1]), new Offer(words[0], "", version(words[1]), "", List.of(),
                        false, "", bytes));
            }
        });
        Map<String, String> sources = new HashMap<>();
        packs.forEach(pack -> sources.put(pack.name(), pack.source()));
        List<String> back = named.get(AptLists.Of.BACK);
        List<String> deferred = named.get(AptLists.Of.DEFERRED);
        List<Offer> offers = new ArrayList<>();
        listed.offers().forEach((name, offer) -> {
            if (!back.contains(name) && !deferred.contains(name)) {
                Offer its = of(fetched, name, offer.to());
                offers.add(new Offer(name, offer.from(), offer.to(), sources.getOrDefault(name, name), offer.suites(),
                        offer.security(), its == null ? "" : its.host(), its == null ? 0 : its.bytes()));
            }
        });
        List<Offer> along = new ArrayList<>();
        for (String name : named.get(AptLists.Of.NEW)) {
            String plain = name.replaceFirst(":.*$", "");
            Offer its = fetched.containsKey(plain) ? fetched.get(plain) : fetched.entrySet().stream().filter(one -> one.getKey()
                    .startsWith(plain + " ")).map(Map.Entry::getValue).findFirst().orElse(null);
            along.add(new Offer(name, "", its == null ? "" : its.to(), its == null || its.source().isEmpty() ? plain : its.source(),
                    List.of(), false, its == null ? "" : its.host(), its == null ? 0 : its.bytes()));
        }
        return new Plan(offers, along, back, deferred, named.get(AptLists.Of.SPARE), AptCost.read(said), problem);
    }

    private static Offer of(Map<String, Offer> fetched, String name, String version) {
        String plain = name.replaceFirst(":.*$", "");
        Offer its = fetched.get(plain);
        return its != null && its.to().equals(version) ? its : fetched.get(plain + " " + version);
    }

    /** In the name of a file, what separates an epoch is written in another way. */
    private static String version(String written) {
        return URLDecoder.decode(written.replace("+", "%2B"), StandardCharsets.UTF_8);
    }

    /** Who is asked for it: the folder, for what is on the server itself. */
    private static String host(String address) {
        Matcher host = HOST.matcher(address);
        Matcher folder = FOLDER.matcher(address);
        return host.find() ? host.group(1) : folder.find() ? folder.group(1) : "";
    }

    /** Where an address leads that names a file in the place of a server: what that file says is where things come from. */
    private static UnaryOperator<String> mirrors(Map<String, List<String>> parts) {
        Map<String, String> files = new HashMap<>();
        for (String line : parts.getOrDefault("mirrors", List.of())) {
            String[] words = line.strip().split("\\s+");
            if (words.length == 2) {
                files.put(words[0], words[1].replaceFirst("/+$", ""));
            }
        }
        return address -> {
            if (!address.startsWith("mirror+file:")) {
                return address;
            }
            String path = address.replaceFirst("^mirror\\+file:/*", "/");
            return files.entrySet().stream().filter(file -> path.equals(file.getKey()) || path.startsWith(file.getKey() + "/"))
                    .findFirst().map(file -> file.getValue() + path.substring(file.getKey().length())).orElse(address);
        };
    }

    private static String source(String address, String name) {
        Matcher pool = POOL.matcher(address);
        return pool.find() ? pool.group(1) : name;
    }

    // The services of the packages

    private static Map<String, List<Own>> own(Map<String, List<String>> parts) {
        Set<String> active = Set.copyOf(parts.getOrDefault("active", List.of()));
        Map<String, List<String>> scripts = new HashMap<>();
        for (String line : parts.getOrDefault("scripts", List.of())) {
            int space = line.indexOf(' ');
            if (space > 0) {
                scripts.computeIfAbsent(line.substring(0, space), any -> new ArrayList<>()).add(line.substring(space + 1).strip());
            }
        }
        Map<String, List<Own>> found = new HashMap<>();
        for (String line : parts.getOrDefault("units", List.of())) {
            String[] words = line.strip().split(" ");
            if (words.length != 2) {
                continue;
            }
            String name = words[0].replaceFirst(":.*$", "");
            boolean again = again(words[1], scripts.getOrDefault(words[0] + ".postinst", List.of()),
                    scripts.getOrDefault(words[0] + ".prerm", List.of()));
            // What runs of a service made for several is each of them: "postgresql@16-main" for "postgresql@".
            List<String> running = !words[1].contains("@.") ? List.of(words[1]) : active.stream().filter(unit -> unit.startsWith(
                    words[1].substring(0, words[1].indexOf('@') + 1))).sorted().toList();
            for (String unit : running) {
                found.computeIfAbsent(name, any -> new ArrayList<>()).add(new Own(unit, active.contains(unit), again));
            }
        }
        return found;
    }

    /**
     * Whether a new version starts a service again: its package restarts it once installed, or stops it before and starts it
     * after. What a package does only when it is removed does not count.
     */
    static boolean again(String unit, List<String> after, List<String> before) {
        String plain = unit.replaceFirst("\\.service$", "");
        Pattern itself = Pattern.compile("(^|[\\s'\"])" + Pattern.quote(plain) + "(\\.service)?($|[\\s'\"|;])");
        boolean restarts = false;
        for (String line : after) {
            if (line.startsWith("#")) {
                continue;
            }
            if (line.contains("_dh_action=")) {
                restarts |= line.contains("restart");
            } else if (itself.matcher(line).find() && (line.contains("$_dh_action") ? restarts : line.contains("restart"))) {
                return true;
            } else if (line.contains("$_dh_action")) {
                restarts = false;
            }
        }
        boolean removing = false;
        for (String line : before) {
            if (line.startsWith("if ") || line.contains("\"$1\" =")) {
                removing = line.contains("remove");
            } else if (!line.startsWith("#") && itself.matcher(line).find() && line.contains("stop") && !removing) {
                return after.stream().anyMatch(started -> itself.matcher(started).find());
            }
        }
        return false;
    }

    // The rest of the server

    private static List<Aside> asides(List<String> lines) {
        List<Aside> found = new ArrayList<>();
        for (String line : lines) {
            String[] words = line.split(" ", 2);
            if (words.length == 2 && words[1].startsWith("/")) {
                found.add(new Aside(words[1], instant(words[0])));
            }
        }
        found.sort((one, other) -> one.path().compareTo(other.path()));
        return found;
    }

    private static List<Busy> busy(List<String> lines) {
        return lines.stream().map(line -> line.split(" ", 2)).filter(words -> words.length == 2)
                .map(words -> new Busy(words[0], words[1].strip())).toList();
    }

    /** What says a reading succeeded when there is one, the last time one was tried otherwise. */
    private static Instant index(List<String> lines) {
        Instant tried = null;
        for (String line : lines) {
            String[] words = line.split(" ", 2);
            if (words.length == 2 && words[1].endsWith("success-stamp")) {
                return instant(words[0]);
            }
            tried = words.length == 2 ? instant(words[0]) : tried;
        }
        return tried;
    }

    private static final Pattern SETTING = Pattern.compile("^([A-Za-z:-]+?)(?:::)? \"(.*)\";$");

    private static Habits habits(List<String> lines) {
        Map<String, List<String>> set = new HashMap<>();
        Map<String, String> timer = new HashMap<>();
        String unit = "";
        for (String line : lines) {
            Matcher setting = SETTING.matcher(line);
            int equals = line.indexOf('=');
            if (setting.matches()) {
                set.computeIfAbsent(setting.group(1), any -> new ArrayList<>()).add(setting.group(2));
            } else if (line.startsWith("Id=")) {
                unit = line.substring(3);
            } else if (equals > 0) {
                timer.put(unit + " " + line.substring(0, equals), line.substring(equals + 1));
            }
        }
        List<String> origins = new ArrayList<>(set.getOrDefault("Unattended-Upgrade::Allowed-Origins", List.of()));
        origins.addAll(set.getOrDefault("Unattended-Upgrade::Origins-Pattern", List.of()));
        boolean planned = "active".equals(timer.get("apt-daily-upgrade.timer ActiveState"));
        return new Habits(on(set.get("APT::Periodic::Update-Package-Lists")), on(set.get("APT::Periodic::Unattended-Upgrade")),
                lines.contains("tool yes"), origins.stream().anyMatch(origin -> origin.contains("-updates")), planned
                ? UnitFacts.parseMoment(timer.get("apt-daily-upgrade.timer NextElapseUSecRealtime")) : null,
                UnitFacts.parseMoment(timer.get("apt-daily-upgrade.timer LastTriggerUSec")));
    }

    /** A number of days, or "always"; 0 is never. */
    private static boolean on(List<String> values) {
        return values != null && !values.get(values.size() - 1).isBlank() && !values.get(values.size() - 1).equals("0");
    }

    // What apt did

    static List<Past> history(List<String> lines, String arch) {
        List<Past> found = new ArrayList<>();
        Map<String, String> block = new HashMap<>();
        for (String line : lines) {
            if (line.startsWith("Start-Date: ")) {
                block = new HashMap<>();
            }
            int colon = line.indexOf(": ");
            if (colon > 0) {
                block.put(line.substring(0, colon), line.substring(colon + 2).strip());
            }
            if (line.startsWith("End-Date: ")) {
                add(found, block, arch);
                block = new HashMap<>();
            }
        }
        // One that never ended was cut: what it did before that is still what happened.
        add(found, block, arch);
        Collections.reverse(found);
        return found;
    }

    private static void add(List<Past> found, Map<String, String> block, String arch) {
        LocalDateTime at = stamp(block.get("Start-Date"));
        if (at == null) {
            return;
        }
        List<Step> steps = new ArrayList<>();
        block.forEach((name, value) -> {
            Did did = switch (name) {
                case "Install" -> Did.INSTALLED;
                case "Reinstall" -> Did.REINSTALLED;
                case "Upgrade" -> Did.UPGRADED;
                case "Downgrade" -> Did.DOWNGRADED;
                case "Remove", "Purge" -> Did.REMOVED;
                default -> null;
            };
            Matcher one = CHANGED.matcher(did == null ? "" : value);
            while (one.find()) {
                List<String> said = new ArrayList<>(Arrays.asList(one.group(3).split(", *")));
                boolean asked = !said.remove("automatic");
                String first = said.isEmpty() ? "" : said.get(0);
                String last = said.isEmpty() ? "" : said.get(said.size() - 1);
                steps.add(new Step(name(one.group(1), one.group(2) == null ? "" : one.group(2), arch), did, did == Did.INSTALLED ? ""
                        : first, did == Did.REMOVED ? "" : last, asked));
            }
        });
        String by = block.getOrDefault("Requested-By", "").replaceFirst(" \\(\\d+\\)$", "");
        found.add(new Past(at, asked(block.getOrDefault("Commandline", "")), by, steps, block.getOrDefault("Error", "")));
    }

    /** What was typed, without how it was told not to stop and ask. */
    private static String asked(String command) {
        return command.replaceAll(" (-o ?\\S+|--?(q+y?|y|yes|assume-yes|quiet)(=\\d)?)(?= |$)", "").strip();
    }

    private static LocalDateTime stamp(String text) {
        try {
            return text == null ? null : LocalDateTime.parse(text.strip().replaceAll("\\s+", " "), STAMP);
        } catch (DateTimeException e) {
            return null;
        }
    }

    // Who has them in memory

    /** @param arch the architecture of the server, for its packages to be called as apt calls them */
    public static Uses uses(String output, String arch) {
        Map<String, List<String>> parts = parts(output);
        Map<String, String> files = new HashMap<>();
        Map<String, String[]> units = new LinkedHashMap<>();
        for (String line : parts.getOrDefault("uses", List.of())) {
            if (line.startsWith("f ")) {
                String[] words = line.split(" ", 3);
                files.put(words[1], words.length < 3 ? "" : words[2]);
            } else if (line.startsWith("u ")) {
                String[] words = line.split(" ");
                units.put(words[1], Arrays.copyOfRange(words, 2, words.length));
            }
        }
        Map<String, String> owners = new HashMap<>();
        for (String line : parts.getOrDefault("owners", List.of())) {
            int at = line.indexOf(": /");
            // What diverts a file is not what it comes from.
            if (at > 0 && !line.startsWith("diversion by ")) {
                String owner = plain(line.substring(0, at).split(", ")[0], arch);
                owners.put(line.substring(at + 2), owner);
            }
        }
        Map<String, String> renamed = new HashMap<>();
        for (String line : parts.getOrDefault("renamed", List.of())) {
            String[] words = line.strip().split(" ");
            if (words.length == 2) {
                renamed.put(words[1], plain(words[0].split(",")[0], arch));
            }
        }
        Map<String, String> people = new HashMap<>();
        for (String line : parts.getOrDefault("users", List.of())) {
            String[] words = line.strip().split(" ");
            people.put(words[0], words.length < 2 ? words[0] : words[1]);
        }
        Map<String, Set<String>> packs = new LinkedHashMap<>();
        Map<String, Set<String>> old = new LinkedHashMap<>();
        Set<String> late = new TreeSet<>();
        units.forEach((unit, numbers) -> {
            Set<String> its = new TreeSet<>();
            Set<String> former = new TreeSet<>();
            for (String number : numbers) {
                boolean gone = number.endsWith("!");
                String file = files.getOrDefault(gone ? number.substring(0, number.length() - 1) : number, "");
                String owner = owner(file, owners, renamed);
                if (owner != null) {
                    its.add(owner);
                    if (gone) {
                        former.add(owner);
                    }
                }
            }
            if (unit.startsWith("user:")) {
                if (!former.isEmpty()) {
                    late.add(people.getOrDefault(unit.substring(5), unit.substring(5)));
                }
                return;
            }
            packs.put(unit, its);
            if (!former.isEmpty()) {
                old.put(unit, former);
            }
        });
        return new Uses(packs, old, List.copyOf(late), true);
    }

    private static String owner(String file, Map<String, String> owners, Map<String, String> renamed) {
        String its = owners.get(file);
        its = its == null && file.startsWith("/usr/") ? owners.get(file.substring(4)) : its;
        if (its != null) {
            return its;
        }
        String name = file.substring(file.lastIndexOf('/') + 1);
        return renamed.entrySet().stream().filter(one -> name.startsWith(one.getKey())).map(Map.Entry::getValue).findFirst().orElse(null);
    }

    private static String plain(String owner, String arch) {
        int colon = owner.indexOf(':');
        return colon < 0 ? owner.strip() : name(owner.substring(0, colon).strip(), owner.substring(colon + 1).strip(), arch);
    }

    // One of them, and what is not there yet

    /** {@code      8.5.0-2ubuntu10.6 500}, with three stars before the one that is here. */
    private static final Pattern VERSION = Pattern.compile("^ (\\*\\*\\*| {3}) (\\S+)(?: -?\\d+)?(?: \\(phased \\d+%\\))?$");
    private static final Pattern FROM = Pattern.compile("^ {5,}-?\\d+ (\\S+)(?: (\\S+))?.*$");

    public static PackageLook look(String output) {
        Map<String, List<String>> parts = parts(output);
        UnaryOperator<String> mirrors = mirrors(parts);
        List<Version> versions = new ArrayList<>();
        for (String line : parts.getOrDefault("policy", List.of())) {
            Matcher version = VERSION.matcher(line);
            Matcher from = FROM.matcher(line);
            if (version.matches()) {
                versions.add(new Version(version.group(2), version.group(1).equals("***"), List.of()));
            } else if (from.matches() && !versions.isEmpty() && from.group(1).contains(":/")) {
                Version last = versions.remove(versions.size() - 1);
                List<From> all = new ArrayList<>(last.from());
                all.add(new From(host(mirrors.apply(from.group(1))), from.group(2) == null || from.group(2).equals("./") ? ""
                        : from.group(2).replaceFirst("/.*$", "")));
                versions.add(new Version(last.version(), last.here(), all));
            }
        }
        List<Put> puts = new ArrayList<>();
        for (String line : parts.getOrDefault("files", List.of())) {
            if (line.length() > 2) {
                puts.add(new Put(line.substring(2), line.startsWith("d ")));
            }
        }
        List<Kept> kept = new ArrayList<>();
        for (String line : parts.getOrDefault("kept", List.of())) {
            Matcher one = KEPT.matcher(line);
            if (one.matches()) {
                kept.add(new Kept(one.group(3), one.group(2).isEmpty() ? -1 : number(one.group(2)), one.group(1).equals("goes")));
            }
        }
        return new PackageLook(PackageSheet.parse(String.join("\n", parts.getOrDefault("show", List.of()))), versions, puts, kept);
    }

    private static final Pattern KEPT = Pattern.compile("^(goes|stays) (\\d*) (/.+)$");

    // Whom they come from

    /** {@code Date: Thu, 24 Dec 2026  3:14:26 UTC}, as each of those who publish writes it. */
    private static final DateTimeFormatter PUBLISHED = DateTimeFormatter.ofPattern("d MMM yyyy H:mm:ss Z", Locale.ENGLISH);

    public static Trust trust(String output) {
        // The keys come with marks of their own, for the file each of them is in.
        List<String> keys = new ArrayList<>();
        Set<String> missing = new HashSet<>();
        Map<String, Instant> published = new HashMap<>();
        List<Trust.Origin> origins = new ArrayList<>();
        Map<String, List<String>> parts = parts(output);
        UnaryOperator<String> mirrors = mirrors(parts);
        boolean gpg = true;
        String part = "";
        for (String line : output.lines().toList()) {
            Matcher marker = MARKER.matcher(line);
            if (line.equals("@@nogpg")) {
                gpg = false;
            } else if (line.startsWith("@@missing ")) {
                missing.add(line.substring(10).strip());
            } else if (marker.matches()) {
                part = marker.group(1);
            } else if (part.equals("keys")) {
                keys.add(line);
            } else if (part.equals("published")) {
                int space = line.indexOf(' ');
                Instant at = space < 0 ? null : published(line.substring(space + 1));
                if (at != null) {
                    published.put(renamed(line.substring(0, space), parts.getOrDefault("mirrors", List.of())), at);
                }
            } else if (part.equals("origins")) {
                String[] words = line.strip().split("\\s+");
                if (words.length > 2) {
                    // "noble-updates/main" is a suite and one of its parts; "./" is a folder with no parts at all.
                    origins.add(new Trust.Origin(mirrors.apply(words[0]), words[1].endsWith("/") ? words[1] : words[1]
                            .replaceFirst("/[^/]*$", ""),
                            Arrays.asList(words).subList(2, words.length)));
                }
            }
        }
        return new Trust(gpg, SigningKey.parse(String.join("\n", keys)), missing, published, origins);
    }

    /** A list is named after the file that says where to go, and is known here by where that is. */
    private static String renamed(String list, List<String> mirrors) {
        for (String line : mirrors) {
            String[] words = line.strip().split("\\s+");
            String prefix = Trust.list("file:" + words[0], "/").replaceFirst("_+$", "_");
            if (words.length == 2 && list.startsWith(prefix)) {
                return Trust.list(words[1], "/").replaceFirst("_+$", "_") + list.substring(prefix.length());
            }
        }
        return list;
    }

    private static Instant published(String text) {
        try {
            return ZonedDateTime.parse(text.strip().replaceFirst("^\\w+, *", "").replaceAll("\\s+", " ").replaceFirst(" (UTC|GMT|Z)$", " +0000")
                    .replaceFirst("^0(\\d) ", "$1 "), PUBLISHED).toInstant();
        } catch (DateTimeException e) {
            return null;
        }
    }

    /**
     * One that was found under some words.
     *
     * @param has the file it was found by, or the command; empty when its name or what it says of itself was enough
     */
    public record Found(String name, String about, String has) {
    }

    /** The name itself first, then those that begin with it, those that have it, and what only speaks of it. */
    static List<Found> found(String output, String words) {
        String wanted = words.strip().toLowerCase(Locale.ROOT).replaceAll("\\s+", "-");
        Map<String, List<String>> parts = parts("@@found\n" + output);
        List<Found> found = new ArrayList<>();
        // "nginx-common: /etc/nginx/nginx.conf", with several names when several share a folder.
        Map<String, String> files = new LinkedHashMap<>();
        for (String line : parts.getOrDefault("has", List.of())) {
            int colon = line.indexOf(": /");
            if (colon > 0 && !line.startsWith("diversion ")) {
                Arrays.stream(line.substring(0, colon).split(", ")).forEach(name -> files.putIfAbsent(name.replaceFirst(":.*$", ""),
                        line.substring(colon + 2)));
            }
        }
        files.forEach((name, file) -> found.add(new Found(name, "", file)));
        if (parts.containsKey("has")) {
            return found;
        }
        Map<String, String> commands = new LinkedHashMap<>();
        for (String line : parts.getOrDefault("command", List.of())) {
            int dash = line.indexOf(" - ");
            commands.put(dash < 0 ? line.strip() : line.substring(0, dash), dash < 0 ? "" : line.substring(dash + 3).strip());
        }
        for (String line : parts.getOrDefault("found", List.of())) {
            int dash = line.indexOf(" - ");
            if (dash > 0) {
                String name = line.substring(0, dash);
                found.add(new Found(name, line.substring(dash + 3).strip(), commands.remove(name) != null ? words.strip() : ""));
            }
        }
        commands.forEach((name, about) -> found.add(new Found(name, about, words.strip())));
        found.sort(Comparator.comparingInt((Found one) -> one.name().equals(wanted) || !one.has().isEmpty() ? 0
                : one.name().startsWith(wanted + "-")
                || one.name().startsWith(wanted) ? 1 : one.name().contains(wanted) ? 2 : 3).thenComparingInt(one -> one.name().length())
                .thenComparing(Found::name));
        return found;
    }

    // What everything above is read from

    /** What each {@code @@name} introduces. The files of the sources are told in the same way, within their own part. */
    static Map<String, List<String>> parts(String output) {
        Map<String, List<String>> parts = new LinkedHashMap<>();
        List<String> lines = new ArrayList<>();
        for (String line : output.split("\\R", -1)) {
            Matcher marker = MARKER.matcher(line);
            if (marker.matches()) {
                lines = parts.computeIfAbsent(marker.group(1), any -> new ArrayList<>());
            } else if (!line.isEmpty() || lines == parts.get("sources") || lines == parts.get("history")) {
                lines.add(line);
            }
        }
        return parts;
    }

    private static Instant instant(String seconds) {
        long value = number(seconds);
        return value <= 0 ? null : Instant.ofEpochSecond(value);
    }

    private static LocalDate day(String text) {
        try {
            return text == null || text.isBlank() ? null : LocalDate.parse(text.strip());
        } catch (DateTimeException e) {
            return null;
        }
    }

    private static long number(String text) {
        try {
            return Long.parseLong(text == null ? "" : text.strip());
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
