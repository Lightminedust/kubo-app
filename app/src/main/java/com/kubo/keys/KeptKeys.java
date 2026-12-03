package com.kubo.keys;

import com.kubo.vault.DeviceSeal;
import com.kubo.vault.LocalSeal;
import com.kubo.vault.OwnerOnly;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.Objects;

/**
 * The private keys Kubo keeps for the user, in {@code .kubo/keys} under their home folder.
 *
 * <p>Each one is sealed on the disk with this computer's key ({@link DeviceSeal}: AES-256-GCM, the key guarded by
 * DPAPI on Windows and by this computer's id elsewhere), so the file alone opens nowhere else and for no other
 * account. It is opened in memory at the moment a connection signs in with it, and the opened copy is wiped once the
 * SSH library has read it. It is never written in clear, here or anywhere.
 *
 * <p>A key the user chose to keep in a folder of their own is not here, and Kubo does not keep its path either.
 */
public final class KeptKeys {

    /** The folder. */
    public static final Path ROOT = LocalSeal.HOME.resolve("keys");

    private final Path root;
    private final LocalSeal seal;

    public KeptKeys(Path root, LocalSeal seal) {
        this.root = Objects.requireNonNull(root, "root");
        this.seal = Objects.requireNonNull(seal, "seal");
    }

    public static KeptKeys standard() {
        return new KeptKeys(ROOT, DeviceSeal.standard());
    }

    /** False on a computer that cannot seal a file: Kubo then does not offer to keep a key at all. */
    public boolean canSeal() {
        return seal.seals();
    }

    public Path root() {
        return root;
    }

    /** True for a key file in Kubo's own folder of keys: one to open through the seal, not as it is. */
    public static boolean holds(Path file) {
        return file != null && file.toAbsolutePath().normalize().startsWith(ROOT.toAbsolutePath().normalize());
    }

    /**
     * Seals the private half of a pair under this name.
     *
     * @throws FileAlreadyExistsException when a key of that name is kept already: none is overwritten
     * @throws LocalSeal.Unavailable      when this computer's key cannot be had now: nothing is written
     */
    public Path keep(KeyMaker.Pair pair, String name) throws IOException, GeneralSecurityException {
        if (!KeyMaker.validName(name)) {
            throw new IllegalArgumentException("A key name is letters, digits, dots, dashes and underscores");
        }
        if (!seal.seals()) {
            throw new IOException("This computer cannot seal a file, so Kubo does not keep keys on it");
        }
        Path file = root.resolve(name);
        if (Files.exists(file)) {
            throw new FileAlreadyExistsException(file.toString());
        }
        Files.createDirectories(root);
        OwnerOnly.directory(root);
        String text = KeyMaker.privateText(pair, KeyMaker.Format.OPENSSH, null);
        byte[] bytes = text.getBytes(StandardCharsets.US_ASCII);
        try {
            seal.write(file, bytes);
        } finally {
            Arrays.fill(bytes, (byte) 0);
        }
        return file;
    }

    /**
     * Opens a kept key in memory. The caller wipes the characters once read.
     *
     * @throws IOException when it is not there or does not open on this computer
     */
    public char[] open(Path file) throws IOException {
        byte[] bytes = seal.read(file);
        if (bytes == null) {
            throw new IOException("Kubo keeps no key at " + file);
        }
        try {
            CharBuffer decoded = StandardCharsets.US_ASCII.decode(ByteBuffer.wrap(bytes));
            char[] chars = Arrays.copyOf(decoded.array(), decoded.limit());
            Arrays.fill(decoded.array(), '\0');
            return chars;
        } finally {
            Arrays.fill(bytes, (byte) 0);
        }
    }

    /** Deletes a kept key for good. */
    public void delete(Path file) throws IOException {
        if (!file.toAbsolutePath().normalize().startsWith(root.toAbsolutePath().normalize())) {
            throw new IllegalArgumentException("Not one of Kubo's keys: " + file);
        }
        Files.deleteIfExists(file);
    }
}
