package com.kubo.ui.look;

import javafx.geometry.Rectangle2D;

/** A picture that can stand behind the home of a server. Each window has its own: it may keep what it has worked out. */
interface Backdrop {

    /** What does not move, drawn once for each size. */
    void still(Brush gc, Ground ground);

    /** What moves, over that. */
    default void live(Brush gc, Ground ground, double time) {
    }

    /** What is seen of it far behind the panes of a screen: nothing that would have to be read. */
    default void far(Brush gc, Ground ground) {
        still(gc, ground);
        live(gc, ground, Wallpaper.STILL);
    }

    /** Whether pieces of it would be read as something between two panes: only its light is seen there then. */
    default boolean blurred() {
        return false;
    }

    /** How many pictures a second what moves needs; 0 for one that is still. */
    default double pace() {
        return 0;
    }

    /** Where it moves: nothing is drawn again outside of it. */
    default Rectangle2D where(Ground ground) {
        return new Rectangle2D(0, 0, ground.w(), ground.h());
    }

    /** Which of its faces it has now, for one that follows the hour: all of it is drawn again once that is another one. */
    default int face() {
        return 0;
    }

    /** The pointer went there. */
    default void look(double x, double y) {
    }

    /** Where and how it says something. */
    default Voice voice(Ground ground) {
        return Voice.of(Voice.Kind.CENTRED, ground.x(), ground.y() + ground.tall() * 0.86, ground.wide(), ground.tall() * 0.14);
    }

    /** Something is said now, and how; null once it is not. */
    default void says(Saying.Mood mood) {
    }
}
