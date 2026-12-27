package com.kubo.ui.docker;

import com.kubo.docker.Versions;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.Yard;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Which newer versions there are, as far as they were asked for.
 *
 * @param found what was found of each image, by its name
 * @param asked how many images there are to ask for, 0 while nobody asked
 * @param at    when the last answer came, null before that
 */
record News(Map<String, Versions.Found> found, int asked, Instant at, boolean working) {

    static final News NONE = new News(Map.of(), 0, null, false);

    /** Something newer, and those that run what it would take the place of. */
    record Fresh(Versions.Found found, List<Box> boxes) {
    }

    News {
        found = Map.copyOf(found);
    }

    Versions.Found of(Box box) {
        return found.get(box.facts().image());
    }

    /** Whether there is one it can be given without a second thought. */
    boolean newer(Box box) {
        Versions.Found its = of(box);
        return its != null && its.to() != null;
    }

    Set<String> images() {
        return found.values().stream().filter(one -> one.to() != null).map(Versions.Found::image).collect(Collectors.toSet());
    }

    List<Fresh> fresh(Yard yard) {
        return found.values().stream().filter(one -> one.to() != null).map(one -> new Fresh(one, yard.boxes().stream()
                .filter(box -> box.facts().image().equals(one.image())).toList())).filter(one -> !one.boxes().isEmpty())
                .sorted(Comparator.comparing((Fresh one) -> one.boxes().stream().noneMatch(Box::runs))
                        .thenComparing(one -> BoxWords.program(one.found().image()))).toList();
    }
}
