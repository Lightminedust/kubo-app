package com.kubo.databases.mongo;

import com.kubo.databases.mongo.Box.Index;
import com.kubo.databases.mongo.MongoFacts.Role;
import com.kubo.databases.mongo.Shape.Field;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Something to put right in a MongoDB.
 *
 * @param box    the collection it is about, null when it is about the whole
 * @param about  the index, the field or the server it is about
 * @param figure how much, in the unit of its kind
 */
public record BoxFlaw(Kind kind, boolean grave, Box box, String about, long figure) {

    public enum Kind {
        /** Whoever comes in does everything. */
        NAKED,
        /** Nobody takes what is written. */
        HEADLESS,
        /** One of the set does not answer. */
        GONE,
        /** One of the set is late, in seconds. */
        LATE,
        /** Nearly no place is left, in hundredths. */
        CROWDED,
        /** An index nobody used since, in days. */
        IDLE,
        /** An index another one does the work of. */
        TWICE,
        /** Things should go by themselves and never do: the field is no moment. */
        STAYS,
        /** A few documents have another kind of value than the others, in how many of those that were read. */
        MIXED,
        /** Documents that weigh a lot, in bytes. */
        HEAVY
    }

    private static final Duration QUIET = Duration.ofDays(3);

    public static List<BoxFlaw> of(MongoFacts facts, List<Box> boxes, Map<String, Shape> shapes, Instant now) {
        List<BoxFlaw> all = new ArrayList<>();
        if (facts != null) {
            if (facts.open()) {
                all.add(new BoxFlaw(Kind.NAKED, true, null, "", 0));
            }
            if (!facts.set().isEmpty() && facts.members().stream().noneMatch(one -> one.role() == Role.FIRST)) {
                all.add(new BoxFlaw(Kind.HEADLESS, true, null, facts.set(), 0));
            }
            facts.members().stream().filter(one -> one.role() == Role.GONE)
                    .forEach(one -> all.add(new BoxFlaw(Kind.GONE, true, null, one.name(), 0)));
            facts.members().stream().filter(one -> one.late() > 15).forEach(one -> all.add(new BoxFlaw(Kind.LATE, one.late() > 300, null, one.name(),
                    one.late())));
            int places = facts.lines() + facts.free();
            if (places > 0 && facts.lines() > places * 0.8) {
                all.add(new BoxFlaw(Kind.CROWDED, true, null, "", Math.round(100.0 * facts.lines() / places)));
            }
        }
        for (Box box : boxes) {
            Shape shape = shapes.getOrDefault(box.name(), Shape.NONE);
            for (Index one : box.indexes()) {
                Index other = box.indexes().stream().filter(one::within).findFirst().orElse(null);
                Duration since = one.since() == null ? Duration.ZERO : Duration.between(one.since(), now);
                if (other != null && !one.own()) {
                    all.add(new BoxFlaw(Kind.TWICE, false, box, one.name(), one.bytes()));
                } else if (one.used() == 0 && !one.own() && !one.unique() && one.expires() < 0 && !one.hidden() && since.compareTo(QUIET) > 0) {
                    all.add(new BoxFlaw(Kind.IDLE, false, box, one.name(), since.toDays()));
                }
                if (one.expires() >= 0 && !one.keys().isEmpty()) {
                    Field its = shape.at(one.keys().keySet().iterator().next());
                    if (its != null && its.present() > 0 && !its.kinds().containsKey("date") && !(its.list() && its.some().stream().anyMatch(
                            Instant.class::isInstance))) {
                        all.add(new BoxFlaw(Kind.STAYS, true, box, its.path(), 0));
                    }
                }
            }
            for (Field one : shape.every()) {
                rare(one).ifPresent(many -> all.add(new BoxFlaw(Kind.MIXED, false, box, one.path(), many)));
            }
            if (box.average() > 1 << 20) {
                all.add(new BoxFlaw(Kind.HEAVY, false, box, "", box.average()));
            }
        }
        all.sort(Comparator.comparing(BoxFlaw::grave).reversed().thenComparing(BoxFlaw::kind));
        return all;
    }

    /** How many have another kind of value than nearly all the others. Whole figures and others are the same kind here. */
    private static java.util.Optional<Long> rare(Field its) {
        Map<String, Integer> kinds = new java.util.LinkedHashMap<>();
        its.kinds().forEach((kind, many) -> {
            if (!kind.equals("null")) {
                kinds.merge(List.of("int", "long", "double", "decimal").contains(kind) ? "figure" : kind, many, Integer::sum);
            }
        });
        if (kinds.size() < 2) {
            return java.util.Optional.empty();
        }
        int all = kinds.values().stream().mapToInt(Integer::intValue).sum();
        int most = kinds.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        return all >= 10 && (all - most) * 5 <= all ? java.util.Optional.of((long) all - most) : java.util.Optional.empty();
    }

    /** The kind the rare ones have, as it is asked for. */
    public static String odd(Field its) {
        return its.kinds().keySet().stream().filter(one -> !one.equals("null") && !one.equals(its.kind())).findFirst().orElse(its.kind());
    }
}
