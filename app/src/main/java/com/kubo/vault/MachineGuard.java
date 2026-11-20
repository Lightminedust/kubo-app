package com.kubo.vault;

import javax.crypto.AEADBadTagException;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Base64;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What guards the device key where Windows' DPAPI is not there: a key worked out from this computer's own id.
 *
 * <p>The id is the machine id on Linux ({@code /etc/machine-id}) and the platform UUID on macOS. The device key is
 * kept, so wrapped, in a file only this account can read (0600). A copy of Kubo's folder taken to another computer
 * does not open there, even with Kubo. The whole disk of this one does, since its id is on it: on Linux and macOS,
 * disk encryption (LUKS, FileVault) is what closes that, and the README says so.
 */
final class MachineGuard implements DeviceSeal.Guard {

    private static final Pattern MAC_UUID = Pattern.compile("\"IOPlatformUUID\"\\s*=\\s*\"([0-9A-Fa-f-]{36})\"");
    private static final byte[] PURPOSE = "kubo device guard v1".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] FILE_ID = new byte[16];

    private final Vault machine;

    private MachineGuard(Vault machine) {
        this.machine = machine;
    }

    /** The guard of this computer, or empty when it has no id to read. */
    static Optional<MachineGuard> here() {
        byte[] id = null;
        try {
            id = machineId();
            return id == null ? Optional.empty() : of(id);
        } finally {
            if (id != null) {
                Arrays.fill(id, (byte) 0);
            }
        }
    }

    /** The guard for a machine id given as 32 hexadecimal digits; empty when it is not one. */
    static Optional<MachineGuard> of(byte[] machineIdText) {
        byte[] raw = Vault.parse(machineIdText);
        if (raw == null) {
            return Optional.empty();
        }
        byte[] derived = hmac(raw);
        try {
            // Its own purpose, so this key and a server's vault can never meet.
            return Optional.of(new MachineGuard(Vault.device(derived)));
        } finally {
            Arrays.fill(raw, (byte) 0);
            Arrays.fill(derived, (byte) 0);
        }
    }

    @Override
    public String wrap(char[] secret) {
        byte[] plain = ascii(secret);
        try {
            return Base64.getEncoder().encodeToString(SealedFile.seal(key(), FILE_ID, 0, plain));
        } finally {
            Arrays.fill(plain, (byte) 0);
        }
    }

    @Override
    public char[] unwrap(String wrapped) throws IOException {
        byte[] sealed;
        try {
            sealed = Base64.getDecoder().decode(wrapped.strip());
        } catch (IllegalArgumentException e) {
            throw new IOException("Not a Kubo device key", e);
        }
        byte[] plain = null;
        try {
            plain = SealedFile.open(key(), FILE_ID, 0, sealed);
            char[] text = new char[plain.length];
            for (int i = 0; i < plain.length; i++) {
                text[i] = (char) plain[i];
            }
            return text;
        } catch (AEADBadTagException otherMachine) {
            throw new IOException("This device key was made on another computer", otherMachine);
        } finally {
            if (plain != null) {
                Arrays.fill(plain, (byte) 0);
            }
        }
    }

    private SecretKeySpec key() {
        return machine.key("device guard", FILE_ID);
    }

    /** The id of this computer as 32 hexadecimal digits, or null. */
    private static byte[] machineId() {
        for (String file : new String[]{"/etc/machine-id", "/var/lib/dbus/machine-id"}) {
            try {
                Path path = Path.of(file);
                if (Files.isReadable(path)) {
                    byte[] text = Files.readAllBytes(path);
                    byte[] check = Vault.parse(text);
                    if (check != null) {
                        Arrays.fill(check, (byte) 0);
                        return text;
                    }
                    Arrays.fill(text, (byte) 0);
                }
            } catch (IOException | RuntimeException unreadable) {
                // The next place, or none.
            }
        }
        if (System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).startsWith("mac")) {
            return macUuid();
        }
        return null;
    }

    private static byte[] macUuid() {
        try {
            Process process = new ProcessBuilder("/usr/sbin/ioreg", "-rd1", "-c", "IOPlatformExpertDevice")
                    .redirectErrorStream(true).start();
            byte[] output = process.getInputStream().readAllBytes();
            if (!process.waitFor(10, TimeUnit.SECONDS) || process.exitValue() != 0) {
                process.destroyForcibly();
                return null;
            }
            return fromIoreg(new String(output, StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException e) {
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    /** The platform UUID in what ioreg printed, as 32 hexadecimal digits; null when it is not there. */
    static byte[] fromIoreg(String output) {
        Matcher found = MAC_UUID.matcher(output);
        return found.find() ? found.group(1).replace("-", "").getBytes(StandardCharsets.US_ASCII) : null;
    }

    private static byte[] hmac(byte[] raw) {
        try {
            javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(PURPOSE, "HmacSHA256"));
            return mac.doFinal(raw);
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 is part of every Java runtime", e);
        }
    }

    private static byte[] ascii(char[] text) {
        byte[] bytes = new byte[text.length];
        for (int i = 0; i < text.length; i++) {
            bytes[i] = (byte) text[i];
        }
        return bytes;
    }
}
