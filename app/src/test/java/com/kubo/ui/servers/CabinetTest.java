package com.kubo.ui.servers;

import com.kubo.ui.servers.Cabinet.Beside;
import com.kubo.ui.servers.Cabinet.Door;
import com.kubo.ui.servers.Cabinet.Gap;
import com.kubo.ui.servers.Cabinet.Pipe;
import com.kubo.ui.servers.Cabinet.Words;
import javafx.scene.paint.Color;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CabinetTest {

    private static final long GB = 1024L * 1024 * 1024;

    private static Door door(String end, int port) {
        return new Door(end, port, Color.WHITE, "deploy", false, "", "", Color.WHITE, "", new ServersMap.Machine("web"));
    }

    @Test
    void aSystemIsCalledByItsNameAndItsVersion() {
        assertEquals("Ubuntu 24.04", Cabinet.system("Ubuntu 24.04.1 LTS"));
        assertEquals("Debian 12", Cabinet.system("Debian GNU/Linux 12 (bookworm)"));
        assertEquals("Raspbian 12", Cabinet.system("Raspbian GNU/Linux 12 (bookworm)"));
        assertEquals("Alpine 3.20", Cabinet.system("Alpine Linux v3.20"));
        assertEquals("Red Hat 9.4", Cabinet.system("Red Hat Enterprise Linux 9.4 (Plow)"));
        assertEquals("Fedora 41", Cabinet.system("Fedora Linux 41 (Server Edition)"));
        assertEquals("Arch", Cabinet.system("Arch Linux"));
        assertEquals("openSUSE Leap 15.6", Cabinet.system("openSUSE Leap 15.6"));
        assertEquals("", Cabinet.system(""));
    }

    @Test
    void whatIsSoldAsEightIsSaidEight() {
        assertEquals("8 GB", Cabinet.round((long) (7.6 * GB)));
        assertEquals("16 GB", Cabinet.round((long) (15.5 * GB)));
        assertEquals("4 GB", Cabinet.round((long) (3.82 * GB)));
        assertEquals("1 GB", Cabinet.round((long) (0.95 * GB)));
        assertEquals("460 GB", Cabinet.round(460 * GB));
    }

    @Test
    void aServerAnswersInMilliseconds() {
        assertEquals("", Cabinet.answers(-1));
        assertEquals("<1 ms", Cabinet.answers(0.4));
        assertEquals("18 ms", Cabinet.answers(18.4));
        assertEquals("12 s", Cabinet.answers(12_100));
    }

    @Test
    void whatIsPluggedIsLevelWithItsLine() {
        Beside level = new Beside(door("tcp:5432@db", 5432), new Words("db", Color.WHITE));
        Pipe pipe = new Pipe("if:wg0", "wg0", "", Color.WHITE, new ServersMap.Machine("web"));
        Cabinet cabinet = new Cabinet(List.of(door(FleetPlan.SSH, 22), new Gap(8), level, pipe), false, 0, 200, false);

        assertEquals(Set.of(FleetPlan.SSH, "tcp:5432@db", "if:wg0"), cabinet.ends().keySet());
        assertEquals(3, cabinet.rows().size(), "room left free is not a line");
        assertEquals(cabinet.rows().get(1).y(), cabinet.ends().get("tcp:5432@db"));
        double before = 0;
        for (Cabinet.Placed row : cabinet.rows()) {
            assertTrue(row.y() - row.row().tall() / 2 >= before, "none stands on another");
            before = row.y() + row.row().tall() / 2;
        }
        assertTrue(before < cabinet.tall());
    }
}
