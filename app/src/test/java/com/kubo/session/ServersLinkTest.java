package com.kubo.session;

import com.kubo.links.Access;
import com.kubo.links.Link;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class ServersLinkTest {

    @AfterEach
    void forget() {
        Servers.clear();
    }

    @Test
    void aLinkReadAgainCarriesItsNewRightsToTheServerAlreadyKnown() {
        Server web = Servers.forPreview("web-01");
        Server db = Servers.known(web, link(Access.READ));
        List<Link> told = new ArrayList<>();
        db.linkProperty().addListener((observable, before, now) -> told.add(now));

        Server again = Servers.known(web, link(Access.WRITE));

        assertSame(db, again);
        assertEquals(Access.WRITE, db.access());
        assertEquals(List.of("/srv/backups"), db.link().paths());
        assertEquals(1, told.size());

        // Read once more without a change: nobody is told.
        Servers.known(web, link(Access.WRITE));
        assertEquals(1, told.size());
    }

    private static Link link(Access access) {
        return new Link("db-01", "/home/deploy/.kubo/links/db-01", "deploy", "db-01", 22, "kubo-web-01", access,
                access == Access.WRITE ? List.of("/srv/backups") : List.of(), Instant.EPOCH, "172.19.0.2", "600",
                "SHA256:test", List.of(), true);
    }
}
