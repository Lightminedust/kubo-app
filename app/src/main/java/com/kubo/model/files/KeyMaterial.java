package com.kubo.model.files;

import com.kubo.model.users.AuthorizedKey;

import java.io.ByteArrayInputStream;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.interfaces.ECPublicKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a key or certificate file holds, read on this computer from the text the server sent: certificates with
 * who they are for and until when, private keys by kind and whether a passphrase guards them, SSH public keys
 * with their fingerprints. A private key's secret part is never kept: only its kind is read out of it.
 */
public final class KeyMaterial {

    private KeyMaterial() {
    }

    /** One thing found in the file. */
    public sealed interface Item permits Cert, PrivateKey, Request, SshKey, Unknown {
    }

    /**
     * A certificate.
     *
     * @param names    the names it is valid for: the subject's common name, then its alternative names
     * @param keyKind  RSA 2048, EC 256…
     * @param authority true when it may sign other certificates
     */
    public record Cert(String subject, List<String> names, String issuer, Instant notBefore, Instant notAfter,
                       String keyKind, String signature, String serial, String fingerprint, boolean authority,
                       boolean selfSigned) implements Item {

        public long daysLeft(Instant now) {
            return java.time.Duration.between(now, notAfter).toDays();
        }
    }

    /** A private key: its kind, and whether a passphrase is needed to use it. */
    public record PrivateKey(String kind, boolean encrypted) implements Item {
    }

    /** A request for a certificate, not yet signed. */
    public record Request() implements Item {
    }

    /**
     * An SSH public key, as found in a .pub, authorized_keys or known_hosts file.
     *
     * @param hosts   for known_hosts, the hosts it is trusted for ("hashed" when they were written hashed)
     * @param options for authorized_keys, what is written before the key
     */
    public record SshKey(String type, int bits, String fingerprint, String comment, String hosts, String options)
            implements Item {
    }

    /** A block that could not be read, and why. */
    public record Unknown(String label, String why) implements Item {
    }

    private static final Pattern BLOCK = Pattern.compile(
            "-----BEGIN ([A-Z0-9 ]+)-----\\s*(.*?)\\s*-----END \\1-----", Pattern.DOTALL);

    /** True when the text holds a PEM block, whatever the file is called. */
    public static boolean isPem(String text) {
        return text != null && text.contains("-----BEGIN ") && text.contains("-----END ");
    }

    /** Reads every PEM block of the text. */
    public static List<Item> pem(String text) {
        List<Item> items = new ArrayList<>();
        Matcher block = BLOCK.matcher(text == null ? "" : text);
        while (block.find()) {
            String label = block.group(1).strip();
            String body = block.group(2);
            try {
                items.add(switch (label) {
                    case "CERTIFICATE", "TRUSTED CERTIFICATE", "X509 CERTIFICATE" -> certificate(block.group());
                    case "CERTIFICATE REQUEST", "NEW CERTIFICATE REQUEST" -> new Request();
                    case "OPENSSH PRIVATE KEY" -> openssh(body);
                    case "ENCRYPTED PRIVATE KEY" -> new PrivateKey("PKCS#8", true);
                    case "PRIVATE KEY" -> new PrivateKey("PKCS#8", false);
                    case "RSA PRIVATE KEY", "EC PRIVATE KEY", "DSA PRIVATE KEY" ->
                            new PrivateKey(label.replace(" PRIVATE KEY", ""), body.contains("Proc-Type: 4,ENCRYPTED"));
                    default -> new Unknown(label.toLowerCase(Locale.ROOT), "");
                });
            } catch (RuntimeException | java.security.GeneralSecurityException unreadable) {
                items.add(new Unknown(label.toLowerCase(Locale.ROOT), unreadable.getMessage() == null ? ""
                        : unreadable.getMessage()));
            }
        }
        return items;
    }

    /**
     * Reads the lines of an authorized_keys, known_hosts or .pub file: one key a line, the rest skipped.
     */
    public static List<SshKey> sshLines(String text) {
        List<SshKey> keys = new ArrayList<>();
        String[] lines = (text == null ? "" : text).split("\\R");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].strip();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            AuthorizedKey key = AuthorizedKey.parse(i, line);
            if (key != null) {
                keys.add(new SshKey(key.type(), bits(key.type(), key.blob()), key.fingerprint(), key.comment(), "",
                        key.options()));
                continue;
            }
            // known_hosts: [marker] hosts type key [comment]
            String[] parts = line.split("\\s+");
            int at = parts[0].startsWith("@") ? 1 : 0;
            if (parts.length >= at + 3 && AuthorizedKey.TYPES.contains(parts[at + 1])) {
                String fingerprint = AuthorizedKey.fingerprint(parts[at + 2]);
                if (fingerprint != null) {
                    String hosts = parts[at].startsWith("|1|") ? "hashed" : parts[at];
                    String marker = at == 1 ? parts[0] : "";
                    keys.add(new SshKey(parts[at + 1], bits(parts[at + 1], parts[at + 2]), fingerprint,
                            parts.length > at + 3 ? parts[at + 3] : "", hosts, marker));
                }
            }
        }
        return keys;
    }

    // Certificates

    private static Cert certificate(String block) throws java.security.GeneralSecurityException {
        X509Certificate cert = (X509Certificate) CertificateFactory.getInstance("X.509")
                .generateCertificate(new ByteArrayInputStream(block.getBytes(StandardCharsets.US_ASCII)));
        List<String> names = new ArrayList<>();
        String common = part(cert.getSubjectX500Principal().getName(), "CN");
        if (!common.isEmpty()) {
            names.add(common);
        }
        if (cert.getSubjectAlternativeNames() != null) {
            for (List<?> name : cert.getSubjectAlternativeNames()) {
                if (name.size() >= 2 && name.get(1) instanceof String value && !names.contains(value)) {
                    names.add(value);
                }
            }
        }
        String subjectDn = cert.getSubjectX500Principal().getName();
        String issuerDn = cert.getIssuerX500Principal().getName();
        String issuer = part(issuerDn, "CN");
        String organisation = part(issuerDn, "O");
        if (issuer.isEmpty()) {
            issuer = organisation;
        } else if (!organisation.isEmpty() && !issuer.contains(organisation)) {
            issuer = organisation + " · " + issuer;
        }
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(cert.getEncoded());
        return new Cert(common.isEmpty() ? subjectDn : common, List.copyOf(names), issuer,
                cert.getNotBefore().toInstant(), cert.getNotAfter().toInstant(), keyKind(cert.getPublicKey()),
                cert.getSigAlgName(), cert.getSerialNumber().toString(16),
                HexFormat.ofDelimiter(":").withUpperCase().formatHex(hash), cert.getBasicConstraints() >= 0,
                subjectDn.equals(issuerDn));
    }

    /** One part of a distinguished name: CN=a,O=b gives a for CN. */
    static String part(String name, String key) {
        // RFC 2253: parts split on commas, a comma inside a value written \, or the value quoted.
        StringBuilder current = new StringBuilder();
        List<String> parts = new ArrayList<>();
        boolean quoted = false;
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c == '\\' && i + 1 < name.length()) {
                current.append(name.charAt(++i));
            } else if (c == '"') {
                quoted = !quoted;
            } else if ((c == ',' || c == '+') && !quoted) {
                parts.add(current.toString());
                current.setLength(0);
            } else {
                current.append(c);
            }
        }
        parts.add(current.toString());
        for (String part : parts) {
            int equals = part.indexOf('=');
            if (equals > 0 && part.substring(0, equals).strip().equalsIgnoreCase(key)) {
                return part.substring(equals + 1).strip();
            }
        }
        return "";
    }

    private static String keyKind(PublicKey key) {
        if (key instanceof RSAPublicKey rsa) {
            return "RSA " + rsa.getModulus().bitLength();
        }
        if (key instanceof ECPublicKey ec) {
            return "EC " + ec.getParams().getCurve().getField().getFieldSize();
        }
        return key.getAlgorithm();
    }

    // OpenSSH keys

    /**
     * The kind of an OpenSSH private key and whether it is encrypted, read from its header: "openssh-key-v1",
     * then the cipher ("none" when no passphrase), the kdf, its options, the key count, then the public key, whose
     * first string names the kind. The private part that follows is never read.
     */
    static PrivateKey openssh(String body) {
        byte[] data = Base64.getMimeDecoder().decode(body);
        ByteBuffer in = ByteBuffer.wrap(data);
        byte[] magic = "openssh-key-v1\0".getBytes(StandardCharsets.US_ASCII);
        for (byte b : magic) {
            if (in.get() != b) {
                throw new IllegalArgumentException("not an openssh key");
            }
        }
        String cipher = string(in);
        string(in);
        string(in);
        in.getInt();
        ByteBuffer publicKey = ByteBuffer.wrap(bytes(in));
        String type = string(publicKey);
        return new PrivateKey(type, !"none".equals(cipher));
    }

    /** The size of an SSH key in bits, from its blob: RSA's modulus, the curve of the others. */
    static int bits(String type, String base64) {
        try {
            if (type.equals("ssh-rsa")) {
                ByteBuffer in = ByteBuffer.wrap(Base64.getDecoder().decode(base64));
                string(in);
                bytes(in);
                return new BigInteger(1, bytes(in)).bitLength();
            }
        } catch (RuntimeException unreadable) {
            return 0;
        }
        if (type.contains("ed25519")) {
            return 256;
        }
        Matcher curve = Pattern.compile("nistp(\\d+)").matcher(type);
        if (curve.find()) {
            return Integer.parseInt(curve.group(1));
        }
        return type.equals("ssh-dss") ? 1024 : 0;
    }

    private static String string(ByteBuffer in) {
        return new String(bytes(in), StandardCharsets.US_ASCII);
    }

    private static byte[] bytes(ByteBuffer in) {
        int length = in.getInt();
        if (length < 0 || length > in.remaining()) {
            throw new IllegalArgumentException("truncated key");
        }
        byte[] out = new byte[length];
        in.get(out);
        return out;
    }
}
