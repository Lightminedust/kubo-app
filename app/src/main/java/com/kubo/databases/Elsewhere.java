package com.kubo.databases;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kubo.databases.Store.Kind;
import com.kubo.vault.DeviceSeal;
import com.kubo.vault.LocalSeal;
import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The databases that are not on the server, as somebody told Kubo of them. They stay on this computer, sealed. */
public final class Elsewhere {

    /**
     * One of them.
     *
     * @param here     reached from this computer rather than from the server
     * @param password empty when it is asked for each time
     * @param more     what only the address of a set of servers says
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Place(Kind kind, String host, int port, boolean encrypted, boolean trusting, String user, String password, String base,
            boolean here, String name, More more) {

        public Place {
            more = more == null ? More.NONE : more;
        }

        public Place(Kind kind, String host, int port, boolean encrypted, boolean trusting, String user, String password, String base, boolean here,
                String name) {
            this(kind, host, port, encrypted, trusting, user, password, base, here, name, More.NONE);
        }

        public String address() {
            return host + ":" + port;
        }

        public Place with(String password) {
            return new Place(kind, host, port, encrypted, trusting, user, password, base, here, name, more);
        }

        public Place more(More more) {
            return new Place(kind, host, port, encrypted, trusting, user, password, base, here, name, more);
        }

        /** As it is typed again: its address, without who signs in. */
        public String typed() {
            return more.named() ? "mongodb+srv://" + host : address() + (more.others().isEmpty() ? "" : "," + String.join(",", more.others()));
        }

        /** What is drawn of it. */
        public Store store() {
            return new Store(kind, Store.Where.OUTSIDE, name.isEmpty() ? host : name, name.isEmpty() ? host : name, "", "", "", "", host, port,
                    List.of(),
                    "", "", "", 0, null, true, Map.of(), !password.isEmpty());
        }

        @Override
        public String toString() {
            // Never the password.
            return kind + " " + address();
        }
    }

    /**
     * What an address of MongoDB may say beyond the others.
     *
     * @param named  its host is no machine: it is the name of a set of them, which the directory of names tells
     * @param others the other servers of the set, as "host:port"
     * @param by     the database that knows who may come in, empty when the address does not say
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record More(boolean named, List<String> others, String by) {
        public static final More NONE = new More(false, List.of(), "");

        public More {
            others = others == null ? List.of() : List.copyOf(others);
            by = by == null ? "" : by;
        }
    }

    public record Document(Map<String, List<Place>> servers) {
    }

    private static final Pattern ADDRESS = Pattern.compile("^([a-z][a-z0-9+]*)://(?:([^/?]*)@)?(\\[[0-9a-fA-F:]+]|[^:/?,]+)(?::(\\d{1,5}))?(,[^/?]*)?(?:/([^?]*))?(?:\\?(.*))?$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern BARE = Pattern.compile("^(\\[[0-9a-fA-F:]+]|[A-Za-z0-9._-]+)(?::(\\d{1,5}))?$");
    private static final Pattern BY = Pattern.compile("(?:^|&)authSource=([^&]+)", Pattern.CASE_INSENSITIVE);
    private static final Object LOCK = new Object();

    private final Path file;
    private final LocalSeal seal;
    private final ObjectMapper mapper = new ObjectMapper();

    public Elsewhere(Path file, LocalSeal seal) {
        this.file = file;
        this.seal = seal;
    }

    public static Elsewhere standard() {
        return new Elsewhere(LocalSeal.HOME.resolve("databases.json"), DeviceSeal.standard());
    }

    /**
     * An address as a program is given it, or only a name and a port.
     *
     * @param usual what it is when the address does not say
     * @return null when it is no address
     */
    public static Place of(String typed, Kind usual) {
        String text = typed == null ? "" : typed.strip().replaceAll("^[\"']|[\"']$", "");
        Matcher its = ADDRESS.matcher(text);
        if (!its.matches()) {
            Matcher bare = BARE.matcher(text);
            if (usual == null || !bare.matches() || port(bare.group(2), usual) < 0) {
                return null;
            }
            return new Place(usual, plain(bare.group(1)), port(bare.group(2), usual), false, false, "", "", "", false, "");
        }
        String scheme = its.group(1).toLowerCase(Locale.ROOT);
        Kind kind = switch (scheme.contains("+") ? scheme.substring(0, scheme.indexOf('+')) : scheme) {
            case "redis", "rediss", "valkey", "valkeys" -> Kind.REDIS;
            case "postgres", "postgresql" -> Kind.POSTGRES;
            case "mysql", "mysql2", "mariadb" -> Kind.MYSQL;
            case "mongodb" -> Kind.MONGO;
            default -> null;
        };
        if (kind == null || port(its.group(4), kind) < 0) {
            return null;
        }
        String who = its.group(2) == null ? "" : its.group(2);
        int colon = who.indexOf(':');
        String user = decoded(colon < 0 ? who : who.substring(0, colon));
        String password = colon < 0 ? "" : decoded(who.substring(colon + 1));
        // What stands there until somebody puts the real one.
        password = password.matches("<[^<>]*>") ? "" : password;
        if (kind == Kind.REDIS && colon < 0 && !user.isEmpty()) {
            // redis://word@host: older programs mean the password.
            password = user;
            user = "";
        }
        String said = its.group(7) == null ? "" : its.group(7);
        String more = said.toLowerCase(Locale.ROOT);
        boolean encrypted = scheme.equals("rediss") || scheme.equals("valkeys") || scheme.endsWith("+srv")
                || more.matches(".*(?:sslmode=(?:require|verify-ca|verify-full)|tls=true|ssl=true).*");
        String base = its.group(6) == null ? "" : decoded(its.group(6));
        Matcher by = BY.matcher(said);
        More rest = kind != Kind.MONGO ? More.NONE : new More(scheme.endsWith("+srv"), its.group(5) == null ? List.of()
                : java.util.Arrays.stream(its.group(5).split(",")).map(String::strip).filter(one -> !one.isEmpty()).map(one -> one.matches(
                        ".*:\\d{1,5}$") ? one : one + ":" + Kind.MONGO.port()).toList(), by.find() ? decoded(by.group(1))
                        : scheme.endsWith("+srv") ? "" : base);
        return new Place(kind, plain(its.group(3)), port(its.group(4), kind), encrypted, false, user, password, base, false, "", rest);
    }

    private static int port(String said, Kind kind) {
        int port = said == null ? kind.port() : Integer.parseInt(said);
        return port < 1 || port > 65535 ? -1 : port;
    }

    private static String plain(String host) {
        return host.replaceAll("^\\[|]$", "");
    }

    private static String decoded(String text) {
        try {
            return URLDecoder.decode(text.replace("+", "%2B"), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException asItIs) {
            return text;
        }
    }

    public List<Place> of(String server) throws IOException {
        synchronized (LOCK) {
            return List.copyOf(read().getOrDefault(server, List.of()));
        }
    }

    /** Keeps this one, in the place of the one with the same address. */
    public void keep(String server, Place place) throws IOException {
        synchronized (LOCK) {
            Map<String, List<Place>> all = read();
            List<Place> its = new ArrayList<>(all.getOrDefault(server, List.of()));
            its.removeIf(one -> one.kind() == place.kind() && one.address().equals(place.address()));
            its.add(place);
            all.put(server, its);
            seal.write(file, mapper.writeValueAsBytes(new Document(all)));
        }
    }

    public void forget(String server, Place place) throws IOException {
        synchronized (LOCK) {
            Map<String, List<Place>> all = read();
            List<Place> its = new ArrayList<>(all.getOrDefault(server, List.of()));
            its.removeIf(one -> one.kind() == place.kind() && one.address().equals(place.address()));
            all.put(server, its);
            seal.write(file, mapper.writeValueAsBytes(new Document(all)));
        }
    }

    private Map<String, List<Place>> read() throws IOException {
        byte[] content;
        try {
            content = seal.read(file);
        } catch (LocalSeal.Unavailable later) {
            throw later;
        } catch (IOException damaged) {
            return new LinkedHashMap<>();
        }
        try {
            Document read = content == null ? null : mapper.readValue(content, Document.class);
            return read == null || read.servers() == null ? new LinkedHashMap<>() : new LinkedHashMap<>(read.servers());
        } catch (IOException unreadable) {
            return new LinkedHashMap<>();
        }
    }
}
