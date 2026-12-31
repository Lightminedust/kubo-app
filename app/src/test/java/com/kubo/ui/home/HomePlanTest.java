package com.kubo.ui.home;

import com.kubo.ui.Dock;
import javafx.geometry.Rectangle2D;
import javafx.scene.input.KeyCode;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Where things stand on the home, in the smallest window and in a large one, and what time it is there. */
class HomePlanTest {

    /** What is between the bar and the foot of the window: the smallest one, some between, the usual one, two large ones. */
    private static final double[][] SIZES = {{1100, 607}, {1100, 900}, {1240, 640}, {1365, 663}, {1920, 607}, {1920, 980}, {2560, 1340}};

    private static Rectangle2D of(HomePlan.Area its) {
        return new Rectangle2D(its.x(), its.y(), its.wide(), its.tall());
    }

    private static Rectangle2D of(HomePlan.Box its) {
        return new Rectangle2D(its.x(), its.y(), its.wide(), its.tall());
    }

    /** What stands on the home, the accounts by the pane they are on. */
    private static List<Rectangle2D> all(HomePlan plan) {
        List<Rectangle2D> all = new ArrayList<>(List.of(of(plan.clock()), of(plan.machine()), of(plan.todo()), of(plan.accounts())));
        HomePlan.ICONS.forEach(one -> all.add(of(plan.boxes().get(one))));
        return all;
    }

    private static String size(double[] size) {
        return (int) size[0] + "x" + (int) size[1] + " ";
    }

    @Test
    void everyScreenOfItsOwnWindowHasItsPlace() {
        Set<String> screens = new HashSet<>();
        for (Place place : Place.values()) {
            assertTrue(screens.add(place.screen()), place.screen());
        }
        assertEquals(Set.of("files", "services", "apps", "tasks", "users", "network", "docker", "databases", "github", "keys", "servers"), screens);
        assertEquals(EnumSet.allOf(Place.class), HomePlan.of(1365, 663).boxes().keySet());
    }

    @Test
    void allOfItHoldsInTheWindowOverTheDock() {
        for (double[] size : SIZES) {
            for (Rectangle2D one : all(HomePlan.of(size[0], size[1]))) {
                assertTrue(one.getMinX() >= 30 && one.getMaxX() <= size[0] - 30, size(size) + one);
                assertTrue(one.getMinY() >= 20 && one.getMaxY() <= size[1] - Dock.TALL, size(size) + one);
            }
        }
    }

    @Test
    void nothingStandsOverAnother() {
        for (double[] size : SIZES) {
            List<Rectangle2D> all = all(HomePlan.of(size[0], size[1]));
            for (int i = 0; i < all.size(); i++) {
                for (int j = i + 1; j < all.size(); j++) {
                    Rectangle2D one = all.get(i);
                    // A sign may touch the one beside it.
                    assertFalse(all.get(j).intersects(one.getMinX() + 1, one.getMinY() + 1, one.getWidth() - 2, one.getHeight() - 2), size(size) + one + " and " + all.get(j));
                }
            }
        }
    }

    @Test
    void bothSidesBeginAndEndAtTheSameHeight() {
        for (double[] size : SIZES) {
            HomePlan its = HomePlan.of(size[0], size[1]);
            assertEquals(its.clock().y(), its.boxes().get(Place.FILES).y(), 1, size(size));
            assertEquals(its.todo().bottom(), its.accounts().bottom(), 1, size(size));
            assertEquals(its.clock().x(), size[0] - its.accounts().right(), 1, size(size) + "as far from the edge");
            assertTrue(its.todo().tall() >= 110, size(size) + "two things to do hold: " + its.todo());
        }
    }

    @Test
    void theAccountsShareTheirPane() {
        for (double[] size : SIZES) {
            HomePlan its = HomePlan.of(size[0], size[1]);
            HomePlan.Box users = its.boxes().get(Place.USERS);
            HomePlan.Box github = its.boxes().get(Place.GITHUB);
            assertEquals(its.accounts().y(), users.y(), 0.01);
            assertEquals(users.bottom(), github.y(), 0.01);
            assertEquals(its.accounts().bottom(), github.bottom(), 0.01);
            assertTrue(users.wide() == its.accounts().wide() && github.wide() == its.accounts().wide());
        }
    }

    @Test
    void whatThePictureShowsStandsFreeBetweenTheTwoSides() {
        for (double[] size : SIZES) {
            Rectangle2D free = HomePlan.free(size[0], size[1]);
            assertTrue(free.getWidth() >= 380 && free.getHeight() >= 400, size(size) + "enough for what it shows: " + free);
            for (Rectangle2D one : all(HomePlan.of(size[0], size[1]))) {
                assertFalse(free.intersects(one), size(size) + one + " in " + free);
            }
            assertEquals(size[0] / 2, free.getMinX() + free.getWidth() / 2, 1, "in the middle");
        }
    }

    @Test
    void whatTakesTheLeftSideLeavesTheOtherOne() {
        for (double[] size : SIZES) {
            HomePlan its = HomePlan.of(size[0], size[1]);
            double wide = HomePlan.aside(size[0], size[1]);
            assertTrue(wide >= its.clock().wide() + 28, size(size) + wide);
            assertTrue(its.clock().x() + wide < size[0] / 2, size(size) + "the picture it changes is seen beside it: " + wide);
        }
        HomePlan its = HomePlan.of(1365, 663);
        assertEquals(List.of(its.accounts()), its.panes(true));
        assertEquals(List.of(its.machine(), its.todo(), its.accounts()), its.panes(false));
    }

    @Test
    void theArrowsReachEveryScreen() {
        for (double[] size : SIZES) {
            Map<Place, HomePlan.Box> all = HomePlan.of(size[0], size[1]).boxes();
            for (Place start : Place.values()) {
                Set<Place> reached = EnumSet.of(start);
                for (boolean more = true; more; ) {
                    more = false;
                    for (Place from : Set.copyOf(reached)) {
                        for (KeyCode way : new KeyCode[]{KeyCode.UP, KeyCode.DOWN, KeyCode.LEFT, KeyCode.RIGHT}) {
                            more |= reached.add(HomeMap.beside(all, from, way));
                        }
                    }
                }
                assertEquals(EnumSet.allOf(Place.class), reached, size(size) + start);
            }
        }
    }

    @Test
    void anArrowGoesTheWayItPoints() {
        Map<Place, HomePlan.Box> all = HomePlan.of(1365, 663).boxes();
        assertEquals(Place.NETWORK, HomeMap.beside(all, Place.FILES, KeyCode.RIGHT));
        assertEquals(Place.DOCKER, HomeMap.beside(all, Place.NETWORK, KeyCode.RIGHT));
        assertEquals(Place.DOCKER, HomeMap.beside(all, Place.DOCKER, KeyCode.RIGHT), "nothing further");
        assertEquals(Place.DATABASES, HomeMap.beside(all, Place.DOCKER, KeyCode.DOWN));
        assertEquals(Place.SERVICES, HomeMap.beside(all, Place.DATABASES, KeyCode.LEFT));
        assertEquals(Place.KEYS, HomeMap.beside(all, Place.SERVICES, KeyCode.DOWN));
        assertEquals(Place.USERS, HomeMap.beside(all, Place.SERVERS, KeyCode.DOWN), "the pane is under all of them");
        assertEquals(Place.GITHUB, HomeMap.beside(all, Place.USERS, KeyCode.DOWN));
        assertEquals(Place.GITHUB, HomeMap.beside(all, Place.GITHUB, KeyCode.DOWN));
        assertEquals(Place.USERS, HomeMap.beside(all, Place.GITHUB, KeyCode.UP));
        assertEquals(Place.KEYS, HomeMap.beside(all, Place.USERS, KeyCode.UP), "the one in the middle");
    }

    @Test
    void theTimeOfTheServerIsSaidWhenItIsAnotherOne() {
        LocalDateTime here = LocalDateTime.of(2027, 3, 11, 14, 32);
        assertEquals(0, HomeMap.apart(14 + 32 / 60.0, here));
        assertEquals(0, HomeMap.apart(14 + 36 / 60.0, here), "read a few minutes ago, or a clock that is not on time");
        assertEquals(-60, HomeMap.apart(13 + 31 / 60.0, here));
        assertEquals(330, HomeMap.apart(20 + 2 / 60.0, here), "half an hour counts");
        assertEquals(-60, HomeMap.apart(23 + 30 / 60.0, LocalDateTime.of(2027, 3, 12, 0, 31)), "the day before");
        assertEquals(120, HomeMap.apart(1 + 15 / 60.0, LocalDateTime.of(2027, 3, 11, 23, 16)), "the day after");
        assertEquals(0, HomeMap.apart(-1, here), "nobody read it");
    }
}
