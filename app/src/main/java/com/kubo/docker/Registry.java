package com.kubo.docker;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Asks the place an image comes from which versions of it there are, from this computer and without an account. Nothing is said of
 * the server, and nothing is fetched but words.
 */
public final class Registry {

    /** Why there is no answer. */
    public enum Why {
        /** Only for those who have an account there. */
        PRIVATE,
        ABSENT,
        /** Asked too often: it answers again later. */
        BUSY, UNREACHABLE
    }

    public static final class Refused extends IOException {
        private static final long serialVersionUID = 1L;
        private final Why why;

        Refused(Why why, String said) {
            super(said);
            this.why = why;
        }

        public Why why() {
            return why;
        }
    }

    /** @param diff what the layer is once unpacked: the same on every server that has it */
    public record Layer(String diff, long size) {
    }

    /**
     * One image as the registry has it.
     *
     * @param made    when it was made, null when it does not say
     * @param version what it says it is, or empty
     * @param inside  what it is made to be given
     */
    public record Remote(String digest, Instant made, String version, List<Layer> layers, Inside inside) {
        public Remote {
            layers = List.copyOf(layers);
        }

        public Remote(String digest, Instant made, String version, List<Layer> layers) {
            this(digest, made, version, layers, Inside.NOTHING);
        }
    }

    /**
     * What an image says of itself before anybody runs it.
     *
     * @param ports   those it answers on
     * @param places  the folders it keeps things in
     * @param user    the account it runs as, empty for root
     * @param checked whether it says how it is asked if it is well
     */
    public record Inside(List<Integer> ports, List<String> places, String user, boolean checked) {
        public static final Inside NOTHING = new Inside(List.of(), List.of(), "", false);

        public Inside {
            ports = List.copyOf(ports);
            places = List.copyOf(places);
        }
    }

    private record Answer(int status, Map<String, List<String>> headers, byte[] body) {
        String header(String name) {
            return headers.entrySet().stream().filter(one -> name.equalsIgnoreCase(one.getKey())).map(Map.Entry::getValue)
                    .filter(all -> !all.isEmpty()).map(all -> all.get(0)).findFirst().orElse("");
        }
    }

    /** How to reach a place that only the server sees: its own registry, or one of its private network. */
    public interface Way {
        /** @return where it answers on this computer, such as localhost:4123 */
        String to(String registry) throws IOException;
    }

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final int MOST = 12 * 1024 * 1024;
    private static final int PAGES = 30;
    private static final int FEW = 12;
    private static final java.util.Set<String> BY_AGE = java.util.Set.of("ghcr.io", "lscr.io");
    private static final String KINDS = "application/vnd.oci.image.index.v1+json, application/vnd.docker.distribution.manifest.list.v2+json, "
            + "application/vnd.oci.image.manifest.v1+json, application/vnd.docker.distribution.manifest.v2+json";
    private static final Pattern PART = Pattern.compile("(\\w+)=\"([^\"]*)\"");
    private static final Pattern NEXT = Pattern.compile("<([^>]+)>;\\s*rel=\"?next\"?");

    /** What each place gave to read an image with, by the image. */
    private final Map<String, String> passes = new ConcurrentHashMap<>();
    /** The places that only answer without encryption: those of this computer and of a private network. */
    private final Map<String, Boolean> bare = new ConcurrentHashMap<>();
    private final Way way;

    public Registry() {
        this(registry -> registry);
    }

    /** @param way how to reach the ones near the server */
    public Registry(Way way) {
        this.way = way;
    }

    /**
     * The tags of an image, or those that came after its own where they are kept in the order they came: some projects leave one
     * there for every change they make, and there are tens of thousands.
     */
    public List<String> tags(ImageName image) throws IOException {
        String from = "/v2/" + image.repository() + "/tags/list?n=1000";
        if (BY_AGE.contains(image.registry()) && !image.tag().isEmpty()) {
            List<String> since = tags(image, from + "&last=" + URLEncoder.encode(image.tag(), StandardCharsets.UTF_8), FEW);
            if (!since.isEmpty() || there(image)) {
                return since;
            }
            return tags(image, from, FEW);
        }
        return tags(image, from, PAGES);
    }

    private boolean there(ImageName image) throws IOException {
        try {
            digest(image);
            return true;
        } catch (Refused refused) {
            if (refused.why() == Why.ABSENT) {
                return false;
            }
            throw refused;
        }
    }

    private List<String> tags(ImageName image, String first, int most) throws IOException {
        List<String> all = new ArrayList<>();
        String path = first;
        for (int page = 0; page < most && path != null; page++) {
            Answer answer = ask(image, "GET", path, "application/json");
            for (JsonNode tag : json(answer).path("tags")) {
                all.add(tag.asText());
            }
            Matcher next = NEXT.matcher(answer.header("Link"));
            path = next.find() ? path(next.group(1)) : null;
        }
        return all;
    }

    /** The next page is told whole or by its path; it is asked of the same place all the same. */
    private static String path(String next) {
        URI uri = URI.create(next);
        return uri.getRawPath() + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery());
    }

    /** What a tag is now: another one means that it was made again. */
    public String digest(ImageName image) throws IOException {
        return ask(image, "HEAD", "/v2/" + image.repository() + "/manifests/" + image.tag(), KINDS).header("Docker-Content-Digest");
    }

    /** What there is to fetch, for a server of this kind. */
    public Remote look(ImageName image, String os, String arch) throws IOException {
        Answer answer = ask(image, "GET", "/v2/" + image.repository() + "/manifests/" + image.tag(), KINDS);
        String digest = answer.header("Docker-Content-Digest");
        JsonNode manifest = json(answer);
        if (manifest.path("manifests").isArray()) {
            String wanted = null;
            for (JsonNode one : manifest.path("manifests")) {
                JsonNode platform = one.path("platform");
                if (platform.path("os").asText("").equals(os) && platform.path("architecture").asText("").equals(arch)) {
                    wanted = one.path("digest").asText("");
                    break;
                }
            }
            if (wanted == null || !wanted.matches("sha256:[0-9a-f]{64}")) {
                throw new Refused(Why.ABSENT, os + "/" + arch);
            }
            manifest = json(ask(image, "GET", "/v2/" + image.repository() + "/manifests/" + wanted, KINDS));
        }
        String config = manifest.path("config").path("digest").asText("");
        if (!config.matches("sha256:[0-9a-f]{64}")) {
            throw new Refused(Why.ABSENT, "no config");
        }
        JsonNode made = json(ask(image, "GET", "/v2/" + image.repository() + "/blobs/" + config, "*/*"));
        List<Layer> layers = new ArrayList<>();
        JsonNode sizes = manifest.path("layers");
        JsonNode diffs = made.path("rootfs").path("diff_ids");
        for (int i = 0; i < sizes.size(); i++) {
            layers.add(new Layer(diffs.size() == sizes.size() ? diffs.get(i).asText("") : "", sizes.get(i).path("size").asLong(0)));
        }
        return new Remote(digest, moment(made.path("created").asText("")), made.path("config").path("Labels")
                .path("org.opencontainers.image.version").asText(""), layers, inside(made.path("config")));
    }

    private static Inside inside(JsonNode its) {
        List<Integer> ports = new ArrayList<>();
        its.path("ExposedPorts").fieldNames().forEachRemaining(one -> {
            if (one.matches("\\d{1,5}(/tcp)?")) {
                ports.add(Integer.parseInt(one.replace("/tcp", "")));
            }
        });
        List<String> places = new ArrayList<>();
        its.path("Volumes").fieldNames().forEachRemaining(places::add);
        JsonNode test = its.path("Healthcheck").path("Test");
        return new Inside(ports, places, its.path("User").asText(""), test.size() > 0 && !test.get(0).asText("").equals("NONE"));
    }

    /** Some images are made so that they come out the same each time, and say 1970 for it: that is no date. */
    private static Instant moment(String written) {
        try {
            Instant at = OffsetDateTime.parse(written).toInstant();
            return at.isBefore(Instant.parse("2000-01-01T00:00:00Z")) ? null : at;
        } catch (DateTimeParseException none) {
            return null;
        }
    }

    // Asking

    private Answer ask(ImageName image, String verb, String path, String accept) throws IOException {
        String about = image.registry() + "/" + image.repository();
        String place = place(image.registry());
        Answer answer = call(place, verb, path, accept, passes.get(about), image.registry());
        if (answer.status() == 401) {
            passes.put(about, pass(answer.header("WWW-Authenticate"), image, place(image.registry())));
            answer = call(place(image.registry()), verb, path, accept, passes.get(about), image.registry());
        }
        return switch (answer.status()) {
            case 200 -> answer;
            case 401, 403 -> throw new Refused(Why.PRIVATE, "HTTP " + answer.status());
            case 404 -> throw new Refused(Why.ABSENT, "HTTP 404");
            case 429 -> throw new Refused(Why.BUSY, "HTTP 429");
            default -> throw new Refused(Why.UNREACHABLE, "HTTP " + answer.status());
        };
    }

    private String place(String registry) throws IOException {
        if (registry.equals(ImageName.HUB)) {
            return "https://registry-1.docker.io";
        }
        if (!near(registry)) {
            return "https://" + registry;
        }
        return (bare.getOrDefault(registry, registry.startsWith("localhost") || registry.startsWith("127.")) ? "http://" : "https://") + at(registry);
    }

    private String at(String registry) throws IOException {
        try {
            return way.to(registry);
        } catch (IOException | RuntimeException none) {
            throw new Refused(Why.UNREACHABLE, none.getMessage() == null ? none.getClass().getSimpleName() : none.getMessage());
        }
    }

    /** On this computer or on a private network: the only places Docker itself speaks to without encryption, once told to. */
    static boolean near(String registry) {
        String host = registry.replaceFirst(":\\d+$", "");
        return host.equals("localhost") || !host.contains(".") || host.endsWith(".local") || host.endsWith(".lan")
                || host.matches("(127|10)\\..*|192\\.168\\..*|172\\.(1[6-9]|2\\d|3[01])\\..*|100\\.(6[4-9]|[7-9]\\d|1[01]\\d|12[0-7])\\..*");
    }

    private Answer call(String place, String verb, String path, String accept, String pass, String registry) throws IOException {
        try {
            return send(URI.create(place + path), verb, accept, pass, true);
        } catch (Refused refused) {
            throw refused;
        } catch (IOException failed) {
            if (place.startsWith("https://") && near(registry) && !bare.containsKey(registry)) {
                Answer answer = send(URI.create("http://" + at(registry) + path), verb, accept, pass, true);
                bare.put(registry, true);
                return answer;
            }
            throw new Refused(Why.UNREACHABLE, failed.getMessage() == null ? failed.getClass().getSimpleName() : failed.getMessage());
        }
    }

    /** What reads an image that is open to all: most places want it asked for, and give it to anybody. */
    private static String pass(String wanted, ImageName image, String place) throws IOException {
        if (!wanted.regionMatches(true, 0, "Bearer", 0, 6)) {
            throw new Refused(Why.PRIVATE, "HTTP 401");
        }
        String realm = "";
        String service = "";
        Matcher part = PART.matcher(wanted);
        while (part.find()) {
            switch (part.group(1)) {
                case "realm" -> realm = part.group(2);
                case "service" -> service = part.group(2);
                default -> { }
            }
        }
        URI uri = URI.create(realm);
        boolean same = uri.getHost() != null && place.startsWith("http://") && uri.getHost().equals(URI.create(place).getHost());
        if (!"https".equals(uri.getScheme()) && !same) {
            throw new Refused(Why.PRIVATE, "HTTP 401");
        }
        String asked = realm + (realm.contains("?") ? "&" : "?") + "service=" + URLEncoder.encode(service, StandardCharsets.UTF_8)
                + "&scope=" + URLEncoder.encode("repository:" + image.repository() + ":pull", StandardCharsets.UTF_8);
        Answer answer = send(URI.create(asked), "GET", "application/json", null, true);
        if (answer.status() != 200) {
            throw new Refused(answer.status() == 429 ? Why.BUSY : Why.PRIVATE, "HTTP " + answer.status());
        }
        JsonNode given = json(answer);
        String token = given.path("token").asText(given.path("access_token").asText(""));
        if (token.isEmpty()) {
            throw new Refused(Why.PRIVATE, "HTTP 401");
        }
        return token;
    }

    /** @param follow the pieces of an image are kept somewhere else, which must not be handed what opens the registry */
    private static Answer send(URI uri, String verb, String accept, String pass, boolean follow) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) uri.toURL().openConnection();
        connection.setConnectTimeout(8_000);
        connection.setReadTimeout(15_000);
        connection.setInstanceFollowRedirects(false);
        connection.setRequestMethod(verb);
        connection.setRequestProperty("User-Agent", "Kubo");
        connection.setRequestProperty("Accept", accept);
        if (pass != null) {
            connection.setRequestProperty("Authorization", "Bearer " + pass);
        }
        try {
            int status = connection.getResponseCode();
            if (status >= 300 && status < 400 && follow) {
                String to = connection.getHeaderField("Location");
                if (to == null) {
                    throw new Refused(Why.UNREACHABLE, "HTTP " + status);
                }
                URI next = uri.resolve(to);
                if (!"https".equals(next.getScheme()) && !uri.getScheme().equals(next.getScheme())) {
                    throw new Refused(Why.UNREACHABLE, "HTTP " + status);
                }
                return send(next, verb, accept, next.getHost().equals(uri.getHost()) ? pass : null, false);
            }
            InputStream in = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
            byte[] body = new byte[0];
            if (in != null) {
                try (in) {
                    body = in.readNBytes(MOST + 1);
                }
            }
            if (body.length > MOST) {
                throw new Refused(Why.UNREACHABLE, "too long an answer");
            }
            return new Answer(status, connection.getHeaderFields(), body);
        } finally {
            connection.disconnect();
        }
    }

    private static JsonNode json(Answer answer) throws IOException {
        JsonNode read = MAPPER.readTree(answer.body());
        if (read == null || !read.isObject()) {
            throw new Refused(Why.UNREACHABLE, "no answer that can be read");
        }
        return read;
    }
}
