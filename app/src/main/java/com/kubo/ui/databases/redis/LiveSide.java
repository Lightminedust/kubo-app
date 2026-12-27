package com.kubo.ui.databases.redis;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.redis.RedisTalk.Channel;
import com.kubo.databases.redis.RedisTalk.Slow;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.databases.DataWords;
import com.kubo.ui.drawn.SidePane;
import java.time.Instant;
import java.util.List;
import java.util.function.Consumer;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/** What held everybody up, and the channels messages go through. */
final class LiveSide extends SidePane {

    private static final double SLOW = 36;
    private static final double LINE = 22;

    private List<Slow> slow = List.of();
    private List<Channel> channels = List.of();
    private Instant now = Instant.EPOCH;
    private boolean read;
    private Consumer<String> onCommand;

    void setOnCommand(Consumer<String> onCommand) {
        this.onCommand = onCommand;
    }

    void show(List<Slow> slow, List<Channel> channels, Instant now) {
        this.slow = slow;
        this.channels = channels;
        this.now = now;
        read = true;
        paint();
    }

    @Override
    protected double content(double width) {
        return 6 + TITLE + Math.max(0.7, slow.size()) * SLOW + 14 + TITLE + Math.max(1, channels.size()) * LINE + 6;
    }

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        double y = 6 - Math.round(offset());
        head(gc, t("what took long"), slow.isEmpty() ? MapSigns.GREEN : MapSigns.AMBER, slow.isEmpty() ? "" : String.valueOf(slow.size()), w, y);
        if (!slow.isEmpty()) {
            wordTo(gc, t("forget them"), w, y, MUTED, onCommand == null ? null : () -> onCommand.accept("SLOWLOG RESET"));
        }
        y += TITLE;
        if (slow.isEmpty()) {
            write(gc, read ? t("nothing") : t("reading"), 0, y, QUIET, FineSigns.LINE);
        }
        for (Slow one : slow) {
            String command = String.join(" ", one.words()).replaceAll("\\s+", " ");
            boolean hot = onCommand != null && hit(0, y - 13, w, SLOW - 4, () -> onCommand.accept(command));
            double end = w - writeTo(gc, one.micros() < 10_000 ? String.format(java.util.Locale.ROOT, "%.1f ms", one.micros() / 1000.0)
                    : DataWords.many(one.micros() / 1000) + " ms", w, y - 3, one.micros() > 100_000 ? FineSigns.FAULT : MapSigns.AMBER,
                    FineSigns.LINE) - 12;
            write(gc, cut(command, FineSigns.LINE, end), 0, y - 3, hot ? Color.WHITE : TEXT, FineSigns.LINE);
            write(gc, DataWords.ago(one.at(), now) + (one.address().isEmpty() ? "" : "  ·  " + one.address()), 0, y + 11, QUIET, FineSigns.SAID);
            y += SLOW;
        }
        y += slow.isEmpty() ? SLOW * 0.7 : 0;
        y += 14;
        head(gc, t("channels"), MapSigns.CYAN, channels.isEmpty() ? "" : String.valueOf(channels.size()), w, y);
        y += TITLE;
        if (channels.isEmpty()) {
            write(gc, read ? t("nobody listens to one") : t("reading"), 0, y, QUIET, FineSigns.LINE);
        }
        for (Channel one : channels) {
            double end = w - wordTo(gc, t("send"), w, y, MUTED, onCommand == null ? null : () -> onCommand.accept("PUBLISH "
                    + com.kubo.databases.redis.RedisLines.quoted(one.name()) + " ")) - 12;
            String who = one.listeners() == 1 ? t("1 listens") : t("{0} listen", one.listeners());
            end -= writeTo(gc, who, end, y, QUIET, FineSigns.SAID) + 12;
            write(gc, cut(one.name(), FineSigns.LINE, end), 0, y, TEXT, FineSigns.LINE);
            y += LINE;
        }
    }
}
