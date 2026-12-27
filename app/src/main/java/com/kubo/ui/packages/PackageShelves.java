package com.kubo.ui.packages;

import static com.kubo.i18n.Words.t;

import com.kubo.model.packages.AptSource;
import com.kubo.model.packages.Pack;
import com.kubo.model.packages.PackageBook;
import com.kubo.model.packages.PackageBook.Stale;
import com.kubo.model.packages.PackagesReport;
import com.kubo.model.packages.PackagesReport.Aside;
import com.kubo.model.packages.PackagesReport.Busy;
import com.kubo.model.packages.Trust;
import com.kubo.model.packages.Update;
import com.kubo.model.packages.Uses;
import com.kubo.model.packages.Vendors;
import com.kubo.packages.PackageReading.Found;
import com.kubo.ui.Figures;
import com.kubo.ui.MapSigns;
import com.kubo.ui.packages.PackageWords.Said;
import javafx.scene.paint.Color;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

/** What the list of the packages has in it, shelf by shelf: what something is to be done about, then what is there. */
final class PackageShelves {

    enum Kind { WORK, HALF, WAIT, RESTART, ASIDE, SOURCES, CLEAN, ALONE, CHOSEN, SYSTEM, VENDOR, FOUND }

    enum Subject {
        /** What apt does now, or what it did last. */
        WORK,
        /** What was stopped half way. */
        HALF,
        /** All that waits, together. */
        ALL, UPDATE,
        /** The server itself, which is to restart. */
        SERVER,
        SERVICE, ASIDE,
        /** A place packages are fetched from, which has something wrong: it is shown among the others. */
        SOURCE,
        SPARE, SETTINGS, DOWNLOADS, PACK,
        /** A program whose authors publish it on their own. */
        VENDOR,
        /** One the sources offer. */
        FOUND
    }

    /** What is picked: the same from one reading to the next, for as long as it is there. */
    record Pick(Subject subject, String name) {

        Pick(Subject subject) {
            this(subject, "");
        }
    }

    /**
     * One line.
     *
     * @param port  the port its service answers on, 0 for none
     * @param about what it is, which is only shown while something is looked for
     * @param said  at the end of its line
     */
    record Item(Pick pick, String name, Color ink, int port, String about, Said said) {
    }

    /**
     * @param rest those that are only counted until somebody opens them
     * @param more how they are counted
     */
    record Shelf(Kind kind, Color ink, List<Item> items, List<Item> rest, String more) {

        int count() {
            return items.size() + rest.size();
        }
    }

    /** From this many on, what is left in the downloads is worth deleting. */
    private static final long KEPT = 20L << 20;
    /** So many of what waits are shown before the others are only counted, and so many when all of them are of security. */
    private static final int WAITING = 9;
    private static final int SECURITY = 13;
    /** Of the options of a command, those that change what it does. */
    private static final Set<String> TELLING = Set.of("--fix-broken", "--fix-missing", "--reinstall", "--purge", "--only-upgrade",
            "--allow-downgrades", "--no-install-recommends", "--auto-remove", "--autoremove", "--configure", "--install", "--remove");
    private static final Said NOTHING = new Said("", MapSigns.MUTED);

    private PackageShelves() {
    }

    /**
     * @param working what Kubo asked and is still going on, empty for nothing
     * @param unseen  why nothing is known of what runs, empty when it was looked at
     * @param wanted  only what has these words in it
     * @param found   what the sources offer under these words, null while they are asked
     */
    static List<Shelf> of(PackageBook book, String working, String unseen, String wanted, List<Found> found) {
        return of(book, null, working, unseen, wanted, found);
    }

    /** @param trust whom the packages come from, null until it was read: nothing is said of the sources then */
    static List<Shelf> of(PackageBook book, Trust trust, String working, String unseen, String wanted, List<Found> found) {
        List<Shelf> shelves = new ArrayList<>();
        String words = wanted == null ? "" : wanted.strip().toLowerCase(Locale.ROOT);
        work(shelves, book.report(), working);
        half(shelves, book);
        Shelf troubled = troubled(book.report(), trust);
        // One whose packages are not taken any more, or that is not to be trusted, comes before what waits.
        boolean first = troubled != null && troubled.ink().equals(MapSigns.ALERT);
        if (first) {
            shelves.add(troubled);
        }
        waits(shelves, book);
        restarts(shelves, book, unseen);
        asides(shelves, book.report());
        if (troubled != null && !first) {
            shelves.add(troubled);
        }
        clean(shelves, book);
        there(shelves, book);
        if (words.isEmpty()) {
            return shelves;
        }
        // What was found by one of its files or of its commands, which its name says nothing of.
        Map<String, String> by = new HashMap<>();
        if (found != null) {
            found.stream().filter(one -> !one.has().isEmpty()).forEach(one -> by.put(one.name(), has(one)));
        }
        Predicate<Item> has = item -> item.name().toLowerCase(Locale.ROOT).contains(words) || says(item.about(), words) || item.port() > 0
                && String.valueOf(item.port()).startsWith(words) || by.containsKey(plain(item));
        List<Shelf> left = new ArrayList<>();
        for (Shelf shelf : shelves) {
            List<Item> its = Stream.concat(shelf.items().stream(), shelf.rest().stream()).filter(has).map(item -> !by.containsKey(plain(
                    item)) ? item : new Item(item.pick(), item.name(), item.ink(), item.port(), by.get(plain(item)), item.said())).toList();
            if (!its.isEmpty()) {
                left.add(new Shelf(shelf.kind(), shelf.ink(), its, List.of(), ""));
            }
        }
        vendors(left, book, words);
        sources(left, book, found);
        return left;
    }

    /** Whether a word of it begins with these: "ngi" is in "engine", and nobody who types it looks for one. */
    static boolean says(String about, String words) {
        String all = about.toLowerCase(Locale.ROOT);
        for (int at = all.indexOf(words); at >= 0; at = all.indexOf(words, at + 1)) {
            if (at == 0 || !Character.isLetterOrDigit(all.charAt(at - 1))) {
                return true;
            }
        }
        return false;
    }

    private static String plain(Item item) {
        return item.name().replaceFirst(":.*$", "");
    }

    /** The file it was found by, or the command. */
    private static String has(Found one) {
        return one.has().startsWith("/") ? one.has() : t("has the command {0}", one.has());
    }

    private static void work(List<Shelf> shelves, PackagesReport report, String working) {
        List<Item> items = new ArrayList<>();
        if (!working.isEmpty()) {
            items.add(new Item(new Pick(Subject.WORK), working, MapSigns.CYAN, 0, "", NOTHING));
        } else {
            for (Busy busy : report.busy()) {
                items.add(new Item(new Pick(Subject.WORK, busy.command()), program(busy.command()), MapSigns.CYAN, 0, "",
                        new Said(busy.user(), MapSigns.MUTED)));
            }
        }
        add(shelves, Kind.WORK, MapSigns.CYAN, items);
    }

    /** "apt-get upgrade" for "/usr/bin/apt-get -y upgrade", "unattended-upgrade" for the script Python runs. */
    static String program(String command) {
        String[] words = command.strip().split("\\s+");
        int first = words.length > 1 && words[0].matches(".*/?(python[\\d.]*|sh|bash|perl|sudo)") ? 1 : 0;
        StringBuilder said = new StringBuilder(words[first].substring(words[first].lastIndexOf('/') + 1));
        for (int i = first + 1; i < words.length && said.length() < 30; i++) {
            if (TELLING.contains(words[i]) || !words[i].startsWith("-") && !words[i].contains("::")) {
                said.append(' ').append(words[i]);
            }
        }
        return said.toString();
    }

    private static void half(List<Shelf> shelves, PackageBook book) {
        List<Item> items = new ArrayList<>(book.half().stream().map(pack -> new Item(new Pick(Subject.HALF, pack.name()), pack.name(),
                MapSigns.ALERT, 0, "", NOTHING)).toList());
        if (items.isEmpty() && !book.report().plan().problem().isEmpty()) {
            items.add(new Item(new Pick(Subject.HALF), t("apt refuses"), MapSigns.ALERT, 0, "", NOTHING));
        }
        add(shelves, Kind.HALF, MapSigns.ALERT, items);
    }

    private static void waits(List<Shelf> shelves, PackageBook book) {
        List<Update> updates = book.updates();
        List<Item> items = new ArrayList<>();
        if (updates.size() > 1) {
            long bytes = book.report().plan().cost().fetch();
            items.add(new Item(new Pick(Subject.ALL), t("all together"), MapSigns.CYAN, 0, "", new Said(bytes <= 0 ? ""
                    : Figures.bytes(bytes), MapSigns.MUTED)));
        }
        updates.forEach(update -> items.add(new Item(new Pick(Subject.UPDATE, update.name()), update.name(), null, 0, "",
                PackageWords.said(update))));
        // Those of security come before the others, and are counted apart when some of them are put away.
        int security = (int) updates.stream().filter(Update::security).count();
        int shown = items.size() <= WAITING + 2 ? items.size() : Math.max(WAITING, Math.min(1 + security, SECURITY));
        if (!items.isEmpty()) {
            List<Item> rest = items.subList(shown, items.size());
            int left = security - Math.min(security, shown - 1);
            shelves.add(new Shelf(Kind.WAIT, security > 0 ? MapSigns.ALERT : MapSigns.CYAN, List.copyOf(items.subList(0, shown)), List
                    .copyOf(rest), rest.isEmpty() ? "" : left > 0 ? t("{0} more, {1} of security", rest.size(), left) : t("{0} more", rest
                    .size())));
        }
    }

    private static void restarts(List<Shelf> shelves, PackageBook book, String unseen) {
        List<Item> items = new ArrayList<>();
        List<Item> rest = new ArrayList<>();
        if (book.serverWaits()) {
            items.add(new Item(new Pick(Subject.SERVER), t("the server"), null, 0, "", new Said(book.kernelWaiting() == null ? ""
                    : t("new kernel"), MapSigns.AMBER)));
        }
        for (Stale stale : book.stale()) {
            String since = PackageWords.ago(stale.at(), book.report().machine());
            Item item = new Item(new Pick(Subject.SERVICE, stale.unit()), PackageWords.service(stale.unit()), null, book.port(stale.unit()),
                    "", new Said(since.isEmpty() ? "" : t("for {0}", since), MapSigns.MUTED));
            (stale.unit().startsWith("systemd-") || stale.unit().equals(Uses.INIT) ? rest : items).add(item);
        }
        if (items.isEmpty() || rest.size() < 3) {
            items.addAll(rest);
            rest.clear();
        }
        if (!items.isEmpty() || !unseen.isEmpty()) {
            // Which services wait for it is not known: that is said, and not that there are none.
            shelves.add(new Shelf(Kind.RESTART, items.isEmpty() ? MapSigns.DIM : MapSigns.AMBER, items, rest, !unseen.isEmpty()
                    ? t("the services: {0}", unseen) : rest.isEmpty() ? "" : t("{0} of the system", rest.size())));
        }
    }

    /** The sources that have something wrong, the worst first. Null when none has. */
    private static Shelf troubled(PackagesReport report, Trust trust) {
        if (trust == null) {
            return null;
        }
        List<Item> items = report.sources().stream().filter(AptSource::servesPackages).filter(source -> trust.trouble(source, report) != null)
                .sorted(Comparator.comparing(source -> trust.trouble(source, report))).map(source -> new Item(pick(source), source.host(), null,
                        0, "", PackageWords.trouble(trust.trouble(source, report), source, trust, report.machine()))).toList();
        return items.isEmpty() ? null : new Shelf(Kind.SOURCES, items.get(0).said().ink(), items, List.of(), "");
    }

    /** A source is told by where it is written: the same place may be written twice. */
    static Pick pick(AptSource source) {
        return new Pick(Subject.SOURCE, source.file() + ":" + source.line());
    }

    private static void asides(List<Shelf> shelves, PackagesReport report) {
        List<Item> items = new ArrayList<>();
        for (Aside aside : report.asides()) {
            String used = aside.used();
            items.add(new Item(new Pick(Subject.ASIDE, aside.path()), used.substring(used.lastIndexOf('/') + 1), null, 0, "",
                    new Said(PackageWords.when(aside.at(), report.machine()), MapSigns.MUTED)));
        }
        add(shelves, Kind.ASIDE, MapSigns.AMBER, items);
    }

    private static void clean(List<Shelf> shelves, PackageBook book) {
        List<Item> items = new ArrayList<>();
        List<Pack> spare = book.spare();
        if (!spare.isEmpty()) {
            items.add(new Item(new Pick(Subject.SPARE), t("needed by nothing"), null, 0, "", new Said(Figures.bytes(size(spare)),
                    MapSigns.MUTED)));
        }
        long kept = book.report().room().kept();
        if (kept >= KEPT) {
            items.add(new Item(new Pick(Subject.DOWNLOADS), t("downloads kept"), null, 0, "", new Said(Figures.bytes(kept),
                    MapSigns.MUTED)));
        }
        int leftovers = book.leftovers().size();
        if (leftovers > 0) {
            items.add(new Item(new Pick(Subject.SETTINGS), t("settings of removed ones"), null, 0, "", new Said(String.valueOf(leftovers),
                    MapSigns.MUTED)));
        }
        add(shelves, Kind.CLEAN, MapSigns.DIM, items);
    }

    static long size(List<Pack> packs) {
        return packs.stream().mapToLong(Pack::kb).sum() << 10;
    }

    /** What is there, those that no new version ever comes for apart from the others. */
    private static void there(List<Shelf> shelves, PackageBook book) {
        Set<String> alone = new HashSet<>();
        List<Item> items = new ArrayList<>();
        for (Pack pack : book.held()) {
            alone.add(pack.name());
            items.add(item(book, pack, new Said(t("held back"), MapSigns.AMBER)));
        }
        for (Pack pack : book.unfollowed()) {
            if (alone.add(pack.name())) {
                items.add(item(book, pack, new Said(t("no source"), MapSigns.AMBER)));
            }
        }
        add(shelves, Kind.ALONE, MapSigns.DIM, items);
        List<Item> chosen = new ArrayList<>(book.yours().stream().filter(pack -> !alone.contains(pack.name())).map(pack ->
                item(book, pack, new Said(Figures.bytes(pack.kb() << 10), MapSigns.MUTED))).toList());
        // Those that answer on a port first: they are what the server is for.
        chosen.sort(Comparator.comparing((Item item) -> item.port() == 0).thenComparing(Item::name));
        add(shelves, Kind.CHOSEN, MapSigns.DIM, chosen);
        List<Item> system = book.system().stream().filter(pack -> !alone.contains(pack.name())).map(pack -> item(book, pack,
                new Said(Figures.bytes(pack.kb() << 10), MapSigns.MUTED))).toList();
        if (!system.isEmpty()) {
            shelves.add(new Shelf(Kind.SYSTEM, MapSigns.DIM, List.of(), system, t("show")));
        }
    }

    private static Item item(PackageBook book, Pack pack, Said said) {
        List<String> services = pack.library() ? List.of() : book.services(pack);
        return new Item(new Pick(Subject.PACK, pack.name()), pack.name(), null, services.stream().mapToInt(book::port).filter(port ->
                port > 0).findFirst().orElse(0), pack.about(), said);
    }

    /** The programs these words are about and that their authors publish: only those the server does not fetch there yet. */
    private static void vendors(List<Shelf> shelves, PackageBook book, String words) {
        PackagesReport report = book.report();
        add(shelves, Kind.VENDOR, MapSigns.VIOLET, Vendors.of(report.machine().id(), report.machine().code()).stream().filter(vendor ->
                vendor.speaksOf(words) && !Vendors.known(vendor, report.sources())).map(vendor -> new Item(new Pick(Subject.VENDOR,
                vendor.name()), vendor.name(), null, 0, vendor.about(), NOTHING)).toList());
    }

    private static void sources(List<Shelf> shelves, PackageBook book, List<Found> found) {
        if (found == null) {
            shelves.add(new Shelf(Kind.FOUND, MapSigns.VIOLET, List.of(), List.of(), t("searching")));
            return;
        }
        List<Item> items = found.stream().filter(one -> !one.has().startsWith("/") && (book.pack(one.name()) == null || !book.pack(
                one.name()).here())).map(one -> new Item(new Pick(Subject.FOUND, one.name()), one.name(), null, 0, one.has().isEmpty()
                ? one.about() : one.about().isEmpty() ? has(one) : has(one) + "  ·  " + one.about(), NOTHING)).toList();
        add(shelves, Kind.FOUND, MapSigns.VIOLET, items);
    }

    private static void add(List<Shelf> shelves, Kind kind, Color ink, List<Item> items) {
        if (!items.isEmpty()) {
            shelves.add(new Shelf(kind, ink, List.copyOf(items), List.of(), ""));
        }
    }
}
