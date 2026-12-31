package com.kubo.wiring;

import static com.kubo.wiring.Drawn.door;
import static com.kubo.wiring.Drawn.shop;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.docker.ComposeEdit;
import com.kubo.docker.Jobs;
import com.kubo.model.wiring.Door.Who;
import java.util.List;
import org.junit.jupiter.api.Test;

/** What is written in the file of a stack, and what of it is left alone. */
class FileWorkTest {

    private static final String FILE = """
            # the shop
            services:
              web:
                image: nginx:1.27
                ports:
                  - "443:443"
                  - "80:80"
                networks: [front]
              api:
                image: shop/api:1.4   # in step with the page
                ports:
                  - "127.0.0.1:3000:3000"
                networks:
                  - front
                  - back
              worker:
                image: shop/worker:1.4
                networks: [back]
              db:
                image: postgres:16
                networks: [back]
              cache:
                image: redis:7
                networks: [back]
            networks:
              front:
              back:
                internal: true   # nobody goes out from there
            """;

    private final Draft draft = new Draft(shop());

    private String written(String... owned) throws ComposeEdit.Refused {
        List<Jobs.Text> changed = FileWork.written("shop", List.of(new Jobs.Text("/srv/shop/compose.yml", FILE)),
                Shift.between(draft.was(), draft.now()), List.of(owned));
        return changed.isEmpty() ? FILE : changed.get(0).content();
    }

    /** What one service says of itself, without its own name. */
    private static String part(String text, String service) {
        String from = text.substring(text.indexOf("\n  " + service + ":\n") + 1);
        java.util.regex.Matcher next = java.util.regex.Pattern.compile("\n( {2})?[a-z]").matcher(from);
        return next.find() ? from.substring(0, next.start()) : from;
    }

    @Test
    void whatDoesNotConcernItLeavesItAlone() throws Exception {
        draft.plug("grafana", "bridge");
        draft.let("cockpit", door(draft.now(), "cockpit", 9091), "shop_front", true);
        assertEquals(FILE, written());
    }

    @Test
    void aServiceJoinsAndLeavesANetworkOfItsStack() throws Exception {
        draft.plug("web", "shop_back");
        draft.unplug("worker", "shop_back");
        draft.plug("worker", "shop_front");
        String now = written();
        assertTrue(part(now, "web").contains("front") && part(now, "web").contains("back"), now);
        assertTrue(part(now, "worker").contains("front") && !part(now, "worker").contains("back"), now);
        assertTrue(now.startsWith("# the shop\n") && now.contains("# in step with the page") && now.contains("# nobody goes out from there"));
    }

    @Test
    void aNewNetworkIsMadeByTheFileOfThoseThatAreOnIt() throws Exception {
        draft.gather("private", true, List.of("db", "worker"));
        String now = written("private");
        assertTrue(now.matches("(?s).*\n  private:\n(    \\S.*\n)*    internal: true\n.*"), now);
        assertTrue(now.contains("name: private"), "Docker calls it so, and not shop_private");
        assertFalse(now.contains("external"));
        assertTrue(part(now, "db").contains("private") && part(now, "worker").contains("private") && !part(now, "web").contains("private"));
    }

    @Test
    void oneThatOthersShareIsOnlyNamed() throws Exception {
        draft.plug("web", "metrics_default");
        String now = written();
        assertTrue(now.matches("(?s).*\n  metrics_default:\n    external: true\n.*")
                || now.endsWith("\n  metrics_default:\n    external: true\n"), now);
        assertTrue(part(now, "web").contains("metrics_default"));
    }

    @Test
    void aNetworkThatIsOpenedOrClosedSaysSo() throws Exception {
        draft.turn("shop_back", false);
        assertFalse(written().contains("internal: true"), written());
        draft.undo();
        draft.turn("shop_front", true);
        assertEquals(2, written().split("internal: true", -1).length - 1, written());
    }

    @Test
    void oneThatGoesIsForgotten() throws Exception {
        draft.gather("private", true, List.of("api", "worker", "db", "cache"));
        draft.drop("shop_back");
        String now = written("private");
        assertFalse(now.contains("back"), now);
    }

    @Test
    void oneThatIsOnNoneIsToldSo() throws Exception {
        draft.unplug("cache", "shop_back");
        String now = written();
        assertTrue(part(now, "cache").contains("network_mode: none") || part(now, "cache").contains("network_mode: \"none\""), now);
        assertFalse(part(now, "cache").contains("networks"));
    }

    @Test
    void aPortIsWrittenWhereItLeadsNow() throws Exception {
        draft.open("api", door(draft.now(), "api", 3000), Who.WORLD, List.of(), 3100);
        draft.open("db", door(draft.now(), "db", 5432), Who.SERVER, List.of(), 0);
        draft.open("web", door(draft.now(), "web", 80), Who.NETS, List.of(), 0);
        String now = written();
        assertTrue(part(now, "api").contains("3100:3000") && !part(now, "api").contains("127.0.0.1"), now);
        assertTrue(part(now, "db").contains("127.0.0.1:5432:5432"), now);
        assertTrue(part(now, "web").contains("443:443") && !part(now, "web").contains("80:80"), now);
    }

    @Test
    void theFileThatSpeaksOfTheNetworksIsTheOneThatIsWritten() throws Exception {
        String base = FILE.replace("    networks: [front]\n", "");
        String more = """
                services:
                  web:
                    networks: [front]
                """;
        draft.plug("web", "shop_back");
        List<Jobs.Text> changed = FileWork.written("shop", List.of(new Jobs.Text("/srv/shop/compose.yml", base),
                new Jobs.Text("/srv/shop/compose.prod.yml", more)), Shift.between(draft.was(), draft.now()), List.of());
        assertEquals(List.of("/srv/shop/compose.prod.yml"), changed.stream().map(Jobs.Text::path).toList());
        assertTrue(changed.get(0).content().contains("back"));
    }
}
