package com.kubo.ui.apps;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.kubo.model.apps.AppProcess;
import com.kubo.model.apps.Manager;
import com.kubo.ui.MapSigns;
import com.kubo.ui.apps.CoresMap.Crew;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.IntStream;

/** Which processes an application would have with another number of them. */
class CoresMapTest {

    private static Crew crew(int wanted, int... numbers) {
        return new Crew("web", IntStream.of(numbers).mapToObj(number -> new AppProcess(Manager.PM2, "web", number, 0, "online",
                100 + number, 0, 0, null, 0, "cluster", "", "", "", "", "", 0, "")).toList(), wanted, 3000, MapSigns.CYAN, 0, false);
    }

    @Test
    void theOldestAreTakenAwayFirst() {
        Crew fewer = crew(2, 9, 3, 7, 4);
        assertEquals(List.of(3, 4, 7, 9), fewer.present().stream().map(AppProcess::number).toList());
        assertEquals(2, fewer.leaving());
        assertEquals(4, fewer.drawn(), "those that go are still shown");
    }

    @Test
    void theNewOnesComeAfterThoseThatAreThere() {
        Crew more = crew(6, 0, 1, 2, 3);
        assertEquals(0, more.leaving());
        assertEquals(6, more.drawn());
    }
}
