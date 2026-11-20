package com.kubo.vault;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VaultTest {

    static final String MACHINE = "8f1c3a5e9b2d4f60a7c8e1d2b3f4a5c6";

    @TempDir
    Path root;

    static Vault vault(String machineId, String account, Path root) {
        return Vault.derive((machineId + "\n").getBytes(StandardCharsets.US_ASCII), account, root).orElseThrow();
    }

    @Test
    void theSameServerAndAccountOpenTheSameVaultEveryTime() throws IOException {
        Vault first = vault(MACHINE, "xana", root);
        Vault again = vault(MACHINE, "xana", root);

        assertEquals(first.id(), again.id());
        assertEquals(root.resolve(first.id()), first.directory());
        Path file = first.directory().resolve("a.klog");
        try (SealedFile.Writer writer = SealedFile.Writer.create(file, first)) {
            writer.append("hello".getBytes(StandardCharsets.UTF_8));
        }
        assertArrayEquals("hello".getBytes(StandardCharsets.UTF_8), SealedFile.read(file, again).records().getFirst());
    }

    @Test
    void anotherAccountOrAnotherMachineIsAnotherVault() throws IOException {
        Vault xana = vault(MACHINE, "xana", root);
        Vault root2 = vault(MACHINE, "root", root);
        Vault elsewhere = vault("0123456789abcdef0123456789abcdef", "xana", root);

        assertNotEquals(xana.id(), root2.id());
        assertNotEquals(xana.id(), elsewhere.id());
        Path file = root.resolve("x.klog");
        try (SealedFile.Writer writer = SealedFile.Writer.create(file, xana)) {
            writer.append(new byte[]{1, 2, 3});
        }
        assertThrows(SealedFile.NotThisKey.class, () -> SealedFile.read(file, root2));
        assertThrows(SealedFile.NotThisKey.class, () -> SealedFile.read(file, elsewhere));
    }

    @Test
    void theKeyThatSignedInMakesAnotherVaultAndAlwaysTheSameOne() throws IOException {
        byte[] key = new byte[32];
        java.util.Arrays.fill(key, (byte) 7);
        byte[] otherKey = new byte[32];
        java.util.Arrays.fill(otherKey, (byte) 9);

        Vault machineOnly = vault(MACHINE, "xana", root);
        Vault keyed = Vault.derive((MACHINE + "\n").getBytes(StandardCharsets.US_ASCII), "xana", key, root)
                .orElseThrow();
        Vault keyedAgain = Vault.derive((MACHINE + "\n").getBytes(StandardCharsets.US_ASCII), "xana", key, root)
                .orElseThrow();
        Vault otherKeyed = Vault.derive((MACHINE + "\n").getBytes(StandardCharsets.US_ASCII), "xana", otherKey,
                root).orElseThrow();

        assertNotEquals(machineOnly.id(), keyed.id(), "the machine id alone does not open what the key sealed");
        assertEquals(keyed.id(), keyedAgain.id());
        assertNotEquals(keyed.id(), otherKeyed.id());
        Path file = root.resolve("k.klog");
        try (SealedFile.Writer writer = SealedFile.Writer.create(file, keyed)) {
            writer.append(new byte[]{1});
        }
        assertThrows(SealedFile.NotThisKey.class, () -> SealedFile.read(file, machineOnly));
        assertEquals(1, SealedFile.read(file, keyedAgain).records().size());
        assertEquals(7, key[0], "the key's part is the caller's to wipe, not the vault's");
    }

    @Test
    void withoutAKeyTheFormulaIsTheOneThatSealedTheFirstVaults() {
        // Fixed here so a change to it can never pass unnoticed: sessions already sealed would no longer open.
        assertEquals("68743f2f7b33d7d5bdd2ac9baec9ad07", vault(MACHINE, "xana", root).id());
        assertEquals(vault(MACHINE, "xana", root).id(),
                Vault.derive((MACHINE + "\n").getBytes(StandardCharsets.US_ASCII), "xana", null, root)
                        .orElseThrow().id());
    }

    @Test
    void onlyAMachineIdOpensAVault() {
        for (String text : List.of("", "\n", "uninitialized\n", MACHINE.substring(1), MACHINE + "0",
                "8f1c3a5e9b2d4f60a7c8e1d2b3f4a5cZ", "00000000000000000000000000000000",
                "8f1c3a5e 9b2d4f60a7c8e1d2b3f4a5c6")) {
            Optional<Vault> opened = Vault.derive(text.getBytes(StandardCharsets.US_ASCII), "xana", root);
            assertTrue(opened.isEmpty(), "opened with \"" + text + "\"");
        }
        assertTrue(Vault.derive(("  " + MACHINE.toUpperCase() + "\r\n").getBytes(StandardCharsets.US_ASCII), "xana",
                root).isPresent(), "spaces around it and capitals are still the same id");
    }

    @Test
    void whatWasReadFromTheServerIsWipedOnceUsed() {
        byte[] read = (MACHINE + "\n").getBytes(StandardCharsets.US_ASCII);

        Vault.derive(read, "xana", root);

        assertArrayEquals(new byte[read.length], read);
    }

    @Test
    void theFolderNameSaysNothingOfTheMachine() {
        Vault vault = vault(MACHINE, "xana", root);

        assertTrue(vault.id().matches("[0-9a-f]{32}"), vault.id());
        assertFalse(vault.id().contains(MACHINE.substring(0, 8)));
        assertFalse(vault.directory().toString().contains("xana"));
    }

    @Test
    void aClosedVaultSealsNothingAndOpensNothing() throws IOException {
        Vault vault = vault(MACHINE, "xana", root);
        Path file = root.resolve("s.klog");
        SealedFile.Writer writer = SealedFile.Writer.create(file, vault);
        writer.append(new byte[]{1});

        vault.close();

        assertFalse(vault.isOpen());
        assertThrows(IllegalStateException.class, () -> writer.append(new byte[]{2}));
        assertThrows(IllegalStateException.class, () -> SealedFile.read(file, vault));
        writer.close();
        // The same server reached again opens what was written before the key was wiped.
        assertEquals(1, SealedFile.read(file, vault(MACHINE, "xana", root)).records().size());
    }
}
