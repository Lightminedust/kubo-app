package com.kubo.databases;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.databases.Calls.Caller;
import com.kubo.databases.Calls.Who;
import com.kubo.databases.Store.Kind;
import com.kubo.databases.Store.Where;
import com.kubo.databases.StoreCommands.Found;
import com.kubo.model.network.Connection;
import com.kubo.model.server.ListeningPort;
import com.kubo.network.TalkCommands;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class StoreCommandsTest {

    private static String box(String name, String image, String project, String ip, String ports, String mounts, String cmd, String keys) {
        return "{\"id\":\"id-" + name + "\",\"name\":\"/" + name + "\",\"image\":\"" + image + "\",\"state\":\"running\",\"pid\":7,"
                + "\"since\":\"2026-12-26T10:00:00Z\",\"entry\":[\"docker-entrypoint.sh\"],\"cmd\":" + cmd + ",\"mode\":\"bridge\",\"ports\":" + ports
                + ",\"mounts\":" + mounts + ",\"ips\":[\"" + ip + "\",\"\"],\"project\":\"" + project + "\",\"service\":\""
                + name.replaceFirst("^[a-z]+-", "").replaceFirst("-1$", "") + "\",\"folder\":\"/srv/" + project + "\",\"keys\":[" + keys
                + "\"\"],\"env\":[\"\"]}";
    }

    private static final String SAID = String.join("\n", "@@who", "0", "@@now", "1782550000", "MemTotal:       16384000 kB", "203.0.113.4 172.18.0.1",
            "@@host",
            "redis-server|812|3600|/usr/bin/redis-server 127.0.0.1:6380 ",
            "mariadbd|900|7200|/usr/sbin/mariadbd ",
            "@@open", "0.0.0.0:22", "127.0.0.1:6380", "0.0.0.0:6379", "[::1]:3306", "@@sockets", "@@confs", "/etc/redis/redis.conf",
            "@@refused", "@@boxes",
            box("shop-cache-1", "redis:7-alpine", "shop", "172.18.0.5", "{\"6379/tcp\":[{\"HostIp\":\"0.0.0.0\",\"HostPort\":\"6379\"}]}",
                    "[{\"Type\":\"volume\",\"Name\":\"shop_data\",\"Source\":\"/var/lib/docker/volumes/shop_data/_data\",\"Destination\":\"/data\"}]",
                    "[\"redis-server\"]", ""),
            box("shop-db-1", "docker.io/library/postgres:17", "shop", "172.18.0.6", "{\"5432/tcp\":null}", "[]", "[\"postgres\",\"-p\",\"5433\"]",
                    "\"POSTGRES_PASSWORD\","),
            box("shop-api-1", "shop/api:1.4", "shop", "172.18.0.7", "{}", "[]", "[\"serve\"]", "\"REDIS_PASSWORD\","));

    private static Store of(Found found, String called) {
        return found.stores().stream().filter(one -> one.called().equals(called)).findFirst().orElseThrow();
    }

    @Test
    void thoseOfTheServerAndThoseInContainers() {
        Found found = StoreCommands.parse(SAID);
        assertTrue(found.root());
        assertFalse(found.refused());
        assertEquals(16_384_000L * 1024, found.memory());
        assertEquals(List.of("redis", "mariadb", "cache", "db"), found.stores().stream().map(Store::called).toList());
        Store own = of(found, "redis");
        assertEquals(Where.HOST, own.where());
        assertEquals(6380, own.port());
        assertEquals("/etc/redis/redis.conf", own.config());
        assertNull(own.wide());
        assertEquals("/var/lib/redis", own.keeps());
        Store cache = of(found, "cache");
        assertEquals(6379, cache.wide().port());
        assertEquals("shop_data", cache.volume());
        assertEquals("shop cache", cache.full());
        assertEquals("redis", own.full());
        Store db = of(found, "db");
        assertEquals(5433, db.port());
        assertTrue(db.secret());
        assertEquals("17", db.tag());
        // A program that has a password for a Redis is no Redis.
        assertEquals(3, found.boxes().size());
    }

    @Test
    void dockerThatAnswersOnlyRootIsSaid() {
        assertTrue(StoreCommands.parse("@@who\n1000\n@@refused\npermission denied while trying to connect to the docker API\n@@boxes\n").refused());
        assertFalse(StoreCommands.parse("@@who\n1000\n@@refused\n@@boxes\n").refused());
    }

    @Test
    void thePasswordAContainerWasGiven() {
        assertEquals("films", new String(StoreCommands.password(Kind.REDIS,
                "{\"env\":[],\"entry\":[\"docker-entrypoint.sh\"],\"cmd\":[\"redis-server\",\"--requirepass\",\"films\"]}")));
        assertEquals("told", new String(StoreCommands.password(Kind.REDIS,
                "{\"env\":[\"CACHE_PASS=told\"],\"entry\":null,\"cmd\":[\"sh\",\"-c\",\"redis-server --requirepass \\\"$CACHE_PASS\\\" --save 60 1\"]}")));
        assertEquals("a=b", new String(StoreCommands.password(Kind.MONGO, "{\"env\":[\"MONGO_INITDB_ROOT_PASSWORD=a=b\"]}")));
        assertNull(StoreCommands.password(Kind.REDIS, "{\"env\":[],\"entry\":null,\"cmd\":[\"redis-server\"]}"));
        assertNull(StoreCommands.password(Kind.REDIS, "no such container"));
    }

    private static Connection line(String local, int port, String remote, int from, String process, boolean in) {
        return new Connection(ListeningPort.Protocol.values()[0], local, port, remote, from, process, process.isEmpty() ? -1 : 5, "", in);
    }

    private static TalkCommands.Read talk() {
        return new TalkCommands.Read(List.of(
                line("127.0.0.1", 6380, "127.0.0.1", 40_001, "redis-server", true), line("127.0.0.1", 40_001, "127.0.0.1", 6380, "worker", false),
                line("127.0.0.1", 6380, "127.0.0.1", 40_002, "redis-server", true), line("127.0.0.1", 40_002, "127.0.0.1", 6380, "sshd", false),
                line("203.0.113.4", 41_000, "198.51.100.9", 6379, "sshd", false)), Map.of(),
                List.of(new TalkCommands.Box("shop-cache-1", 7, List.of("172.18.0.5"), List.of(new TalkCommands.Line(true, 6379, "172.18.0.7", 3),
                                new TalkCommands.Line(true, 6379, "172.18.0.1", 2))),
                        new TalkCommands.Box("shop-api-1", 9, List.of("172.18.0.7"), List.of(new TalkCommands.Line(false, 6379, "172.18.0.5", 3),
                                new TalkCommands.Line(false, 6379, "198.51.100.7", 4)))));
    }

    @Test
    void whoCallsEachOfThem() {
        Found found = StoreCommands.parse(SAID);
        Calls calls = Calls.of(found, talk(), Map.of());
        assertEquals(List.of(new Caller(Who.CONTAINER, "shop-api-1", "api", "shop", "172.18.0.7", 3),
                new Caller(Who.PROGRAM, "", "", "", "172.18.0.1", 2)),
                calls.of(of(found, "cache")));
        assertEquals(List.of("sshd", "worker"), calls.of(of(found, "redis")).stream().map(Caller::name).toList());
        assertEquals(List.of("198.51.100.7", "198.51.100.9"), calls.far().stream().map(Calls.Far::address).toList());
    }

    @Test
    void kubosOwnLinesAreNobodys() {
        Found found = StoreCommands.parse(SAID);
        Store cache = of(found, "cache");
        Store own = of(found, "redis");
        Calls calls = Calls.of(found, talk(), Map.of(cache.key(), 1, own.key(), 1, ":6379", 1));
        assertEquals(List.of(3, 1), calls.of(cache).stream().map(Caller::count).toList());
        assertEquals(List.of("worker"), calls.of(own).stream().map(Caller::name).toList());
        assertEquals(List.of("198.51.100.7"), calls.far().stream().map(Calls.Far::address).toList());
    }
}
