package com.kubo.ui.drawn;

import com.kubo.ui.Tile;
import javafx.geometry.Insets;
import javafx.scene.layout.Region;

/** A large drawing and, beside it, what there is to know and to do. */
public final class Pair extends Region {

    private static final double GAP = 18;

    private final Tile large;
    private final Tile side;
    /** Something small under the one beside, or null. */
    private final Tile foot;

    public Pair(Tile large, Tile side) {
        this(large, side, null);
    }

    public Pair(Tile large, Tile side, Tile foot) {
        this.large = large;
        this.side = side;
        this.foot = foot;
        getStyleClass().addAll("tiles", "people-tiles");
        large.getStyleClass().add("tile-drawn");
        side.getStyleClass().add("tile-drawn");
        getChildren().setAll(large, side);
        if (foot != null) {
            foot.getStyleClass().add("tile-drawn");
            getChildren().add(foot);
        }
        setMinSize(0, 0);
    }

    @Override
    protected void layoutChildren() {
        Insets around = getInsets();
        double x = around.getLeft();
        double y = around.getTop();
        double w = getWidth() - x - around.getRight();
        double h = getHeight() - y - around.getBottom();
        if (w <= 0 || h <= 0) {
            return;
        }
        boolean alone = !side.isVisible();
        double beside = Math.round(Math.max(340, Math.min(430, w * 0.306)));
        large.resizeRelocate(x, y, alone ? w : w - beside - GAP, h);
        boolean under = foot != null && foot.isManaged();
        double tall = under ? Math.round(foot.prefHeight(beside)) : 0;
        side.resizeRelocate(x + w - beside, y, beside, under ? h - tall - GAP : h);
        if (under) {
            foot.resizeRelocate(x + w - beside, y + h - tall, beside, tall);
        }
    }
}
