package com.kubo.ui.apps;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.kubo.command.CommandEntry;
import com.kubo.model.apps.Launch;
import com.kubo.model.apps.Launch.Sight;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/** When the number of processes can be chosen, and what is said when it cannot. */
class NewAppCardTest {

    private static final Launch NODE = new Launch(Sight.THERE, "/srv/site/server.js", "/srv/site", "node server.js", List.of());
    private static final Launch OTHER = new Launch(Sight.THERE, "", "/srv/site", "next start", List.of());

    @Test
    void theCoresCanBeChosenAsSoonAsTheCardOpens() {
        assertEquals("", NewAppCard.only(false, "", 0, null));
        assertEquals("", NewAppCard.only(true, "", 3000, null));
    }

    @Test
    void aNodeScriptTakesAsManyAsAsked() {
        for (String script : List.of("/srv/api/server.js", "/srv/api/server.mjs", "/srv/api/server.cjs", "/srv/api/bin/www", "/srv/api/serv")) {
            assertEquals("", NewAppCard.only(false, script, 3000, null), script);
        }
    }

    @Test
    void anotherLanguageTakesAsManyUnlessTheyWouldFightForAPort() {
        assertEquals("", NewAppCard.only(false, "/srv/api/worker.py", 0, null));
        assertEquals("only one process can take port 4000", NewAppCard.only(false, "/srv/api/server.py", 4000, null));
        assertEquals("only one process can take port 4000", NewAppCard.only(false, "/srv/api/server", 4000,
                new Launch(Sight.THERE, "", "/srv/api", "", List.of())), "a compiled program");
    }

    @Test
    void npmStartTakesSeveralWhenItOnlyRunsNode() {
        assertEquals("", NewAppCard.only(true, "/srv/site", 3000, NODE));
        assertEquals("", NewAppCard.only(true, "/srv/site", 3000, null), "nothing says it cannot yet");
        assertFalse(NewAppCard.only(true, "/srv/site", 3000, OTHER).isEmpty());
        assertFalse(NewAppCard.only(true, "/srv/site", 0, OTHER).isEmpty());
    }

    @Test
    void whatPm2RefusesIsSaidWithoutItsName() {
        assertEquals("Script already launched, add -f option to force re-execution", AppsScope.problem(new CommandEntry(
                Instant.now(), "pm2 start", false, 1, "", "\u001B[31m[PM2][ERROR] \u001B[39mScript already launched, add"
                + " -f option to force re-execution\n", Duration.ZERO)));
    }

    @Test
    void whatIsNotThereSaysNothingOfTheCores() {
        for (Sight sight : List.of(Sight.ABSENT, Sight.FOLDER, Sight.NO_PACKAGE, Sight.NO_START)) {
            assertEquals("", NewAppCard.only(true, "/srv/site", 3000, Launch.of(sight)), sight.name());
        }
    }
}
