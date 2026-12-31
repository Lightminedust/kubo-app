package com.kubo.here.system;

import java.util.List;

/**
 * A network card.
 *
 * @param says      what its maker calls it
 * @param addresses each with how much of it names its network, such as {@code 192.168.1.20/24}
 * @param speed     in bits a second, or 0
 */
public record Card(int index, String name, String says, String kind, boolean up, String mac, int mtu, long speed, long in, long packetsIn,
                   long badIn, long lostIn, long out, long packetsOut, long badOut, long lostOut, List<String> addresses, List<String> gates,
                   List<String> dns, String domain) {

    public boolean loopback() {
        return kind.equals("Loopback");
    }
}
