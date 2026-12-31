package com.kubo.here.system;

import java.io.IOException;
import java.util.List;

/** What a system that is no Linux tells of itself, whatever it is asked with. */
public interface Readings {

    List<Task> tasks() throws IOException, InterruptedException;

    List<Hole> holes() throws IOException, InterruptedException;

    List<Card> cards() throws IOException, InterruptedException;

    List<Way> ways() throws IOException, InterruptedException;

    /** When it was started, in milliseconds since 1970. */
    long boot() throws IOException, InterruptedException;

    /**
     * One thing it says of itself, or nothing: {@code kernel}, {@code name}, {@code version}, {@code release}, {@code cpu},
     * {@code mhz}, {@code id}, {@code maker}, {@code model}.
     */
    String machine(String key) throws IOException, InterruptedException;
}
