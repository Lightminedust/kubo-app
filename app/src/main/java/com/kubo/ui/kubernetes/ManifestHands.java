package com.kubo.ui.kubernetes;

import com.kubo.kubernetes.Manifest.Thing;
import com.kubo.kubernetes.ManifestCheck.Flaw;

/** What a click on the drawing of a file of Kubernetes opens. */
interface ManifestHands {

    /** The parts the settings of its objects are cut in. */
    enum Part {
        FLAWS, THINGS, ADD, IMAGE, COPIES, SCHEDULE, PORTS, VARIABLES, GIVEN, MEMORY, CORES, CHECKS, LEADS, WAYS, OPEN, RULES, CERTIFICATES,
                VALUES, ROOM,
        BETWEEN, SPACE
    }

    /** @param part the one of its settings that is opened, null for none in particular; @param which one of them, null for all */
    void open(Thing thing, Part part, Object which);

    /** What is the whole file's. */
    void file(Part part);

    /** The file as it is written. */
    void text();

    void cure(Flaw flaw);
}
