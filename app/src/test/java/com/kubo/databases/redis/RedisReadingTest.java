package com.kubo.databases.redis;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.databases.Flaw;
import com.kubo.databases.Held;
import com.kubo.databases.Store;
import com.kubo.databases.Store.Door;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class RedisReadingTest {

    private static final String INFO = String.join("\r\n", "# Server", "redis_version:7.4.1", "uptime_in_seconds:90", "# Clients",
            "connected_clients:3",
            "maxclients:10000", "# Memory", "used_memory:268435456", "maxmemory:0", "maxmemory_policy:noeviction", "total_system_memory:8589934592",
            "# Persistence", "rdb_last_bgsave_status:ok", "aof_enabled:0", "rdb_changes_since_last_save:12", "# Stats",
            "instantaneous_ops_per_sec:900", "keyspace_hits:30", "keyspace_misses:10", "# Commandstats",
            "cmdstat_get:calls=100,usec=300,usec_per_call=3.00", "cmdstat_type:calls=55,usec=55,usec_per_call=1.00",
            "cmdstat_pttl:calls=50,usec=50,usec_per_call=1.00", "cmdstat_object|idletime:calls=50,usec=50,usec_per_call=1.00",
            "cmdstat_info:calls=4,usec=900,usec_per_call=225.00", "cmdstat_auth:calls=9,usec=99,usec_per_call=11.00",
            "cmdstat_scan:calls=54,usec=99,usec_per_call=2.00", "cmdstat_config|get:calls=9,usec=99,usec_per_call=11.00",
            "# Keyspace", "db0:keys=5,expires=2,avg_ttl=1", "db3:keys=2,expires=0,avg_ttl=0", "");

    private static RedisFacts facts(String... config) {
        return RedisFacts.of(INFO, List.of(config), Instant.EPOCH);
    }

    private static Key key(String name, String type, long left, long bytes) {
        return new Key(name, name.getBytes(StandardCharsets.UTF_8), type, left, bytes, 0);
    }

    @Test
    void whatItSaysOfItself() {
        RedisFacts its = facts("maxmemory", "0", "save", "3600 1 300 100");
        assertEquals("7.4.1", its.version());
        assertEquals(0.75, its.found());
        assertEquals(7, its.keys());
        assertEquals(2, its.keys(3));
        assertEquals(12, its.unsaved());
        assertEquals(41, its.paced(41).rate());
        assertEquals(its.used(), its.paced(41).used());
    }

    @Test
    void whatKuboAsksIsNotToldAsTheProgramsOwn() {
        assertEquals(List.of("GET 100", "TYPE 5"), facts().asked().stream().map(one -> one.name() + " " + one.times()).toList());
    }

    @Test
    void theKeysGoByFamily() {
        List<Key> keys = List.of(key("session:101", "string", 1000, 10), key("session:102", "string", 2000, 10),
                key("session:7f3e9a10", "string", -1, 10),
                key("settings:shop", "hash", -1, 500), key("lone", "list", -1, 5));
        List<Family> all = Family.of(keys);
        assertEquals(List.of("settings:shop", "session:*", "lone"), all.stream().map(Family::pattern).toList());
        Family sessions = all.get(1);
        assertEquals(2, sessions.leaving());
        assertTrue(sessions.has("session:zzz"));
        assertFalse(sessions.has("sessions"));
        assertEquals("a\\[b\\]:*", new Family("a[b]:*", keys).sought());
        assertTrue(all.get(0).alone());
    }

    @Test
    void whatIsHeard() {
        Heard its = Heard.of("1782550000.123456 [3 172.18.0.7:40112] \"SET\" \"say \\\"hi\\\"\" \"\\x00a\\n\"");
        assertEquals("SET", its.command());
        assertEquals(3, its.base());
        assertEquals("172.18.0.7", its.address());
        assertEquals(List.of("SET", "say \"hi\"", "\\x00a\n"), its.words());
        assertNull(Heard.of("OK"));
    }

    private static List<String> keys(String line) {
        List<String> words = RedisLines.cut(line).stream().map(RedisLines.Piece::text).toList();
        return RedisBook.keys(words).stream().map(words::get).toList();
    }

    @Test
    void whichWordsOfACommandAreKeys() {
        assertEquals(List.of("a"), keys("get a"));
        assertEquals(List.of("a", "b"), keys("DEL a b"));
        assertEquals(List.of("a", "b"), keys("MSET a 1 b 2"));
        assertEquals(List.of("a", "b"), keys("BLPOP a b 5"));
        assertEquals(List.of("mail", "sent"), keys("RPOPLPUSH mail sent"));
        assertEquals(List.of("s", "t"), keys("XREAD COUNT 2 STREAMS s t 0 0"));
        assertEquals(List.of("a", "b"), keys("EVAL \"return 1\" 2 a b x"));
        assertEquals(List.of("a", "b"), keys("ZUNION 2 a b WITHSCORES"));
        assertEquals(List.of("to"), keys("BITOP AND to a b"));
        assertEquals(List.of("a"), keys("OBJECT ENCODING a"));
        assertEquals(List.of(), keys("PING"));
        assertNull(RedisBook.of(List.of("NONSENSE")));
        assertFalse(RedisBook.all().containsKey("RPOPLPUSH"));
    }

    @Test
    void aLineIsCutTheWayRedisCutsIt() {
        List<RedisLines.Piece> its = RedisLines.cut("SET \"a b\" 'it\\'s' \"\\x00\\xff\" \"é\"");
        assertEquals("a b", its.get(1).text());
        assertEquals("it's", its.get(2).text());
        assertArrayEquals(new byte[] {0, (byte) 0xff}, its.get(3).bytes());
        assertEquals("é", its.get(4).text());
        assertTrue(RedisLines.cut("GET \"open").get(1).open());
        assertTrue(RedisLines.blank("  # a note"));
        assertEquals(1, RedisLines.touched(RedisLines.cut("HSET cart 1 2")).size());
        assertEquals(0, RedisLines.touched(RedisLines.cut("HGET cart 1")).size());
    }

    @Test
    void aFaultIsToldOnItsLine() {
        List<RedisLines.Wrong> all = RedisLines.wrong("GET a\n\nHSET a b\nFLUSHALL\nRPOPLPUSH a b");
        assertEquals(List.of(3, 4), all.stream().map(RedisLines.Wrong::line).toList());
        assertTrue(all.get(0).grave());
        assertFalse(all.get(1).grave());
    }

    @Test
    void aTimeAsItIsTyped() {
        assertEquals(90, Ends.read("90"));
        assertEquals(5_400, Ends.read("1h30"));
        assertEquals(3 * 86_400, Ends.read("3 j"));
        assertEquals(7_200 + 300, Ends.read("2 h 5 min"));
        assertEquals(-1, Ends.read("soon"));
        assertEquals(-1, Ends.read("0"));
    }

    @Test
    void onlyWhatChangesIsAsked() {
        RedisWish its = new RedisWish(Map.of("maxmemory", "0", "save", "3600 1 300 100", "appendonly", "no"));
        assertEquals(0, its.with("maxmemory", "0").changes());
        RedisWish wish = its.with("maxmemory", String.valueOf(RedisWish.size("64 MB"))).with("appendonly", "yes");
        assertEquals("67108864", wish.get("maxmemory"));
        assertEquals(2, wish.changes());
        assertEquals(1, wish.without("appendonly").changes());
        assertEquals(List.of(new RedisWish.Rhythm(300, 100), new RedisWish.Rhythm(3600, 1)), its.rhythm().stream()
                .sorted(java.util.Comparator.comparingLong(RedisWish.Rhythm::seconds)).toList());
        assertTrue(its.with("save", "").forgetful());
        assertFalse(its.with("save", "").with("appendonly", "yes").forgetful());
    }

    private static byte[] b(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void keysGoInAFileAndComeBack() throws IOException {
        Key hash = key("cart:1", "hash", 60_000, 10);
        Key text = new Key("raw", new byte[] {0, 1, (byte) 0xff}, "string", -1, 3, 0);
        RedisPaper.Sheet lost = new RedisPaper.Sheet(text, new Value.Text(new byte[] {(byte) 0xfe, 0}), null);
        assertThrows(IOException.class, () -> RedisPaper.write(0, List.of(lost)));
        byte[] file = RedisPaper.write(0, List.of(
                new RedisPaper.Sheet(hash, new Value.Fields(List.of(new Value.Pair(b("a"), b("1"))), 1, "0"), null),
                new RedisPaper.Sheet(text, lost.value(), new RedisTalk.Whole("raw", text.raw(), new byte[] {9, 8}, -1))));
        List<RedisPaper.Made> all = RedisPaper.read(file);
        assertEquals(List.of("cart:1"), all.stream().limit(1).map(one -> new String(one.name(), StandardCharsets.UTF_8)).toList());
        assertEquals("1", new String(((Value.Fields) all.get(0).value()).all().get(0).value(), StandardCharsets.UTF_8));
        assertArrayEquals(text.raw(), all.get(1).name());
        assertArrayEquals(new byte[] {9, 8}, all.get(1).whole());
    }

    @Test
    void aFileOfAnEarlierKuboIsReadToo() throws IOException {
        List<RedisPaper.Made> all = RedisPaper.read(b("{\"format\":\"kubo.redis.key/v1\",\"database\":3,\"key\":\"ranking\",\"type\":\"zset\","
                + "\"ttl\":900,\"value\":[{\"member\":\"alice\",\"score\":\"12.5\"}]}"));
        assertEquals(Key.Kind.RANKED, all.get(0).kind());
        assertEquals(900_000, all.get(0).left());
        assertEquals(12.5, ((Value.Ranks) all.get(0).value()).all().get(0).score());
        assertThrows(IOException.class, () -> RedisPaper.read(b("{\"key\":\"no format\"}")));
        assertThrows(IOException.class, () -> RedisPaper.read(b("not json")));
    }

    private static Store store(List<Door> doors) {
        return new Store(Store.Kind.REDIS, Store.Where.CONTAINER, "shop-cache-1", "cache", "id", "redis:7", "shop", "/srv/shop", "172.18.0.5", 6379,
                doors,
                "/data", "shop_data", "", 7, Instant.EPOCH, true, Map.of(), false);
    }

    @Test
    void whatIsWrongWithIt() {
        Held wide = Held.of(store(List.of(new Door("0.0.0.0", 6379)))).redis(facts("maxmemory", "0", "requirepass", ""), List.of(), 0);
        assertEquals(List.of(Flaw.Kind.OPEN, Flaw.Kind.ENDLESS), Flaw.of(wide, port -> false).stream().map(Flaw::kind)
                .filter(one -> one != Flaw.Kind.FORGETFUL).toList());
        Held shut = Held.of(store(List.of(new Door("127.0.0.1", 6379)))).redis(RedisFacts.of(INFO.replace("268435456", "900000"),
                List.of("maxmemory", "0", "save", "60 1"), Instant.EPOCH), List.of(), 0);
        assertEquals(List.of(), Flaw.of(shut, port -> false));
        assertEquals(List.of(Flaw.Kind.BIG), Flaw.of(store(List.of()), Family.of(List.of(key("report", "string", -1, 40L << 20)))).stream()
                .map(Flaw::kind).toList());
    }
}
