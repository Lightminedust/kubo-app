package com.kubo.ui;

import com.kubo.model.docker.ContainerState;
import com.kubo.model.docker.DockerContainer;
import com.kubo.model.docker.Health;
import com.kubo.model.network.Naming;
import com.kubo.model.network.Program;
import com.kubo.model.network.ServiceOwner;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** What a program is for is told by a sign before its name, and by nothing that was not read. */
class ProgramSignTest {

    private static final Naming NAMING = Naming.none().calling(List.of(container("db", "postgres:16-alpine"), container("cache", "docker.io/library/redis:7"),
            container("front", "nginx:1.27"), container("photos", "acme/photos"), container("post", "boky/postfix"), container("bare", "")));

    private static DockerContainer container(String name, String image) {
        return new DockerContainer("id-" + name, name, image, ContainerState.RUNNING, Health.NONE, "Up", "", "", List.of(), null);
    }

    private static Glyph.Kind of(ServiceOwner.Kind kind, String name) {
        return ProgramSign.of(new Program(kind, name, 0), NAMING);
    }

    @Test
    void aContainerSaysItByItsImage() {
        Map.of("db", Glyph.Kind.DATABASE, "cache", Glyph.Kind.DATABASE, "front", Glyph.Kind.GLOBE, "post", Glyph.Kind.MAIL, "photos", Glyph.Kind.BOX,
                "bare", Glyph.Kind.BOX).forEach((name, sign) -> assertEquals(sign, of(ServiceOwner.Kind.DOCKER, name), name));
        assertEquals(Glyph.Kind.BOX, of(ServiceOwner.Kind.DOCKER, "postgres"), "its name is only a name when its image was not read");
        assertEquals(Glyph.Kind.BOX, ProgramSign.of(Program.container("db"), Naming.none()));
    }

    @Test
    void aProgramSaysItByItsName() {
        Map.of("nginx", Glyph.Kind.GLOBE, "sshd", Glyph.Kind.KEY, "exim4", Glyph.Kind.MAIL, "smbd", Glyph.Kind.FOLDER, "mariadbd", Glyph.Kind.DATABASE,
                "grafana", Glyph.Kind.EYE, "node_exporter", Glyph.Kind.EYE, "fail2ban", Glyph.Kind.SHIELD, "systemd-resolve", Glyph.Kind.WRENCH,
                "shop-core", Glyph.Kind.TERMINAL).forEach((name, sign) -> assertEquals(sign, of(ServiceOwner.Kind.SYSTEM, name), name));
        assertEquals(Glyph.Kind.WINDOW, of(ServiceOwner.Kind.PM2, "nginx"), "an application is one whatever it is called");
    }

    @Test
    void theComputerOfSomebodyIsNotAllTerminals() {
        Map.of("chrome", Glyph.Kind.GLOBE, "msedge", Glyph.Kind.GLOBE, "svchost", Glyph.Kind.WRENCH, "System", Glyph.Kind.WRENCH, "mDNSResponder", Glyph.Kind.WRENCH,
                "com.docker.backend", Glyph.Kind.BOX, "java", Glyph.Kind.TERMINAL).forEach((name, sign) -> assertEquals(sign, of(ServiceOwner.Kind.SYSTEM, name), name));
        assertEquals(Glyph.Kind.BOX, of(ServiceOwner.Kind.DOCKER, "chrome"), "a container is told by its image");
    }

    @Test
    void nobodyGuesses() {
        assertNull(of(ServiceOwner.Kind.UNKNOWN, ""));
        assertNull(ProgramSign.of((Program) null, NAMING));
    }
}
