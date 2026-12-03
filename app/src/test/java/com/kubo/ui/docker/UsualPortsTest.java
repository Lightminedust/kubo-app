package com.kubo.ui.docker;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class UsualPortsTest {

    @Test
    void knownImagesSayTheirPort() {
        assertEquals(6379, UsualPorts.of("redis:alpine"));
        assertEquals(6379, UsualPorts.of("bitnami/redis"));
        assertEquals(6379, UsualPorts.of("redis/redis-stack:latest"));
        assertEquals(80, UsualPorts.of(" Nginx "));
        assertEquals(5432, UsualPorts.of("localhost:5000/library/postgres:16@sha256:abc"));
    }

    @Test
    void whatIsNotKnownIsNotGuessed() {
        assertEquals(0, UsualPorts.of("oliver006/redis_exporter"));
        assertEquals(0, UsualPorts.of("redis-exporter"));
        assertEquals(0, UsualPorts.of("ghcr.io/acme/private-thing:1.2"));
        assertEquals(0, UsualPorts.of(""));
        assertEquals(0, UsualPorts.of(null));
    }

    @Test
    void databasesAreKnownByTheirImage() {
        assertEquals("postgres", DockerWords.database("postgres:16"));
        assertEquals("postgres", DockerWords.database("timescale/timescaledb:latest-pg16"));
        assertEquals("mysql", DockerWords.database("mariadb:11"));
        assertEquals("redis", DockerWords.database("redis/redis-stack-server"));
        assertEquals("", DockerWords.database("prometheuscommunity/postgres-exporter"));
        assertEquals("", DockerWords.database("mongo:7"), "no screen opens it");
    }
}
