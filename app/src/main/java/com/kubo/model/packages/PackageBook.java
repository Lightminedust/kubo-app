package com.kubo.model.packages;

import com.kubo.model.packages.Past.Step;
import com.kubo.model.services.Door;

import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * What the packages of a server mean to one another and to what runs on it: which of them one program is made of, why each
 * is here, what a new version touches, what still runs the former one.
 */
public final class PackageBook {

    public static final PackageBook EMPTY = new PackageBook(PackagesReport.EMPTY, Uses.UNREAD);

    /** What installing a new version does to a service that runs. */
    public enum Does {
        /** Its own package starts it again. */
        AGAIN,
        /** It goes on with what it has in memory, until somebody starts it again. */
        KEEPS
    }

    /** @param packs what of the new version it is about */
    public record Effect(String unit, Does does, List<String> packs) {
    }

    /**
     * A service that still runs what was replaced on the disk.
     *
     * @param packs what was replaced under it
     * @param at    when the first of them was, in the time of the server; null when the history of apt does not go that far
     */
    public record Stale(String unit, List<String> packs, LocalDateTime at) {
    }

    private final PackagesReport report;
    private final Uses uses;
    private final Map<String, Pack> packs = new LinkedHashMap<>();
    private final Map<String, List<Pack>> providers = new HashMap<>();
    private final Map<String, List<Pack>> needers = new HashMap<>();
    private final Map<String, List<Pack>> likers = new HashMap<>();
    /** The services that run, for each program they come with. */
    private final Map<String, Set<String>> running = new HashMap<>();
    private final Set<String> typed = new HashSet<>();
    private final List<Update> updates;
    private final List<Stale> stale;

    public PackageBook(PackagesReport report, Uses uses) {
        this.report = report;
        this.uses = uses;
        for (Pack pack : report.packs()) {
            packs.put(pack.name(), pack);
            if (pack.here()) {
                pack.provides().forEach(name -> providers.computeIfAbsent(name, any -> new ArrayList<>()).add(pack));
            }
        }
        for (Pack pack : report.packs()) {
            if (pack.here()) {
                link(pack, pack.needs(), needers);
                link(pack, pack.likes(), likers);
                report.own().getOrDefault(pack.plain(), List.of()).stream().filter(Own::active).forEach(own -> running
                        .computeIfAbsent(pack.source(), any -> new LinkedHashSet<>()).add(own.unit()));
            }
        }
        report.history().stream().filter(past -> !past.alone()).flatMap(past -> past.of(Past.Did.INSTALLED)).filter(Step::asked)
                .forEach(step -> typed.add(step.name()));
        updates = grouped();
        stale = former();
    }

    private void link(Pack from, List<List<String>> wants, Map<String, List<Pack>> links) {
        for (List<String> choices : wants) {
            for (String choice : choices) {
                Pack direct = there(choice);
                List<Pack> found = direct != null ? List.of(direct) : providers.getOrDefault(choice, List.of());
                // The first of the choices that is there is enough: what stands for it is not what holds the others.
                if (!found.isEmpty()) {
                    found.stream().filter(pack -> pack != from).forEach(pack -> {
                        List<Pack> its = links.computeIfAbsent(pack.name(), any -> new ArrayList<>());
                        if (!its.contains(from)) {
                            its.add(from);
                        }
                    });
                    break;
                }
            }
        }
    }

    private Pack there(String name) {
        Pack pack = packs.get(name);
        return pack != null && pack.here() ? pack : null;
    }

    public PackagesReport report() {
        return report;
    }

    public Uses uses() {
        return uses;
    }

    /** One of those dpkg knows, null for one that is not on this server. */
    public Pack pack(String name) {
        return packs.get(name);
    }

    /** All that is there, by name. */
    public List<Pack> here() {
        return report.packs().stream().filter(Pack::here).sorted(Comparator.comparing(Pack::name)).toList();
    }

    // What waits

    /** The new versions, a program at a time: those of security first, then the kernel, then by name. */
    public List<Update> updates() {
        return updates;
    }

    private List<Update> grouped() {
        Map<String, List<Offer>> groups = new TreeMap<>();
        for (Offer offer : report.plan().offers()) {
            groups.computeIfAbsent(Kernels.partOf(offer.name(), offer.source()) ? "linux" : offer.source(), any -> new ArrayList<>())
                    .add(offer);
        }
        List<Offer> along = new ArrayList<>(report.plan().along());
        List<Update> found = new ArrayList<>();
        groups.forEach((source, offers) -> {
            boolean kernel = source.equals("linux");
            List<Offer> with = along.stream().filter(offer -> kernel ? Kernels.partOf(offer.name(), offer.source())
                    : offer.source().equals(source)).toList();
            along.removeAll(with);
            List<Offer> sorted = offers.stream().sorted(Comparator.comparingInt((Offer offer) -> rank(offer, source))
                    .thenComparing(Offer::name)).toList();
            found.add(new Update(called(sorted, source, kernel), sorted, with, kernel && (!with.isEmpty() || sorted.stream()
                    .anyMatch(offer -> offer.name().matches("linux-image-.*|raspberrypi-kernel")))));
        });
        found.sort(Comparator.comparing((Update update) -> !update.security()).thenComparing(update -> !update.kernel())
                .thenComparing(Update::name));
        return List.copyOf(found);
    }

    /** The one somebody asked for says best what a program is, then the one that has its name. */
    private int rank(Offer offer, String source) {
        Pack pack = packs.get(offer.name());
        boolean asked = pack != null && pack.asked();
        boolean library = pack != null && pack.library();
        return (offer.name().equals(source) ? 0 : library ? 4 : 2) + (asked ? 0 : 1);
    }

    private static String called(List<Offer> offers, String source, boolean kernel) {
        if (kernel) {
            return "linux";
        }
        // What nobody calls by the name of its sources: libc6 is glibc, libssl3 is openssl.
        return offers.size() == 1 ? offers.get(0).name() : source;
    }

    /** What would come and belongs to no program that is there. */
    public List<Offer> strangers() {
        Set<String> known = new HashSet<>();
        updates.forEach(update -> update.along().forEach(offer -> known.add(offer.name())));
        return report.plan().along().stream().filter(offer -> !known.contains(offer.name())).toList();
    }

    /** The room it takes to install all that waits, in bytes: what is fetched, then what the files take more. */
    public long needed() {
        return report.plan().cost().fetch() + Math.max(0, report.plan().cost().disk());
    }

    /** The disk that is too small for it, null when there is room. */
    public Room.Disk tooSmall() {
        Room.Disk system = report.room().of("/usr") != null ? report.room().of("/usr") : report.room().of("/");
        if (system != null && needed() > system.free()) {
            return system;
        }
        Room.Disk start = report.room().of("/boot");
        boolean own = start != null && system != null && !start.device().equals(system.device());
        // A kernel leaves its image, its symbols and what it starts from: a hundred megabytes or so.
        return own && updates.stream().anyMatch(Update::kernel) && start.free() < 100L << 20 ? start : null;
    }

    // What it does to what runs

    /** The services that run and that this touches: those it starts again first. */
    public List<Effect> effects(Update update) {
        return effects(List.of(update));
    }

    public List<Effect> effects(List<Update> all) {
        return changing(all.stream().flatMap(update -> update.offers().stream()).map(Offer::name).toList());
    }

    /** The services that run and that feel it when other versions of these packages are put in the place of theirs. */
    public List<Effect> changing(List<String> names) {
        Map<String, List<String>> again = new TreeMap<>();
        Map<String, List<String>> keeps = new TreeMap<>();
        for (String name : names) {
            Pack pack = packs.get(name);
            for (Own own : report.own().getOrDefault(pack == null ? name : pack.plain(), List.of())) {
                if (own.active()) {
                    (own.again() ? again : keeps).computeIfAbsent(own.unit(), any -> new ArrayList<>()).add(name);
                }
            }
            uses.packs().forEach((unit, its) -> {
                List<String> kept = its.contains(name) && !unit.equals(Uses.INIT) ? keeps.computeIfAbsent(unit, any -> new ArrayList<>())
                        : List.of(name);
                if (!kept.contains(name)) {
                    kept.add(name);
                }
            });
        }
        List<Effect> found = new ArrayList<>();
        again.forEach((unit, its) -> found.add(new Effect(unit, Does.AGAIN, List.copyOf(its))));
        keeps.forEach((unit, its) -> {
            if (!again.containsKey(unit)) {
                found.add(new Effect(unit, Does.KEEPS, List.copyOf(its)));
            }
        });
        found.sort(Comparator.comparing(Effect::does).thenComparing(effect -> weight(effect.unit())).thenComparing(Effect::unit));
        return found;
    }

    /** What somebody else gets to comes before what only the server knows. */
    private int weight(String unit) {
        List<Door> doors = report.doors().getOrDefault(unit, List.of());
        return doors.stream().anyMatch(door -> !door.near()) ? 0 : !doors.isEmpty() ? 1 : unit.startsWith("systemd-") ? 3 : 2;
    }

    /** The services that come with a program, whichever of its packages they are in, and that run now. */
    public List<String> services(Pack pack) {
        return running.getOrDefault(pack.source(), Set.of()).stream().sorted(Comparator.comparing(this::weight).thenComparing(unit ->
                unit)).toList();
    }

    /** The port a service answers on, the one others get to first; 0 for none. */
    public int port(String unit) {
        List<Door> doors = report.doors().getOrDefault(unit, List.of());
        return doors.stream().sorted(Comparator.comparing(Door::near)).mapToInt(Door::port).findFirst().orElse(0);
    }

    /** The services that have this in memory now. */
    public List<String> users(String pack) {
        return uses.packs().entrySet().stream().filter(one -> one.getValue().contains(pack) && !one.getKey().equals(Uses.INIT))
                .map(Map.Entry::getKey).sorted(Comparator.comparing(this::weight).thenComparing(unit -> unit)).toList();
    }

    // What still runs the former versions

    public List<Stale> stale() {
        return stale;
    }

    private List<Stale> former() {
        List<Stale> found = new ArrayList<>();
        uses.old().forEach((unit, its) -> {
            if (!its.isEmpty()) {
                List<String> sorted = its.stream().sorted().toList();
                found.add(new Stale(unit, sorted, sorted.stream().map(name -> steps(name).stream().filter(step -> step.did()
                        != Past.Did.REMOVED).findFirst().map(Change::at).orElse(null)).filter(at -> at != null)
                        .min(Comparator.naturalOrder()).orElse(null)));
            }
        });
        found.sort(Comparator.comparing((Stale one) -> weight(one.unit())).thenComparing(Stale::unit));
        return List.copyOf(found);
    }

    /** The newer kernel that waits for the server to restart, null when the one that runs is the newest. */
    public String kernelWaiting() {
        return Kernels.waiting(report.packs(), report.machine().kernel());
    }

    /** Only a restart of the server puts in place what was installed. */
    public boolean serverWaits() {
        return report.asked() != null || kernelWaiting() != null;
    }

    // Why each is here

    /** What cannot do without it. */
    public List<Pack> needers(Pack pack) {
        return needers.getOrDefault(pack.name(), List.of()).stream().sorted(Comparator.comparing(Pack::name)).toList();
    }

    /** From what was asked for down to it: each needs the next one. Only itself when it was asked for, or when nothing needs it. */
    public List<Pack> why(Pack pack) {
        if (pack.asked() && !dependsOnly(pack)) {
            return List.of(pack);
        }
        List<Pack> best = way(pack, needers);
        return best.isEmpty() ? way(pack, likers) : best;
    }

    /** It was marked as asked for when the system was installed, and the system needs it anyway. */
    private boolean dependsOnly(Pack pack) {
        return !typed.contains(pack.name()) && !needers.getOrDefault(pack.name(), List.of()).isEmpty()
                && needers.get(pack.name()).stream().anyMatch(Pack::core);
    }

    private List<Pack> way(Pack pack, Map<String, List<Pack>> first) {
        Map<String, Pack> after = new HashMap<>();
        Deque<Pack> next = new ArrayDeque<>();
        for (Pack one : first.getOrDefault(pack.name(), List.of())) {
            after.put(one.name(), pack);
            next.add(one);
        }
        after.putIfAbsent(pack.name(), null);
        Pack found = null;
        while (!next.isEmpty()) {
            Pack one = next.poll();
            if (one.asked() && (found == null || !one.core() && found.core())) {
                found = one;
                if (!one.core()) {
                    break;
                }
            }
            for (Map<String, List<Pack>> links : List.of(needers, likers)) {
                for (Pack higher : links.getOrDefault(one.name(), List.of())) {
                    if (!after.containsKey(higher.name())) {
                        after.put(higher.name(), one);
                        next.add(higher);
                    }
                }
            }
        }
        List<Pack> way = new ArrayList<>();
        for (Pack one = found; one != null; one = after.get(one.name())) {
            way.add(one);
        }
        return way;
    }

    /** What somebody chose to have on this server: programs, and not what the system is made of. */
    public List<Pack> yours() {
        return here().stream().filter(this::chosen).toList();
    }

    private boolean chosen(Pack pack) {
        if (report.plan().spare().contains(pack.name())) {
            return false;
        }
        if (typed.contains(pack.name())) {
            return !pack.core();
        }
        return pack.asked() && !pack.core() && !dependsOnly(pack) && !withTheSystem(pack);
    }

    /** Never written since before this server first started: it came with the image it was made from. */
    private boolean withTheSystem(Pack pack) {
        return pack.written() != null && report.machine().born() != null && pack.written().isBefore(report.machine().born());
    }

    /** Somebody chose it: it did not come with the system. */
    public boolean isYours(Pack pack) {
        return chosen(pack);
    }

    public List<Pack> system() {
        Set<Pack> yours = new HashSet<>(yours());
        return here().stream().filter(pack -> !yours.contains(pack)).toList();
    }

    // What is left over

    /** What came because something needed it, and nothing does any more. */
    public List<Pack> spare() {
        return report.plan().spare().stream().map(packs::get).filter(pack -> pack != null && pack.here())
                .sorted(Comparator.comparingLong(Pack::kb).reversed()).toList();
    }

    /** What was removed, and left its settings. */
    public List<Pack> leftovers() {
        return report.packs().stream().filter(Pack::leftover).sorted(Comparator.comparing(Pack::name)).toList();
    }

    /** What was being installed when that stopped. */
    public List<Pack> half() {
        return here().stream().filter(Pack::half).toList();
    }

    /** What no source of this server offers: no correction will ever come for it. */
    public List<Pack> unfollowed() {
        Set<String> spare = new LinkedHashSet<>(report.plan().spare());
        // A former kernel leaves the sources when the next one comes: it is not followed any more, and is about to go.
        return here().stream().filter(pack -> pack.local() && !pack.kernel() && !spare.contains(pack.name())).toList();
    }

    /** What stays at its version because somebody said so. */
    public List<Pack> held() {
        return here().stream().filter(Pack::held).toList();
    }

    // What happened to them

    /**
     * What would put things back as they were before this, null when nothing can: a former version is only had for as long as
     * a source offers it, and what came and went at the same time is not one thing any more.
     */
    public Job undo(Past past) {
        List<Past.Did> did = past.steps().stream().map(Step::did).distinct().toList();
        if (did.size() != 1) {
            return null;
        }
        return switch (did.get(0)) {
            case INSTALLED -> {
                // What came along with it leaves with it, once nothing needs it.
                List<String> its = past.steps().stream().filter(Step::asked).map(Step::name).filter(name -> there(name) != null)
                        .toList();
                yield its.isEmpty() ? null : new Job(Job.Kind.REMOVE, its);
            }
            case REMOVED -> {
                List<String> gone = past.steps().stream().filter(step -> !step.from().isEmpty()).map(Step::name)
                        .filter(name -> there(name) == null).toList();
                yield gone.isEmpty() ? null : new Job(Job.Kind.INSTALL, gone);
            }
            case UPGRADED -> {
                List<Step> its = past.steps().stream().filter(step -> there(step.name()) != null && there(step.name()).version()
                        .equals(step.to())).toList();
                yield its.size() < past.steps().size() || !its.stream().allMatch(step -> report.former().getOrDefault(step.name(),
                        List.of()).contains(step.from())) ? null : new Job(Job.Kind.BACK, its.stream().map(step -> step.name()
                        + "=" + step.from()).toList());
            }
            case DOWNGRADED, REINSTALLED -> null;
        };
    }

    /** What puts a program at another version its sources have: the packages it is made of go there together. */
    public Job at(Pack pack, String version) {
        return new Job(Job.Kind.BACK, here().stream().filter(one -> one.equals(pack) || one.source().equals(pack.source()) && one.version()
                .equals(pack.version()) && report.former().getOrDefault(one.name(), List.of()).contains(version)).map(one -> one.name()
                + "=" + version).toList());
    }

    /** One change of one package. */
    public record Change(LocalDateTime at, Past past, Step step) {

        public Past.Did did() {
            return step.did();
        }
    }

    /** What apt did to a package, the latest first. */
    public List<Change> steps(String name) {
        List<Change> found = new ArrayList<>();
        for (Past past : report.history()) {
            past.steps().stream().filter(step -> step.name().equals(name)).forEach(step -> found.add(new Change(past.at(), past, step)));
        }
        return found;
    }
}
