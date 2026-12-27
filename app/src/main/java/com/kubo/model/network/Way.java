package com.kubo.model.network;

/**
 * A name a reverse proxy answers to, and where it sends it.
 *
 * @param host      the name, such as films.example.com
 * @param by        the proxy as people call it: traefik, caddy, nginx proxy manager, nginx
 * @param through   the container the proxy runs in, empty when it runs on the server itself
 * @param container the container it leads to, empty when it leads somewhere Kubo does not know
 * @param target    where the proxy says it goes, as written: portal:80, 192.168.1.30:8123
 * @param port      the port it goes to, 0 when the proxy finds it by itself
 * @param secure    true when it answers over https
 * @param door      the port of the server a visitor comes in by, 0 when it is the usual one
 */
public record Way(String host, String by, String through, String container, String target, int port, boolean secure,
                  int door) {

    public Way {
        host = host == null ? "" : host;
        by = by == null ? "" : by;
        through = through == null ? "" : through;
        container = container == null ? "" : container;
        target = target == null ? "" : target;
    }

    /** True for a whole name; "*.example.com" and "films.*" are not places a browser can go. */
    public boolean opens() {
        return !host.contains("*") && host.contains(".");
    }

    public String url() {
        return (secure ? "https://" : "http://") + host + (door > 0 ? ":" + door : "");
    }
}
