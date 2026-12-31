package com.kubo.ui.look;

import com.kubo.KuboApp;
import com.kubo.ui.look.Style.Frame;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.WeakChangeListener;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.canvas.Canvas;
import javafx.scene.image.Image;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.ImagePattern;

import java.util.ArrayList;
import java.util.List;

/**
 * What a window that follows the look of the user stands in: its colours, its letters, its way of drawing, and far behind its panes the
 * picture of the home, still and dark. {@link #behind} is all a window needs.
 */
public final class Scenery extends Region {

    private static final String SHEET = "/com/kubo/ui/kubo.css";

    private final Looks looks;
    private final Canvas picture = new Canvas();
    private final ChangeListener<Look> chosen = (observable, before, look) -> wear();
    private final ChangeListener<Image> read = (observable, before, image) -> requestLayout();
    private Style style;
    private String sheet;
    /** What the picture was drawn for. */
    private Object drawn;
    private Frost frost;
    /** Who lives in this look, and the pane they sit on. */
    private Guest guest;
    private Framed host;

    private Scenery(Looks looks) {
        this.looks = looks;
        this.style = looks.style();
        picture.setManaged(false);
        getChildren().add(picture);
        setMinSize(0, 0);
        setMouseTransparent(true);
        looks.nowProperty().addListener(new WeakChangeListener<>(chosen));
        looks.imageProperty().addListener(new WeakChangeListener<>(read));
        sceneProperty().addListener((observable, was, scene) -> {
            if (was != null) {
                was.getProperties().remove(Scenery.class);
            }
            if (scene != null) {
                scene.getProperties().put(Scenery.class, this);
                dress();
                Worn.redraw(getParent());
            }
        });
    }

    /**
     * The window this comes into follows the look the user chose from then on. It needs no style sheet of its own any more: it is given that of
     * Kubo in this look.
     *
     * @return this with the picture behind it
     */
    public static StackPane behind(Node content) {
        return behind(content, Looks.shared());
    }

    static StackPane behind(Node content, Looks looks) {
        return new StackPane(new Scenery(looks), content);
    }

    Style style() {
        return style;
    }

    /** What is seen of the picture through frosted glass; null where nothing is drawn yet. */
    Frost frost() {
        return frost;
    }

    /** Whoever lives in this look, for the pane that asks if it is the largest there is; null for the others. */
    Guest guest(Framed pane) {
        if (!Guest.lives(style)) {
            return null;
        }
        if (guest == null) {
            guest = new Guest();
        }
        if (host != pane && host != null && host.wide() >= pane.wide() && seen(host)) {
            return null;
        }
        host = pane;
        return guest;
    }

    private boolean seen(Node node) {
        if (node.getScene() != getScene()) {
            return false;
        }
        for (Node one = node; one != null; one = one.getParent()) {
            if (!one.isVisible()) {
                return false;
            }
        }
        return true;
    }

    private void wear() {
        style = looks.style();
        requestLayout();
        if (getScene() != null) {
            dress();
            Worn.redraw(getScene().getRoot());
        }
    }

    private void dress() {
        Scene scene = getScene();
        String next = style.equals(Style.KUBO) ? KuboApp.STYLESHEET : Sheets.dressed(SHEET, style);
        List<String> all = new ArrayList<>(scene.getStylesheets());
        all.removeIf(one -> one.equals(KuboApp.STYLESHEET) || one.equals(sheet));
        all.add(0, next);
        sheet = next;
        scene.getStylesheets().setAll(all);
        scene.setFill(style.ground());
    }

    @Override
    protected void layoutChildren() {
        double w = getWidth();
        double h = getHeight();
        if (w < 10 || h < 10) {
            return;
        }
        Look look = looks.now();
        Image image = looks.imageProperty().get();
        Object now = java.util.Arrays.asList(w, h, look.backdrop(), looks.ink(), image, look.blur(), look.dark());
        if (now.equals(drawn)) {
            return;
        }
        drawn = now;
        picture.setWidth(w);
        picture.setHeight(h);
        Backdrop drop = Drop.of(look.backdrop()).make(look, image, () -> null);
        Ground ground = new Ground(w, h, 0, 0, w, h, looks.ink(), 1, false);
        Brush brush = Brush.plain(picture);
        brush.setTextBaseline(javafx.geometry.VPos.CENTER);
        brush.clearRect(0, 0, w, h);
        brush.setFill(style.ground());
        brush.fillRect(0, 0, w, h);
        if (style.frame() != Frame.PANE) {
            frost = new Frost(ground, small -> drop.far(small, ground));
            if (drop.blurred()) {
                brush.setImageSmoothing(true);
                brush.drawImage(frost.image(), 0, 0, w, h);
            } else {
                drop.far(brush, ground);
            }
            // It stays behind.
            brush.setFill(style.ground().deriveColor(0, 1, 1, veil(style)));
            brush.fillRect(0, 0, w, h);
        } else {
            frost = null;
        }
    }

    /** How little is seen of the picture between the panes: the brighter it is, the less. */
    private static double veil(Style style) {
        return switch (style.frame()) {
            case SHELL, LETTERS -> 0.35;
            case SNOW -> 0.66;
            case STICKER -> 0.2;
            case ROUNDED -> 0.60;
            case CUT -> 0.30;
            case HAUNTED -> 0.42;
            default -> 0.62;
        };
    }

    /** The pane somebody stands on, seen from its own corner. */
    void glass(Brush brush, double sceneX, double sceneY, double x, double y, double wide, double tall) {
        if (frost != null && getWidth() > 0 && getHeight() > 0 && (style.frame() == Frame.ROUNDED || style.frame() == Frame.CUT)) {
            // Nothing of it where the pane has no corner.
            brush.setFill(new ImagePattern(frost.image(), x - sceneX, y - sceneY, getWidth(), getHeight(), false));
            Dress.fill(brush, style, x, y, wide, tall);
        } else if (frost != null && getWidth() > 0 && getHeight() > 0) {
            WritableImage image = frost.image();
            double kx = image.getWidth() / getWidth();
            double ky = image.getHeight() / getHeight();
            brush.setImageSmoothing(true);
            double left = Math.max(0, sceneX * kx);
            double top = Math.max(0, sceneY * ky);
            brush.drawImage(image, left, top, Math.min(image.getWidth() - left, wide * kx), Math.min(image.getHeight() - top, tall * ky), x, y, wide, tall);
        }
        brush.setFill(Dress.glass(style).deriveColor(0, 1, 1, Math.max(style.thick(), 0.86)));
        Dress.fill(brush, style, x, y, wide, tall);
    }
}
