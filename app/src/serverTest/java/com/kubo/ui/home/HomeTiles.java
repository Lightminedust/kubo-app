package com.kubo.ui.home;

import com.kubo.demo.Drawn;
import com.kubo.ui.files.ScreenDriver;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.canvas.Canvas;

import java.util.List;

/** Where things stand on the home of a server, for what drives the window: a screen is found by its place, not by what it tells. */
public final class HomeTiles {

    private HomeTiles() {
    }

    /** What all of it is drawn on. */
    public static Canvas canvas(Node map) {
        return (Canvas) ScreenDriver.all((Parent) map).stream().filter(Canvas.class::isInstance).findFirst().orElseThrow();
    }

    /** On the sign of a screen: "docker"; on the head of what stands at the left: "machine", "health". */
    public static Point2D title(Node map, String what) {
        HomePlan plan = plan(map);
        if (what.equals("machine")) {
            return new Point2D(plan.machine().x() + 60, plan.machine().y() + 21);
        }
        if (what.equals("health")) {
            return new Point2D(plan.todo().x() + 60, plan.todo().y() + 26);
        }
        for (Place place : Place.values()) {
            if (place.screen().equals(what)) {
                HomePlan.Box box = plan.boxes().get(place);
                return HomePlan.ACCOUNTS.contains(place) ? new Point2D(box.x() + 38, box.middle()) : new Point2D(box.centre(), box.y() + 4 + plan.icon() / 2);
            }
        }
        throw new IllegalArgumentException(what);
    }

    static HomePlan plan(Node map) {
        return (HomePlan) field(map, "plan");
    }

    /** What the picture says where nothing stands is not of it. */
    static List<Drawn.Word> within(Node map, HomePlan.Area at) {
        return Drawn.words(canvas(map)).stream().filter(one -> one.x() >= at.x() && one.x() <= at.right() && one.y() >= at.y() && one.y() <= at.bottom()).toList();
    }

    /** What is written under the sign of a screen, or beside it. */
    static String words(Node map, Place place) {
        HomePlan.Box box = plan(map).boxes().get(place);
        // The rim of what stands on the picture is the same words once more.
        return String.join(" ", within(map, new HomePlan.Area(box.x(), box.y(), box.wide(), box.tall())).stream().map(Drawn.Word::text).distinct().toList());
    }

    static List<String> words(Node map, HomePlan.Area at) {
        return within(map, at).stream().map(Drawn.Word::text).distinct().toList();
    }

    /** Where the note stands, null while there is none. */
    static HomePlan.Area note(Node map) {
        HomePlan.Area its = (HomePlan.Area) field(map, "noteAt");
        return its.wide() == 0 ? null : its;
    }

    /** What is written on it, nothing while there is none. */
    static List<String> noted(Node map) {
        HomePlan.Area its = note(map);
        return its == null ? List.of() : words(map, its);
    }

    private static Object field(Node map, String name) {
        try {
            return ScreenDriver.fieldOf(map, name);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
