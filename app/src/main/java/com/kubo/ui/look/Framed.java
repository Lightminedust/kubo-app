package com.kubo.ui.look;

import com.kubo.ui.look.Style.Frame;
import javafx.geometry.Bounds;
import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The glass of a pane and the frame around it, the way the look of the window has them. It lies under what the pane holds, and draws a little
 * beyond it: snow lies on it. In the look of Kubo itself there is nothing here, the style sheet does it.
 */
public final class Framed extends Region {

    private static final double BEYOND = 18;

    private final Canvas canvas = new Canvas();
    /** Whether who lives in the look may sit on it: a card is put away too soon for that. */
    private final boolean seat;
    /** How much of what is under it a veil hides; 0 for what has a frame. */
    private final double veil;
    private double wide;

    public Framed() {
        this(true, 0);
    }

    private Framed(boolean seat, double veil) {
        this.seat = seat;
        this.veil = veil;
        setManaged(false);
        setPickOnBounds(false);
        canvas.setManaged(false);
        canvas.setMouseTransparent(true);
        canvas.relocate(-BEYOND, -BEYOND);
        getChildren().add(canvas);
    }

    double wide() {
        return wide;
    }

    /** That of a card, or of anything else that comes over a pane for a while. It is laid under what this holds, which is given the style class "framed". */
    public static Framed card(Pane card) {
        Framed framed = new Framed(false, 0);
        card.getStyleClass().add("framed");
        card.getChildren().add(0, framed);
        return framed;
    }

    /** The same for one that nothing stands on the edge of: it follows the size of the card by itself. */
    public static void on(Pane card) {
        card(card).follow(card);
    }

    /**
     * What lies over a pane while something is waited for: the glass of this pane, so that what is under it fades into it. In the look of Kubo itself the
     * style sheet does it.
     *
     * @param strong how much it hides, from 0 to 1
     */
    public static Node veil(Pane over, double strong) {
        Framed veil = new Framed(false, strong);
        over.getChildren().add(0, veil);
        veil.follow(over);
        return veil;
    }

    private void follow(Pane its) {
        its.layoutBoundsProperty().addListener((observable, before, now) -> around(its, List.of()));
        Worn.follow(its, style -> around(its, List.of()));
    }

    /** @param words what stands on its upper edge, which stops for it */
    public void around(Region pane, List<Node> words) {
        around(pane, 0, words);
    }

    /** @param top how far under the top of the pane its upper edge is */
    public void around(Region pane, double top, List<Node> words) {
        Scenery scenery = Worn.scenery(pane.getScene());
        Style style = scenery == null ? Style.KUBO : scenery.style();
        double w = pane.getWidth();
        double h = pane.getHeight() - top;
        if (scenery == null || style.frame() == Frame.PANE || w < 12 || h < 12) {
            canvas.setWidth(0);
            canvas.setHeight(0);
            getChildren().setAll(canvas);
            return;
        }
        wide = w;
        canvas.relocate(-BEYOND, top - BEYOND);
        canvas.setWidth(w + 2 * BEYOND);
        canvas.setHeight(h + 2 * BEYOND);
        Brush brush = Brush.plain(canvas);
        brush.setTextBaseline(VPos.CENTER);
        brush.clearRect(0, 0, canvas.getWidth(), canvas.getHeight());
        brush.save();
        brush.translate(BEYOND, BEYOND);
        Bounds at = pane.localToScene(pane.getLayoutBounds());
        if (veil > 0) {
            brush.setGlobalAlpha(veil);
        }
        scenery.glass(brush, at.getMinX(), at.getMinY() + top, 0, 0, w, h);
        if (veil > 0) {
            brush.restore();
            brush.setGlobalAlpha(1);
            return;
        }
        List<double[]> gaps = new ArrayList<>();
        for (Node one : words) {
            Bounds its = pane.sceneToLocal(one.localToScene(one.getLayoutBounds()));
            if (its != null && its.getWidth() > 1) {
                gaps.add(new double[]{its.getMinX(), its.getMaxX()});
            }
        }
        gaps.sort(Comparator.comparingDouble(one -> one[0]));
        // Everything but the places of the words.
        double line = switch (style.frame()) {
            case DOTS -> Dress.DOT;
            case LETTERS -> 9;
            // It is drawn twice.
            case HAUNTED -> 5;
            default -> 2;
        };
        brush.save();
        brush.beginPath();
        brush.rect(-BEYOND, line, w + 2 * BEYOND, h + BEYOND - line);
        double from = -BEYOND;
        for (double[] gap : gaps) {
            brush.rect(from, -BEYOND, gap[0] - from, BEYOND + line);
            from = gap[1];
        }
        brush.rect(from, -BEYOND, w + BEYOND - from, BEYOND + line);
        brush.clip();
        switch (style.frame()) {
            // The middle of its characters is on the edge.
            case LETTERS -> Dress.frame(brush, style, -3, -6, w + 6, h + 12);
            case SNOW -> Dress.line(brush, 0, 0, w, h, style.edge(), 1);
            default -> Dress.frame(brush, style, 0, 0, w, h);
        }
        brush.restore();
        double left = 0;
        double start = 0;
        double seated = 0;
        for (double[] gap : gaps) {
            if (style.frame() == Frame.SNOW) {
                heap(brush, left, gap[0] - 2);
            }
            if (gap[0] - left > seated - start) {
                start = left;
                seated = gap[0] - 2;
            }
            left = gap[1] + 2;
        }
        // At the end of its edge, or on the longest piece of it where words stand there.
        if (w - left > 2 * Guest.wide()) {
            start = left;
            seated = w;
        }
        if (style.frame() == Frame.SNOW) {
            heap(brush, left, w);
        }
        brush.restore();
        Guest guest = seat ? scenery.guest(this) : null;
        if (guest != null && seated - start > 2 * Guest.wide()) {
            if (guest.getParent() != this) {
                getChildren().add(guest);
            }
            guest.sit(style, seated - 14, 0);
        } else {
            getChildren().setAll(canvas);
        }
    }

    /** Snow lies on what there is of the line between the words. */
    private static void heap(Brush brush, double from, double to) {
        if (to - from > 16) {
            Dress.snow(brush, from, to, 0.5);
        }
    }
}
