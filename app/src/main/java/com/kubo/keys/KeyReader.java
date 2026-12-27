package com.kubo.keys;

import com.kubo.model.users.AuthorizedKey;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;

/**
 * Reads the public half of a key from its files, without its passphrase: from the .pub file beside it, or from
 * the part of an OpenSSH or PuTTY private file that is not encrypted. Nothing secret is read: a private file is
 * opened only for its header.
 */
public final class KeyReader {

    /** What a key's files say about it. */
    public record Read(String name, String type, String fingerprint, String publicLine, String privateFile,
                       String protection) {
    }

    private static final long LARGEST = 64 * 1024;

    private KeyReader() {
    }

    /**
     * Reads a key from the file picked: a .pub file, or a private file.
     *
     * @throws IOException with a sentence for the person when the file is not a key Kubo can read
     */
    public static Read read(Path picked) throws IOException {
        if (Files.size(picked) > LARGEST) {
            throw new IOException("that file is too large to be a key");
        }
        String fileName = picked.getFileName().toString();
        if (fileName.endsWith(".pub")) {
            Path privateFile = picked.resolveSibling(fileName.substring(0, fileName.length() - 4));
            String line = Files.readString(picked, StandardCharsets.UTF_8).strip();
            Read publicHalf = fromPublicLine(line, fileName.substring(0, fileName.length() - 4), "");
            if (Files.isRegularFile(privateFile)) {
                return new Read(publicHalf.name(), publicHalf.type(), publicHalf.fingerprint(), publicHalf.publicLine(),
                        privateFile.toString(), protectionOf(privateFile));
            }
            return publicHalf;
        }
        String text = Files.readString(picked, StandardCharsets.UTF_8);
        if (text.contains("PUBLIC KEY") && !text.contains("PRIVATE")) {
            throw new IOException("kubo reads keys in OpenSSH's form; this one is in another");
        }
        Path beside = picked.resolveSibling(fileName + ".pub");
        if (Files.isRegularFile(beside)) {
            Read publicHalf = fromPublicLine(Files.readString(beside, StandardCharsets.UTF_8).strip(), fileName, "");
            return new Read(publicHalf.name(), publicHalf.type(), publicHalf.fingerprint(), publicHalf.publicLine(),
                    picked.toString(), protectionOf(text));
        }
        byte[] blob;
        String comment = "";
        if (text.contains("-----BEGIN OPENSSH PRIVATE KEY-----")) {
            blob = opensshPublicBlob(text);
        } else if (text.startsWith("PuTTY-User-Key-File-")) {
            blob = puttyPublicBlob(text);
            comment = puttyValue(text, "Comment");
        } else if (text.startsWith("{")) {
            // A JSON file picked by mistake, kubo's own included.
            throw new IOException("that is not a key file");
        } else {
            throw new IOException("kubo needs the .pub file beside this key to read its public half");
        }
        String type = typeOf(blob);
        String line = type + " " + Base64.getEncoder().encodeToString(blob) + (comment.isBlank() ? ""
                : " " + comment.replaceAll("[^A-Za-z0-9@._ -]", "").strip());
        Read publicHalf = fromPublicLine(line, fileName, "");
        return new Read(fileName, type, publicHalf.fingerprint(), publicHalf.publicLine(), picked.toString(),
                protectionOf(text));
    }

    /** A key known by its public line only, such as one pasted. */
    public static Read fromPublicLine(String line, String name, String privateFile) throws IOException {
        String problem = AuthorizedKey.problem(line);
        if (problem != null) {
            throw new IOException(problem);
        }
        String[] parts = line.strip().split("\\s+", 3);
        String label = parts.length > 2 && !parts[2].isBlank() ? parts[2].strip() : name;
        return new Read(label, parts[0], AuthorizedKey.fingerprint(parts[1]), line.strip(), privateFile, "");
    }

    /** Whether a private file asks for a passphrase: "none", "passphrase", or empty when it cannot be told. */
    public static String protectionOf(Path privateFile) {
        try {
            if (Files.size(privateFile) > LARGEST) {
                return "";
            }
            return protectionOf(Files.readString(privateFile, StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException e) {
            return "";
        }
    }

    /** Whether a private file is locked by a passphrase, from what it says about itself. */
    static String protectionOf(String text) {
        try {
            if (text.contains("-----BEGIN OPENSSH PRIVATE KEY-----")) {
                ByteBuffer buffer = ByteBuffer.wrap(opensshBody(text));
                buffer.position(15);
                return string(buffer).equals("none") ? "none" : "passphrase";
            }
            if (text.startsWith("PuTTY-User-Key-File-")) {
                return puttyValue(text, "Encryption").equals("none") ? "none" : "passphrase";
            }
            if (text.contains("ENCRYPTED")) {
                return "passphrase";
            }
            return text.contains("PRIVATE KEY") ? "none" : "";
        } catch (RuntimeException e) {
            return "";
        }
    }

    private static byte[] opensshBody(String text) {
        String inside = text.substring(text.indexOf("-----BEGIN OPENSSH PRIVATE KEY-----") + 35,
                text.indexOf("-----END OPENSSH PRIVATE KEY-----")).replaceAll("\\s+", "");
        byte[] body = Base64.getDecoder().decode(inside);
        if (!new String(body, 0, 14, StandardCharsets.US_ASCII).equals("openssh-key-v1")) {
            throw new IllegalArgumentException("not an OpenSSH key");
        }
        return body;
    }

    /** The public key an OpenSSH private file carries in its header, before the encrypted part. */
    static byte[] opensshPublicBlob(String text) throws IOException {
        try {
            ByteBuffer buffer = ByteBuffer.wrap(opensshBody(text));
            buffer.position(15);
            bytes(buffer);
            bytes(buffer);
            bytes(buffer);
            int count = buffer.getInt();
            if (count < 1) {
                throw new IOException("the key file holds no key");
            }
            return bytes(buffer);
        } catch (RuntimeException e) {
            throw new IOException("the key file could not be read", e);
        }
    }

    /** The public key a PuTTY file carries in its Public-Lines, unencrypted. */
    static byte[] puttyPublicBlob(String text) throws IOException {
        List<String> lines = text.lines().toList();
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).startsWith("Public-Lines:")) {
                int count = Integer.parseInt(lines.get(i).substring(13).strip());
                StringBuilder joined = new StringBuilder();
                for (int j = 1; j <= count && i + j < lines.size(); j++) {
                    joined.append(lines.get(i + j).strip());
                }
                return Base64.getDecoder().decode(joined.toString());
            }
        }
        throw new IOException("the PuTTY key has no public lines");
    }

    private static String puttyValue(String text, String key) {
        for (String line : text.lines().toList()) {
            if (line.startsWith(key + ":")) {
                return line.substring(key.length() + 1).strip();
            }
        }
        return "";
    }

    private static String typeOf(byte[] blob) {
        return string(ByteBuffer.wrap(blob));
    }

    private static byte[] bytes(ByteBuffer buffer) {
        int length = buffer.getInt();
        if (length < 0 || length > buffer.remaining()) {
            throw new IllegalArgumentException("a field runs past the end");
        }
        byte[] value = new byte[length];
        buffer.get(value);
        return value;
    }

    private static String string(ByteBuffer buffer) {
        return new String(bytes(buffer), StandardCharsets.US_ASCII);
    }
}
