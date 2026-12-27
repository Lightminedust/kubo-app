package com.kubo.ui.services;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.i18n.Words;
import com.kubo.model.services.Fault;
import com.kubo.model.services.ServiceUnit;
import com.kubo.model.services.Trouble;
import com.kubo.services.ServiceHistory;
import com.kubo.services.ServiceReading.Look;
import com.kubo.ui.Flow.Strand;
import com.kubo.ui.network.AppRoad;
import com.kubo.ui.network.AppRoad.Gate;
import com.kubo.ui.network.AppRoad.Stop;
import com.kubo.ui.network.RoadPicture;
import com.kubo.ui.network.RoadPicture.Lane;
import com.kubo.ui.network.RoadPicture.Plan;
import com.kubo.ui.network.RoadPicture.Text;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

/** Where things are in the drawing of each service of every server there is a preview of, in both languages. */
class ServicePictureTest {

    /** The screen in its smallest window, on a laptop and on a large screen. */
    private static final double[] WIDTHS = {600, 640, 880, 1080};

    @AfterEach
    void english() {
        Words.use(Words.Language.ENGLISH);
    }

    private static void each(BiConsumer<ServiceUnit, ServicePicture> test) {
        for (ServicesSample.Server server : List.of(ServicesSample.shop(), ServicesSample.closed(), ServicesSample.small(),
                ServicesSample.large(), ServicesSample.starting(), ServicesSample.faults(), ServicesSample.shop().unread())) {
            for (ServiceUnit unit : server.report().units()) {
                test.accept(unit, picture(server, unit));
            }
        }
    }

    private static ServicePicture picture(ServicesSample.Server server, ServiceUnit unit) {
        Look look = server.looks().get(unit.name());
        Fault fault = Fault.of(unit, server.report(), look == null ? Trouble.NONE : look.trouble(), List.of(server.journals()
                .getOrDefault(unit.name(), "").split("\n")));
        Stop holder = fault != null && fault.kind() == Fault.Kind.PORT_TAKEN ? ServiceRoad.holder(server.network(), server.report(),
                unit, fault.code()) : null;
        ServiceHistory history = new ServiceHistory();
        server.readings().forEach(history::add);
        ServicePicture picture = new ServicePicture();
        picture.show(server.report(), unit, look, fault, holder, ServiceRoad.of(server.network(), unit, server.report()), false,
                history, null);
        return picture;
    }

    @ParameterizedTest
    @EnumSource(Words.Language.class)
    void noLineRunsThroughWordsAndTheseAreWholeAndApart(Words.Language language) {
        Words.use(language);
        each((unit, picture) -> {
            for (double width : WIDTHS) {
                Plan plan = picture.plan(width);
                Map<Integer, Double> ports = picture.ports(plan, 0);
                List<Text> texts = plan.lanes().stream().flatMap(lane -> lane.texts().stream()).toList();
                for (Lane lane : plan.lanes()) {
                    String where = unit.name() + " at " + width + ", " + lane.way();
                    assertTrue(lane.words().stream().noneMatch(words -> words.contains("...") || words.contains("…")), where);
                    Double door = ports.get(lane.way().port());
                    if (door == null || lane.way().by().isEmpty() && lane.way().gate() == Gate.SHUT) {
                        continue;
                    }
                    Strand line = RoadPicture.line(plan, lane, 0, door);
                    for (double at = 0; at <= line.length(); at += 1.5) {
                        double[] point = line.at(at);
                        for (Text text : texts) {
                            assertFalse(point[0] > text.from() - 2 && point[0] < text.to() + 2 && Math.abs(point[1] - text.y()) < 5.5,
                                    () -> where + " runs through " + text);
                        }
                    }
                }
                for (Text one : texts) {
                    assertTrue(one.to() < plan.door(), () -> unit.name() + " at " + width + ": " + one + " runs into its wall");
                    for (Text other : texts) {
                        assertTrue(one == other || Math.abs(one.y() - other.y()) >= 11 || one.to() < other.from()
                                || other.to() < one.from(), () -> unit.name() + " at " + width + ": " + one + " is on " + other);
                    }
                }
            }
        });
    }

    /** What is said of a service nobody comes to stands in front of its wall, whole. */
    @ParameterizedTest
    @EnumSource(Words.Language.class)
    void whatIsSaidInFrontOfItsWallHasTheRoom(Words.Language language) {
        Words.use(language);
        each((unit, picture) -> {
            for (double width : WIDTHS) {
                Plan plan = picture.plan(width);
                Text front = picture.front(plan, 0);
                if (front != null) {
                    assertTrue(front.from() >= 0 && front.to() < plan.left() - 4,
                            () -> unit.name() + " at " + width + ": " + front + " in " + plan);
                }
                assertTrue(plan.wide() >= 180, () -> unit.name() + " at " + width + " has a cabinet of " + plan.wide());
                assertTrue(plan.left() + plan.wide() <= width, () -> unit.name() + " at " + width + " leaves the picture");
            }
        });
    }

    @ParameterizedTest
    @EnumSource(Words.Language.class)
    void onlyOneThatIsExpectedToAnswerIsSaidNotTo(Words.Language language) {
        Words.use(language);
        ServicesSample.Server shop = ServicesSample.shop();
        assertNotNull(front(shop, "shop-sync"), "it runs and answers on no port");
        assertNull(front(shop, "nginx"), "people come to it");
        assertNull(front(shop, "dbus"), "the system runs it for itself");
        assertNull(front(shop, "docs"), "it does not run");
        assertNotNull(front(ServicesSample.closed(), "nginx"), "whose the ports are is not known: that is said, not that it has none");
    }

    private static Text front(ServicesSample.Server server, String name) {
        ServicePicture picture = picture(server, server.report().unit(name + ".service"));
        AppRoad road = ServiceRoad.of(server.network(), server.report().unit(name + ".service"), server.report());
        assertNotNull(road);
        return picture.front(picture.plan(880), 0);
    }
}
