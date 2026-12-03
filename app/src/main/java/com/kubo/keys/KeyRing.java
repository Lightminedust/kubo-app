package com.kubo.keys;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.kubo.model.users.AuthorizedKey;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * The keys Kubo knows about, in {@code .kubo/keys.json} under the user's home folder: for each, where its files
 * are, its public half, its fingerprint, and the servers it was put on.
 *
 * <p>No private key is ever in this file, and no passphrase: those stay in the key's own file, locked by its own
 * passphrase. Forgetting a key here leaves its files alone.
 */
public final class KeyRing {

    public static final Path FILE = Path.of(System.getProperty("user.home"), ".kubo", "keys.json");

    /** Where a key was put: an account on a server whose authorized_keys holds it. */
    public record Placement(String user, String host, int port, long atMillis) {

        public Placement {
            user = user == null ? "" : user;
            host = host == null ? "" : host;
        }

        public String words() {
            return user + "@" + host + (port == 22 || port == 0 ? "" : ":" + port);
        }
    }

    /**
     * One key.
     *
     * @param privateFile the private half's file, or empty for a key known by its public half only
     * @param protection  "passphrase" when the file is locked by one, "none" when it is not, "" when unknown
     * @param madeByKubo  true for a key this computer made with Kubo
     */
    public record Entry(String id, String name, String type, String fingerprint, String publicLine,
                        String privateFile, String protection, boolean madeByKubo, long createdMillis,
                        List<Placement> placements) {

        public Entry {
            Objects.requireNonNull(id, "id");
            name = name == null ? "" : name;
            type = type == null ? "" : type;
            fingerprint = fingerprint == null ? "" : fingerprint;
            publicLine = publicLine == null ? "" : publicLine;
            privateFile = privateFile == null ? "" : privateFile;
            protection = protection == null ? "" : protection;
            placements = placements == null ? List.of() : List.copyOf(placements);
        }

        public boolean publicOnly() {
            return privateFile.isEmpty();
        }

        /** The type without its ssh- prefix: ed25519, rsa. */
        public String shortType() {
            return type.startsWith("ssh-") ? type.substring(4) : type.replace("ecdsa-sha2-", "ecdsa ");
        }

        Entry with(List<Placement> newPlacements) {
            return new Entry(id, name, type, fingerprint, publicLine, privateFile, protection, madeByKubo,
                    createdMillis, newPlacements);
        }

        Entry named(String newName) {
            return new Entry(id, newName, type, fingerprint, publicLine, privateFile, protection, madeByKubo,
                    createdMillis, placements);
        }
    }

    private record Document(List<Entry> keys) {
    }

    private final Path file;
    private final Clock clock;
    private final ObjectMapper mapper = new ObjectMapper()
            .enable(SerializationFeature.INDENT_OUTPUT)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    private com.kubo.vault.LocalSeal seal;
    /** Why the last reading came back empty when it should not have; empty when it did not. */
    private volatile String problem = "";

    /** Why the list came back empty when there is a file, or an empty string. */
    public String problem() {
        return problem;
    }

    public KeyRing(Path file, Clock clock) {
        this.file = Objects.requireNonNull(file, "file");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public static KeyRing standard() {
        return new KeyRing(FILE, Clock.systemUTC());
    }

    /**
     * Newest first. An unreadable file is set aside and the list starts empty, rather than failing every time. A
     * sealed file whose key Windows did not give back is left exactly as it is, and {@link #problem()} says so.
     */
    public synchronized List<Entry> list() {
        try {
            return load();
        } catch (IOException unavailable) {
            return List.of();
        }
    }

    /**
     * What a change starts from.
     *
     * @throws IOException when the file is there but its key is not: nothing may be written over it
     */
    private List<Entry> load() throws IOException {
        byte[] bytes;
        try {
            bytes = seal().read(file);
        } catch (com.kubo.vault.LocalSeal.Unavailable unavailable) {
            problem = "windows did not unseal this list: restart kubo";
            throw unavailable;
        } catch (IOException | RuntimeException unreadable) {
            setAside();
            return List.of();
        }
        problem = "";
        if (bytes == null) {
            return List.of();
        }
        try {
            Document document = mapper.readValue(bytes, Document.class);
            List<Entry> keys = new ArrayList<>(document.keys() == null ? List.of() : document.keys());
            keys.removeIf(Objects::isNull);
            keys.sort(Comparator.comparingLong(Entry::createdMillis).reversed());
            return List.copyOf(keys);
        } catch (IOException | RuntimeException e) {
            setAside();
            return List.of();
        }
    }

    private void setAside() {
        try {
            Files.move(file, file.resolveSibling(file.getFileName() + ".broken"), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ignored) {
            // Left where it is; the list stays empty.
        }
    }

    /** Sealed in Kubo's own folder on Windows, as it is elsewhere; decided the first time it is needed. */
    private com.kubo.vault.LocalSeal seal() {
        if (seal == null) {
            seal = com.kubo.vault.LocalSeal.forFile(file);
        }
        return seal;
    }

    /** The key with this fingerprint, or null. */
    public synchronized Entry byFingerprint(String fingerprint) {
        return list().stream().filter(entry -> entry.fingerprint().equals(fingerprint)).findFirst().orElse(null);
    }

    /** The key whose private file is this one, or null. */
    public synchronized Entry byFile(String privateFile) {
        if (privateFile == null || privateFile.isBlank()) {
            return null;
        }
        return list().stream().filter(entry -> samePath(entry.privateFile(), privateFile)).findFirst().orElse(null);
    }

    /** Adds a key just made. */
    public synchronized Entry add(KeyMaker.Made made, String name) throws IOException {
        return add(new Entry(UUID.randomUUID().toString(), name, made.type().sshName(), made.fingerprint(),
                made.publicLine(), made.privateFile().toString(), made.encrypted() ? "passphrase" : "none", true,
                clock.millis(), List.of()));
    }

    /**
     * Adds a key Kubo keeps sealed in its own folder: its protection says so, and it is never shown as a file to open.
     */
    public synchronized Entry addKept(KeyMaker.Pair pair, java.nio.file.Path keptFile, String name)
            throws IOException {
        return add(new Entry(UUID.randomUUID().toString(), name, pair.type().sshName(), pair.fingerprint(),
                pair.publicLine(), keptFile.toString(), KEPT, true, clock.millis(), List.of()));
    }

    /** The protection of a key Kubo keeps sealed. */
    public static final String KEPT = "kubo";

    /**
     * Adds a key from its files. A key already known by its fingerprint is not added twice: a private file found
     * for a key known only by its public half completes it.
     */
    public synchronized Entry add(KeyReader.Read read) throws IOException {
        Entry known = byFingerprint(read.fingerprint());
        if (known != null) {
            if (known.publicOnly() && !read.privateFile().isEmpty()) {
                Entry completed = new Entry(known.id(), known.name(), known.type(), known.fingerprint(),
                        known.publicLine(), read.privateFile(), read.protection(), known.madeByKubo(),
                        known.createdMillis(), known.placements());
                replace(completed);
                return completed;
            }
            return known;
        }
        return add(new Entry(UUID.randomUUID().toString(), read.name(), read.type(), read.fingerprint(),
                read.publicLine(), read.privateFile(), read.protection(), false, clock.millis(), List.of()));
    }

    private Entry add(Entry entry) throws IOException {
        List<Entry> keys = new ArrayList<>(load());
        keys.add(0, entry);
        write(keys);
        return entry;
    }

    /** Notes that this key was put on an account of a server. Once per account. */
    public synchronized void placed(String fingerprint, String user, String host, int port) throws IOException {
        Entry entry = byFingerprint(fingerprint);
        if (entry == null) {
            return;
        }
        List<Placement> placements = new ArrayList<>(entry.placements());
        placements.removeIf(place -> place.user().equals(user) && place.host().equalsIgnoreCase(host)
                && place.port() == port);
        placements.add(0, new Placement(user, host, port, clock.millis()));
        replace(entry.with(placements));
    }

    public synchronized void rename(String id, String name) throws IOException {
        List<Entry> keys = new ArrayList<>(load());
        keys.replaceAll(entry -> entry.id().equals(id) ? entry.named(name) : entry);
        write(keys);
    }

    /** Takes a key off the list. Its files stay where they are. */
    public synchronized void forget(String id) throws IOException {
        List<Entry> keys = new ArrayList<>(load());
        keys.removeIf(entry -> entry.id().equals(id));
        write(keys);
    }

    private void replace(Entry updated) throws IOException {
        List<Entry> keys = new ArrayList<>(load());
        keys.replaceAll(entry -> entry.id().equals(updated.id()) ? updated : entry);
        write(keys);
    }

    private static boolean samePath(String a, String b) {
        try {
            return Path.of(a).toAbsolutePath().normalize().equals(Path.of(b).toAbsolutePath().normalize());
        } catch (RuntimeException e) {
            return a.equals(b);
        }
    }

    private void write(List<Entry> keys) throws IOException {
        seal().write(file, mapper.writeValueAsBytes(new Document(keys)));
    }

    /** The fingerprint of a public line, or null when it is not one. */
    public static String fingerprintOf(String publicLine) {
        if (publicLine == null || AuthorizedKey.problem(publicLine) != null) {
            return null;
        }
        return AuthorizedKey.fingerprint(publicLine.strip().split("\\s+")[1]);
    }

    static String base64(byte[] bytes) {
        return Base64.getEncoder().encodeToString(bytes);
    }

    static String ascii(byte[] bytes) {
        return new String(bytes, StandardCharsets.US_ASCII);
    }
}
