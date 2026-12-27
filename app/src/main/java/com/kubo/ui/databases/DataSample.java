package com.kubo.ui.databases;

import com.kubo.databases.Calls.Caller;
import com.kubo.databases.Calls.Who;
import com.kubo.databases.Flaw;
import com.kubo.databases.Held;
import com.kubo.databases.Held.Part;
import com.kubo.databases.Held.State;
import com.kubo.databases.Store;
import com.kubo.databases.Store.Door;
import com.kubo.databases.Store.Kind;
import com.kubo.databases.Store.Where;
import com.kubo.databases.redis.Family;
import com.kubo.databases.redis.Key;
import com.kubo.databases.redis.RedisFacts;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Made up databases, only for the previews: a shop, and a server that runs a lot of them. */
final class DataSample {

    static final Instant NOW = Instant.parse("2026-12-26T14:20:00Z");
    private static final long MB = 1L << 20;
    private static final long GB = 1L << 30;

    private DataSample() {
    }

    static Store box(Kind kind, String project, String called, String image, List<Door> doors, String volume, boolean runs) {
        return new Store(kind, Where.CONTAINER, project + "-" + called + "-1", called, "id-" + project + called, image, project, "/srv/" + project,
                "172.20.0."
                + (called.length() + 3), kind.port(), doors, volume.isEmpty() ? "" : "/var/lib/docker/volumes/" + volume + "/_data", volume, "", 0,
                NOW.minusSeconds(900_000), runs, Map.of(), false);
    }

    static Store host(Kind kind, String keeps, String config) {
        return new Store(kind, Where.HOST, kind.word(), kind.word(), "", "", "", "", "127.0.0.1", kind.port(),
                List.of(new Door("127.0.0.1", kind.port())),
                keeps, "", config, 812, NOW.minusSeconds(4_000_000), true, Map.of(), false);
    }

    static Caller box(String project, String called, int count) {
        return new Caller(Who.CONTAINER, project + "-" + called + "-1", called, project, "172.20.0.9", count);
    }

    /** @param most 0 for no limit */
    static RedisFacts facts(String version, long used, long most, String policy, long keys, long expiring, boolean locked, String save, Map<String,
            String> more) {
        StringBuilder info = new StringBuilder("redis_version:" + version + "\nused_memory:" + used + "\nused_memory_peak:" + used * 5 / 4
                + "\nmaxmemory:" + most
                + "\nused_memory_rss:" + used * 11 / 10
                + "\nmaxmemory_policy:" + policy + "\ntotal_system_memory:" + 8 * GB
                + "\nconnected_clients:19\ninstantaneous_ops_per_sec:412\nkeyspace_hits:9712000"
                + "\nkeyspace_misses:288000\nuptime_in_seconds:864000\nrdb_last_save_time:" + NOW.minusSeconds(720).getEpochSecond()
                + "\nrdb_changes_since_last_save:340\nrdb_last_bgsave_status:ok\nrole:master\naof_enabled:0\ndb0:keys=" + keys + ",expires="
                + expiring
                + ",avg_ttl=0\ncmdstat_get:calls=9100000,usec=18200000,usec_per_call=2.0\ncmdstat_hset:calls=610000,usec=3050000,usec_per_call=5.0"
                + "\ncmdstat_set:calls=2200000,usec=6600000,usec_per_call=3.0\ncmdstat_blpop:calls=94000,usec=940000,usec_per_call=10.0"
                + "\ncmdstat_zrevrange:calls=41000,usec=2050000,usec_per_call=50.0\ncmdstat_xadd:calls=380000,usec=1520000,usec_per_call=4.0\n");
        more.forEach((name, value) -> info.append(name).append(':').append(value).append('\n'));
        return RedisFacts.of(info.toString(), List.of("requirepass", locked ? "x" : "", "save", save, "appendonly", "no", "databases", "16",
                "maxmemory",
                String.valueOf(most), "maxmemory-policy", policy, "timeout", "0", "maxclients", "10000"), NOW);
    }

    static Data shop() {
        Held sql = Held.of(box(Kind.POSTGRES, "shop", "db", "postgres:17-alpine", List.of(), "shop_db-data", true))
                .sql(List.of(new Part("shop", 812 * MB, 31), new Part("analytics", 240 * MB, 9)), 0, 1052 * MB).disk(1300 * MB)
                .callers(List.of(box("shop", "api", 14), box("shop", "worker", 4), box("shop", "admin", 1)));
        Held redis = Held.of(box(Kind.REDIS, "shop", "cache", "redis:7-alpine", List.of(new Door("", 6379)), "shop_cache-data", true))
                .redis(facts("7.4.1", 92 * MB, 256 * MB, "allkeys-lru", 48_210, 41_000, false, "3600 1 300 100", Map.of()),
                List.of(new Part("session:*", 41 * MB, 38_000),
                        new Part("cart:*", 22 * MB, 6_100), new Part("product:*", 14 * MB, 3_900), new Part("queue:mail", 3 * MB, 1)), 5)
                        .disk(38 * MB)
                .callers(List.of(box("shop", "api", 12), box("shop", "worker", 6)));
        Held mongo = Held.of(box(Kind.MONGO, "reviews", "mongo", "mongo:8.0", List.of(new Door("127.0.0.1", 27017)), "", true)).said(State.READ, "")
                .disk(-1)
                .callers(List.of(box("reviews", "app", 5)));
        Held host = Held.of(host(Kind.MYSQL, "/var/lib/mysql", "/etc/mysql/mariadb.conf.d/50-server.cnf"))
                .sql(List.of(new Part("wordpress", 96 * MB, 12)), 0, 96 * MB)
                .disk(310 * MB).callers(List.of(new Caller(Who.PROGRAM, "php-fpm8.3", "php-fpm8.3", "", "127.0.0.1", 3)));
        Held away = Held.of(outside(Kind.POSTGRES, "db.example.net", 5432)).said(State.READ, "").callers(List.of(box("shop", "worker", 2)));
        return data("shop-1", List.of(sql, redis, mongo, host), List.of(away), true);
    }

    /** Long names, long paths, what only root is told, and a set of three servers elsewhere. */
    static Data named() {
        List<Caller> callers = List.of(box("storefront", "storefront-control-api", 21), box("storefront", "storefront-consumer-notify", 9),
                box("storefront", "storefront-search-indexer", 4), box("storefront", "gateway", 1));
        Store kept = box(Kind.POSTGRES, "storefront", "postgres", "postgres:16", List.of(), "", true);
        Held sql = Held.of(new Store(kept.kind(), kept.where(), kept.name(), kept.called(), kept.id(), kept.image(), kept.project(), kept.folder(),
                kept.address(), kept.port(), kept.doors(), "/srv/storefront/docker-data/postgres", "", "", 0, kept.since(), true, Map.of(), false))
                .sql(List.of(new Part("storefront", 812 * MB, 31)), 0, 812 * MB).callers(callers);
        Held redis = Held.of(box(Kind.REDIS, "storefront-infra", "redis", "redis:7", List.of(), "storefront-infra_redis-data", true))
                .redis(facts("7.4.1", 9 * MB, 0, "noeviction", 210, 100, false, "", Map.of()), List.of(new Part("session:*", 4 * MB, 200)), 0)
                .callers(callers.subList(0, 3));
        Held closed = Held.of(host(Kind.POSTGRES, "/var/lib/postgresql/17/main", "/etc/postgresql/17/main/postgresql.conf")).said(State.CLOSED, "");
        Held maria = Held.of(host(Kind.MYSQL, "/var/lib/mysql", "")).said(State.CLOSED, "");
        Held away = Held.of(outside(Kind.MONGO, "cluster0.ab1cd.mongodb.example.net", 27017))
                .said(State.READ, com.kubo.i18n.Words.t("{0} servers", 3))
                .callers(callers.subList(0, 2));
        return data("shop-1", List.of(sql, redis, closed, maria), List.of(away), false);
    }

    static Data busy() {
        List<Held> all = new ArrayList<>();
        String[] projects = {"shop", "billing", "search", "mail", "metrics", "auth", "media"};
        Random random = new Random(4);
        for (String project : projects) {
            List<Caller> callers = new ArrayList<>();
            for (String who : List.of("api", "worker", "scheduler", "notifications", "web").subList(0, 1 + random.nextInt(5))) {
                callers.add(box(project, who, 1 + random.nextInt(40)));
            }
            all.add(Held.of(box(Kind.POSTGRES, project, project + "-database", "postgres:16", List.of(), project + "_database-data", true))
                    .sql(List.of(new Part(project, (400 + random.nextInt(9000)) * MB, 40), new Part(project + "_archive", 300 * MB, 9)), 0, 9 * GB)
                    .disk(12 * GB)
                    .callers(callers));
            all.add(Held.of(box(Kind.REDIS, project, project + "-cache", "redis:7", project.equals("mail") ? List.of(new Door("", 6390)) : List.of(),
                    project.equals("auth") ? "" : project + "_cache", !project.equals("media")))
                    .redis(facts("7.2.4", (200 + random.nextInt(700)) * MB, project.equals("search") ? GB : 0, "noeviction", 2_410_000, 10, false, "",
                    Map.of()),
                            List.of(new Part("job:*:state", 90 * MB, 210_000), new Part("lock:*", 12 * MB, 40),
                            new Part("rate:*:minute", 8 * MB, 9_000)), 14)
                    .callers(callers.subList(0, 1)));
        }
        all.replaceAll(one -> one.store(one.store()));
        all.set(3, all.get(3).said(State.LOCKED, ""));
        all.set(6, all.get(6).said(State.CLOSED, ""));
        List<Held> away = new ArrayList<>();
        for (String host : List.of("cache-eu.example.net", "analytics.example.net", "10.20.0.14", "orders-replica.example.net")) {
            away.add(Held.of(outside(host.startsWith("cache") ? Kind.REDIS : Kind.POSTGRES, host, 5432)).said(State.READ, "")
                    .callers(List.of(box("shop", "api", 3))));
        }
        return data("production-eu-west-3", all, away, true);
    }

    static Store outside(Kind kind, String host, int port) {
        return new Store(kind, Where.OUTSIDE, host, host, "", "", "", "", host, port, List.of(), "", "", "", 0, null, true, Map.of(), false);
    }

    static Data data(String server, List<Held> here, List<Held> away, boolean root) {
        List<Flaw> flaws = new ArrayList<>();
        here.forEach(one -> flaws.addAll(Flaw.of(one, port -> false)));
        return new Data(server, here, away, flaws, 8 * GB, NOW, root, false, true);
    }

    // The keys of a shop

    static Key key(String name, String type, long left, long bytes, long idle) {
        return new Key(name, name.getBytes(StandardCharsets.UTF_8), type, left, bytes, idle);
    }

    static List<Family> families() {
        Random random = new Random(11);
        List<Key> all = new ArrayList<>();
        for (int i = 0; i < 1900; i++) {
            all.add(key("session:" + Long.toHexString(0x7a1b00000000L + random.nextInt(Integer.MAX_VALUE)), "string",
                    (long) (Math.pow(random.nextDouble(), 2) * 86_400_000L) + 40_000,
                    700 + random.nextInt(900), random.nextInt(50_000)));
        }
        for (int i = 0; i < 420; i++) {
            all.add(key("cart:" + (1000 + i), "hash", random.nextInt(604_800) * 1000L + 1000, 900 + random.nextInt(5000), random.nextInt(400_000)));
        }
        for (int i = 0; i < 260; i++) {
            all.add(key("product:" + (100 + i) + ":page", "string", -1, 2_000 + random.nextInt(9_000), random.nextInt(9_000_000)));
        }
        for (int i = 0; i < 64; i++) {
            all.add(key("user:" + (10 + i) + ":profile", "ReJSON-RL", -1, 1_400 + random.nextInt(900), 4_000_000));
        }
        for (int i = 0; i < 12; i++) {
            all.add(key("lock:order:" + (8800 + i), "string", 9_000 + random.nextInt(20_000), 72, 3));
        }
        for (int i = 0; i < 38; i++) {
            all.add(key("tag:" + (char) ('a' + i % 26) + i, "set", -1, 400 + random.nextInt(4_000), 90_000));
        }
        for (String day : List.of("mon", "tue", "wed", "thu")) {
            all.add(key("board:sales:" + day, "zset", 400_000_000, 14_000 + random.nextInt(9000), 300));
        }
        all.add(key("queue:mail", "list", -1, 310_000, 0));
        all.add(key("queue:thumbnails", "list", -1, 41_000, 0));
        all.add(key("events:orders", "stream", -1, 2_900_000, 0));
        all.add(key("report:yearly", "string", -1, 7_400_000, 5_200_000));
        all.add(key("maintenance", "string", -1, 56, 7_000_000));
        return Family.of(all);
    }
}
