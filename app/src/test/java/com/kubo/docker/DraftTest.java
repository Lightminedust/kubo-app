package com.kubo.docker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.docker.ComposeFile;
import com.kubo.model.docker.ComposeFile.Broken;
import com.kubo.model.docker.ComposeFile.Port;
import com.kubo.model.docker.ComposeFile.Where;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DraftTest {

    private static final String FILE = """
            services:
              web:
                image: ${REGISTRY:-docker.io}/shop/web:${TAG}
                ports:
                  - "${WEB_PORT}:80"
              db:
                image: postgres:16.3
                environment:
                  POSTGRES_PASSWORD: plain-secret
              tool:
                image: tool
                env_file: .env
            """;

    private static Draft draft(String env) {
        return new Draft(List.of(new Jobs.Text("/srv/shop/compose.yml", FILE)), new Jobs.Text("/srv/shop/.env", env));
    }

    @Test
    void whatComesFromAVariableIsChangedInTheEnv() throws Exception {
        Draft draft = draft("# the shop\nTAG=1.4\nWEB_PORT=8080\n");
        assertEquals("docker.io/shop/web:1.4", draft.file().service("web").image());
        draft.change("", pens -> pens.set("web", "image", "docker.io/shop/web:1.5"));
        assertEquals("docker.io/shop/web:1.5", draft.file().service("web").image());
        Port was = draft.file().service("web").ports().get(0);
        draft.change("", pens -> pens.port("web", was, new Port("", 8081, 80, "tcp", "", Where.NOWHERE)));
        assertEquals("# the shop\nTAG=1.5\nWEB_PORT=8081\n", draft.env());
        assertEquals(FILE, draft.text(0));
        assertEquals(List.of("web", "tool"), draft.changed());
        assertEquals(List.of("/srv/shop/.env"), draft.written().stream().map(Jobs.Text::path).toList());
    }

    @Test
    void nothingIsWrittenInAnEnvThatCannotBeRead() throws Exception {
        Draft draft = new Draft(List.of(new Jobs.Text("/srv/shop/compose.yml", FILE)), new Jobs.Text("/srv/shop/.env", null), true);
        assertEquals(List.of(), draft.missing(), "whether they have a value is not known");
        assertEquals(List.of("TAG", "WEB_PORT"), draft(null).missing().stream().map(ComposeFile.Use::name).toList());
        var refused = org.junit.jupiter.api.Assertions.assertThrows(ComposeEdit.Refused.class,
                () -> draft.change("", pens -> pens.set("web", "image", "docker.io/shop/web:1.5")));
        assertEquals(ComposeEdit.Why.CLOSED, refused.why());
        assertTrue(!draft.touched());
        draft.change("", pens -> pens.set("db", "image", "postgres:16.4"));
        assertEquals(List.of("/srv/shop/compose.yml"), draft.written().stream().map(Jobs.Text::path).toList());
    }

    @Test
    void oneOfTheFilesIsWrittenAndTheOtherIsNot() throws Exception {
        Draft draft = draft("TAG=1.4\nWEB_PORT=8080\n");
        draft.change("", pens -> pens.set("web", "image", "docker.io/shop/web:1.5"));
        draft.change("", pens -> pens.set("db", "image", "postgres:16.4"));
        assertEquals(2, draft.written().size());
        draft.kept("/srv/shop/.env");
        assertEquals(List.of("/srv/shop/compose.yml"), draft.written().stream().map(Jobs.Text::path).toList());
        assertEquals("docker.io/shop/web:1.5", draft.then().service("web").image());
        assertEquals(List.of("db"), Shift.of(draft).stream().map(Shift::service).toList());
        draft.kept("/srv/shop/compose.yml");
        assertTrue(!draft.touched());
    }

    @Test
    void typedLetterByLetterItIsOneChange() throws Exception {
        Draft draft = draft(null);
        for (String typed : List.of("postgres:1", "postgres:16", "postgres:16.4")) {
            draft.change("db image", pens -> pens.set("db", "image", typed));
        }
        assertEquals("postgres:16.4", draft.file().service("db").image());
        draft.change("db image", pens -> pens.set("db", "image", "postgres:16.3"));
        assertTrue(!draft.canUndo() && !draft.touched());
        draft.change("db image", pens -> pens.set("db", "image", "postgres:16.4"));
        draft.rest();
        draft.change("db image", pens -> pens.set("db", "image", "postgres:16.5"));
        draft.undo();
        assertEquals("postgres:16.4", draft.file().service("db").image());
        draft.undo();
        assertTrue(!draft.touched());
    }

    @Test
    void aSecretGoesToAnEnvThatWasNotThere() throws Exception {
        Draft draft = draft(null);
        assertNull(draft.env());
        draft.change("", pens -> pens.hide("db", draft.file().service("db").variable("POSTGRES_PASSWORD"), "DB_PASSWORD"));
        assertEquals("DB_PASSWORD=plain-secret\n", draft.env());
        assertEquals("plain-secret", draft.file().service("db").variable("POSTGRES_PASSWORD").value());
        // What it is told is the same: it is not made again for that.
        assertEquals(List.of("tool"), draft.changed());
        assertEquals(2, draft.lines().size());
    }

    @Test
    void whoIsNewAndWhoLeaves() throws Exception {
        Draft draft = draft(null);
        draft.change("", pens -> pens.first().service("mail", Map.of("image", "axllent/mailpit")).dropService("tool"));
        assertEquals(List.of("mail"), draft.added());
        assertEquals(List.of("tool"), draft.dropped());
        assertEquals(List.of(), draft.changed());
        draft.kept();
        assertEquals(List.of(), draft.added());
    }

    @Test
    void whatComposeUses() {
        ComposeFile file = draft("TAG=1.4\n").file();
        assertEquals(List.of("REGISTRY", "TAG", "WEB_PORT"), file.uses().stream().map(ComposeFile.Use::name).toList());
        assertEquals(List.of(false, false, true), file.uses().stream().map(ComposeFile.Use::missing).toList());
        assertEquals(List.of("web"), file.uses().get(2).services());
        assertEquals(5, file.uses().get(2).where().line());
    }

    @Test
    void aFileThatCannotBeRead() {
        ComposeFile file = ComposeRead.of("services:\n  a:\n    image: b\n   ports: [\n", Map.of());
        assertEquals(4, file.broken().line());
        assertEquals(new Broken(4, "image is there twice"), ComposeRead.of("services:\n  a:\n    image: b\n    image: c\n", Map.of()).broken());
        assertEquals(ComposeFile.EMPTY, ComposeRead.of("", Map.of()));
    }

    @Test
    void whatTheEnvSays() {
        EnvText env = EnvText.of("# a\nexport A=1 # one\nB='x # y'\nC=\"l\\nm\"\nA=2\n");
        assertEquals(Map.of("A", "2", "B", "x # y", "C", "l\nm"), env.values());
        env.set("B", "it's $5").set("D", "a b").drop("A");
        assertEquals("# a\nB=\"it's \\$5\"\nC=\"l\\nm\"\nD='a b'\n", env.text());
        assertEquals("it's $5", EnvText.of("B=\"it's \\$5\"").values().get("B"));
        assertEquals("K=v\n", EnvText.of(null).set("K", "v").text());
    }

    @Test
    void severalFilesCompleteEachOther() {
        ComposeFile file = ComposeRead.of(List.of("services:\n  a:\n    image: b:1\n    ports: [\"80:80\"]\n",
                "services:\n  a:\n    image: b:2\n    ports:\n      - 81:81\n    restart: always\n"), Map.of());
        assertEquals("b:2", file.service("a").image());
        assertEquals(List.of(80, 81), file.service("a").ports().stream().map(Port::port).toList());
        assertEquals(new Where(1, 5, 5), file.service("a").ports().get(1).where());
        assertEquals("always", file.service("a").policy());
    }
}
