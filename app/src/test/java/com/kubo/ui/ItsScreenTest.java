package com.kubo.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import java.util.List;

/** A program leads to the same screen from everywhere, and one Kubo has no screen for leads nowhere. */
class ItsScreenTest {

    private static String key(String program) {
        return ItsScreen.of(program).map(ItsScreen::key).orElse("");
    }

    @Test
    void processesAndServices() {
        for (String one : List.of("postgres", "postgresql.service", "postgresql@16-main.service", "postgresql-16")) {
            assertEquals("databases:postgres", key(one), one);
        }
        for (String one : List.of("mysqld", "mysql.service", "mariadbd", "mariadb.service", "mariadb@shop.service")) {
            assertEquals("databases:mysql", key(one), one);
        }
        assertEquals("databases:redis", key("redis-server"));
        assertEquals("databases:redis", key("redis-server@cache.service"));
        assertEquals("docker", key("docker.socket"));
        assertEquals("kubernetes", key("k3s-agent.service"));
        assertEquals("kubernetes", key("kube-apiserver"));
        assertEquals("machines", key("libvirtd.service"));
        assertEquals("machines", key("qemu-system-x86"));
    }

    @Test
    void whatHasNoScreenLeadsNowhere() {
        for (String one : List.of("", "nginx", "sshd", "redis-exporter.service", "mysqldump-daily.service",
                "postgres_exporter", "postgres-exporter.service", "docker-registry", "virtual-hosts")) {
            assertTrue(ItsScreen.of(one).isEmpty(), one);
        }
    }

    @Test
    void containersByTheirImage() {
        assertEquals("databases:shop-db", ItsScreen.of("shop-db", "postgres:16-alpine").key());
        assertEquals("databases:wp-db", ItsScreen.of("wp-db", "docker.io/library/mariadb:11").key());
        assertEquals("databases:cache", ItsScreen.of("cache", "redis:7").key());
        assertEquals("docker", ItsScreen.of("metrics", "prometheuscommunity/postgres-exporter").key());
        assertEquals("docker", ItsScreen.of("ui", "rediscommander/redis-commander:latest").key());
        assertEquals("docker", ItsScreen.of("web", "nginx:1.27").key());
    }
}
