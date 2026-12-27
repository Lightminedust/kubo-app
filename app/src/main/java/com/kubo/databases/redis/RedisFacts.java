package com.kubo.databases.redis;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a Redis says of itself: its memory, who is connected, what it keeps on the disk, and how it is set.
 *
 * @param info     every line of {@code INFO}, as it is
 * @param settings what {@code CONFIG GET} says; empty when it does not answer to that, as with the ones that are rented
 * @param locked   whether it asks for a password; the password itself is not kept
 * @param read     when
 */
public record RedisFacts(Map<String, String> info, Map<String, String> settings, boolean locked, Instant read) {

    public static final RedisFacts NOTHING = new RedisFacts(Map.of(), Map.of(), false, Instant.EPOCH);

    /** One database of it, by its number. */
    public record Base(int index, long keys, long expiring) {
    }

    /** What programs ask it, since it started. @param each how long one takes, in microseconds */
    public record Asked(String name, long times, double each) {
        public double total() {
            return times * each;
        }
    }

    public RedisFacts {
        info = Map.copyOf(info);
        settings = Map.copyOf(settings);
    }

    /** @param config what CONFIG GET answered, name after value; empty when it was refused */
    public static RedisFacts of(String info, List<String> config, Instant now) {
        Map<String, String> all = new LinkedHashMap<>();
        for (String line : info.split("\\R")) {
            int colon = line.indexOf(':');
            if (colon > 0 && !line.startsWith("#")) {
                all.put(line.substring(0, colon), line.substring(colon + 1).strip());
            }
        }
        Map<String, String> settings = new LinkedHashMap<>();
        for (int i = 0; i + 1 < config.size(); i += 2) {
            settings.put(config.get(i), config.get(i + 1));
        }
        boolean locked = !settings.getOrDefault("requirepass", "").isEmpty();
        // Nobody needs to see it again.
        settings.keySet().removeIf(one -> one.contains("pass") || one.contains("masterauth"));
        return new RedisFacts(all, settings, locked, now);
    }

    public boolean known() {
        return !info.isEmpty();
    }

    /** Whether its settings may be read, and so changed. */
    public boolean settable() {
        return !settings.isEmpty();
    }

    public String version() {
        String valkey = info.getOrDefault("valkey_version", "");
        return !valkey.isEmpty() ? valkey : info.getOrDefault("redis_version", "");
    }

    /** What it is when it is a Redis by another name. */
    public String flavour() {
        return info.containsKey("valkey_version") || "valkey".equals(info.get("server_name")) ? "valkey"
                : info.containsKey("dragonfly_version") ? "dragonfly" : "redis";
    }

    public long figure(String name) {
        String its = info.getOrDefault(name, "");
        Matcher digits = Pattern.compile("^-?\\d{1,18}").matcher(its);
        return digits.find() ? Long.parseLong(digits.group()) : 0;
    }

    public double part(String name) {
        try {
            return Double.parseDouble(info.getOrDefault(name, "0"));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public long used() {
        return figure("used_memory");
    }

    public long peak() {
        return figure("used_memory_peak");
    }

    /** What it may take, 0 for no limit. */
    public long most() {
        return figure("maxmemory");
    }

    /** What its memory is measured against: its limit, or all the server has. */
    public long room() {
        return most() > 0 ? most() : figure("total_system_memory");
    }

    /** What happens once it is full, as Redis calls it. */
    public String policy() {
        return info.getOrDefault("maxmemory_policy", settings.getOrDefault("maxmemory-policy", ""));
    }

    public boolean refusesWhenFull() {
        return policy().equals("noeviction");
    }

    public int clients() {
        return (int) figure("connected_clients");
    }

    /** How many commands a second. */
    public long rate() {
        return figure("instantaneous_ops_per_sec");
    }

    /** The same with how many commands a second were counted, Kubo's own apart. */
    public RedisFacts paced(long rate) {
        Map<String, String> its = new HashMap<>(info);
        its.put("instantaneous_ops_per_sec", String.valueOf(rate));
        return new RedisFacts(its, settings, locked, read);
    }

    /** The share of what is asked for that is there, -1 before anything was. */
    public double found() {
        long hits = figure("keyspace_hits");
        long all = hits + figure("keyspace_misses");
        return all == 0 ? -1 : (double) hits / all;
    }

    public long uptime() {
        return figure("uptime_in_seconds");
    }

    /** The last whole copy on the disk, null when there never was one since it started. */
    public Instant saved() {
        long at = figure("rdb_last_save_time");
        return at == 0 ? null : Instant.ofEpochSecond(at);
    }

    public long unsaved() {
        return figure("rdb_changes_since_last_save");
    }

    public boolean saveFailed() {
        return "err".equals(info.get("rdb_last_bgsave_status"));
    }

    public boolean saving() {
        return figure("rdb_bgsave_in_progress") > 0;
    }

    /** Whether every change is also written down as it comes. */
    public boolean journal() {
        return "1".equals(info.get("aof_enabled")) || "yes".equals(settings.get("appendonly"));
    }

    public boolean journalFailed() {
        return "err".equals(info.get("aof_last_write_status"));
    }

    /** When it copies itself on the disk: "3600 1 300 100", empty for never. */
    public String rhythm() {
        return settings.getOrDefault("save", "");
    }

    /** Whether nothing of it is on the disk. Only known from its settings. */
    public boolean forgetful() {
        return settable() && rhythm().isBlank() && !journal();
    }

    public boolean copy() {
        return "slave".equals(info.get("role"));
    }

    public int copies() {
        return (int) figure("connected_slaves");
    }

    /** The one it follows does not answer. */
    public boolean astray() {
        return copy() && "down".equals(info.get("master_link_status"));
    }

    public boolean cluster() {
        return "1".equals(info.get("cluster_enabled"));
    }

    /** The file its settings were read from, empty when it was given none. */
    public String config() {
        return info.getOrDefault("config_file", "");
    }

    private static final Pattern BASE = Pattern.compile("keys=(\\d+),expires=(\\d+)");

    public List<Base> bases() {
        List<Base> all = new ArrayList<>();
        info.forEach((name, said) -> {
            Matcher its = BASE.matcher(said);
            if (name.matches("db\\d{1,5}") && its.find()) {
                all.add(new Base(Integer.parseInt(name.substring(2)), Long.parseLong(its.group(1)), Long.parseLong(its.group(2))));
            }
        });
        all.sort(Comparator.comparingInt(Base::index));
        return all;
    }

    public long keys() {
        return bases().stream().mapToLong(Base::keys).sum();
    }

    public long keys(int base) {
        return bases().stream().filter(one -> one.index() == base).mapToLong(Base::keys).sum();
    }

    /** How many databases it has, 16 unless it says otherwise. */
    public int many() {
        String its = settings.getOrDefault("databases", "16");
        return its.matches("\\d{1,5}") ? Integer.parseInt(its) : 16;
    }

    private static final Pattern ASKED = Pattern.compile("calls=(\\d+).*?usec_per_call=([0-9.]+)");

    /** What only somebody who looks at a Redis asks, Kubo among them: it says nothing of the programs. */
    private static final java.util.Set<String> LOOKS = java.util.Set.of("info", "config|get", "client|list", "client|setname", "memory|usage",
            "object|idletime",
            "command", "command|docs", "auth", "hello", "select", "ping", "dbsize");

    /** What it is asked, the ones that take the most of its time first. */
    public List<Asked> asked() {
        List<Asked> all = new ArrayList<>();
        // Kubo asks these together for each key it reads: that many of them are its own.
        long own = asked("object|idletime");
        // Each time it walks through the keys it asks this first.
        long walks = own + asked("info");
        info.forEach((name, said) -> {
            Matcher its = ASKED.matcher(said);
            if (name.startsWith("cmdstat_") && !LOOKS.contains(name.substring(8)) && its.find()) {
                long times = Long.parseLong(its.group(1)) - (name.endsWith("_type") || name.endsWith("_pttl") ? own
                        : name.endsWith("_scan") ? walks : 0);
                if (times > 0) {
                    all.add(new Asked(name.substring(8).toUpperCase(java.util.Locale.ROOT).replace('|', ' '), times,
                            Double.parseDouble(its.group(2))));
                }
            }
        });
        all.sort(Comparator.comparingDouble(Asked::total).reversed());
        return all;
    }

    public long asked(String command) {
        Matcher its = ASKED.matcher(info.getOrDefault("cmdstat_" + command, ""));
        return its.find() ? Long.parseLong(its.group(1)) : 0;
    }
}
