package com.kubo.here.tool;

import com.kubo.here.sh.Disk;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Which places are never taken away. Only the answer is asked for: nothing is removed here. */
class MovesTest {

    @TempDir
    Path folder;
    private final Disk disk = new Disk(Disk.Extra.NONE);

    @Test
    void keepsWhatHoldsTheRest() {
        Path home = Path.of(System.getProperty("user.home"));
        assertNotNull(Moves.kept(disk, "/"));
        assertNotNull(Moves.kept(disk, Disk.named(home.getRoot())));
        assertNotNull(Moves.kept(disk, Disk.named(home)));
        assertNotNull(Moves.kept(disk, Disk.named(home.getParent())));
    }

    @Test
    void letsGoOfWhatIsInside() throws IOException {
        assertNull(Moves.kept(disk, Disk.named(Files.createDirectory(folder.resolve("made")))));
        assertNull(Moves.kept(disk, Disk.named(folder.resolve("never-there"))));
    }
}
