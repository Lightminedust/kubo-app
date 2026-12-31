package com.kubo.here;

import com.kubo.here.sh.Disk;
import com.kubo.here.sh.Tool;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/** What a system that is no Linux answers when it is asked what one asks a Linux: who is there, what runs, how it is doing. */
public interface Local extends AutoCloseable {

    /** A command that only this system answers, or null when the usual ones do. */
    Tool tool(String name);

    /** The files a Linux says things in, such as {@code /proc} and {@code /etc}. */
    Disk.Extra files();

    /** What a script knows from its start. */
    Map<String, String> environment();

    /**
     * Starts a program that may do everything, once this system has asked its owner.
     *
     * @param command  its last word is a secret, which may be {@linkplain Twin#GIVEN given aside}
     * @param password what the owner typed, or null where the system asks by itself
     * @throws IOException saying why, {@link Twin#REFUSED} when the owner said no
     */
    void rise(List<String> command, char[] password) throws IOException, InterruptedException;

    @Override
    void close();
}
