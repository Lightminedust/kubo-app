package com.kubo.ui.look;

import javafx.scene.effect.GaussianBlur;
import javafx.scene.image.Image;
import javafx.scene.paint.Color;

/** A picture of the user's own. */
final class ImageDrop implements Backdrop {

    private final Image image;
    private final double blur;
    private final double dark;
    private boolean moves;

    /**
     * @param image null while there is none
     * @param blur  from 0 to 1, and {@code dark} too
     */
    ImageDrop(Image image, double blur, double dark) {
        this.image = image;
        this.blur = blur;
        this.dark = dark;
    }

    /** Whether it is one that moves by itself. */
    void moves(boolean moves) {
        this.moves = moves;
    }

    @Override
    public double pace() {
        return moves && image != null ? 12 : 0;
    }

    @Override
    public void live(Brush gc, Ground ground, double time) {
        if (moves) {
            still(gc, ground);
        }
    }

    /** Strips of a photograph between the panes show nothing of it but its colours. */
    @Override
    public boolean blurred() {
        return true;
    }

    @Override
    public Voice voice(Ground ground) {
        return Voice.of(Voice.Kind.STRIP, ground.x(), ground.y(), ground.wide(), ground.tall());
    }

    @Override
    public void still(Brush gc, Ground ground) {
        double w = ground.w();
        double h = ground.h();
        gc.setFill(Color.web("#0b0b0f"));
        gc.fillRect(0, 0, w, h);
        if (image == null || image.isError() || image.getWidth() < 1) {
            return;
        }
        double r = Math.min(60, blur * 60);
        // It fills the whole of it, a little more when it is blurred, or its rims would fade.
        double k = Math.max((w + 3 * r) / image.getWidth(), (h + 3 * r) / image.getHeight());
        double wide = image.getWidth() * k;
        double tall = image.getHeight() * k;
        gc.save();
        if (r >= 1) {
            gc.setEffect(new GaussianBlur(r));
        }
        gc.drawImage(image, (w - wide) / 2, (h - tall) / 2, wide, tall);
        gc.restore();
        gc.setFill(Color.gray(0, dark));
        gc.fillRect(0, 0, w, h);
    }
}
