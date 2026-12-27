package com.kubo.kubernetes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.docker.ComposeEdit.Refused;
import com.kubo.kubernetes.Manifest.Container;
import com.kubo.kubernetes.Manifest.Port;
import com.kubo.kubernetes.Manifest.Role;
import com.kubo.kubernetes.Manifest.Rule;
import com.kubo.kubernetes.Manifest.Service;
import com.kubo.kubernetes.Manifest.Thing;
import com.kubo.kubernetes.Manifest.Way;
import com.kubo.kubernetes.ManifestEdit.Probe;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ManifestEditTest {

    private static final String SHOP = ManifestTest.SHOP;

    private interface Act {
        void on(ManifestEdit pen, Manifest shop) throws Refused;
    }

    private static String changed(String text, Act act) throws Refused {
        Manifest shop = ManifestRead.of(List.of(text));
        ManifestEdit pen = new ManifestEdit(shop, 0, text);
        act.on(pen, shop);
        return pen.text();
    }

    private static Manifest read(String text) {
        Manifest its = ManifestRead.of(List.of(text));
        assertEquals(null, its.broken(), text);
        assertTrue(ManifestCheck.of(its, List.of(text)).stream().noneMatch(ManifestCheck.Flaw::grave), () ->
                ManifestCheck.of(its, List.of(text)) + "\n" + text);
        return its;
    }

    /** How many lines are not the same in both, those that were added and those that are gone. */
    private static int lines(String before, String after) {
        List<String> left = new ArrayList<>(before.lines().toList());
        List<String> right = new ArrayList<>(after.lines().toList());
        for (String line : before.lines().toList()) {
            if (right.remove(line)) {
                left.remove(line);
            }
        }
        return left.size() + right.size();
    }

    private static Thing api(Manifest shop) {
        return shop.of(Role.WORK).get(0);
    }

    private static Container its(Manifest shop) {
        return api(shop).work().containers().get(0);
    }

    @Test
    void whatRunsTakesOneLine() throws Refused {
        String image = changed(SHOP, (pen, shop) -> pen.image(api(shop), its(shop), "registry.example.com/shop/api:1.5"));
        assertEquals("registry.example.com/shop/api:1.5", its(read(image)).image());
        assertEquals(2, lines(SHOP, image));
        String copies = changed(SHOP, (pen, shop) -> pen.copies(api(shop), 5));
        assertEquals(5, api(read(copies)).work().copies());
        assertEquals(2, lines(SHOP, copies));
        String memory = changed(SHOP, (pen, shop) -> pen.memory(api(shop), its(shop), 1L << 30));
        assertEquals(1L << 30, its(read(memory)).memory());
        assertTrue(memory.contains("memory: 1Gi"), memory);
        String cores = changed(SHOP, (pen, shop) -> pen.cores(api(shop), its(shop), 1.5));
        assertEquals(1.5, its(read(cores)).cores());
        String none = changed(SHOP, (pen, shop) -> {
            pen.memory(api(shop), its(shop), 0);
            pen.cores(api(shop), its(shop), 0);
        });
        assertEquals(0, its(read(none)).memory());
        assertFalse(none.substring(0, none.indexOf("---")).contains("limits"), none);
    }

    @Test
    void whatIsKeptForItIsNeverMoreThanItMayTake() throws Refused {
        String asks = SHOP.replace("        limits:\n              memory: 512Mi",
                "        requests:\n              memory: 400Mi\n            limits:\n              memory: 512Mi");
        assertFalse(asks.equals(SHOP));
        String less = changed(asks, (pen, shop) -> pen.memory(api(shop), its(shop), 256L << 20));
        assertEquals(256L << 20, its(read(less)).asked());
        String more = changed(asks, (pen, shop) -> pen.memory(api(shop), its(shop), 1L << 30));
        assertEquals(400L << 20, its(read(more)).asked());
    }

    @Test
    void whoeverIsLedToAPortFollowsIt() throws Refused {
        String renamed = changed(SHOP, (pen, shop) -> pen.port(api(shop), its(shop), its(shop).ports().get(0), new Port("web", 4000, "")));
        Manifest shop = read(renamed);
        assertEquals("/health web", its(shop).ready());
        assertEquals("web", shop.of(Role.SERVICE).get(0).service().ways().get(0).target());
        String plain = SHOP.replace("- name: http\n              containerPort", "- containerPort").replace("port: http", "port: 3000")
                .replace("targetPort: http", "targetPort: 3000");
        Manifest moved = read(changed(plain, (pen, all) -> pen.port(api(all), its(all), its(all).ports().get(0), new Port("", 4000, ""))));
        assertEquals("/health 4000", its(moved).ready());
        assertEquals("4000", moved.of(Role.SERVICE).get(0).service().ways().get(0).target());
        Manifest two = read(changed(SHOP, (pen, all) -> pen.port(api(all), its(all), null, new Port("metrics", 9090, ""))));
        assertEquals(List.of(3000, 9090), its(two).ports().stream().map(Port::number).toList());
    }

    @Test
    void variablesAndWhereTheyComeFrom() throws Refused {
        String port = changed(SHOP, (pen, shop) -> pen.variable(api(shop), its(shop), -1, "PORT", "3000"));
        assertTrue(port.contains("value: \"3000\""), port);
        assertEquals("3000", its(read(port)).variables().get(2).value());
        String dollar = changed(SHOP, (pen, shop) -> pen.variable(api(shop), its(shop), 0, "DATABASE_URL", "postgres://$(USER)@db:5432/shop"));
        assertEquals("postgres://$(USER)@db:5432/shop", its(read(dollar)).variables().get(0).value());
        String again = changed(dollar, (pen, shop) -> pen.variable(api(shop), its(shop), 0, "DATABASE_URL", "postgres://db/shop"));
        assertEquals("postgres://db/shop", its(read(again)).variables().get(0).value());
        String gone = changed(SHOP, (pen, shop) -> pen.drop(api(shop), its(shop), 0));
        assertEquals(List.of("SESSION_SECRET"), its(read(gone)).variables().stream().map(Manifest.Variable::name).toList());
        String hidden = changed(SHOP, (pen, shop) -> pen.hide(api(shop), its(shop), 0, shop.of(Role.SECRET).get(0)));
        Manifest shop = read(hidden);
        assertEquals("shop-secrets / DATABASE_URL", its(shop).variables().get(0).from());
        assertEquals("postgres://shop@db:5432/shop", ManifestEdit.said(shop.of(Role.SECRET).get(0), "DATABASE_URL"));
    }

    @Test
    void whatItTakesAndFinds() throws Refused {
        String none = changed(SHOP, (pen, shop) -> pen.whole(api(shop), its(shop),
                shop.of(Role.CONFIG).isEmpty() ? named("shop-config") : shop.of(Role.CONFIG).get(0), false));
        assertFalse(none.contains("envFrom"), none);
        String folder = changed(SHOP, (pen, shop) -> pen.mount(api(shop), its(shop), shop.of(Role.SECRET).get(0), "/run/keys"));
        assertEquals("/run/keys", api(read(folder)).work().takes().stream().filter(one -> !one.at().isEmpty() && one.role() == Role.SECRET)
                .findFirst().orElseThrow().at());
        String back = changed(folder, (pen, shop) -> pen.unmount(api(shop), its(shop), its(shop).mounts().get(1)));
        assertEquals(SHOP, back);
    }

    private static Thing named(String name) {
        return new Thing(Role.CONFIG, "ConfigMap", "v1", name, "", java.util.Map.of(), new Manifest.Where(1, 0, 1, 1), null, null, null);
    }

    @Test
    void howOneKnowsItIsWell() throws Refused {
        String alive = changed(SHOP, (pen, shop) -> pen.probe(api(shop), its(shop), Probe.ALIVE, "/live", "http"));
        assertEquals("/live http", its(read(alive)).alive());
        String port = changed(SHOP, (pen, shop) -> pen.probe(api(shop), its(shop), Probe.READY, "", "http"));
        assertEquals("http", its(read(port)).ready());
        String none = changed(SHOP, (pen, shop) -> pen.probe(api(shop), its(shop), Probe.READY, "", ""));
        assertEquals("", its(read(none)).ready());
        String path = changed(SHOP, (pen, shop) -> pen.probe(api(shop), its(shop), Probe.READY, "/ready", "http"));
        assertEquals(2, lines(SHOP, path));
    }

    @Test
    void whoLeadsToIt() throws Refused {
        String open = changed(SHOP, (pen, shop) -> pen.type(shop.of(Role.SERVICE).get(0), "NodePort"));
        assertTrue(read(open).of(Role.SERVICE).get(0).service().open());
        String at = changed(open, (pen, shop) -> pen.way(shop.of(Role.SERVICE).get(0), shop.of(Role.SERVICE).get(0).service().ways().get(0),
                new Way(0, "", 80, "http", 30080)));
        assertEquals(30080, read(at).of(Role.SERVICE).get(0).service().ways().get(0).node());
        assertEquals(SHOP, changed(at, (pen, shop) -> pen.type(shop.of(Role.SERVICE).get(0), "ClusterIP")));
        Manifest moved = read(changed(SHOP, (pen, shop) -> pen.way(shop.of(Role.SERVICE).get(0), shop.of(Role.SERVICE).get(0).service().ways().get(0),
                new Way(0, "", 8080, "http", 0))));
        assertEquals("8080", moved.of(Role.DOOR).get(0).door().rules().get(0).port());
        String two = changed(SHOP, (pen, shop) -> pen.way(shop.of(Role.SERVICE).get(0), null, new Way(0, "", 9090, "http", 0)));
        assertEquals(List.of("port-80", "port-9090"), read(two).of(Role.SERVICE).get(0).service().ways().stream().map(Way::name).toList());
        String lost = SHOP.replace("  selector:\n    app: api\n", "  selector:\n    app: apy\n");
        assertFalse(lost.equals(SHOP));
        assertEquals(SHOP, changed(lost, (pen, shop) -> pen.lead(shop.of(Role.SERVICE).get(0), api(shop))));
    }

    @Test
    void byWherePeopleComeIn() throws Refused {
        String host = changed(SHOP, (pen, shop) -> {
            Rule now = shop.of(Role.DOOR).get(0).door().rules().get(0);
            pen.rule(shop.of(Role.DOOR).get(0), now, new Rule("www.example.com", now.path(), now.service(), now.port(), now.at()));
        });
        assertEquals("www.example.com", read(host).of(Role.DOOR).get(0).door().rules().get(0).host());
        assertFalse(host.contains("shop.example.com"), host);
        String two = changed(SHOP, (pen, shop) -> pen.rule(shop.of(Role.DOOR).get(0), null,
                new Rule("shop.example.com", "/", "api", "80", new int[0])));
        assertEquals(List.of("/api", "/"), read(two).of(Role.DOOR).get(0).door().rules().stream().map(Rule::path).toList());
        assertEquals(SHOP, changed(two, (pen, shop) -> pen.rule(shop.of(Role.DOOR).get(0), shop.of(Role.DOOR).get(0).door().rules().get(1), null)));
        String other = changed(SHOP, (pen, shop) -> pen.rule(shop.of(Role.DOOR).get(0), null,
                new Rule("admin.example.com", "/", "api", "80", new int[0])));
        assertEquals(List.of("shop.example.com", "admin.example.com"),
                read(other).of(Role.DOOR).get(0).door().rules().stream().map(Rule::host).toList());
    }

    @Test
    void valuesAreEncodedWhenTheyHaveToBe() throws Refused {
        String config = """
                apiVersion: v1
                kind: ConfigMap
                metadata:
                  name: shop-config
                data:
                  LOG_LEVEL: info
                ---
                apiVersion: v1
                kind: Secret
                metadata:
                  name: shop-secrets
                data:
                  session: c2VzYW1l
                """;
        String told = changed(config, (pen, shop) -> {
            pen.value(shop.of(Role.CONFIG).get(0), "LOG_LEVEL", "debug");
            pen.value(shop.of(Role.CONFIG).get(0), "PORT", "8080");
            pen.value(shop.of(Role.SECRET).get(0), "session", "open: it");
        });
        assertTrue(told.contains("LOG_LEVEL: debug\n  PORT: \"8080\"\n"), told);
        assertEquals("open: it", ManifestEdit.said(read(told).of(Role.SECRET).get(0), "session"));
        assertEquals("sesame", ManifestEdit.said(ManifestRead.of(List.of(config)).of(Role.SECRET).get(0), "session"));
        String renamed = changed(SHOP, (pen, shop) -> pen.rename(shop.of(Role.SECRET).get(0), "session", "cookie"));
        assertEquals("shop-secrets / cookie", its(read(renamed)).variables().get(1).from());
    }

    @Test
    void wholeObjects() throws Refused {
        String more = ManifestEdit.with(SHOP, "apiVersion: v1\nkind: Namespace\nmetadata:\n  name: shop\n");
        Manifest all = read(more);
        Thing last = all.things().get(all.things().size() - 1);
        assertEquals("Namespace", last.kind());
        assertEquals(SHOP, ManifestEdit.without(more, last));
        Manifest shop = read(SHOP);
        for (int i = 0; i < shop.things().size(); i++) {
            Thing gone = shop.things().get(i);
            String left = ManifestEdit.without(SHOP, gone);
            Manifest rest = ManifestRead.of(List.of(left));
            assertEquals(null, rest.broken(), left);
            assertEquals(shop.things().stream().filter(one -> one != gone).map(one -> one.kind() + one.name()).toList(),
                    rest.things().stream().map(one -> one.kind() + one.name()).toList(), left);
            assertFalse(left.startsWith("---") || left.stripTrailing().endsWith("---"), left);
        }
    }

    @Test
    void anObjectOfAnotherFileIsNotTouched() throws Refused {
        Manifest both = ManifestRead.of(List.of("apiVersion: v1\nkind: Namespace\nmetadata:\n  name: shop\n", SHOP));
        ManifestEdit pen = new ManifestEdit(both, 0, "apiVersion: v1\nkind: Namespace\nmetadata:\n  name: shop\n");
        org.junit.jupiter.api.Assertions.assertThrows(Refused.class, () -> pen.copies(api(both), 2));
    }
}
