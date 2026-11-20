package com.kubo.vault;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * How Kubo keeps its own files on this computer: the saved servers, the trusted host keys, the key ring.
 *
 * <p>These are read before any server is reached, so the server's {@link Vault} cannot seal them. On Windows they are
 * sealed with a key of this computer that Windows itself guards for the account ({@link DeviceSeal}); elsewhere they
 * are kept as they are, and the README says so.
 */
public interface LocalSeal {

    /** Kubo's own folder; only the files in it are sealed. */
    Path HOME = Path.of(System.getProperty("user.home"), ".kubo");

    /**
     * The key that seals the files could not be had, this time: Windows did not give it back. Nothing is wrong with
     * the files, and nothing must be done to them; they wait for a moment when it can.
     */
    final class Unavailable extends IOException {
        public Unavailable(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /**
     * The file opened, or null when there is none. A file from before sealing comes back as it is.
     *
     * @throws Unavailable when it is sealed and the key cannot be had now
     * @throws IOException when it does not open, sealed with another key or damaged
     */
    byte[] read(Path file) throws IOException;

    /**
     * Writes the whole file, sealed where this computer allows, never half-written.
     *
     * @throws Unavailable when the key cannot be had now: nothing is written
     */
    void write(Path file, byte[] content) throws IOException;

    /** Whether the key is in hand, or will not come: reading will not wait on Windows any more. */
    default boolean ready() {
        return true;
    }

    /** Runs once {@link #ready()}, on whichever thread got there. */
    default void whenReady(Runnable then) {
        then.run();
    }

    /** True when files written through it are sealed. */
    default boolean seals() {
        return false;
    }

    /** As they are: for every system without a guard, and for files outside Kubo's folder. */
    LocalSeal PLAIN = new LocalSeal() {
        @Override
        public byte[] read(Path file) throws IOException {
            return Files.exists(file) ? Files.readAllBytes(file) : null;
        }

        @Override
        public void write(Path file, byte[] content) throws IOException {
            Path directory = file.toAbsolutePath().getParent();
            Files.createDirectories(directory);
            Path temporary = Files.createTempFile(directory, file.getFileName().toString(), ".tmp");
            try {
                OwnerOnly.file(temporary);
                Files.write(temporary, content);
                replace(temporary, file);
            } finally {
                Files.deleteIfExists(temporary);
            }
        }
    };

    /** The seal for a file: Kubo's own folder is sealed where this computer allows; anything else is not. */
    static LocalSeal forFile(Path file) {
        return file.toAbsolutePath().normalize().startsWith(HOME.toAbsolutePath().normalize())
                ? DeviceSeal.standard() : PLAIN;
    }

    /** Moves a finished file over the old one in one step where the disk allows it. */
    static void replace(Path finished, Path file) throws IOException {
        try {
            Files.move(finished, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(finished, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
