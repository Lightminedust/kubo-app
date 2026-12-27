package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.model.docker.Mount;

import java.util.ArrayList;
import java.util.List;

/**
 * What outlives a container that goes away. Its folders and its named volumes come back with the next one; a volume
 * nobody named stays on the disk too, but the next container is given a new one and starts empty.
 */
final class Leftovers {

    private Leftovers() {
    }

    /** What the next container finds again, in a word each. */
    static List<String> kept(List<Mount> mounts) {
        long volumes = mounts.stream().filter(one -> one.isVolume() && !one.isNameless()).map(Mount::source).distinct()
                .count();
        long folders = mounts.stream().filter(Mount::isBind).map(Mount::source).distinct().count();
        List<String> kept = new ArrayList<>();
        if (volumes > 0) {
            kept.add(volumes == 1 ? t("1 volume") : t("{0} volumes", volumes));
        }
        if (folders > 0) {
            kept.add(folders == 1 ? t("1 folder") : t("{0} folders", folders));
        }
        return kept;
    }

    /** Said before they go, or nothing when all is found again. */
    static String lost(List<String> names) {
        return names.isEmpty() ? "" : names.size() == 1
                ? t("{0} has data in a volume with no name: the next start will not find it", names.get(0))
                : t("{0} have data in volumes with no name: the next start will not find it", String.join(", ", names));
    }
}
