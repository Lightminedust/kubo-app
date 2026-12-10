package com.kubo.links;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * A link made from an account of this server to another server: the folder that holds it, where it goes, as whom,
 * with which rights.
 *
 * @param dir       the link's folder on this server, ~/.kubo/links/name
 * @param owner     the account of this server the link belongs to
 * @param host      the other server, as this server reaches it
 * @param account   the account Kubo made for this link on the other server
 * @param access    what that account may do, null when the description names something unknown
 * @param paths     the folders it may write in, for {@link Access#WRITE}
 * @param seen      this server's address as the other server sees it, which the key is limited to
 * @param keyMode   the mode of the private key file, such as 600
 * @param fingerprint the key's fingerprint, SHA256:…
 * @param hostKeys  the other server's host keys, as known_hosts lines
 * @param named     true when the owner's ~/.ssh/config includes the links, so {@code ssh name} works there
 */
public record Link(String name, String dir, String owner, String host, int port, String account, Access access,
                   List<String> paths, Instant made, String seen, String keyMode, String fingerprint,
                   List<String> hostKeys, boolean named) {

    public Link {
        Objects.requireNonNull(name, "name");
        paths = List.copyOf(paths);
        hostKeys = List.copyOf(hostKeys);
    }

    /** host or host:port, as typed. */
    public String address() {
        return port == 22 ? host : host + ":" + port;
    }

    /** True when the private key can be read by an account other than its owner. */
    public boolean keyShared() {
        return keyMode.length() >= 2 && !keyMode.endsWith("00");
    }
}
