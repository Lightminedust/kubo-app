package com.kubo.links;

import java.time.Instant;
import java.util.List;

/**
 * An account Kubo made on this server for another one: the way in it gives, and to whom.
 *
 * @param from     the server it was made for, as its description says
 * @param running  how many processes it runs right now: above zero, the other server is in
 * @param closed   true when its rights could not be read (they need root); access and paths are then unknown
 * @param address  the address its key is limited to
 */
public record Peer(String account, String from, int running, boolean closed, Access access, List<String> paths,
                   String address, String fingerprint, Instant made) {

    public Peer {
        paths = List.copyOf(paths);
    }

    public boolean in() {
        return running > 0;
    }
}
