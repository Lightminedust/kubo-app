package com.kubo.docker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class ImageNameTest {

    @Test
    void readsWhereAnImageComesFrom() {
        assertEquals(new ImageName("docker.io", "library/postgres", "16.3", ""), ImageName.of("postgres:16.3"));
        assertEquals(new ImageName("docker.io", "grafana/grafana", "latest", ""), ImageName.of("grafana/grafana"));
        assertEquals(new ImageName("docker.io", "library/redis", "7", ""), ImageName.of("index.docker.io/redis:7"));
        assertEquals(new ImageName("ghcr.io", "shop/api", "1.4", ""), ImageName.of("ghcr.io/shop/api:1.4"));
        assertEquals(new ImageName("localhost:5000", "shop/api", "latest", ""), ImageName.of("localhost:5000/shop/api"));
        assertEquals(new ImageName("registry.example.com:8443", "team/shop/api", "1", ""),
                ImageName.of(" registry.example.com:8443/team/shop/api:1 "));
    }

    @Test
    void aDigestIsKeptAndNeedsNoTag() {
        String digest = "sha256:" + "a".repeat(64);
        assertEquals(new ImageName("docker.io", "library/nginx", "", digest), ImageName.of("nginx@" + digest));
        assertEquals(new ImageName("docker.io", "library/nginx", "1.27", digest), ImageName.of("nginx:1.27@" + digest));
    }

    @Test
    void anIdIsNoName() {
        assertNull(ImageName.of("sha256:" + "a".repeat(64)));
        assertNull(ImageName.of("a".repeat(64)));
        assertNull(ImageName.of(""));
        assertNull(ImageName.of(null));
        assertNull(ImageName.of("nginx; reboot"));
    }

    @Test
    void anotherTagKeepsTheNameAsItWasWritten() {
        assertEquals("localhost:5000/shop/api:1.5", ImageName.with("localhost:5000/shop/api:1.4", "1.5"));
        assertEquals("nginx:1.27", ImageName.with("nginx", "1.27"));
    }
}
