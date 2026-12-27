package com.kubo.ui.docker;

import com.kubo.docker.EngineCheck.Flaw;
import com.kubo.docker.EngineCommands.Now;
import com.kubo.docker.EngineFile;
import java.util.List;

/** What a click on the drawing of Docker's own settings opens. */
interface EngineHands {

    enum Part { FLAWS, LOG, PORTS, GOES, NAMES, MIRRORS, OTHERS }

    /** @param now how Docker runs, as it was last read */
    record View(EngineFile file, String name, List<Flaw> flaws, Now now) {
    }

    void open(Part part);

    void text();

    void cure(Flaw flaw);
}
