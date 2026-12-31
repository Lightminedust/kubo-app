package com.kubo.wiring;

import static com.kubo.wiring.Drawn.behind;
import static com.kubo.wiring.Drawn.door;
import static com.kubo.wiring.Drawn.shop;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.kubo.model.wiring.Door.Who;
import com.kubo.model.wiring.Wiring;
import java.util.List;
import org.junit.jupiter.api.Test;

/** What the firewall is told, rule by rule. */
class WallWorkTest {

    private static final String RULES = """
            [ 1] 22/tcp                     ALLOW IN    Anywhere
            [ 2] 8443/tcp                   ALLOW IN    Anywhere
            [ 3] 5433/tcp                   ALLOW IN    203.0.113.7
            [ 4] 22/tcp (v6)                ALLOW IN    Anywhere (v6)
            [ 5] 8443/tcp (v6)              ALLOW IN    Anywhere (v6)
            """;

    private static List<String> orders(Draft draft) {
        return WallWork.orders(draft.was(), draft.now(), Shift.between(draft.was(), draft.now()));
    }

    private static Draft draft(String rules) {
        return new Draft(behind(shop(), rules));
    }

    private static void open(Draft draft, String node, int port, Who who, String... from) throws Refusal {
        draft.open(node, door(draft.now(), node, port), who, List.of(from), 0);
    }

    @Test
    void theRulesThatGoAreTakenOutTheLastFirst() throws Refusal {
        Draft draft = draft(RULES);
        open(draft, "nginx", 8443, Who.SOME, "10.8.0.0/24");
        assertEquals(List.of("ufw --force delete 5", "ufw --force delete 2",
                "ufw prepend allow proto tcp from 10.8.0.0/24 to any port 8443"), orders(draft));
    }

    @Test
    void anAddressIsAddedOrTakenOutAlone() throws Refusal {
        Draft draft = draft(RULES);
        open(draft, "postgres", 5433, Who.SOME, "203.0.113.7", "203.0.113.8");
        assertEquals(List.of("ufw prepend allow proto tcp from 203.0.113.8 to any port 5433"), orders(draft));
        open(draft, "postgres", 5433, Who.SOME, "203.0.113.8");
        assertEquals(List.of("ufw --force delete 3", "ufw prepend allow proto tcp from 203.0.113.8 to any port 5433"), orders(draft));
    }

    @Test
    void oneThatIsLetInWithOthersIsRefusedBeforeThem() throws Refusal {
        Draft draft = draft("""
                [ 1] 22/tcp                     ALLOW IN    Anywhere
                [ 2] 8000:9000/tcp              ALLOW IN    Anywhere
                """);
        open(draft, "nginx", 8443, Who.SHUT);
        assertEquals(List.of("ufw prepend deny 8443/tcp"), orders(draft), "the others of this rule stay open");
    }

    @Test
    void whatKeptEverybodyOutGoesWhenItIsOpened() throws Refusal {
        Draft draft = draft("""
                [ 1] 22/tcp                     ALLOW IN    Anywhere
                [ 2] 9091/tcp                   DENY IN     Anywhere
                """);
        open(draft, "cockpit", 9091, Who.WORLD);
        assertEquals(List.of("ufw --force delete 2", "ufw prepend allow 9091/tcp"), orders(draft));
    }

    @Test
    void aNetworkIsLetInByItsAddresses() throws Refusal {
        Draft draft = draft(RULES);
        draft.let("cockpit", door(draft.now(), "cockpit", 9091), "shop_front", true);
        assertEquals(List.of("ufw prepend allow proto tcp from 172.20.0.0/16 to any port 9091 comment 'kubo shop_front'"), orders(draft));
    }

    @Test
    void andClosedByTheSameRule() throws Refusal {
        Wiring all = behind(shop(), RULES + "[ 6] 9091/tcp                   ALLOW IN    172.20.0.0/16              # kubo shop_front\n");
        Wiring let = all.node("cockpit", one -> one.with(one.doors().get(0), one.doors().get(0).nets(List.of("shop_front"))));
        Draft draft = new Draft(let);
        draft.let("cockpit", door(let, "cockpit", 9091), "shop_front", false);
        assertEquals(List.of("ufw --force delete 6"), orders(draft));
    }

    @Test
    void oneNetworkIsRefusedWhenAWiderRuleLetsItIn() throws Refusal {
        Wiring all = behind(shop(), RULES + "[ 6] 9091/tcp                   ALLOW IN    172.16.0.0/12\n");
        Wiring let = all.node("cockpit", one -> one.with(one.doors().get(0), one.doors().get(0).nets(List.of("shop_front", "shop_back"))));
        Draft draft = new Draft(let);
        draft.let("cockpit", door(let, "cockpit", 9091), "shop_front", false);
        assertEquals(List.of("ufw prepend deny proto tcp from 172.20.0.0/16 to any port 9091"), orders(draft));
    }

    @Test
    void whenAllIsLetInAPortIsRefusedByName() throws Refusal {
        Wiring all = shop();
        com.kubo.model.network.Firewall wide = com.kubo.network.FirewallCommands.parseUfw("""
                Default: allow (incoming), allow (outgoing), disabled (routed)
                Status: active
                """);
        com.kubo.model.wiring.Site its = all.site();
        Draft draft = new Draft(new Wiring(all.nets(), all.nodes(), all.calls(), new com.kubo.model.wiring.Site(wide, its.from(), its.ssh(),
                its.addresses(), its.taken(), its.ports(), true, true, false)));
        open(draft, "nginx", 8443, Who.SHUT);
        assertEquals(List.of("ufw prepend deny 8443/tcp"), orders(draft));
    }

    @Test
    void whatIsDoneToContainersTellsItNothing() throws Refusal {
        Draft draft = draft(RULES);
        draft.gather("private", true, List.of("web", "db"));
        open(draft, "prometheus", 9090, Who.WORLD);
        assertEquals(List.of(), orders(draft));
    }
}
