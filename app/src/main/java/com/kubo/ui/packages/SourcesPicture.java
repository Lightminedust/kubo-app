package com.kubo.ui.packages;

import static com.kubo.i18n.Words.t;

import com.kubo.model.packages.AptSource;
import com.kubo.model.packages.PackagesReport;
import com.kubo.model.packages.SigningKey;
import com.kubo.model.packages.Trust;
import com.kubo.model.packages.Trust.Trouble;
import com.kubo.ui.MapSigns;
import com.kubo.ui.packages.PackageWords.Said;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Where the packages of the server come from: who signs, the places that are asked, and what each of them gives to this server.
 */
final class SourcesPicture extends Columns {

    interface Hands {

        void pick(AptSource source);

        /** Goes to a package. */
        void pack(String name);

        /** Shows a file of keys where it is. */
        void show(String path);
    }

    /** Its name over what of it is followed. */
    private static final double TALL = 25;
    private static final double WIDE = 430;
    /** So many packages of one place are named before the others are counted. */
    private static final int NAMED = 6;

    private PackagesReport report = PackagesReport.EMPTY;
    private Trust trust;
    private String trouble = "";
    private AptSource chosen;
    private Hands hands;
    /** The places whose packages somebody asked to see all of. */
    private final Set<Integer> whole = new HashSet<>();

    /**
     * @param trust   what was read of them, null before that
     * @param trouble why it was not read, empty when it was
     */
    void show(PackagesReport report, Trust trust, String trouble, AptSource chosen, Hands hands) {
        this.report = report;
        this.trust = trust;
        this.trouble = trouble;
        this.chosen = chosen;
        this.hands = hands;
        show(scene());
    }

    private Scene scene() {
        List<AptSource> sources = Trust.sorted(report.sources());
        Map<String, End> left = new LinkedHashMap<>();
        List<Group> right = new ArrayList<>();
        List<List<List<Tie>>> ties = new ArrayList<>();
        for (int i = 0; i < sources.size(); i++) {
            AptSource source = sources.get(i);
            List<Tie> from = new ArrayList<>();
            List<Tie> to = new ArrayList<>();
            if (trust != null && source.enabled()) {
                End signer = signer(source);
                left.putIfAbsent(signer.key(), signer);
                from.add(new Tie(signer.key(), left.get(signer.key()).ink(), Goes.HOLDS, true));
                Group gives = gives(i, source);
                right.add(gives);
                gives.ends().forEach(end -> to.add(new Tie(end.key(), end.ink(), end.act() == null && end.ink().equals(MUTED) ? Goes.WAITS
                        : Goes.HOLDS, true)));
            }
            ties.add(List.of(from, to));
        }
        return new Scene(t("sources"), MapSigns.DIM, 0.5, "", List.copyOf(left.values()), false, room -> {
            List<Line> lines = new ArrayList<>();
            for (int i = 0; i < sources.size(); i++) {
                lines.add(line(sources.get(i), ties.get(i).get(0), ties.get(i).get(1), room));
            }
            if (!trouble.isEmpty()) {
                lines.add(words(t("not read: {0}", trouble), room, 3, MapSigns.AMBER));
            } else if (trust == null) {
                lines.add(waits(t("reading")));
            } else if (sources.isEmpty()) {
                lines.add(words(t("no source at all"), room, 1, MapSigns.ALERT));
            }
            return lines;
        }, right, WIDE, null);
    }

    /** Where it is, what of it is followed, and what is wrong with it, or when it last published something. */
    private Line line(AptSource source, List<Tie> from, List<Tie> to, double room) {
        Said said = said(source);
        String follows = source.suites().equals("./") ? "" : source.suites().strip().replaceAll("\\s+", "  ")
                + (source.components().isBlank() ? "" : "  ·  " + source.components().strip().replaceAll("\\s+", "  "));
        List<String> lines = follows.isEmpty() ? List.of() : wrapped(follows, SMALL, room, 3);
        return new Line(TALL + lines.size() * TEXT_LINE + 3, from, to, source.equals(chosen), hands == null ? null : () -> hands.pick(
                source), (gc, l, r, y, t) -> {
            double end = said.words().isEmpty() ? r : r - writeTo(gc, said.words(), r, y + 13, said.ink(), SMALL) - 12;
            write(gc, cut(source.host(), NAME, end - l), l, y + 13, source.enabled() ? TEXT : MUTED, NAME);
            for (int i = 0; i < lines.size(); i++) {
                write(gc, lines.get(i), l, y + 30 + i * TEXT_LINE, MUTED, SMALL);
            }
        });
    }

    private Said said(AptSource source) {
        if (!source.enabled()) {
            return new Said(t("off"), MUTED);
        }
        if (trust == null) {
            return NOTHING;
        }
        Trouble worst = trust.trouble(source, report);
        if (worst != null) {
            return PackageWords.trouble(worst, source, trust, report.machine());
        }
        Instant last = trust.published(source);
        String ago = PackageWords.ago(last, report.machine());
        return new Said(ago.isEmpty() ? "" : t("published {0} ago", ago), MUTED);
    }

    /** Whose key what comes from there is checked with, and until when that key is good. */
    private End signer(AptSource source) {
        String ring = Trust.ring(source);
        if (source.trusted()) {
            return new End("@nobody", t("nobody"), source.host().startsWith("/") ? MapSigns.DIM : MapSigns.AMBER, t("signs it"), null);
        }
        if (source.signedBy().equals(AptSource.INSIDE)) {
            return new End("@inside " + source.file(), t("its own key"), MapSigns.DIM, t("written with it"), null);
        }
        String file = ring.substring(ring.lastIndexOf('/') + 1);
        if (trust.missing(source)) {
            return new End(ring, "", file, MapSigns.ALERT, t("is not there"), MapSigns.ALERT, null);
        }
        List<SigningKey> keys = trust.keys(source);
        String key = ring.isEmpty() ? "@system" : ring;
        Runnable shown = hands == null || ring.isEmpty() ? null : () -> hands.show(ring);
        if (keys.isEmpty()) {
            return new End(key, "", ring.isEmpty() ? t("any key it has") : file, MapSigns.DIM, trust.gpg() ? "" : t("not read, no gpg"), MUTED,
                    shown);
        }
        LocalDate until = trust.until(source);
        Trouble worst = trust.trouble(source, report);
        boolean over = worst == Trouble.KEY_OVER;
        return new End(key, "", PackageWords.signer(keys.get(0)), over ? MapSigns.ALERT : worst == Trouble.KEY_ENDS ? MapSigns.AMBER
                : MapSigns.CYAN, until == null ? "" : over ? t("ended {0}", PackageWords.day(until)) : t("until {0}", PackageWords.day(
                until)), over ? MapSigns.ALERT : MUTED, shown);
    }

    /** What this server has from there: how many for the distribution, their names for what was added to it. */
    private Group gives(int at, AptSource source) {
        List<String> packs = trust.packs(source);
        if (packs.isEmpty()) {
            return Group.of(List.of(new End(at + " ", t("nothing here"), MUTED, "", null)));
        }
        if (source.fromTheDistribution()) {
            return Group.of(List.of(new End(at + " ", PackageWords.packages(packs.size()), MapSigns.GREEN, "", null)));
        }
        boolean every = whole.contains(at) || packs.size() <= NAMED + 1;
        return new Group("", MUTED, (every ? packs : packs.subList(0, NAMED)).stream().map(name -> new End(at + " " + name, name,
                MapSigns.GREEN, "", hands == null ? null : () -> hands.pack(name))).toList(), every ? "" : t("{0} more", packs.size()
                - NAMED), () -> {
                    whole.add(at);
                    show(scene());
                });
    }

    /** The one to look at first: the first with something wrong, else the first that somebody added. */
    static AptSource first(PackagesReport report, Trust trust) {
        List<AptSource> sources = Trust.sorted(report.sources());
        return sources.stream().filter(source -> trust != null && trust.trouble(source, report) != null).min((a, b) -> trust.trouble(a,
                report).compareTo(trust.trouble(b, report))).or(() -> sources.stream().filter(source -> !source.fromTheDistribution())
                .findFirst()).orElse(sources.isEmpty() ? null : sources.get(0));
    }
}
