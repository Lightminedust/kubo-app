package com.kubo.docker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import org.junit.jupiter.api.Test;

class FileKindTest {

    private static final String SERVICES = "services:\n  web:\n    image: nginx\n";
    private static final String POD = "apiVersion: v1\nkind: Pod\nmetadata:\n  name: web\n";

    @Test
    void aFileIsToldByItsName() {
        for (String name : List.of("compose.yml", "docker-compose.yaml", "compose.override.yml", "docker-compose.prod.yml", "compose-dev.yaml")) {
            assertEquals(FileKind.COMPOSE, FileKind.of("/srv/shop/" + name, ""), name);
        }
        for (String name : List.of("Dockerfile", "dockerfile", "Dockerfile.dev", "api.dockerfile", "Containerfile")) {
            assertEquals(FileKind.DOCKERFILE, FileKind.of("/srv/shop/" + name, ""), name);
        }
        assertEquals(FileKind.DAEMON, FileKind.of("/etc/docker/daemon.json", ""));
        assertNull(FileKind.of("/srv/shop/Dockerfile.dockerignore", ""));
        assertNull(FileKind.of("/srv/shop/composer.json", "{}"));
        assertNull(FileKind.of("/srv/app/daemon.json", "{\"port\":80}"));
    }

    @Test
    void aFileWithAnotherNameIsToldByWhatIsInIt() {
        assertEquals(FileKind.COMPOSE, FileKind.of("/srv/shop/stack.yml", SERVICES));
        assertEquals(FileKind.KUBERNETES, FileKind.of("/srv/k8s/web.yaml", POD));
        assertEquals(FileKind.KUBERNETES, FileKind.of("/srv/k8s/all.yaml", "# all of it\n---\n" + POD));
        assertNull(FileKind.of("/srv/site/config.yml", "services:\n  - web\n"));
        assertNull(FileKind.of("/srv/site/notes.txt", SERVICES));
        assertNull(FileKind.of("/srv/site/openapi.yaml", "openapi: 3.0.0\nkind: api\n"));
    }

    @Test
    void theFilesOfAStackAreReadTogether() {
        List<String> there = List.of("compose.yml", "compose.override.yml", "compose.prod.yml", "notes.txt");
        assertEquals(List.of("compose.yml", "compose.override.yml"), FileKind.with("compose.yml", true, there));
        assertEquals(List.of("compose.yml", "compose.override.yml"), FileKind.with("compose.override.yml", false, there));
        assertEquals(List.of("compose.yml", "compose.prod.yml"), FileKind.with("compose.prod.yml", false, there));
        assertEquals(List.of("compose.prod.yml"), FileKind.with("compose.prod.yml", true, there), "it stands by itself");
        assertEquals(List.of("stack.yml"), FileKind.with("stack.yml", false, List.of("stack.yml")));
    }
}
