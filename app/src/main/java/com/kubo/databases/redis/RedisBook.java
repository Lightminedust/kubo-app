package com.kubo.databases.redis;

import static com.kubo.i18n.Words.t;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The words Redis knows: what each needs, what it does, whether it changes anything, and which of what follows are keys. Nobody opens it:
 * it is behind what is proposed and said while somebody writes.
 */
public final class RedisBook {

    /** What a word does to what is there. */
    public enum Act {
        READ, WRITE,
        /** About Redis itself. */
        SELF,
        /** Everything it holds goes, or Redis stops. */
        END
    }

    /** Which of the words that follow are keys. */
    public enum Keys {
        NONE, FIRST, ALL,
        /** After one more word, as in {@code OBJECT ENCODING key}. */
        SECOND,
        /** All but the last, which is a time. */
        BUT_LAST,
        /** One in two: each is followed by its value. */
        PAIRS,
        /** The first two. */
        TWO,
        /** Behind the word STREAMS, and as many places after them. */
        STREAMS,
        /** As many as the second word says. */
        COUNTED,
        /** As many as the first word says. */
        MANY
    }

    /**
     * @param needs what follows it, as Redis writes it
     * @param whole true when it goes through everything there is before it answers, and nobody else is served meanwhile
     */
    public record Word(String name, String needs, String said, Act act, Keys keys, boolean whole) {
        /** The words it is made of: "CONFIG GET" is two. */
        public int long0() {
            return name.indexOf(' ') < 0 ? 1 : 2;
        }
    }

    private static final Map<String, Word> ALL = make();
    /** Older words, and those that are seldom written: they are understood where they are met, and nobody is offered them. */
    private static final Map<String, Word> SELDOM = seldom();

    private RedisBook() {
    }

    public static Map<String, Word> all() {
        return ALL;
    }

    /** The word a line begins with, in capitals or not; null for one that is not known. */
    public static Word of(List<String> words) {
        if (words.isEmpty()) {
            return null;
        }
        String first = words.get(0).toUpperCase(Locale.ROOT);
        Word two = words.size() < 2 ? null : all().get(first + " " + words.get(1).toUpperCase(Locale.ROOT));
        return two != null ? two : all().getOrDefault(first, SELDOM.get(first));
    }

    /** Whether others begin with this word, as {@code CONFIG}. */
    public static boolean opens(String word) {
        String its = word.toUpperCase(Locale.ROOT) + " ";
        return all().keySet().stream().anyMatch(one -> one.startsWith(its));
    }

    /** The places of the keys among the words of a line. */
    public static List<Integer> keys(List<String> words) {
        Word its = of(words);
        List<Integer> all = new ArrayList<>();
        if (its == null) {
            return all;
        }
        int from = its.long0();
        switch (its.keys()) {
            case NONE -> {
            }
            case FIRST -> add(all, words, from, from + 1);
            case SECOND -> add(all, words, its.long0() == 2 ? from : from + 1, its.long0() == 2 ? from + 1 : from + 2);
            case TWO -> add(all, words, from, from + 2);
            case ALL -> add(all, words, from, words.size());
            case BUT_LAST -> add(all, words, from, words.size() - 1);
            case PAIRS -> {
                for (int i = from; i < words.size(); i += 2) {
                    all.add(i);
                }
            }
            case STREAMS -> {
                for (int i = from; i < words.size(); i++) {
                    if (words.get(i).equalsIgnoreCase("STREAMS")) {
                        add(all, words, i + 1, i + 1 + (words.size() - i) / 2);
                        break;
                    }
                }
            }
            case COUNTED, MANY -> {
                int at = its.keys() == Keys.MANY ? from : from + 1;
                if (at < words.size() && words.get(at).matches("\\d{1,4}")) {
                    add(all, words, at + 1, at + 1 + Integer.parseInt(words.get(at)));
                }
            }
        }
        return all;
    }

    private static void add(List<Integer> all, List<String> words, int from, int to) {
        for (int i = from; i < Math.min(to, words.size()); i++) {
            all.add(i);
        }
    }

    private static final class Pages {
        private final Map<String, Word> all = new LinkedHashMap<>();

        void put(Act act, Keys keys, String name, String needs, String said) {
            all.put(name, new Word(name, needs, said, act, keys, false));
        }

        void read(String name, String needs, String said) {
            put(Act.READ, Keys.FIRST, name, needs, said);
        }

        void write(String name, String needs, String said) {
            put(Act.WRITE, Keys.FIRST, name, needs, said);
        }

        void self(String name, String needs, String said) {
            put(Act.SELF, Keys.NONE, name, needs, said);
        }

        void whole(Act act, Keys keys, String name, String needs, String said) {
            all.put(name, new Word(name, needs, said, act, keys, true));
        }
    }

    private static Map<String, Word> seldom() {
        Map<String, Word> all = new LinkedHashMap<>();
        seldom(all, Act.READ, Keys.FIRST,
                "BITFIELD_RO BITPOS EXPIRETIME PEXPIRETIME GEOHASH GEORADIUS_RO GEORADIUSBYMEMBER_RO HEXPIRETIME HPEXPIRETIME"
                + " HPTTL HRANDFIELD SMISMEMBER SORT_RO SUBSTR ZLEXCOUNT ZMSCORE ZRANDMEMBER ZRANGEBYLEX ZREVRANGEBYLEX ZREVRANGEBYSCORE");
        seldom(all, Act.READ, Keys.TWO, "LCS");
        seldom(all, Act.READ, Keys.MANY, "SINTERCARD ZDIFF ZINTER ZINTERCARD ZUNION");
        seldom(all, Act.WRITE, Keys.FIRST, "BITFIELD GEORADIUS GEORADIUSBYMEMBER HEXPIREAT HPERSIST HPEXPIRE HPEXPIREAT HMSET LPUSHX RPUSHX PEXPIREAT"
                + " PSETEX ZREMRANGEBYLEX XAUTOCLAIM XSETID ZDIFFSTORE ZINTERSTORE ZUNIONSTORE");
        seldom(all, Act.WRITE, Keys.TWO, "RPOPLPUSH BRPOPLPUSH BLMOVE GEOSEARCHSTORE ZRANGESTORE");
        seldom(all, Act.WRITE, Keys.ALL, "PFMERGE SDIFFSTORE SINTERSTORE SUNIONSTORE");
        seldom(all, Act.WRITE, Keys.BUT_LAST, "BZPOPMAX BZPOPMIN");
        seldom(all, Act.WRITE, Keys.PAIRS, "MSETNX");
        seldom(all, Act.WRITE, Keys.MANY, "LMPOP ZMPOP");
        seldom(all, Act.WRITE, Keys.COUNTED, "BLMPOP BZMPOP");
        seldom(all, Act.WRITE, Keys.SECOND, "BITOP");
        return all;
    }

    private static void seldom(Map<String, Word> all, Act act, Keys keys, String names) {
        for (String name : names.split(" ")) {
            all.put(name, new Word(name, "", "", act, keys, false));
        }
    }

    private static Map<String, Word> make() {
        Pages b = new Pages();
        // Any key
        b.put(Act.READ, Keys.NONE, "SCAN", "cursor [MATCH pattern] [COUNT count] [TYPE type]", t("goes through the keys, a few at a time"));
        b.read("TYPE", "key", t("what a key holds"));
        b.read("TTL", "key", t("how many seconds it still has"));
        b.read("PTTL", "key", t("how many milliseconds it still has"));
        b.put(Act.READ, Keys.ALL, "EXISTS", "key [key ...]", t("how many of these are there"));
        b.write("EXPIRE", "key seconds [NX | XX | GT | LT]", t("it goes away by itself after that many seconds"));
        b.write("PEXPIRE", "key milliseconds [NX | XX | GT | LT]", t("the same in milliseconds"));
        b.write("EXPIREAT", "key unix-time-seconds [NX | XX | GT | LT]", t("it goes away at that moment"));
        b.write("PERSIST", "key", t("it stays for good"));
        b.put(Act.WRITE, Keys.ALL, "DEL", "key [key ...]", t("deletes, and waits until it is done"));
        b.put(Act.WRITE, Keys.ALL, "UNLINK", "key [key ...]", t("deletes without holding anyone up"));
        b.put(Act.WRITE, Keys.TWO, "RENAME", "key newkey", t("gives another name, over the one that has it"));
        b.put(Act.WRITE, Keys.TWO, "RENAMENX", "key newkey", t("gives another name, unless somebody has it"));
        b.put(Act.WRITE, Keys.TWO, "COPY", "source destination [DB destination-db] [REPLACE]", t("the same under another name"));
        b.write("MOVE", "key db", t("puts it in another database"));
        b.put(Act.READ, Keys.ALL, "TOUCH", "key [key ...]", t("as if somebody had just read them"));
        b.read("DUMP", "key", t("the whole of it, as Redis writes it on the disk"));
        b.write("RESTORE", "key ttl serialized-value [REPLACE] [ABSTTL]", t("puts back what DUMP gave"));
        b.put(Act.READ, Keys.NONE, "RANDOMKEY", "", t("one of the keys, whichever"));
        b.whole(Act.READ, Keys.NONE, "KEYS", "pattern", t("every key that answers to a pattern"));
        b.put(Act.READ, Keys.SECOND, "OBJECT ENCODING", "key", t("how Redis keeps it inside"));
        b.put(Act.READ, Keys.SECOND, "OBJECT IDLETIME", "key", t("since when nobody asked for it, in seconds"));
        b.put(Act.READ, Keys.SECOND, "OBJECT FREQ", "key", t("how often it is asked for"));
        b.put(Act.READ, Keys.SECOND, "MEMORY USAGE", "key [SAMPLES count]", t("what it takes in memory, in bytes"));
        b.read("SORT", "key [BY pattern] [LIMIT offset count] [GET pattern ...] [ASC | DESC] [ALPHA] [STORE destination]", t("its entries in order"));
        // Texts and figures
        b.read("GET", "key", t("the value of a key"));
        b.write("SET", "key value [NX | XX] [GET] [EX seconds | PX milliseconds | KEEPTTL]", t("writes a value, over the one there was"));
        b.write("SETNX", "key value", t("writes a value unless there is one"));
        b.write("SETEX", "key seconds value", t("writes a value that goes away by itself"));
        b.write("GETSET", "key value", t("writes a value and gives the one there was"));
        b.write("GETDEL", "key", t("gives the value and deletes it"));
        b.write("GETEX", "key [EX seconds | PX milliseconds | PERSIST]", t("gives the value and changes how long it stays"));
        b.put(Act.READ, Keys.ALL, "MGET", "key [key ...]", t("several values at once"));
        b.put(Act.WRITE, Keys.PAIRS, "MSET", "key value [key value ...]", t("writes several values at once"));
        b.write("INCR", "key", t("one more"));
        b.write("DECR", "key", t("one less"));
        b.write("INCRBY", "key increment", t("adds a whole number"));
        b.write("DECRBY", "key decrement", t("takes a whole number away"));
        b.write("INCRBYFLOAT", "key increment", t("adds a number with decimals"));
        b.write("APPEND", "key value", t("writes after what is there"));
        b.read("STRLEN", "key", t("how long the value is"));
        b.read("GETRANGE", "key start end", t("a piece of the value"));
        b.write("SETRANGE", "key offset value", t("writes over a piece of the value"));
        b.read("GETBIT", "key offset", t("one bit of it"));
        b.write("SETBIT", "key offset value", t("sets one bit of it"));
        b.read("BITCOUNT", "key [start end]", t("how many of its bits are set"));
        // Hashes
        b.read("HGET", "key field", t("one field"));
        b.read("HGETALL", "key", t("every field and its value"));
        b.read("HMGET", "key field [field ...]", t("several fields"));
        b.write("HSET", "key field value [field value ...]", t("writes one field or several"));
        b.write("HSETNX", "key field value", t("writes a field unless there is one"));
        b.write("HDEL", "key field [field ...]", t("takes fields out"));
        b.read("HEXISTS", "key field", t("whether it has this field"));
        b.read("HKEYS", "key", t("the names of its fields"));
        b.read("HVALS", "key", t("the values of its fields"));
        b.read("HLEN", "key", t("how many fields it has"));
        b.write("HINCRBY", "key field increment", t("adds to a field"));
        b.write("HINCRBYFLOAT", "key field increment", t("adds a number with decimals to a field"));
        b.read("HSCAN", "key cursor [MATCH pattern] [COUNT count]", t("goes through its fields, a few at a time"));
        b.read("HSTRLEN", "key field", t("how long a field is"));
        b.write("HEXPIRE", "key seconds FIELDS numfields field [field ...]", t("a field that goes away by itself"));
        b.read("HTTL", "key FIELDS numfields field [field ...]", t("how many seconds a field still has"));
        // Lists
        b.write("LPUSH", "key element [element ...]", t("adds at the head"));
        b.write("RPUSH", "key element [element ...]", t("adds at the tail"));
        b.write("LPOP", "key [count]", t("takes from the head"));
        b.write("RPOP", "key [count]", t("takes from the tail"));
        b.read("LRANGE", "key start stop", t("its items between two places, 0 -1 for all"));
        b.read("LLEN", "key", t("how many items it has"));
        b.read("LINDEX", "key index", t("the item at a place"));
        b.read("LPOS", "key element [RANK rank] [COUNT num-matches]", t("where an item is"));
        b.write("LSET", "key index element", t("writes over the item at a place"));
        b.write("LINSERT", "key BEFORE | AFTER pivot element", t("adds beside another item"));
        b.write("LREM", "key count element", t("takes out the items equal to one, 0 for all"));
        b.write("LTRIM", "key start stop", t("keeps only what is between two places"));
        b.put(Act.WRITE, Keys.TWO, "LMOVE", "source destination LEFT | RIGHT LEFT | RIGHT", t("takes from one list into another"));
        b.put(Act.WRITE, Keys.BUT_LAST, "BLPOP", "key [key ...] timeout", t("takes from the head, waiting until there is one"));
        b.put(Act.WRITE, Keys.BUT_LAST, "BRPOP", "key [key ...] timeout", t("takes from the tail, waiting until there is one"));
        // Sets
        b.write("SADD", "key member [member ...]", t("adds members"));
        b.write("SREM", "key member [member ...]", t("takes members out"));
        b.read("SMEMBERS", "key", t("every member"));
        b.read("SISMEMBER", "key member", t("whether it is a member"));
        b.read("SCARD", "key", t("how many members it has"));
        b.read("SRANDMEMBER", "key [count]", t("a member, whichever"));
        b.write("SPOP", "key [count]", t("takes a member, whichever"));
        b.put(Act.WRITE, Keys.TWO, "SMOVE", "source destination member", t("takes a member from one set into another"));
        b.put(Act.READ, Keys.ALL, "SINTER", "key [key ...]", t("the members they all have"));
        b.put(Act.READ, Keys.ALL, "SUNION", "key [key ...]", t("the members of all of them"));
        b.put(Act.READ, Keys.ALL, "SDIFF", "key [key ...]", t("the members only the first has"));
        b.read("SSCAN", "key cursor [MATCH pattern] [COUNT count]", t("goes through its members, a few at a time"));
        // Ranked sets
        b.write("ZADD", "key [NX | XX] [GT | LT] [CH] [INCR] score member [score member ...]", t("adds members with their score, or changes it"));
        b.read("ZRANGE", "key start stop [BYSCORE | BYLEX] [REV] [LIMIT offset count] [WITHSCORES]", t("members in order, the lowest first"));
        b.read("ZREVRANGE", "key start stop [WITHSCORES]", t("members in order, the highest first"));
        b.read("ZRANGEBYSCORE", "key min max [WITHSCORES] [LIMIT offset count]", t("members between two scores"));
        b.read("ZSCORE", "key member", t("the score of a member"));
        b.read("ZRANK", "key member", t("its place, counted from the lowest"));
        b.read("ZREVRANK", "key member", t("its place, counted from the highest"));
        b.read("ZCARD", "key", t("how many members it has"));
        b.read("ZCOUNT", "key min max", t("how many are between two scores"));
        b.write("ZINCRBY", "key increment member", t("adds to a score"));
        b.write("ZREM", "key member [member ...]", t("takes members out"));
        b.write("ZREMRANGEBYSCORE", "key min max", t("takes out those between two scores"));
        b.write("ZREMRANGEBYRANK", "key start stop", t("takes out those between two places"));
        b.write("ZPOPMAX", "key [count]", t("takes the highest"));
        b.write("ZPOPMIN", "key [count]", t("takes the lowest"));
        b.read("ZSCAN", "key cursor [MATCH pattern] [COUNT count]", t("goes through its members, a few at a time"));
        // Streams
        b.write("XADD", "key [MAXLEN ~ threshold] * field value [field value ...]", t("adds an entry"));
        b.read("XRANGE", "key start end [COUNT count]", t("entries in order, - + for all"));
        b.read("XREVRANGE", "key end start [COUNT count]", t("entries, the last first, + - for all"));
        b.read("XLEN", "key", t("how many entries it has"));
        b.put(Act.READ, Keys.STREAMS, "XREAD", "[COUNT count] [BLOCK milliseconds] STREAMS key [key ...] id [id ...]", t("what came after an entry"));
        b.put(Act.WRITE, Keys.STREAMS, "XREADGROUP", "GROUP group consumer [COUNT count] [BLOCK milliseconds] STREAMS key [key ...] id [id ...]",
                t("what is new for one of a group"));
        b.write("XACK", "key group id [id ...]", t("says these are done"));
        b.write("XDEL", "key id [id ...]", t("takes entries out"));
        b.write("XTRIM", "key MAXLEN | MINID [= | ~] threshold", t("keeps only the last ones"));
        b.put(Act.WRITE, Keys.SECOND, "XGROUP CREATE", "key group id | $ [MKSTREAM]", t("a new group of readers"));
        b.put(Act.WRITE, Keys.SECOND, "XGROUP SETID", "key group id | $", t("where a group goes on from"));
        b.put(Act.WRITE, Keys.SECOND, "XGROUP DESTROY", "key group", t("deletes a group of readers"));
        b.put(Act.READ, Keys.SECOND, "XINFO GROUPS", "key", t("the groups that read it"));
        b.put(Act.READ, Keys.SECOND, "XINFO CONSUMERS", "key group", t("the readers of a group"));
        b.put(Act.READ, Keys.SECOND, "XINFO STREAM", "key", t("what there is to know of a stream"));
        b.read("XPENDING", "key group", t("what was given and is not done"));
        b.write("XCLAIM", "key group consumer min-idle-time id [id ...]", t("gives to another reader what one left undone"));
        // Counting and places
        b.write("PFADD", "key [element ...]", t("counts this one if it is new"));
        b.put(Act.READ, Keys.ALL, "PFCOUNT", "key [key ...]", t("about how many different ones were counted"));
        b.write("GEOADD", "key longitude latitude member [longitude latitude member ...]", t("adds places"));
        b.read("GEODIST", "key member1 member2 [M | KM | FT | MI]", t("how far two places are"));
        b.read("GEOPOS", "key [member ...]", t("where places are"));
        b.read("GEOSEARCH", "key FROMMEMBER member | FROMLONLAT longitude latitude BYRADIUS radius M | KM [ASC | DESC] [COUNT count] [WITHDIST]",
                t("the places around one"));
        // JSON
        b.read("JSON.GET", "key [path ...]", t("a document, or a piece of it"));
        b.write("JSON.SET", "key path value [NX | XX]", t("writes a document, or a piece of it"));
        b.write("JSON.DEL", "key [path]", t("deletes a piece of a document"));
        // Messages
        b.put(Act.SELF, Keys.NONE, "PUBLISH", "channel message", t("sends a message to whoever listens now"));
        b.self("PUBSUB CHANNELS", "[pattern]", t("the channels somebody listens to"));
        b.self("PUBSUB NUMSUB", "[channel ...]", t("how many listen to a channel"));
        // Scripts and transactions
        b.put(Act.WRITE, Keys.COUNTED, "EVAL", "script numkeys [key ...] [arg ...]", t("runs a script in Lua"));
        b.put(Act.WRITE, Keys.COUNTED, "EVALSHA", "sha1 numkeys [key ...] [arg ...]", t("runs a script it already has"));
        b.self("SCRIPT LOAD", "script", t("keeps a script for later"));
        b.self("SCRIPT FLUSH", "[ASYNC | SYNC]", t("forgets every script"));
        // Itself
        b.self("PING", "[message]", t("whether it answers"));
        b.self("ECHO", "message", t("says the same back"));
        b.self("INFO", "[section ...]", t("everything it says of itself"));
        b.self("DBSIZE", "", t("how many keys this database has"));
        b.self("TIME", "", t("what time it is there"));
        b.self("LASTSAVE", "", t("when it was last copied on the disk"));
        b.self("CONFIG GET", "parameter [parameter ...]", t("how it is set, * for everything"));
        b.self("CONFIG SET", "parameter value [parameter value ...]", t("changes a setting until it starts again"));
        b.self("CONFIG REWRITE", "", t("writes its settings in its file"));
        b.self("CONFIG RESETSTAT", "", t("starts its counts again from zero"));
        b.self("CLIENT LIST", "", t("who is connected"));
        b.self("CLIENT INFO", "", t("this connection"));
        b.self("CLIENT KILL", "ID client-id | ADDR ip:port | USER username", t("ends a connection"));
        b.self("SLOWLOG GET", "[count]", t("what took long"));
        b.self("SLOWLOG RESET", "", t("forgets what took long"));
        b.self("LATENCY DOCTOR", "", t("what it thinks slows it down"));
        b.self("MEMORY DOCTOR", "", t("what it thinks of its memory"));
        b.self("MEMORY STATS", "", t("where its memory goes"));
        b.self("MEMORY PURGE", "", t("gives back memory it holds for nothing"));
        b.self("COMMAND INFO", "[command-name ...]", t("what it knows of a command"));
        b.self("COMMAND DOCS", "[command-name ...]", t("what a command does"));
        b.self("ACL LIST", "", t("the users and what each may do"));
        b.self("ACL WHOAMI", "", t("the user this connection is"));
        b.self("ACL SETUSER", "username [rule ...]", t("makes a user or changes what one may do"));
        b.self("ACL DELUSER", "username [username ...]", t("deletes a user"));
        b.self("ACL SAVE", "", t("writes the users in their file"));
        b.self("ROLE", "", t("whether it leads or follows another"));
        b.self("REPLICAOF", "host port | NO ONE", t("follows another one: all it holds is replaced"));
        b.self("BGSAVE", "[SCHEDULE]", t("copies itself on the disk, while it goes on"));
        b.self("BGREWRITEAOF", "", t("writes its journal again, shorter"));
        b.self("MODULE LIST", "", t("the modules it has"));
        b.self("CLUSTER INFO", "", t("how the cluster is"));
        b.self("CLUSTER NODES", "", t("who is in the cluster"));
        b.whole(Act.SELF, Keys.NONE, "SAVE", "", t("copies itself on the disk"));
        b.put(Act.WRITE, Keys.NONE, "SWAPDB", "index1 index2", t("puts each of two databases in the place of the other"));
        b.put(Act.END, Keys.NONE, "FLUSHDB", "[ASYNC | SYNC]", t("deletes every key of this database"));
        b.put(Act.END, Keys.NONE, "FLUSHALL", "[ASYNC | SYNC]", t("deletes every key of every database"));
        b.put(Act.END, Keys.NONE, "SHUTDOWN", "[NOSAVE | SAVE]", t("stops Redis"));
        return b.all;
    }
}
