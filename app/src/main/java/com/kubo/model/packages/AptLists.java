package com.kubo.model.packages;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** The names apt lists before it does anything, by the words that introduce them. */
public final class AptLists {

    public enum Of {
        /** Came because something needed it, and nothing does any more. */
        SPARE("no longer required:"), NEW("NEW packages will be installed:", "NEW package will be installed:"),
        UPGRADED("will be upgraded:"), DOWNGRADED("will be DOWNGRADED:"), REMOVED("will be REMOVED:"),
        BACK("been kept back:", "Not upgrading:"),
        /** Given to a part of the servers first, and not to this one yet. */
        DEFERRED("due to phasing:"), OTHER(":");

        private final List<String> ends;

        Of(String... ends) {
            this.ends = List.of(ends);
        }
    }

    private final Map<Of, List<String>> names = new EnumMap<>(Of.class);

    /** What apt printed in English: the names are on the lines under each heading, two spaces from the edge. */
    public static AptLists read(Iterable<String> lines) {
        AptLists lists = new AptLists();
        Of under = null;
        for (String line : lines) {
            if (line.startsWith("  ")) {
                if (under != null) {
                    // One that goes with its settings has a star after its name.
                    Arrays.stream(line.strip().split("\\s+")).map(name -> name.replaceFirst("\\*$", ""))
                            .forEach(lists.names.computeIfAbsent(under, any -> new ArrayList<>())::add);
                }
            } else {
                String heading = line.stripTrailing();
                under = heading.startsWith("'") ? null : Arrays.stream(Of.values()).filter(one -> one.ends.stream()
                        .anyMatch(heading::endsWith)).findFirst().orElse(null);
            }
        }
        return lists;
    }

    public List<String> get(Of one) {
        return names.getOrDefault(one, List.of());
    }
}
