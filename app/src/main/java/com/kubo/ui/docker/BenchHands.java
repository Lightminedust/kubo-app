package com.kubo.ui.docker;

import com.kubo.docker.ComposeCheck.Flaw;

/** What a click on the drawing of a stack or of one of its containers opens. */
interface BenchHands {

    /** The parts its settings are cut in. */
    enum Part { IMAGE, PORTS, NETWORKS, DATA, VARIABLES, MEMORY, CORES, COMES, LOG, CHECK, NEEDS, RUNS, OTHER, FLAWS, ENV, NETS, STORES, FILE }

    /** @param part the one of its settings that is opened, null for none in particular; @param which one of them, null for all */
    void open(String service, Part part, Object which);

    /** What is the whole stack's. */
    void stack(Part part, Object which);

    void add();

    /** The file as it is written. */
    void text();

    void cure(Flaw flaw);
}
