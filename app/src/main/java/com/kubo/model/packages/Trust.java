package com.kubo.model.packages;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Whom the packages of a server come from.
 *
 * @param gpg       what reads the keys is there: without it nothing is known of them
 * @param keys      those apt would accept
 * @param missing   the files of keys a source names, and that are not there
 * @param published when each list that was fetched was last written by those who publish it, by its file name
 * @param origins   what each place offers of what is on this server
 */
public record Trust(boolean gpg, List<SigningKey> keys, Set<String> missing, Map<String, Instant> published, List<Origin> origins) {

    /** What is wrong with a source, the worst first. */
    public enum Trouble {
        /** Somebody else has its key, and can sign what this server would take. */
        KEY_STOLEN,
        /** The file of its key is not there: apt takes nothing of what it has. */
        KEY_MISSING,
        /** Its key is over: apt takes nothing any more. */
        KEY_OVER,
        /** It was asked and nothing of what it has was ever had. */
        SILENT,
        /** It was written for another version of the system than the one that is there. */
        OTHER_SYSTEM,
        /** The same place is written somewhere else too. */
        TWICE,
        /** It comes over the network, and apt takes it whoever signed it. */
        UNCHECKED,
        KEY_ENDS,
        /** Nothing was published there for more than a year. */
        OLD
    }

    private static final Set<String> SYSTEMS = Set.of("xenial", "bionic", "focal", "jammy", "kinetic", "lunar", "mantic", "noble",
            "oracular", "plucky", "questing", "resolute", "stretch", "buster", "bullseye", "bookworm", "trixie", "forky", "duke");
    /** A key that ends sooner is to be looked at now. */
    private static final int SOON = 45;
    private static final int LONG = 365;

    public static final Trust UNREAD = new Trust(false, List.of(), Set.of(), Map.of(), List.of());

    /** @param packs the packages of this server whose version is had there, or whose newer one is */
    public record Origin(String uri, String suite, List<String> packs) {

        public Origin {
            packs = List.copyOf(packs);
        }
    }

    public Trust {
        keys = List.copyOf(keys);
        missing = Set.copyOf(missing);
        published = Map.copyOf(published);
        origins = List.copyOf(origins);
    }

    /** The keys this source is checked with: those of the file it names, else any of those the whole system trusts. */
    public List<SigningKey> keys(AptSource source) {
        String ring = ring(source);
        if (source.trusted() || source.signedBy().equals(AptSource.INSIDE)) {
            return List.of();
        }
        return keys.stream().filter(key -> ring.isEmpty() ? key.keyring().startsWith("/etc/apt/trusted.gpg") : key.keyring().equals(ring))
                .toList();
    }

    /** The file of keys it names, empty when it names none. */
    public static String ring(AptSource source) {
        return Arrays.stream(source.signedBy().split("[\\s,]+")).filter(word -> word.startsWith("/")).findFirst().orElse("");
    }

    public boolean missing(AptSource source) {
        return missing.contains(ring(source));
    }

    /** The key of it that somebody else has, null when there is none. One the whole system trusts is told of the place it is of. */
    private SigningKey stolen(AptSource source) {
        return keys(source).stream().filter(key -> !key.stolenFrom().isEmpty() && (!ring(source).isEmpty() || key.stolenFrom().equals(
                source.host()))).findFirst().orElse(null);
    }

    /** The file another key of it goes in, empty when that file has keys of others too. */
    public String renewed(AptSource source) {
        if (!ring(source).isEmpty()) {
            return ring(source);
        }
        SigningKey stolen = stolen(source);
        List<String> rings = (stolen != null ? List.of(stolen) : keys(source)).stream().map(SigningKey::keyring).distinct().toList();
        return rings.size() == 1 && rings.get(0).startsWith("/etc/apt/trusted.gpg.d/") && keys.stream().filter(key -> key.keyring().equals(
                rings.get(0))).count() == 1 ? rings.get(0) : "";
    }

    /** When it last published something, null when none of its lists was ever fetched. */
    public Instant published(AptSource source) {
        return source.uris().stream().flatMap(uri -> suites(source).stream().map(suite -> list(uri, suite)))
                .flatMap(list -> published.entrySet().stream()
                .filter(one -> one.getKey().startsWith(list) && one.getKey().substring(list.length()).matches("(In)?Release"))
                .map(Map.Entry::getValue)).max(Comparator.naturalOrder()).orElse(null);
    }

    /** The last day one of its keys is good; null when one of them never ends, or when none was read. */
    public LocalDate until(AptSource source) {
        List<SigningKey> its = keys(source);
        return its.isEmpty() || its.stream().anyMatch(key -> key.expires() == null) ? null : its.stream().map(SigningKey::expires)
                .max(Comparator.naturalOrder()).orElse(null);
    }

    /** The version of the system it was written for, "jammy", when that is not the one that is there; empty otherwise. */
    public static String writtenFor(AptSource source, Machine machine) {
        return suites(source).stream().map(suite -> suite.replaceFirst("[^a-z].*$", "")).filter(SYSTEMS::contains).findFirst()
                .filter(system -> SYSTEMS.contains(machine.code()) && !system.equals(machine.code())).orElse("");
    }

    /** What is worst about it, null when nothing is. Nothing is said of one that is off. */
    public Trouble trouble(AptSource source, PackagesReport report) {
        if (!source.enabled()) {
            return null;
        }
        LocalDateTime clock = report.machine().clock();
        LocalDate day = clock == null ? LocalDate.now() : clock.toLocalDate();
        LocalDate until = until(source);
        Instant last = published(source);
        boolean near = source.host().startsWith("/");
        if (stolen(source) != null) {
            return Trouble.KEY_STOLEN;
        }
        if (missing(source)) {
            return Trouble.KEY_MISSING;
        }
        if (until != null && day.isAfter(until)) {
            return Trouble.KEY_OVER;
        }
        if (last == null && !source.trusted() && report.index() != null) {
            return Trouble.SILENT;
        }
        if (!writtenFor(source, report.machine()).isEmpty()) {
            return Trouble.OTHER_SYSTEM;
        }
        if (report.sources().stream().takeWhile(other -> !other.equals(source)).anyMatch(other -> same(source, other))) {
            return Trouble.TWICE;
        }
        if (source.trusted() && !near) {
            return Trouble.UNCHECKED;
        }
        if (until != null && ChronoUnit.DAYS.between(day, until) <= SOON) {
            return Trouble.KEY_ENDS;
        }
        // The distribution writes some of its own once and for all.
        return last != null && !source.fromTheDistribution() && ChronoUnit.DAYS.between(LocalDate.ofInstant(last, report.machine().zone()),
                day) > LONG ? Trouble.OLD : null;
    }

    /** Whether one of them has nothing that is not had from the other already. */
    private static boolean same(AptSource one, AptSource other) {
        List<String> there = other.uris().stream().map(Trust::slash).toList();
        return other.enabled() && other.servesPackages() && one.servesPackages() && one.uris().stream().map(Trust::slash).allMatch(there
                ::contains) && suites(other).containsAll(suites(one)) && List.of(other.components().split("\\s+")).containsAll(List.of(
                one.components().split("\\s+")));
    }

    /** The packages of this server it offers, by name. */
    public List<String> packs(AptSource source) {
        List<String> suites = suites(source);
        List<String> places = source.uris().stream().map(Trust::slash).toList();
        return origins.stream().filter(origin -> places.contains(slash(origin.uri())) && suites.contains(origin.suite()))
                .flatMap(origin -> origin.packs().stream()).distinct().sorted().toList();
    }

    private static List<String> suites(AptSource source) {
        return Arrays.stream(source.suites().strip().split("\\s+")).filter(suite -> !suite.isEmpty()).toList();
    }

    private static String slash(String uri) {
        return uri.endsWith("/") ? uri : uri + "/";
    }

    /** What apt calls the lists it fetched there: the address, with what has no place in the name of a file written otherwise. */
    public static String list(String uri, String suite) {
        String address = slash(uri).replaceFirst("^[a-z+]+:(//)?([^@/]*@)?", "") + (suite.endsWith("/") ? suite : "dists/" + suite + "/");
        StringBuilder name = new StringBuilder();
        for (byte one : address.getBytes(StandardCharsets.UTF_8)) {
            char c = (char) (one & 0xff);
            name.append(c == '/' ? "_" : c <= 0x20 || c >= 0x7f || "\\|{}[]<>\"^~_=!@#$%^&*".indexOf(c) >= 0
                    ? String.format(Locale.ROOT, "%%%02x", (int) c) : String.valueOf(c));
        }
        return name.toString();
    }

    /** Those that serve packages: the system's own first, then what was added, then those that are off. */
    public static List<AptSource> sorted(List<AptSource> sources) {
        List<AptSource> all = new ArrayList<>(sources.stream().filter(AptSource::servesPackages).toList());
        all.sort(Comparator.comparing((AptSource one) -> !one.enabled()).thenComparing(one -> !one.fromTheDistribution()));
        return all;
    }
}
