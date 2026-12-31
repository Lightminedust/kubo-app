package com.kubo.wiring;

import com.kubo.model.network.Firewall;
import com.kubo.model.wiring.Door;
import com.kubo.model.wiring.Node;
import com.kubo.model.wiring.Site;
import com.kubo.model.wiring.Wiring;
import com.kubo.network.FirewallCommands;
import com.kubo.ui.wiring.WiringSample;
import com.kubo.wiring.Paths.Path;
import org.junit.jupiter.api.function.Executable;

import static org.junit.jupiter.api.Assertions.assertThrows;

/** Small words for what the tests of the editor ask all the time. */
final class Drawn {

    private Drawn() {
    }

    static Wiring shop() {
        return WiringSample.shop();
    }

    static Wiring read(String text) {
        return WiringSample.read(text, "ufw");
    }

    /** The same behind a firewall that says these rules, as "ufw status numbered" prints them. */
    static Wiring behind(Wiring all, String rules) {
        Firewall wall = FirewallCommands.parseUfw("Default: deny (incoming), allow (outgoing), disabled (routed)\nStatus: active\n\n"
                + "     To                         Action      From\n     --                         ------      ----\n" + rules);
        Site site = all.site();
        return new Wiring(all.nets(), all.nodes(), all.calls(), new Site(wall, site.from(), site.ssh(), site.addresses(), site.taken(),
                site.ports(), site.docker(), site.relays(), site.guarded()));
    }

    static Door door(Wiring all, String node, int port) {
        return all.node(node).door(port, "tcp");
    }

    static Path path(Wiring all, String from, String to, int port) {
        Node its = all.node(to);
        return Paths.between(all, all.node(from), its, port == 0 ? null : its.door(port, "tcp"));
    }

    /** What the one that calls has to be told, empty when it does not get there. */
    static String way(Wiring all, String from, String to, int port) {
        return path(all, from, to, port).where();
    }

    static Refusal.Why refused(Executable gesture) {
        return assertThrows(Refusal.class, gesture).why();
    }
}
