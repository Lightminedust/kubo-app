package com.kubo.ui;

import javafx.animation.PauseTransition;
import javafx.util.Duration;

import java.util.Collection;

/** A drawing that stays still but for the faces in it: those who are there close their eyes now and then. */
public abstract class StillMap extends ClickMap {

    /** Behind another window nothing is looked at: it is seen again this much later. */
    private static final Duration BEHIND = Duration.seconds(2);

    private final PauseTransition blink = new PauseTransition();

    protected StillMap() {
        super(false);
        blink.setOnFinished(event -> {
            if (getScene() == null || getScene().getWindow() == null || !getScene().getWindow().isShowing() || !isVisible()) {
                return;
            }
            if (Attentive.inFront(this)) {
                paint();
            } else {
                blink.setDuration(BEHIND);
                blink.playFromStart();
            }
        });
    }

    /** Draws again when one of these faces closes its eyes, or opens them: between two blinks nothing is drawn. */
    protected final void blinking(Collection<String> awake, double t) {
        if (awake.isEmpty()) {
            blink.stop();
            return;
        }
        blink.setDuration(Duration.seconds(awake.stream().mapToDouble(name -> Face.next(name, t)).min().orElse(1)));
        blink.playFromStart();
    }
}
