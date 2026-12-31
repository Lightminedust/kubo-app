package com.kubo.here.system;

/**
 * Where what leaves this computer goes by.
 *
 * @param to   the network it is about, {@code default} for all the rest
 * @param gate who it is handed to, or empty when that network is right there
 * @param card what the card is called
 * @param as   the address it leaves with
 */
public record Way(String to, String gate, String card, String as, int cost) {
}
