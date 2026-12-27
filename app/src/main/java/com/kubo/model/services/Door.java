package com.kubo.model.services;

/**
 * A port a service answers on.
 *
 * @param udp  true for one that is not TCP
 * @param near true when only the server itself gets to it
 */
public record Door(int port, boolean udp, boolean near) {
}
