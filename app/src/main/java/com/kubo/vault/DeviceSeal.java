package com.kubo.vault;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Kubo's own files on this computer, sealed with a key of this computer.
 *
 * <p>The key is 256 random bits drawn the first time. It is written once, in {@code .kubo/device.key}, readable by
 * this account alone, and only as its guard sealed it. On Windows the guard is DPAPI: the blob opens for this
 * Windows account on this computer, and for nobody holding the disk without the account's password. On Linux and
 * macOS it is {@link MachineGuard}, a key worked out from this computer's id: a copy of the folder taken elsewhere
 * does not open. Each time Kubo starts, the guard is asked once, in the background; the key then stays in memory
 * until Kubo closes. Every file is sealed in process with it (AES-256-GCM), and readable by this account alone.
 *
 * <p>When Windows does not give the key back, nothing is touched: no file is set aside, none is written over. The
 * screens say so, and the next start tries again.
 */
public final class DeviceSeal implements LocalSeal {

    /** What guards the key: DPAPI on Windows. Both sides wipe what they are given and give back. */
    public interface Guard {
        String wrap(char[] secret) throws IOException;

        char[] unwrap(String wrapped) throws IOException;
    }

    private static final byte[] MAGIC = "KUBOSEAL".getBytes(StandardCharsets.US_ASCII);
    private static final int KEY_BYTES = 32;
    private static final SecureRandom RANDOM = new SecureRandom();

    private static volatile LocalSeal standard;

    private final Path keyFile;
    private final Guard guard;
    private final List<Path> sealOnStart;
    private CompletableFuture<Vault> key;

    /**
     * @param keyFile     where the guarded key is kept
     * @param sealOnStart files written in clear before sealing, sealed as soon as the key is in hand
     */
    public DeviceSeal(Path keyFile, Guard guard, List<Path> sealOnStart) {
        this.keyFile = Objects.requireNonNull(keyFile, "keyFile");
        this.guard = Objects.requireNonNull(guard, "guard");
        this.sealOnStart = List.copyOf(sealOnStart);
    }

    /**
     * Kubo's seal for its own folder, starting to open its key at once: guarded by DPAPI on Windows, by this
     * computer's id on Linux and macOS, and plain only on a system that has neither.
     */
    public static LocalSeal standard() {
        LocalSeal seal = standard;
        if (seal == null) {
            synchronized (DeviceSeal.class) {
                seal = standard;
                if (seal == null) {
                    if (com.kubo.platform.Host.isWindows()) {
                        com.kubo.connection.WindowsSecrets windows = new com.kubo.connection.WindowsSecrets();
                        DeviceSeal device = new DeviceSeal(HOME.resolve("device.key"), new Guard() {
                            @Override
                            public String wrap(char[] secret) throws IOException {
                                return windows.protect(secret);
                            }

                            @Override
                            public char[] unwrap(String wrapped) throws IOException {
                                return windows.unprotect(wrapped);
                            }
                        }, List.of(HOME.resolve("sessions.json"), HOME.resolve("known_hosts"),
                                HOME.resolve("keys.json")));
                        device.prepare();
                        seal = device;
                    } else {
                        java.util.Optional<MachineGuard> machine = MachineGuard.here();
                        if (machine.isPresent()) {
                            DeviceSeal device = new DeviceSeal(HOME.resolve("device.key"), machine.get(),
                                    List.of(HOME.resolve("sessions.json"), HOME.resolve("known_hosts"),
                                            HOME.resolve("keys.json")));
                            device.prepare();
                            seal = device;
                        } else {
                            seal = PLAIN;
                        }
                    }
                    standard = seal;
                }
            }
        }
        return seal;
    }

    /** Starts opening the key in the background, unless that is under way or done. A failure is tried again. */
    public synchronized void prepare() {
        if (key == null || key.isCompletedExceptionally()) {
            key = CompletableFuture.supplyAsync(this::unlock, runnable -> {
                Thread thread = new Thread(runnable, "kubo-device-key");
                thread.setDaemon(true);
                thread.start();
            });
        }
    }

    @Override
    public synchronized boolean ready() {
        return key != null && key.isDone();
    }

    @Override
    public void whenReady(Runnable then) {
        CompletableFuture<Vault> pending;
        synchronized (this) {
            prepare();
            pending = key;
        }
        pending.whenComplete((vault, failure) -> then.run());
    }

    @Override
    public boolean seals() {
        return true;
    }

    @Override
    public byte[] read(Path file) throws IOException {
        if (!Files.exists(file)) {
            return null;
        }
        // Read once and judged by what was read: a file being sealed at this very moment is either the clear one
        // or the sealed one, never a sealed one taken for clear. A file only ever goes from clear to sealed.
        byte[] bytes = Files.readAllBytes(file);
        if (!Arrays.equals(bytes, 0, Math.min(bytes.length, MAGIC.length), MAGIC, 0, MAGIC.length)) {
            // Written before sealing: read as it is, and sealed the next time it is written.
            return bytes;
        }
        Arrays.fill(bytes, (byte) 0);
        SealedFile.Contents contents = SealedFile.read(file, vault());
        if (contents.records().size() != 1 || !contents.complete()) {
            throw new IOException("Damaged: " + file.getFileName());
        }
        return contents.records().getFirst();
    }

    @Override
    public void write(Path file, byte[] content) throws IOException {
        Vault vault = vault();
        Path directory = file.toAbsolutePath().getParent();
        Files.createDirectories(directory);
        Path temporary = Files.createTempFile(directory, file.getFileName().toString(), ".tmp");
        try {
            OwnerOnly.file(temporary);
            try (SealedFile.Writer writer = SealedFile.Writer.create(temporary, vault)) {
                writer.append(content);
            }
            LocalSeal.replace(temporary, file);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    /** Whether a file is already sealed. */
    static boolean sealed(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            return Arrays.equals(in.readNBytes(MAGIC.length), MAGIC);
        }
    }

    private Vault vault() throws IOException {
        CompletableFuture<Vault> pending;
        synchronized (this) {
            prepare();
            pending = key;
        }
        try {
            return pending.get(40, TimeUnit.SECONDS);
        } catch (ExecutionException failed) {
            Throwable cause = failed.getCause() instanceof UncheckedIOException unchecked ? unchecked.getCause()
                    : failed.getCause();
            throw new Unavailable("Windows did not give back the key that seals Kubo's files: "
                    + (cause == null || cause.getMessage() == null ? "no reason given" : cause.getMessage()), cause);
        } catch (TimeoutException slow) {
            throw new Unavailable("Windows took too long to give back the key that seals Kubo's files", slow);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new Unavailable("Interrupted while waiting for the key that seals Kubo's files", interrupted);
        }
    }

    /** Opens the key, or makes it the first time; then seals what was still in clear. */
    private Vault unlock() {
        byte[] secret = null;
        try {
            secret = Files.exists(keyFile) ? open() : create();
            Vault vault = Vault.device(secret);
            sealWhatIsClear(vault);
            OwnerOnly.file(keyFile);
            for (Path file : sealOnStart) {
                OwnerOnly.file(file);
            }
            if (java.nio.file.FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
                // 0700 on Linux and macOS. Not on Windows: the installer of an update reads from this folder.
                OwnerOnly.directory(keyFile.toAbsolutePath().getParent());
            }
            return vault;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            if (secret != null) {
                Arrays.fill(secret, (byte) 0);
            }
        }
    }

    private byte[] open() throws IOException {
        String wrapped = Files.readString(keyFile, StandardCharsets.US_ASCII).strip();
        char[] text = guard.unwrap(wrapped);
        try {
            byte[] secret = fromBase64(text);
            if (secret.length != KEY_BYTES) {
                Arrays.fill(secret, (byte) 0);
                throw new IOException("Not a Kubo device key: " + keyFile);
            }
            return secret;
        } finally {
            Arrays.fill(text, '\0');
        }
    }

    private byte[] create() throws IOException {
        byte[] secret = new byte[KEY_BYTES];
        RANDOM.nextBytes(secret);
        char[] text = toBase64(secret);
        String wrapped;
        try {
            wrapped = guard.wrap(text);
        } catch (IOException | RuntimeException e) {
            Arrays.fill(secret, (byte) 0);
            throw e;
        } finally {
            Arrays.fill(text, '\0');
        }
        Path directory = keyFile.toAbsolutePath().getParent();
        Files.createDirectories(directory);
        Path temporary = Files.createTempFile(directory, "device", ".tmp");
        try {
            OwnerOnly.file(temporary);
            Files.writeString(temporary, wrapped + "\n", StandardCharsets.US_ASCII);
            // Never over a key that is there: what it sealed would no longer open.
            Files.move(temporary, keyFile);
        } finally {
            Files.deleteIfExists(temporary);
        }
        return secret;
    }

    /** Each file still in clear is sealed in place, in one step; one that fails stays as it was, and is read as is. */
    private void sealWhatIsClear(Vault vault) {
        for (Path file : sealOnStart) {
            try {
                if (!Files.exists(file) || sealed(file)) {
                    continue;
                }
                byte[] content = Files.readAllBytes(file);
                Path temporary = Files.createTempFile(file.toAbsolutePath().getParent(), file.getFileName().toString(),
                        ".tmp");
                try {
                    OwnerOnly.file(temporary);
                    try (SealedFile.Writer writer = SealedFile.Writer.create(temporary, vault)) {
                        writer.append(content);
                    }
                    // Read back before it replaces the clear one.
                    SealedFile.Contents back = SealedFile.read(temporary, vault);
                    if (back.records().size() == 1 && Arrays.equals(back.records().getFirst(), content)) {
                        LocalSeal.replace(temporary, file);
                    }
                } finally {
                    Arrays.fill(content, (byte) 0);
                    Files.deleteIfExists(temporary);
                }
            } catch (IOException | RuntimeException left) {
                // Stays in clear until the next start; reading it still works.
            }
        }
    }

    private static char[] toBase64(byte[] bytes) {
        byte[] encoded = Base64.getEncoder().encode(bytes);
        char[] text = new char[encoded.length];
        for (int i = 0; i < encoded.length; i++) {
            text[i] = (char) encoded[i];
        }
        Arrays.fill(encoded, (byte) 0);
        return text;
    }

    private static byte[] fromBase64(char[] text) throws IOException {
        byte[] ascii = new byte[text.length];
        for (int i = 0; i < text.length; i++) {
            ascii[i] = (byte) text[i];
        }
        try {
            return Base64.getDecoder().decode(ascii);
        } catch (IllegalArgumentException e) {
            throw new IOException("Not a Kubo device key", e);
        } finally {
            Arrays.fill(ascii, (byte) 0);
        }
    }
}
