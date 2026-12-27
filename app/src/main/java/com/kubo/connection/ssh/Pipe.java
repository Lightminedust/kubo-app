package com.kubo.connection.ssh;

import java.io.Closeable;
import java.io.InputStream;
import java.io.OutputStream;

/** Two streams to a program that answers: a port the server reaches, a command it runs, or a port this computer reaches itself. */
public interface Pipe extends Closeable {

    InputStream in();

    /** What is written goes out when it is flushed. */
    OutputStream out();

    boolean open();

    /** Ends it from here, whoever is reading or writing on it. Never waits and never throws. */
    @Override
    void close();
}
