package com.kubo.ui.redis;

import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import javafx.scene.control.Label;
import javafx.scene.layout.GridPane;

/**
 * How to read the Redis screen: its three tiles, and what each word above them does.
 */
final class RedisHelp extends KuboCard {

    RedisHelp(Runnable onClose) {
        super(Glyph.Kind.EYE, RED, "reading redis", "keys a page at a time, never all at once", onClose);
        setPrefWidth(600);

        section("the tiles", null, table(
                "keyspace", "each kind of value, with how many keys hold it",
                "keys", "the keys of the kind picked; right click for more",
                "value", "the key opened: text is edited and saved as it is"));

        section("the words above", null, table(
                "db0", "redis keeps 16 databases; most apps use db0 only",
                "match", "keys whose name fits, such as user:*",
                "ttl", "how long before redis deletes the key itself",
                "weigh keys", "how much memory each loaded key takes",
                "slowlog", "the last commands redis found slow",
                "live traffic", "every command redis receives, for 6 seconds",
                "flush", "deletes every key of one database, or all: no undo"));

        add(locked("never keys *", "kubo reads with SCAN, a page at a time, so a busy redis is never blocked. scan "
                + "again loads the next page."));
    }

    private static GridPane table(String... rows) {
        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(7);
        for (int i = 0; i < rows.length; i += 2) {
            Label key = new Label(rows[i]);
            key.getStyleClass().add("ktile-title");
            key.setMinWidth(110);
            grid.add(key, 0, i / 2);
            grid.add(line(rows[i + 1]), 1, i / 2);
        }
        return grid;
    }
}
