package com.kubo.here.sh;

import java.nio.charset.StandardCharsets;

/** Text as the tools see it: bytes, one to a character, so that nothing is lost whatever a file is written in. */
public final class Bytes {

    private Bytes() {
    }

    public static String of(byte[] raw) {
        return new String(raw, StandardCharsets.ISO_8859_1);
    }

    public static byte[] raw(String text) {
        return text.getBytes(StandardCharsets.ISO_8859_1);
    }

    /** Words of this program, as the tools see them. */
    public static String in(String words) {
        return plain(words) ? words : of(words.getBytes(StandardCharsets.UTF_8));
    }

    /** What the tools say, as words of this program. */
    public static String out(String text) {
        return plain(text) ? text : new String(raw(text), StandardCharsets.UTF_8);
    }

    private static boolean plain(String text) {
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) > 0x7e) {
                return false;
            }
        }
        return true;
    }
}
