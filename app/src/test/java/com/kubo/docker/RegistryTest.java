package com.kubo.docker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** A registry of this computer that answers what the real ones do: pages of tags, a pass to ask for, an index of platforms. */
class RegistryTest {

    private static final String DIGEST = "sha256:" + "d".repeat(64);
    private static final String ARM = "sha256:" + "a".repeat(64);
    private static final String CONFIG = "sha256:" + "c".repeat(64);
    private static final Versions.Local HERE = new Versions.Local("sha256:1", List.of("localhost/shop/api@sha256:" + "0".repeat(64)), "linux",
            "amd64",
            List.of("sha256:base"), "", "");

    private HttpServer server;
    private String place;
    private final List<String> asked = new ArrayList<>();
    /** What is answered, by its path; what is not there is a 404. */
    private Map<String, String> pages = Map.of();
    private int status = 200;
    private boolean wantsAPass;

    @BeforeEach
    void up() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        place = "localhost:" + server.getAddress().getPort();
        server.createContext("/", this::answer);
        server.start();
    }

    @AfterEach
    void down() {
        server.stop(0);
    }

    private void answer(HttpExchange exchange) throws IOException {
        try (exchange) {
            String path = exchange.getRequestURI().toString();
            String pass = exchange.getRequestHeaders().getFirst("Authorization");
            asked.add(exchange.getRequestMethod() + " " + path + (pass == null ? "" : " with a pass"));
            if (path.startsWith("/token")) {
                say(exchange, 200, "{\"token\":\"given\"}");
            } else if (wantsAPass && !"Bearer given".equals(pass)) {
                exchange.getResponseHeaders().add("WWW-Authenticate", "Bearer realm=\"http://" + place + "/token\",service=\"" + place + "\"");
                say(exchange, 401, "{}");
            } else if (status != 200) {
                say(exchange, status, "{}");
            } else if (!pages.containsKey(path)) {
                say(exchange, 404, "{}");
            } else {
                if (path.contains("n=1000") && !path.contains("last=") && pages.containsKey(path + "&last=1.5")) {
                    exchange.getResponseHeaders().add("Link", "<" + path + "&last=1.5>; rel=\"next\"");
                }
                exchange.getResponseHeaders().add("Docker-Content-Digest", DIGEST);
                say(exchange, 200, pages.get(path));
            }
        }
    }

    private static void say(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        boolean head = exchange.getRequestMethod().equals("HEAD");
        exchange.sendResponseHeaders(status, head ? -1 : bytes.length);
        if (!head) {
            exchange.getResponseBody().write(bytes);
        }
    }

    private String image(String tag) {
        return place + "/shop/api:" + tag;
    }

    @Test
    void readsEveryPageOfTags() throws IOException {
        String first = "/v2/shop/api/tags/list?n=1000";
        pages = Map.of(first, "{\"tags\":[\"1.4\",\"1.5\"]}", first + "&last=1.5", "{\"tags\":[\"1.6\",\"2.0\"]}");
        assertEquals(List.of("1.4", "1.5", "1.6", "2.0"), new Registry().tags(ImageName.of(image("1.4"))));
    }

    @Test
    void asksForAPassOnceAndKeepsIt() throws IOException {
        wantsAPass = true;
        pages = Map.of("/v2/shop/api/tags/list?n=1000", "{\"tags\":[\"1.4\"]}");
        Registry registry = new Registry();
        registry.tags(ImageName.of(image("1.4")));
        registry.tags(ImageName.of(image("1.4")));
        assertEquals(1, asked.stream().filter(one -> one.contains("/token")).count());
        assertTrue(asked.stream().anyMatch(one -> one.contains("scope=repository%3Ashop%2Fapi%3Apull")), asked.toString());
    }

    @Test
    void readsTheOneMadeForTheServerAndWhatIsLeftToFetch() throws IOException {
        pages = Map.of("/v2/shop/api/manifests/1.5", "{\"manifests\":[{\"digest\":\"sha256:" + "9".repeat(64)
                        + "\",\"platform\":{\"os\":\"linux\",\"architecture\":\"amd64\"}},{\"digest\":\"" + ARM
                        + "\",\"platform\":{\"os\":\"linux\",\"architecture\":\"arm64\"}}]}",
                "/v2/shop/api/manifests/" + ARM, "{\"config\":{\"digest\":\"" + CONFIG + "\"},\"layers\":[{\"size\":100},{\"size\":40}]}",
                "/v2/shop/api/blobs/" + CONFIG,
                "{\"created\":\"2026-11-02T10:00:00Z\",\"config\":{\"Labels\":{\"org.opencontainers.image.version\":\"1.5\"}},"
                        + "\"rootfs\":{\"diff_ids\":[\"sha256:base\",\"sha256:new\"]}}");
        Registry.Remote remote = new Registry().look(ImageName.of(image("1.5")), "linux", "arm64");
        assertEquals(DIGEST, remote.digest());
        assertEquals(Instant.parse("2026-11-02T10:00:00Z"), remote.made());
        assertEquals("1.5", remote.version());
        assertEquals(new Versions.Load(40, 1, remote.made(), "1.5"), Versions.load(remote, HERE));
        assertEquals(Registry.Why.ABSENT, assertThrows(Registry.Refused.class, () ->
                new Registry().look(ImageName.of(image("1.5")), "linux", "s390x")).why());
    }

    @Test
    void saysWhyThereIsNoAnswer() {
        for (Map.Entry<Integer, Registry.Why> one : Map.of(403, Registry.Why.PRIVATE, 404, Registry.Why.ABSENT, 429, Registry.Why.BUSY, 500,
                Registry.Why.UNREACHABLE).entrySet()) {
            status = one.getKey();
            assertEquals(one.getValue(), assertThrows(Registry.Refused.class, () -> new Registry().tags(ImageName.of(image("1.4")))).why());
        }
        server.stop(0);
        assertEquals(Registry.Why.UNREACHABLE, assertThrows(Registry.Refused.class, () -> new Registry().tags(ImageName.of(image("1.4")))).why());
    }

    @Test
    void oneThatOnlyTheServerSeesIsReachedThroughIt() throws IOException {
        pages = Map.of("/v2/shop/api/tags/list?n=1000", "{\"tags\":[\"1.4\"]}");
        List<String> through = new ArrayList<>();
        Registry registry = new Registry(name -> {
            through.add(name);
            return place;
        });
        assertEquals(List.of("1.4"), registry.tags(ImageName.of("registry.lan:5000/shop/api:1.4")));
        assertTrue(through.contains("registry.lan:5000"));
        assertTrue(Registry.near("10.0.0.4:5000") && Registry.near("registry") && Registry.near("172.20.1.1"));
        assertFalse(Registry.near("ghcr.io") || Registry.near("172.32.0.1") || Registry.near("registry.example.com:5000"));
    }

    // What it comes to

    @Test
    void findsTheNextVersionAndTheBigOne() {
        pages = Map.of("/v2/shop/api/tags/list?n=1000", "{\"tags\":[\"1.4\",\"1.5\",\"1.6\",\"2.1\",\"latest\"]}");
        Versions.Found found = Versions.look(new Registry(), image("1.4"), HERE);
        assertEquals(Versions.State.NEWER, found.state());
        assertEquals("1.6", found.tag());
        assertEquals("2.1", found.leap());
        assertEquals(image("1.6"), found.to());
    }

    @Test
    void oneMadeAgainUnderTheSameNameIsNewer() {
        pages = Map.of("/v2/shop/api/manifests/latest", "{\"config\":{\"digest\":\"" + CONFIG + "\"},\"layers\":[{\"size\":7}]}",
                "/v2/shop/api/blobs/" + CONFIG,
                "{\"created\":\"1970-01-01T00:00:00Z\",\"config\":{\"Labels\":{\"org.opencontainers.image.version\":\"3.2\"}},"
                        + "\"rootfs\":{\"diff_ids\":[\"sha256:new\"]}}");
        Versions.Found found = Versions.look(new Registry(), image("latest"), HERE);
        assertTrue(found.again());
        assertEquals("3.2", found.tag());
        assertEquals(7, found.size());
        assertNull(found.made(), "1970 is no date");
        Versions.Local same = new Versions.Local("sha256:1", List.of(place + "/shop/api@" + DIGEST), "linux", "amd64", List.of(), "", "");
        assertEquals(Versions.State.NEWEST, Versions.look(new Registry(), image("latest"), same).state());
    }

    @Test
    void whatCannotBeComparedSaysWhy() {
        assertEquals(Versions.State.PINNED, Versions.look(new Registry(), place + "/shop/api@" + DIGEST, HERE).state());
        assertEquals(Versions.State.PINNED, Versions.look(new Registry(), "sha256:" + "a".repeat(64), HERE).state());
        assertEquals(Versions.State.MADE_HERE, Versions.look(new Registry(), image("1.4"), Versions.Local.UNKNOWN).state());
        assertEquals(Versions.State.PRIVATE, Versions.look(new Registry(), image("1.4"), HERE).state());
        status = 429;
        assertEquals(Versions.State.BUSY, Versions.look(new Registry(), image("1.4"), HERE).state());
    }

    @Test
    void readsTheImagesOfTheServerAndLeavesTheRest() {
        Map<String, Versions.Local> all = Versions.parse("WARNING: something of docker's\n{\"id\":\"sha256:1\",\"digests\":[\"nginx@sha256:2\"],\"os\":\"linux\","
                + "\"arch\":\"arm64\",\"layers\":[\"sha256:3\"],\"labels\":{\"org.opencontainers.image.source\":\"https://github.com/example/shop\"}}\n{broken\n"
                + "{\"id\":\"sha256:4\",\"digests\":null,\"os\":\"linux\",\"arch\":\"amd64\",\"layers\":null,\"labels\":null}\n");
        assertEquals(2, all.size());
        assertEquals(List.of("nginx@sha256:2"), all.get("sha256:1").digests());
        assertEquals("arm64", all.get("sha256:1").arch());
        assertTrue(all.get("sha256:4").digests().isEmpty());
        assertEquals("https://github.com/example/shop/releases", Versions.notes(all.get("sha256:1").source() + ".git"));
        assertEquals("", Versions.notes("git@example.com:shop"));
    }
}
