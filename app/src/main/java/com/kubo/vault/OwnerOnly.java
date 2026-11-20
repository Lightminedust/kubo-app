package com.kubo.vault;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryFlag;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.EnumSet;
import java.util.List;

/**
 * Kubo's sensitive files readable by their owner alone: 0600, and 0700 for a folder, where the system has those;
 * on Windows, an access list that names this account and nobody else.
 *
 * <p>A seal is what keeps a file closed to somebody holding the disk. This is what keeps it closed to the other
 * accounts of the same computer, which can otherwise often read a home folder: a sandbox's group, a shared account.
 * Neither stops an administrator, who can take any file; nothing on a computer does.
 *
 * <p>Applied to single files and to the folders that hold only sealed sessions, never to Kubo's whole folder: on
 * Windows the installer of an update reads its package from there, as the system.
 */
public final class OwnerOnly {

    private OwnerOnly() {
    }

    /** Readable and writable by this account alone. Quietly left as it is where the system cannot say so. */
    public static void file(Path file) {
        restrict(file, false);
    }

    /** Usable by this account alone, and so is everything made inside it from now on. */
    public static void directory(Path directory) {
        restrict(directory, true);
    }

    private static void restrict(Path path, boolean directory) {
        if (!Files.exists(path)) {
            return;
        }
        try {
            PosixFileAttributeView posix = Files.getFileAttributeView(path, PosixFileAttributeView.class);
            if (posix != null) {
                posix.setPermissions(PosixFilePermissions.fromString(directory ? "rwx------" : "rw-------"));
                return;
            }
            AclFileAttributeView acl = Files.getFileAttributeView(path, AclFileAttributeView.class);
            if (acl == null) {
                return;
            }
            UserPrincipal me = FileSystems.getDefault().getUserPrincipalLookupService()
                    .lookupPrincipalByName(System.getProperty("user.name"));
            AclEntry entry = AclEntry.newBuilder()
                    .setType(AclEntryType.ALLOW)
                    .setPrincipal(me)
                    .setPermissions(EnumSet.allOf(AclEntryPermission.class))
                    .setFlags(directory ? EnumSet.of(AclEntryFlag.FILE_INHERIT, AclEntryFlag.DIRECTORY_INHERIT)
                            : EnumSet.noneOf(AclEntryFlag.class))
                    .build();
            List<AclEntry> before = acl.getAcl();
            acl.setAcl(List.of(entry));
            if (!stillMine(path, directory)) {
                // The name found another account than the one running Kubo (a domain one, say): put it back. The
                // owner of a file may always change who reads it, so this works even after shutting itself out.
                acl.setAcl(before);
            }
        } catch (IOException | UnsupportedOperationException | SecurityException left) {
            // Left with what its folder gives it: the seal still holds, only the other accounts are not shut out.
        }
    }

    /** Whether Kubo can still read what it just restricted. */
    private static boolean stillMine(Path path, boolean directory) {
        try {
            if (directory) {
                try (var listing = Files.list(path)) {
                    listing.findFirst();
                }
            } else {
                try (var channel = Files.newByteChannel(path)) {
                    channel.size();
                }
            }
            return true;
        } catch (IOException | SecurityException shutOut) {
            return false;
        }
    }
}
