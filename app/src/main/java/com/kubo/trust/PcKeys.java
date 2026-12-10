package com.kubo.trust;

import com.kubo.keys.KeyReader;
import com.kubo.keys.KeyRing;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The private keys this PC holds: the ones in its ~/.ssh folder, the ones Kubo knows of with their private half,
 * and the key the session signed in with. Only public halves are read: a private file is opened for its header.
 */
public final class PcKeys {

    private static final Set<String> NOT_KEYS = Set.of("known_hosts", "known_hosts.old", "config",
            "authorized_keys", "authorized_keys2", "environment");

    private PcKeys() {
    }

    /**
     * @param sessionKey the fingerprint of the key the session signed in with from this PC, or empty
     * @param sessionFile where that key is on this PC, or empty when unknown
     */
    public static List<Held> read(Path sshFolder, List<KeyRing.Entry> known, String sessionKey, String sessionFile) {
        Map<String, Held> found = new LinkedHashMap<>();
        if (sshFolder != null && Files.isDirectory(sshFolder)) {
            try (DirectoryStream<Path> files = Files.newDirectoryStream(sshFolder)) {
                List<Path> sorted = new ArrayList<>();
                files.forEach(sorted::add);
                sorted.sort(null);
                for (Path file : sorted) {
                    String name = file.getFileName().toString();
                    if (!Files.isRegularFile(file) || name.endsWith(".pub") || NOT_KEYS.contains(name)
                            || name.startsWith(".")) {
                        continue;
                    }
                    try {
                        KeyReader.Read read = KeyReader.read(file);
                        if (read.fingerprint() != null && !read.privateFile().isEmpty()) {
                            found.putIfAbsent(read.fingerprint(), held(read.privateFile(), read.protection(),
                                    read.fingerprint(), read.type(), comment(read.publicLine())));
                        }
                    } catch (IOException | RuntimeException notAKey) {
                        // Not a key Kubo can read: left out, as any other file of the folder.
                    }
                }
            } catch (IOException unreadable) {
                // A folder that cannot be listed holds nothing Kubo can say.
            }
        }
        for (KeyRing.Entry entry : known) {
            if (!entry.publicOnly() && entry.fingerprint() != null && !entry.fingerprint().isEmpty()) {
                found.putIfAbsent(entry.fingerprint(), held(entry.privateFile(), entry.protection(),
                        entry.fingerprint(), entry.type(), entry.name()));
            }
        }
        if (sessionKey != null && !sessionKey.isEmpty() && !found.containsKey(sessionKey)) {
            found.put(sessionKey, new Held("", sessionFile == null || sessionFile.isEmpty() ? "session" : sessionFile,
                    "", false, sessionKey, "", ""));
        }
        return List.copyOf(found.values());
    }

    private static Held held(String file, String protection, String fingerprint, String type, String comment) {
        return new Held("", file, "", "passphrase".equals(protection), fingerprint, type, comment);
    }

    private static String comment(String publicLine) {
        String[] parts = publicLine == null ? new String[0] : publicLine.strip().split("\\s+", 3);
        return parts.length > 2 ? parts[2] : "";
    }
}
