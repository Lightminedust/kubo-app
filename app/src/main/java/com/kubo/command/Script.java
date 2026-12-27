package com.kubo.command;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

/** A shell script too long to be written in Java, kept in a file of its own beside the class that sends it. */
public final class Script {

    private Script() {
    }

    /** The script of that name in the package of {@code beside}. */
    public static String of(Class<?> beside, String name) {
        try (InputStream in = beside.getResourceAsStream(name)) {
            if (in == null) {
                throw new IllegalStateException(name + " is missing from Kubo");
            }
            // One that was written on Windows must still run on the server: no carriage return reaches it.
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r", "");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
