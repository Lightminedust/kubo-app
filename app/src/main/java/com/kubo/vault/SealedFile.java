package com.kubo.vault;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * A file of sealed records, written one after the other, that only the vault which wrote it can open.
 *
 * <pre>
 * "KUBOSEAL" (8 bytes) · file id (16 random bytes) · record · record · …
 * record: length (4 bytes, big-endian) · nonce (12 random bytes) · AES-256-GCM ciphertext with its 16-byte tag
 * </pre>
 * Each file has its own key, derived from the vault and the file id. Each record is sealed with the file id and its
 * position as associated data, so a record moved, swapped or copied into another file does not open. A record cut
 * short when Kubo stopped is left out on reading; everything before it reads as it was written.
 */
public final class SealedFile {

    /** The vault could not open the file: another server's, or another system on this one. */
    public static final class NotThisKey extends IOException {
        NotThisKey(String message) {
            super(message);
        }
    }

    /**
     * What a file held.
     *
     * @param complete false when the file ended in a record cut short or one that did not open
     */
    public record Contents(List<byte[]> records, boolean complete) {
    }

    private static final byte[] MAGIC = "KUBOSEAL".getBytes(StandardCharsets.US_ASCII);
    private static final int ID_BYTES = 16;
    private static final int NONCE_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final int LARGEST_RECORD = 16 * 1024 * 1024;
    private static final String PURPOSE = "sealed file";
    private static final SecureRandom RANDOM = new SecureRandom();

    private SealedFile() {
    }

    /** Appends records to a new file. Each one is on disk, sealed, when {@link #append} returns. */
    public static final class Writer implements AutoCloseable {

        private final Vault vault;
        private final RandomAccessFile file;
        private final byte[] fileId;
        private long index;
        private boolean closed;

        private Writer(Vault vault, RandomAccessFile file, byte[] fileId) {
            this.vault = vault;
            this.file = file;
            this.fileId = fileId;
        }

        /** Creates the file, replacing anything at that path. */
        public static Writer create(Path path, Vault vault) throws IOException {
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(vault, "vault");
            byte[] id = new byte[ID_BYTES];
            RANDOM.nextBytes(id);
            if (path.getParent() != null) {
                Files.createDirectories(path.getParent());
            }
            RandomAccessFile file = new RandomAccessFile(path.toFile(), "rw");
            OwnerOnly.file(path);
            try {
                file.setLength(0);
                file.write(MAGIC);
                file.write(id);
            } catch (IOException e) {
                file.close();
                throw e;
            }
            return new Writer(vault, file, id);
        }

        /**
         * @throws IllegalStateException once the vault is closed: nothing is written without its key
         */
        public synchronized void append(byte[] plain) throws IOException {
            if (closed) {
                throw new IOException("Closed");
            }
            // The key is derived for each record rather than held: once the vault is closed, nothing more is sealed.
            byte[] sealed = seal(vault.key(PURPOSE, fileId), fileId, index, plain);
            ByteBuffer record = ByteBuffer.allocate(4 + sealed.length);
            record.putInt(sealed.length).put(sealed);
            file.write(record.array());
            index++;
        }

        @Override
        public synchronized void close() throws IOException {
            if (!closed) {
                closed = true;
                file.close();
            }
        }
    }

    /**
     * Reads every record of a file.
     *
     * @throws NotThisKey when the vault given is not the one that wrote it
     * @throws IOException when it is not a sealed file at all, or cannot be read
     */
    public static Contents read(Path path, Vault vault) throws IOException {
        return read(path, vault, Integer.MAX_VALUE);
    }

    /**
     * Reads the first {@code most} records only, such as the first one, which is enough to list a file.
     */
    public static Contents read(Path path, Vault vault, int most) throws IOException {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(vault, "vault");
        try (InputStream raw = Files.newInputStream(path);
             DataInputStream in = new DataInputStream(new BufferedInputStream(raw))) {
            byte[] magic = new byte[MAGIC.length];
            byte[] id = new byte[ID_BYTES];
            try {
                in.readFully(magic);
                in.readFully(id);
            } catch (EOFException tooShort) {
                throw new IOException("Not a sealed Kubo file: " + path.getFileName());
            }
            if (!Arrays.equals(magic, MAGIC)) {
                throw new IOException("Not a sealed Kubo file: " + path.getFileName());
            }
            SecretKeySpec key = vault.key(PURPOSE, id);
            List<byte[]> records = new ArrayList<>();
            long index = 0;
            while (records.size() < most) {
                int length;
                try {
                    length = in.readInt();
                } catch (EOFException end) {
                    return new Contents(records, true);
                }
                if (length < NONCE_BYTES + TAG_BITS / 8 || length > LARGEST_RECORD) {
                    return new Contents(records, false);
                }
                byte[] sealed = new byte[length];
                try {
                    in.readFully(sealed);
                } catch (EOFException cutShort) {
                    return new Contents(records, false);
                }
                try {
                    records.add(open(key, id, index, sealed));
                } catch (AEADBadTagException refused) {
                    if (index == 0) {
                        throw new NotThisKey("Sealed with another key: " + path.getFileName());
                    }
                    return new Contents(records, false);
                }
                index++;
            }
            return new Contents(records, true);
        }
    }

    static byte[] seal(SecretKeySpec key, byte[] fileId, long index, byte[] plain) {
        try {
            byte[] nonce = new byte[NONCE_BYTES];
            RANDOM.nextBytes(nonce);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, nonce));
            cipher.updateAAD(associated(fileId, index));
            byte[] body = cipher.doFinal(plain);
            byte[] sealed = new byte[NONCE_BYTES + body.length];
            System.arraycopy(nonce, 0, sealed, 0, NONCE_BYTES);
            System.arraycopy(body, 0, sealed, NONCE_BYTES, body.length);
            return sealed;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("AES-GCM is part of every Java runtime", e);
        }
    }

    static byte[] open(SecretKeySpec key, byte[] fileId, long index, byte[] sealed) throws AEADBadTagException {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, sealed, 0, NONCE_BYTES));
            cipher.updateAAD(associated(fileId, index));
            return cipher.doFinal(sealed, NONCE_BYTES, sealed.length - NONCE_BYTES);
        } catch (AEADBadTagException refused) {
            throw refused;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("AES-GCM is part of every Java runtime", e);
        }
    }

    private static byte[] associated(byte[] fileId, long index) {
        return ByteBuffer.allocate(ID_BYTES + Long.BYTES).put(fileId).putLong(index).array();
    }
}
