package com.kubo.docker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.docker.ComposeCheck.Flaw;
import com.kubo.docker.ComposeCheck.Kind;
import com.kubo.model.docker.ComposeFile;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class ComposeCheckTest {

    private static final String BAD = """
            version: "3.8"
            services:
              web:
                imge: nginx
                image: nginx
                ports:
                  - "80:80"
                depends_on: [api, ghost]
              api:
                image: shop/api:1.4
                ports:
                  - "127.0.0.1:80:3000"
                environment:
                  DB_URL: postgres://shop:S3cr3t-9@db:5432/shop
                  API_TOKEN: a8f7d6e5c4
                  MAILER: ${MAIL_HOST}
                networks: [front]
              db:
                image: postgres:18
                ports:
                  - "5432:5432"
                environment:
                  POSTGRES_PASSWORD: postgres
                volumes:
                  - pg:/var/lib/postgresql/data
                networks: [back]
              cache:
                image: redis:7.4
                restart: always
                networks: [back]
              store:
                image: mysql:8.4
                restart: always
            networks:
              back:
            """;

    private static Draft draft(String text) {
        return new Draft(List.of(new Jobs.Text("/srv/shop/compose.yml", text)), new Jobs.Text("/srv/shop/.env", null));
    }

    private static List<Flaw> found(Draft draft, Kind kind) {
        return ComposeCheck.of(draft, Set.of()).stream().filter(one -> one.kind() == kind).toList();
    }

    private static Flaw one(Draft draft, Kind kind) {
        List<Flaw> all = found(draft, kind);
        assertEquals(1, all.size(), kind + " in " + ComposeCheck.of(draft, Set.of()).stream().map(one -> one.kind() + " " + one.what()).toList());
        return all.get(0);
    }

    @Test
    void whatIsWrongIsToldWithWhatItShouldBe() {
        Draft draft = draft(BAD);
        assertEquals("image", one(draft, Kind.UNKNOWN_KEY).other());
        assertEquals(4, one(draft, Kind.UNKNOWN_KEY).where().line());
        assertEquals("ghost", one(draft, Kind.NO_SERVICE).what());
        assertEquals("front", one(draft, Kind.NO_NETWORK).what());
        assertEquals("pg", one(draft, Kind.NO_VOLUME).what());
        assertEquals(List.of("web", "api"), one(draft, Kind.PORT_TWICE).services());
        assertEquals("5432", one(draft, Kind.BASE_OPEN).what());
        assertEquals("MAIL_HOST", one(draft, Kind.NO_VALUE).what());
        assertEquals("POSTGRES_PASSWORD", one(draft, Kind.WEAK).what());
        assertEquals("API_TOKEN", one(draft, Kind.SECRET).what());
        assertEquals("/var/lib/postgresql", one(draft, Kind.DATA_MOVED).other());
        assertEquals(List.of("store"), one(draft, Kind.DATA_LOST).services());
        assertEquals(List.of("api", "db"), one(draft, Kind.APART).services());
        assertEquals(List.of("web", "api", "db"), one(draft, Kind.STAYS_OFF).services());
        assertEquals(List.of("web"), one(draft, Kind.NO_VERSION).services());
        assertTrue(ComposeCheck.of(draft, Set.of()).get(0).grave());
    }

    @Test
    void eachCurePutsItRightAndNothingElse() throws Exception {
        for (Kind kind : List.of(Kind.UNKNOWN_KEY, Kind.NO_SERVICE, Kind.NO_NETWORK, Kind.NO_VOLUME, Kind.PORT_TWICE, Kind.BASE_OPEN, Kind.SECRET,
                Kind.DATA_MOVED, Kind.DATA_LOST, Kind.APART, Kind.STAYS_OFF, Kind.NO_LOG_LIMIT, Kind.OLD_KEY)) {
            // A key that is there twice once it has its right name is not put right by that: the file has one of its own for this.
            Draft draft = draft(kind == Kind.UNKNOWN_KEY ? BAD.replace("    image: nginx\n", "") : BAD);
            Flaw flaw = one(draft, kind);
            draft.change("", flaw.cure());
            assertNull(draft.file().broken(), kind + ": " + draft.text(0));
            assertEquals(List.of(), found(draft, kind), kind + ": " + draft.text(0));
        }
    }

    @Test
    void allOfThemOneAfterTheOther() throws Exception {
        Draft draft = draft(BAD.replace("    imge: nginx\n", ""));
        for (int i = 0; i < 30; i++) {
            Flaw next = ComposeCheck.of(draft, Set.of()).stream().filter(one -> one.cure() != null).findFirst().orElse(null);
            if (next == null) {
                break;
            }
            draft.change("", next.cure());
        }
        assertEquals(Set.of(Kind.NO_VALUE, Kind.WEAK, Kind.NO_VERSION),
                ComposeCheck.of(draft, Set.of()).stream().map(Flaw::kind).collect(Collectors.toSet()));
        ComposeFile file = draft.file();
        assertEquals("127.0.0.1", file.service("db").ports().get(0).address());
        assertEquals("API_TOKEN=a8f7d6e5c4\n", draft.env());
    }

    @Test
    void whatRunsAlreadyKeepsItsData() {
        List<Flaw> all = ComposeCheck.of(draft(BAD), Set.of("db", "store"));
        assertFalse(all.stream().anyMatch(one -> (one.kind() == Kind.DATA_MOVED || one.kind() == Kind.DATA_LOST) && one.cure() != null));
    }

    @Test
    void aGoodFileHasNothingToSay() {
        String good = """
                services:
                  web:
                    image: nginx:1.27
                    restart: unless-stopped
                    ports: ["80:80"]
                    depends_on:
                      db: {condition: service_healthy}
                    logging: {driver: json-file, options: {max-size: 10m, max-file: "3"}}
                  db:
                    image: postgres:16.3
                    restart: unless-stopped
                    environment:
                      POSTGRES_PASSWORD: ${PW:?tell it}
                    volumes: ["pg:/var/lib/postgresql/data"]
                    healthcheck: {test: pg_isready}
                    logging: {driver: none}
                volumes: {pg: {}}
                x-anything: {imge: b}
                """;
        Draft draft = new Draft(List.of(new Jobs.Text("/a/compose.yml", good)), new Jobs.Text("/a/.env", "PW=qwertz-77\n"));
        assertEquals(List.of(), ComposeCheck.of(draft, Set.of()));
        assertEquals(Kind.BROKEN, one(draft("services:\n\ta: b\n"), Kind.BROKEN).kind());
        assertEquals(2, one(draft("services:\n\ta: b\n"), Kind.BROKEN).where().line());
    }

    @Test
    void whoCallsWhom() {
        ComposeFile file = ComposeRead.of("""
                services:
                  web:
                    image: nginx
                    command: serve --to http://api:3000
                    depends_on: [mail]
                  api:
                    image: a
                    environment:
                      - DATABASE_URL=postgres://u:p@db/shop
                      - REDIS_HOST=cache
                      - POSTGRES_USER=mail
                      - LABEL=web is good
                  db: {image: "postgres:16"}
                  cache: {image: "redis:7", network_mode: "service:db"}
                  mail: {image: mail}
                """, Map.of());
        Map<String, FileLinks.Link> all = FileLinks.of(file).stream().collect(Collectors.toMap(one -> one.from() + " " + one.to(), one -> one));
        assertEquals(Set.of("web api", "web mail", "api db", "api cache"), all.keySet());
        assertEquals(3000, all.get("web api").port());
        assertEquals(5432, all.get("api db").port());
        assertEquals("REDIS_HOST", all.get("api cache").by());
        assertFalse(all.get("web mail").calls());
        assertEquals("default", all.get("web api").network());
    }

    @Test
    void whatIsNearWhatWasTyped() {
        Book book = ComposeBook.book();
        for (String[] pair : new String[][]{{"imge", "image"}, {"enviroment", "environment"}, {"containername", "container_name"}, {"port", "ports"},
                {"depend_on", "depends_on"}, {"health_check", "healthcheck"}, {"zzz", ""}}) {
            assertEquals(pair[1], book.nearest(List.of("services", "a", pair[0])), pair[0]);
        }
        assertEquals("where its log goes", book.term(List.of("services", "a", "logging", "driver")).said());
        assertTrue(book.term(List.of("services", "a", "logging", "driver")).values().contains("none"));
        assertTrue(book.wrong(List.of("services", "a", "ports", "[]", "publish")));
        assertFalse(book.wrong(List.of("services", "a", "labels", "anything")));
        assertFalse(book.wrong(List.of("services", "imge")));
        for (Book one : List.of(book, DaemonBook.book())) {
            for (Book.Term term : one.all()) {
                assertTrue(term.kind() != Book.Kind.CHOICE || !term.values().isEmpty(), term.key());
                assertTrue(term.said().length() < 90, term.key());
            }
        }
    }

    @Test
    void whereTheCaretIs() {
        String text = """
                services:
                  web:
                    image: nginx:1.27
                    ports:
                      - "80:80"
                      - target: 80
                        pub
                    logging:
                      driver: jo
                    env_file:
                    - .env
                    re
                  api:
                    environment:
                      - A=b
                volumes:
                  da
                """;
        record Case(String at, List<String> path, String typed, boolean value) {
        }
        for (Case one : List.of(
                new Case("nginx:1.2", List.of("services", "web", "image"), "nginx:1.2", true),
                new Case("\"80:8", List.of("services", "web", "ports", "[]"), "80:8", false),
                new Case("        pub", List.of("services", "web", "ports", "[]"), "pub", false),
                new Case("driver: jo", List.of("services", "web", "logging", "driver"), "jo", true),
                new Case("- .en", List.of("services", "web", "env_file", "[]"), ".en", false),
                new Case("\n    re", List.of("services", "web"), "re", false),
                new Case("- A=", List.of("services", "api", "environment", "[]"), "A=", false),
                new Case("\n  da", List.of("volumes"), "da", false),
                new Case("target: 8", List.of("services", "web", "ports", "[]", "target"), "8", true))) {
            int caret = text.indexOf(one.at()) + one.at().length();
            YamlPlace place = YamlPlace.of(text, caret);
            assertEquals(one.path(), place.path(), one.at());
            assertEquals(one.typed(), place.typed(), one.at());
            assertEquals(one.value(), place.value(), one.at());
            assertEquals(one.typed(), text.substring(place.from(), caret), one.at());
        }
        assertEquals(List.of(), YamlPlace.of("", 0).path());
        assertEquals("ser", YamlPlace.of("ser", 3).typed());
    }

    @Test
    void whatChangedIsToldThingByThing() throws Exception {
        Draft draft = draft(BAD.replace("    imge: nginx\n", ""));
        ComposeFile.Port was = draft.file().service("web").ports().get(0);
        draft.change("", pens -> {
            pens.port("web", was, new ComposeFile.Port("", 8080, 80, "tcp", "", ComposeFile.Where.NOWHERE));
            pens.set("cache", "image", "redis:8");
            pens.of("cache").limit("cache", 256L << 20, 0);
            pens.first().dropService("store");
            pens.env().set("MAIL_HOST", "mail");
        });
        assertEquals(List.of("DROPPED store   mysql:8.4 ", "PORT web 8080 80:80 8080:80", "VARIABLE api MAILER  mail",
                "IMAGE cache  redis:7.4 redis:8",
                "MEMORY cache   268435456", "ENV  MAIL_HOST  mail"), Shift.of(draft).stream()
                .map(one -> (one.kind() + " " + one.service() + " " + one.what() + " "
                + one.before() + " " + one.after())).toList().stream().map(one ->
                one.startsWith("DROPPED") ? one.replace("store  ", "store   ").replaceAll(" +$", " ") : one)
                .toList());
        assertEquals(List.of("web", "api", "cache"), draft.changed());
    }

    @Test
    void aPasswordInAnAddressIsNotReadOverAShoulder() {
        assertTrue(Known.hidden("DATABASE_URL", "postgres://shop:not-a-real-one@db:5432/shop"));
        assertTrue(Known.hidden("REDIS_URL", "redis://:not-a-real-one@cache:6379"));
        assertTrue(Known.hidden("SESSION_SECRET", "not-a-real-one"));
        assertFalse(Known.hidden("DATABASE_URL", "postgres://shop:${DB_PASSWORD}@db:5432/shop"));
        assertFalse(Known.hidden("REDIS_URL", "redis://cache:6379"));
        assertFalse(Known.hidden("MAIL_FROM", "shop@example.com"));
        assertFalse(Known.hidden("USE_SECRET", "true"));
    }

    @Test
    void onlyOneWithANetworkOfItsOwnOpensPorts() {
        ComposeFile file = ComposeRead.of("""
                services:
                  web: {image: nginx}
                  usual: {image: nginx, network_mode: bridge}
                  bare: {image: nginx, network_mode: host}
                  beside: {image: nginx, network_mode: "service:web"}
                  alone: {image: nginx, network_mode: none}
                """, Map.of());
        assertEquals(List.of("web", "usual"), file.services().stream().filter(ComposeFile.Service::opens).map(ComposeFile.Service::name).toList());
    }
}
