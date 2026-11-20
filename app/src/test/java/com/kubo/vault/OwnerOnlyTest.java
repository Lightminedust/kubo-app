package com.kubo.vault;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryFlag;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OwnerOnlyTest {

    @TempDir
    Path temp;

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void onWindowsTheAccessListNamesThisAccountAloneAndKuboStillReadsIt() throws IOException {
        Path file = Files.writeString(temp.resolve("sessions.json"), "kept");
        Path folder = Files.createDirectory(temp.resolve("vault"));

        OwnerOnly.file(file);
        OwnerOnly.directory(folder);

        List<AclEntry> onFile = Files.getFileAttributeView(file, AclFileAttributeView.class).getAcl();
        assertEquals(1, onFile.size(), onFile.toString());
        assertEquals(System.getProperty("user.name").toLowerCase(),
                onFile.getFirst().principal().getName().replaceAll(".*\\\\", "").toLowerCase());
        assertEquals("kept", Files.readString(file), "the account itself still reads it");
        List<AclEntry> onFolder = Files.getFileAttributeView(folder, AclFileAttributeView.class).getAcl();
        assertEquals(1, onFolder.size(), onFolder.toString());
        assertTrue(onFolder.getFirst().flags().contains(AclEntryFlag.FILE_INHERIT), "what is made inside follows");
        Files.writeString(folder.resolve("a.klog"), "x");
        assertEquals("x", Files.readString(folder.resolve("a.klog")));
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void elsewhereFilesAre0600AndFolders0700() throws IOException {
        Path file = Files.writeString(temp.resolve("sessions.json"), "kept");
        Path folder = Files.createDirectory(temp.resolve("vault"));

        OwnerOnly.file(file);
        OwnerOnly.directory(folder);

        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(file)));
        assertEquals("rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(folder)));
    }

    @Test
    void aFileThatIsNotThereIsLeftAlone() {
        OwnerOnly.file(temp.resolve("missing"));
        OwnerOnly.directory(temp.resolve("missing-folder"));
    }
}
