package com.kubo.docker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.docker.ComposeEdit.Refused;
import com.kubo.docker.ComposeEdit.Why;
import org.junit.jupiter.api.Test;

/** A file somebody wrote is changed where it must be, and nowhere else. */
class ComposeEditTest {

    private static final String SHOP = """
            # the shop
            services:
              web:
                image: "nginx:1.27"   # the front
                ports:
                  - "443:443"
                  - "80:80"

              api:
                image: shop/api:1.4   # kept in step with the web page
                restart: unless-stopped
                environment:
                  API_KEY: ${API_KEY}

              # what holds the orders
              db:
                image: postgres:${PG}
                volumes:
                  - pg-data:/var/lib/data

            volumes:
              pg-data:
            """;

    @FunctionalInterface
    private interface Change {
        void in(ComposeEdit file) throws Refused;
    }

    private static String after(String text, Change change) throws Refused {
        ComposeEdit file = ComposeEdit.of(text);
        change.in(file);
        return file.text();
    }

    private static Why refused(String text, Change change) {
        ComposeEdit file = ComposeEdit.of(text);
        Why why = assertThrows(Refused.class, () -> change.in(file)).why();
        assertEquals(text, file.text());
        return why;
    }

    @Test
    void aVersionChangesItsOwnLineOnly() throws Refused {
        assertEquals(SHOP.replace("shop/api:1.4 ", "shop/api:1.5 "), after(SHOP, file -> file.set("api", "image", "shop/api:1.5")));
        assertEquals(SHOP.replace("nginx:1.27", "nginx:1.28"), after(SHOP, file -> file.set("web", "image", "nginx:1.28")));
    }

    @Test
    void whatIsWrittenSomewhereElseIsLeftAlone() {
        assertEquals(Why.VARIABLE, refused(SHOP, file -> file.set("db", "image", "postgres:17")));
        assertEquals(Why.NO_SERVICE, refused(SHOP, file -> file.set("cache", "image", "redis:7")));
        assertEquals(Why.SHAPE, refused("services:\n  web: {image: nginx}\n", file -> file.set("web", "image", "nginx:2")));
        assertEquals(Why.SHAPE, refused("services:\n  web:\n    image: nginx\n    ports: [\"80:80\"]\n", file -> file.add("web", "ports", "81:81")));
        assertEquals(Why.ABSENT, refused(SHOP, file -> file.close("web", 8080, "tcp")));
    }

    @Test
    void theWayTheFileIsWrittenIsKept() throws Refused {
        String windows = SHOP.replace("\n", "\r\n");
        assertEquals(windows.replace("shop/api:1.4 ", "shop/api:1.5 "), after(windows, file -> file.set("api", "image", "shop/api:1.5")));
        String open = SHOP.stripTrailing();
        assertEquals(open, ComposeEdit.of(open).text());
        assertEquals("", ComposeEdit.of("").text());
    }

    @Test
    void aPortIsAddedAsTheOthersAre() throws Refused {
        assertEquals(SHOP.replace("      - \"80:80\"\n", "      - \"80:80\"\n      - \"127.0.0.1:81:81\"\n"),
                after(SHOP, file -> file.add("web", "ports", "127.0.0.1:81:81")));
        assertEquals(SHOP.replace("      API_KEY: ${API_KEY}\n", "      API_KEY: ${API_KEY}\n    ports:\n      - \"3000:3000\"\n"),
                after(SHOP, file -> file.add("api", "ports", "3000:3000")));
    }

    @Test
    void aPortIsClosed() throws Refused {
        String one = after(SHOP, file -> file.close("web", 80, "tcp"));
        assertEquals(SHOP.replace("      - \"80:80\"\n", ""), one);
        // A list that holds nothing is refused by Compose.
        assertEquals(SHOP.replace("    ports:\n      - \"443:443\"\n      - \"80:80\"\n", ""), after(one, file -> file.close("web", 443, "tcp")));
    }

    @Test
    void aPortIsForThisServerOnlyAndForEverybodyAgain() throws Refused {
        String here = after(SHOP, file -> file.reach("web", 80, "tcp", "127.0.0.1"));
        assertEquals(SHOP.replace("\"80:80\"", "\"127.0.0.1:80:80\""), here);
        assertEquals(SHOP, after(here, file -> file.reach("web", 80, "tcp", "")));
        String udp = "services:\n  dns:\n    image: dns\n    ports:\n      - 53:53/udp # names\n      - 53:53\n";
        assertEquals(udp.replace("53:53/udp", "127.0.0.1:53:53/udp"), after(udp, file -> file.reach("dns", 53, "udp", "127.0.0.1")));
    }

    @Test
    void aPortWrittenOnSeveralLinesIsUnderstood() throws Refused {
        String wide = "services:\n  web:\n    image: nginx\n    ports:\n      - target: 80\n        published: \"8080\"\n        protocol: tcp\n";
        assertEquals("services:\n  web:\n    image: nginx\n    ports:\n      - target: 80\n        host_ip: 127.0.0.1\n        published: \"8080\"\n"
                + "        protocol: tcp\n", after(wide, file -> file.reach("web", 8080, "tcp", "127.0.0.1")));
        assertEquals("services:\n  web:\n    image: nginx\n", after(wide, file -> file.close("web", 8080, "tcp")));
        assertEquals(Why.VARIABLE, refused("services:\n  web:\n    image: nginx\n    ports:\n      - \"${PORT}:80\"\n", file ->
                file.close("web", 8080, "tcp")));
    }

    @Test
    void whatItMayTakeIsWrittenWhereTheFileHasIt() throws Refused {
        String plain = after(SHOP, file -> file.limit("api", "512m", "1.5"));
        assertTrue(plain.contains("    mem_limit: 512m\n") && plain.contains("    cpus: 1.5\n"), plain);
        assertEquals(SHOP, after(plain, file -> file.limit("api", "", "")));
        String swarm = "services:\n  api:\n    image: api\n    deploy:\n      resources:\n        limits:\n          memory: 256M # enough\n";
        assertEquals(swarm.replace("256M", "1g") + "          cpus: \"2\"\n", after(swarm, file -> file.limit("api", "1g", "2")));
        assertEquals(Why.SHAPE, refused(swarm, file -> file.limit("api", "", "")));
    }

    @Test
    void noLimitTakesTheSwapWithIt() throws Refused {
        String both = "services:\n  api:\n    image: api\n    mem_limit: 1g\n    memswap_limit: 2g\n    restart: always\n";
        assertEquals("services:\n  api:\n    image: api\n    restart: always\n", after(both, file -> file.limit("api", "", "")));
    }

    @Test
    void aLogStopsGrowing() throws Refused {
        String log = after(SHOP, file -> file.log("db", "10m", "3"));
        assertTrue(log.contains("      - pg-data:/var/lib/data\n    logging:\n      options:\n        max-size: 10m\n        max-file: \"3\"\n"), log);
        assertEquals(log.replace("10m", "50m").replace("\"3\"", "\"2\""), after(log, file -> file.log("db", "50m", "2")));
    }

    @Test
    void aVolumeIsNamedOnceAtTheEnd() throws Refused {
        String more = after(SHOP, file -> file.add("db", "volumes", "dumps:/dumps").volume("dumps").volume("dumps"));
        assertEquals(SHOP.replace("      - pg-data:/var/lib/data\n", "      - pg-data:/var/lib/data\n      - dumps:/dumps\n") + "  dumps:\n", more);
        String none = "services:\n  api:\n    image: api\n\n";
        assertEquals("services:\n  api:\n    image: api\n\nvolumes:\n  data:\n", after(none, file -> file.volume("data")));
        assertTrue(ComposeEdit.of(more).gives("db", "/dumps"));
        assertFalse(ComposeEdit.of(SHOP).gives("db", "/dumps"));
    }

    @Test
    void aServiceThatSharesWhatIsAboveItIsStillFound() throws Refused {
        String anchors = "x-all: &all\n  restart: always\nservices:\n  web: &web\n    <<: *all\n    image: nginx\n  two:\n    <<: *web\n    image: nginx\n";
        assertEquals(anchors.replace("two:\n    <<: *web\n    image: nginx", "two:\n    <<: *web\n    image: nginx:2"),
                after(anchors, file -> file.set("two", "image", "nginx:2")));
    }
}
