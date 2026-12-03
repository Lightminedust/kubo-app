package com.kubo.ui.redis;

import static com.kubo.i18n.Words.t;

import com.kubo.model.redis.RedisInfo;
import com.kubo.ui.Flow;
import com.kubo.ui.Heart;
import com.kubo.ui.KuboCard;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

import java.util.List;

/** The databases as bars of their keys, the ones about to be emptied drawn as what they will be: nothing. */
final class FlushPicture extends Flow {

    private static final double ROW = 22;

    private final List<RedisInfo.Db> databases;
    private final int emptied;

    /** @param emptied the database to empty, or -1 for all of them */
    FlushPicture(List<RedisInfo.Db> databases, int emptied) {
        super(30 + ROW * Math.max(1, Math.min(6, databases.size())), false);
        this.databases = databases.stream().limit(6).toList();
        this.emptied = emptied;
    }

    @Override
    protected void paint(GraphicsContext gc, double w, double h, double t) {
        long most = Math.max(1, databases.stream().mapToLong(RedisInfo.Db::keys).max().orElse(1));
        double barX = 60;
        double barW = w - barX - 150;
        double y = 18;
        if (databases.isEmpty()) {
            text(gc, t("no key in any database"), 8, y, MUTED);
        }
        for (RedisInfo.Db db : databases) {
            boolean goes = emptied < 0 || db.index() == emptied;
            double wide = Math.max(3, barW * db.keys() / most);
            text(gc, "db" + db.index(), 8, y, goes ? KuboCard.RED : MUTED);
            Color colour = goes ? KuboCard.RED : Heart.LILAC;
            gc.setFill(colour.deriveColor(0, 1, 1, goes ? 0.08 : 0.2));
            gc.fillRect(barX, y - 5, wide, 10);
            gc.setStroke(colour.deriveColor(0, 1, 1, 0.8));
            gc.setLineWidth(1);
            if (goes) {
                gc.setLineDashes(3, 3);
            }
            gc.strokeRect(barX + 0.5, y - 4.5, wide - 1, 9);
            gc.setLineDashes();
            String count = db.keys() == 1 ? t("1 key") : t("{0} keys", db.keys());
            text(gc, goes ? count + "  →  0" : count, barX + wide + 10, y, goes ? KuboCard.RED : TEXT);
            y += ROW;
        }
    }
}
