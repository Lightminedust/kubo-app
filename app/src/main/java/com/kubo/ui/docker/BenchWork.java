package com.kubo.ui.docker;

import com.kubo.docker.Draft;
import java.util.List;
import java.util.function.Consumer;

/** What the settings of the workshop ask of it. */
interface BenchWork extends BenchHands {

    Board board();

    /**
     * Changes the files, which nobody else sees yet.
     *
     * @param key what is changed: the same one again takes the place of the change before, as while something is typed
     * @return false when it could not be, which is said
     */
    boolean change(String key, Draft.Act act);

    /** What is typed next is another change. */
    void rest();

    /** The versions of an image there are, the newest first. */
    void tags(String image, Consumer<List<String>> got, Consumer<String> missed);

    /** Opens the settings of Docker itself, null where they cannot be. */
    Runnable engine();

    /** The first port of the server nobody has, from there on. */
    default int free(int from) {
        List<Integer> taken = board().taken();
        int port = Math.max(1, from);
        while (taken.contains(port) && port < 65_535) {
            port++;
        }
        return port;
    }
}
