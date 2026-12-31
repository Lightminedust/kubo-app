package com.kubo.here.tool;

import com.kubo.here.sh.Disk;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** A file changed at once: whoever reads it finds the old one or the new one, never half of it. */
final class Swap {

    private Swap() {
    }

    static void write(Disk disk, String path, byte[] held) throws IOException {
        Path file = disk.must(path);
        if (Files.isSymbolicLink(file)) {
            file = file.toRealPath();
        }
        Path beside = Files.createTempFile(file.getParent(), ".kubo-", ".new");
        try {
            Files.write(beside, held);
            if (Files.exists(file) && Files.getFileStore(file).supportsFileAttributeView("posix")) {
                Files.setPosixFilePermissions(beside, Files.getPosixFilePermissions(file));
            }
            move(beside, file);
        } finally {
            Files.deleteIfExists(beside);
        }
    }

    static void move(Path from, Path to) throws IOException {
        try {
            Files.move(from, to, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException other) {
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
