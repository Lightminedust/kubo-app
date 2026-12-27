package com.kubo.apps;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.apps.Launch;
import com.kubo.model.apps.Launch.Sight;
import org.junit.jupiter.api.Test;

import java.util.List;

/** What the server says of an application that is about to be started. */
class LaunchCommandsTest {

    private static Launch start(String line) {
        return LaunchCommands.parsePackage("/srv/site", "PACKAGE\n{\"scripts\":{\"start\":\"" + line + "\"}}");
    }

    @Test
    void aNodeScriptSharesItsPort() {
        Launch found = LaunchCommands.parseScript("/srv/api/server.js", "SCRIPT\n/srv/api\n");
        assertEquals(Sight.THERE, found.sight());
        assertTrue(found.shares());
        assertEquals("/srv/api", found.folder());
        assertTrue(LaunchCommands.parseScript("/srv/api/bin/www", "SCRIPT\n/srv/api\n").shares(), "node runs what has no ending");
    }

    @Test
    void aProgramOrAnotherLanguageDoesNot() {
        assertFalse(LaunchCommands.parseScript("/srv/api/server", "PROGRAM\n/srv/api\n").shares());
        assertFalse(LaunchCommands.parseScript("/srv/api/server.py", "SCRIPT\n/srv/api\n").shares());
    }

    @Test
    void whatIsNotThereIsSaid() {
        assertEquals(Sight.ABSENT, LaunchCommands.parseScript("/srv/api/server.js", "ABSENT\n").sight());
        assertEquals(Sight.CLOSED, LaunchCommands.parseScript("/srv/api/server.js", "CLOSED\n").sight());
        assertEquals(Sight.FOLDER, LaunchCommands.parseScript("/srv/api", "FOLDER\n").sight());
        assertEquals(Sight.UNKNOWN, LaunchCommands.parseScript("/srv/api/server.js", "").sight(), "no answer says nothing");
        assertEquals(Sight.UNKNOWN, LaunchCommands.parsePackage("/srv/site", "PACKAGE\nnot json").sight());
        assertEquals(Sight.NO_PACKAGE, LaunchCommands.parsePackage("/srv/site", "NO_PACKAGE\n").sight());
    }

    @Test
    void npmStartThatOnlyRunsNodeIsAScript() {
        Launch found = start("node server.js");
        assertEquals("/srv/site/server.js", found.script());
        assertEquals("node server.js", found.line());
        assertEquals("/srv/site/dist/main", start("node ./dist/main").script());
        Launch variables = start("cross-env NODE_ENV=production  PORT=3000 node server.js");
        assertEquals("/srv/site/server.js", variables.script());
        assertEquals(List.of("NODE_ENV=production", "PORT=3000"), variables.env());
    }

    @Test
    void npmStartThatDoesMoreIsLeftToNpm() {
        for (String line : List.of("next start", "node server.js && echo done", "node --env-file=.env server.js", "nodemon server.js",
                "node .", "node ../other/server.js", "node $FILE", "NAME='a b' node server.js", "node server.js; rm -rf x")) {
            Launch found = start(line);
            assertFalse(found.shares(), line);
            assertEquals(Sight.THERE, found.sight(), line);
            assertEquals(line, found.line());
        }
        assertFalse(LaunchCommands.parsePackage("/srv/site",
                "PACKAGE\n{\"scripts\":{\"start\":\"node a.js\",\"prestart\":\"npm run build\"}}").shares(), "it builds first");
    }

    @Test
    void whereNothingSaysWhatToStartNpmTriesServerJs() {
        Launch asked = LaunchCommands.parsePackage("/srv/site", "PACKAGE\n{\"name\":\"site\"}");
        assertEquals("/srv/site/server.js", asked.script());
        assertEquals(Sight.NO_START, LaunchCommands.found(asked, "").sight());
        Launch found = LaunchCommands.found(asked, "/srv/site/server.js\n");
        assertEquals(Sight.THERE, found.sight());
        assertEquals("/srv/site/server.js", found.script());
    }

    @Test
    void theFileIsTheOneNodeWouldFind() {
        Launch asked = start("NODE_ENV=production node dist/main");
        Launch found = LaunchCommands.found(asked, "/srv/site/dist/main.js\n");
        assertEquals("/srv/site/dist/main.js", found.script());
        assertEquals("/srv/site", found.folder());
        assertEquals(List.of("NODE_ENV=production"), found.env());
        Launch lost = LaunchCommands.found(asked, "");
        assertFalse(lost.shares());
        assertEquals("NODE_ENV=production node dist/main", lost.line());
        assertFalse(LaunchCommands.found(asked, "/srv/site/dist/main.ts\n").shares(), "not one PM2 runs in its cluster for sure");
    }

    @Test
    void onlyAPathGoesToTheServer() {
        for (String path : List.of("/srv/$(id)", "/srv/a b", "srv/api", "/srv/../etc", "/srv/a'b")) {
            assertThrows(IllegalArgumentException.class, () -> LaunchCommands.script(path), path);
            assertThrows(IllegalArgumentException.class, () -> LaunchCommands.npm(path), path);
            assertThrows(IllegalArgumentException.class, () -> LaunchCommands.file(path), path);
        }
    }
}
