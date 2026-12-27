package com.kubo.docker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.docker.Jobs.End;
import com.kubo.docker.Jobs.Step;
import com.kubo.docker.Jobs.Told;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class JobsTest {

    private static Jobs.Change change(List<Jobs.Text> files, List<Jobs.Copy> copies, boolean back) {
        return new Jobs.Change(new Jobs.ByHand("ab12", "kuma", "{\"Image\":\"kuma:2\"}", List.of()), "kuma:1", "sha256:aa", "kuma:2", files, copies,
                List.of(),
                Jobs.labels("kuma", "2"), back, true, false);
    }

    @Test
    void eachLineIsWhatItSays() {
        assertEquals(new Told(Step.FETCH, null, "shop/api:1.5", "", -1, ""), Jobs.told("@@step fetch shop/api:1.5"));
        assertEquals(new Told(null, End.BACK, "hold", "", -1, ""), Jobs.told("@@end back hold"));
        assertEquals(4, Jobs.told("@@away 4").away());
        assertEquals("/tmp/kubo.AbCd1234", Jobs.told("@@at /tmp/kubo.AbCd1234").at());
        assertEquals(new Told(null, null, "", "Container shop-api-1  Started", -1, ""), Jobs.told(" Container shop-api-1  Started "));
        for (String none : List.of("", "  ", "@@step dance", "@@away soon", "@@new thing")) {
            assertNull(Jobs.told(none), none);
        }
    }

    /** What the container said is why; what Docker prints next while it puts things back is not. */
    @Test
    void theContainersOwnWordsAreToldApart() {
        Told said = Jobs.told("@@said Error: cannot find module 'pg'");
        assertEquals("Error: cannot find module 'pg'", said.words());
        assertEquals(Jobs.SAID, said.about());
        assertEquals("", Jobs.told("Container shop-api-1  Started").about());
    }

    /** A folder is emptied when a copy is put back in it. */
    @Test
    void theFoldersOfTheServerAreNobodysOwn() {
        for (String own : List.of("/srv/shop", "/opt/kuma/data", "/home/nell/data", "/var/lib/shop", "/data/db")) {
            assertTrue(Jobs.own(own), own);
        }
        for (String not : List.of("/", "/srv", "/etc/nginx", "/home/nell", "/usr/share/x", "/var/lib", "/var/lib/docker/volumes", "/srv/../etc",
                "/srv/a/..",
                "srv/shop", "/run/docker.sock", "/proc/1")) {
            assertFalse(Jobs.own(not), not);
        }
    }

    @Test
    void onlyAJobOfKubosIsTakenUpAgain() {
        assertTrue(Jobs.again("/tmp/kubo.AbCd1234").startsWith("D=/tmp/kubo.AbCd1234; "));
        assertEquals("rm -rf /tmp/kubo.AbCd1234", Jobs.over("/tmp/kubo.AbCd1234"));
        // Whoever follows on a line that was cut speaks to nobody: the end has to stay there for the next one.
        assertFalse(Jobs.again("/tmp/kubo.AbCd1234").contains("rm "));
        for (String other : List.of("/tmp", "/tmp/kubo.x; rm -rf /", "/tmp/kubo.AbCd1234 /", "")) {
            assertThrows(IllegalArgumentException.class, () -> Jobs.again(other), other);
            assertThrows(IllegalArgumentException.class, () -> Jobs.over(other), other);
        }
    }

    @Test
    void namesSayWhatTheyAreFrom() {
        assertEquals("shop_pg-data-before-16.4", Jobs.copyName("shop_pg-data", "16.4"));
        assertEquals("srv-shop-data-before-2-rc-1", Jobs.copyName("/srv/shop/data", "2/rc 1"));
        assertEquals(Map.of("kubo.of", "shop-db-1", "kubo.before", "16.4"), Jobs.labels("shop-db-1", "16.4"));
        assertEquals(Map.of("kubo.of", "shop-db-1"), Jobs.labels("shop-db-1", ""));
        assertEquals("docker pull kuma:2 && docker stop kuma && docker create --name kuma kuma:2 && docker start kuma",
                Jobs.plain(change(List.of(), List.of(), true)));
    }

    /** Everything is looked at before anything stops, and the copy is there before the next one is made. */
    @Test
    void theOrderIsTheOneThatLosesNothing() {
        String script = Jobs.change(change(List.of(new Jobs.Text("/srv/kuma/compose.yml", "services: {}\n")), List.of(new Jobs.Copy("kuma-data",
                "kuma-data-before-2")), true));
        int fetch = script.indexOf("docker pull");
        int fits = script.indexOf("fits kuma-data ") < 0 ? script.indexOf("fits 'kuma-data' ") : script.indexOf("fits kuma-data ");
        int check = script.indexOf("say step check");
        int stop = script.indexOf("say step stop");
        int copy = script.indexOf("say step copy");
        int make = script.indexOf("say step make\nWHY=make; make || undo \"$WHY\"");
        assertTrue(0 < fetch && fetch < fits && fits < check && check < stop && stop < copy && copy < make,
                fetch + " " + fits + " " + check + " " + stop + " "
                + copy + " " + make);
        assertTrue(script.indexOf("words \"$BAD\"\nundo \"hold$(who \"$BAD\")\"") > make);
        assertTrue(Jobs.change(change(List.of(), List.of(), false)).contains("words \"$BAD\"\nfinish left \"hold$(who \"$BAD\")\""));
    }

    @Test
    void aPlaceThatIsNotSomebodysOwnIsNeverCopiedOver() {
        for (String from : List.of("/etc", "/", "a b", "$(reboot)", "../x")) {
            assertThrows(IllegalArgumentException.class, () -> Jobs.change(change(List.of(), List.of(new Jobs.Copy(from, "copy")), true)), from);
            assertThrows(IllegalArgumentException.class, () -> Jobs.put("copy", from, List.of(), "", false, Map.of(), "base:1"), from);
        }
        assertThrows(IllegalArgumentException.class, () -> Jobs.save("data", "/srv/copies/x.zip", List.of(), Map.of(), "base:1"));
        assertThrows(IllegalArgumentException.class, () -> Jobs.save("data", "a b", List.of(), Map.of(), "base:1"));
    }
}
