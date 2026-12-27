package com.kubo.ui.docker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.docker.Mount;
import org.junit.jupiter.api.Test;

import java.util.List;

class LeftoversTest {

    private static final String HASH = "9096685898e7e9da103ffbdbdf2f8ca5c27259d5689e26fde7059444a18057f9";

    @Test
    void aVolumeNobodyNamedIsNotFoundAgain() {
        assertTrue(new Mount("volume", "/var/lib/docker/volumes/" + HASH + "/_data", "/data", true).isNameless());
        assertTrue(new Mount("volume", HASH, "/data", true).isNameless());
        assertTrue(new Mount("volume", "", "/data", true).isNameless(), "as a compose file writes it");
        assertFalse(new Mount("volume", "/var/lib/docker/volumes/media_db/_data", "/data", true).isNameless());
        assertFalse(new Mount("bind", "/srv/" + HASH, "/data", true).isNameless());
        assertFalse(new Mount("tmpfs", "", "/tmp", true).isNameless(), "in memory, nothing is meant to stay");
    }

    @Test
    void onlyWhatTheNextOneFindsIsSaidToBeKept() {
        Mount named = new Mount("volume", "/var/lib/docker/volumes/media_db/_data", "/data", true);
        List<Mount> all = List.of(named, named, new Mount("volume", HASH, "/config", true),
                new Mount("bind", "/srv/films", "/films", true), new Mount("tmpfs", "", "/tmp", true));
        assertEquals(2, Leftovers.kept(all).size());
        assertTrue(Leftovers.kept(all).get(0).startsWith("1 "), "one volume, used twice");
        assertEquals(List.of(), Leftovers.kept(List.of(new Mount("volume", HASH, "/config", true))));
        assertEquals("", Leftovers.lost(List.of()));
        assertTrue(Leftovers.lost(List.of("cache")).contains("cache"));
    }
}
