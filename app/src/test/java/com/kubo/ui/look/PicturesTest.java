package com.kubo.ui.look;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The user's own picture, before anything is drawn. */
class PicturesTest {

    @TempDir
    Path folder;

    private static byte[] photo() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(40, 20, BufferedImage.TYPE_INT_RGB), "jpg", out);
        return out.toByteArray();
    }

    /** The same photograph with what a phone writes of how it was held. */
    private static byte[] held(int way, boolean little) throws IOException {
        byte[] plain = photo();
        byte[] tag = little ? new byte[]{'I', 'I', 42, 0, 8, 0, 0, 0, 2, 0, 0x0f, 1, 2, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0x12, 1, 3, 0, 1, 0, 0, 0, (byte) way, 0, 0, 0}
                : new byte[]{'M', 'M', 0, 42, 0, 0, 0, 8, 0, 2, 1, 0x0f, 0, 2, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0x12, 0, 3, 0, 0, 0, 1, 0, (byte) way, 0, 0};
        int length = 2 + 6 + tag.length;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(plain, 0, 2);
        out.write(new byte[]{(byte) 0xff, (byte) 0xe1, (byte) (length >> 8), (byte) length, 'E', 'x', 'i', 'f', 0, 0});
        out.write(tag);
        out.write(plain, 2, plain.length - 2);
        return out.toByteArray();
    }

    @Test
    void howAPhoneWasHeldIsRead() throws IOException {
        assertEquals(1, Pictures.turned(photo()), "nothing is said of it");
        for (int way = 1; way <= 8; way++) {
            assertEquals(way, Pictures.turned(held(way, true)));
            assertEquals(way, Pictures.turned(held(way, false)));
        }
        assertEquals(1, Pictures.turned(held(9, true)), "a way that does not exist");
    }

    @Test
    void aFileCutShortSaysNothingAndBreaksNothing() throws IOException {
        byte[] whole = held(6, true);
        for (int length = 0; length < 60; length++) {
            byte[] cut = java.util.Arrays.copyOf(whole, length);
            int way = Pictures.turned(cut);
            assertTrue(way == 1 || way == 6, length + " bytes: " + way);
        }
        assertEquals(1, Pictures.turned("not a picture at all, only words".getBytes()));
    }

    @Test
    void whatIsNoPictureIsRefused() throws IOException {
        Path words = Files.writeString(folder.resolve("holidays.png"), "only words");
        assertThrows(IOException.class, () -> Pictures.read(words));
        assertThrows(IOException.class, () -> Pictures.read(folder.resolve("missing.png")));
    }

    @Test
    void theEndOfItsNameSaysWhetherItMoves() {
        assertEquals("jpeg", Pictures.end(Path.of("Holidays.2026.JPEG")));
        assertTrue(Pictures.moves(Path.of("rain.GIF")));
        assertFalse(Pictures.moves(Path.of("rain.gif.png")));
    }
}
