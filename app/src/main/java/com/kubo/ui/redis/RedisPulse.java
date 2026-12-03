package com.kubo.ui.redis;

import static com.kubo.i18n.Words.t;

import com.kubo.model.redis.RedisInfo;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.Heart;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Parts;
import com.kubo.ui.scope.Format;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Stop;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;

import java.util.Locale;

/**
 * Redis in one look, the way it works: everything lives in memory, drawn as a vessel filled up to its ceiling, with
 * what Redis does once it is full; a line runs from the memory down to the disk, saying how much of it would be lost
 * if the server stopped now; and on the right, who asks and how often what they ask for is there.
 */
final class RedisPulse extends Flow {

    private static final Font BIG = Font.font("Consolas", FontWeight.BOLD, 16);
    private static final Font NAME = Font.font("Consolas", FontWeight.BOLD, 12);
    private static final Color RULE = Color.web("#24242f");

    private RedisInfo info;

    RedisPulse() {
        super(132, false);
        getStyleClass().remove("kdiagram");
        setMinSize(0, 0);
    }

    void show(RedisInfo info) {
        this.info = info;
        paint();
    }

    @Override
    protected void paint(GraphicsContext gc, double w, double h, double t) {
        if (info == null || !info.health().known()) {
            write(gc, t("reading"), 6, 18, QUIET, SMALL);
            return;
        }
        RedisInfo.Health health = info.health();
        double memoryRight = Math.max(220, w * 0.4);
        memory(gc, health, 6, memoryRight);
        disk(gc, health, memoryRight, w * 0.7);
        readers(gc, health, w * 0.7 + 18, w - 6);
    }

    /** The vessel: what is used, the highest it went, and the ceiling with what happens at it. */
    private void memory(GraphicsContext gc, RedisInfo.Health health, double x, double right) {
        long capacity = health.capacity();
        double share = capacity <= 0 ? 0 : Math.min(1, (double) health.usedBytes() / capacity);
        boolean ceiling = health.maxBytes() > 0;
        String used = Format.bytes(health.usedBytes());
        write(gc, used, x, 16, TEXT, BIG);
        String of = ceiling ? t("of {0}", Format.bytes(health.maxBytes()))
                : capacity > 0 ? t("no ceiling  ·  the server has {0}", Format.bytes(capacity)) : t("no ceiling");
        write(gc, of, x + width(used, BIG) + 10, 17, ceiling ? MUTED : KuboCard.AMBER, SMALL);

        double top = 34;
        double tall = 22;
        double wide = right - x - 24;
        Color level = share > 0.9 ? KuboCard.RED : share > 0.75 ? KuboCard.AMBER : Heart.ICE;
        gc.setFill(WELL);
        gc.fillRoundRect(x, top, wide, tall, 6, 6);
        gc.setFill(new LinearGradient(x, 0, x + wide, 0, false, CycleMethod.NO_CYCLE,
                new Stop(0, Heart.BLUE.deriveColor(0, 1, 1, 0.12)), new Stop(1, level.deriveColor(0, 1, 1, 0.3))));
        gc.fillRoundRect(x, top, Math.max(2, wide * share), tall, 6, 6);
        gc.setStroke(level.deriveColor(0, 1, 1, 0.85));
        gc.setLineWidth(1);
        gc.strokeLine(x + wide * share, top + 2, x + wide * share, top + tall - 2);
        gc.setStroke(ceiling ? Heart.LILAC.deriveColor(0, 1, 1, 0.7) : QUIET);
        if (!ceiling) {
            gc.setLineDashes(3, 4);
        }
        gc.strokeRoundRect(x + 0.5, top + 0.5, wide - 1, tall - 1, 6, 6);
        gc.setLineDashes();
        if (capacity > 0 && health.peakBytes() > health.usedBytes()) {
            double peak = x + wide * Math.min(1, (double) health.peakBytes() / capacity);
            gc.setStroke(MUTED);
            gc.setLineDashes(2, 2);
            gc.strokeLine(peak, top - 4, peak, top + tall + 4);
            gc.setLineDashes();
            write(gc, t("highest {0}", Format.bytes(health.peakBytes())), Math.min(peak + 4, x + wide - 90),
                    top + tall + 12, QUIET, SMALL);
        }
        write(gc, percent(share), x + 8, top + tall / 2, share > 0.75 ? level : TEXT, SMALL);

        // Once full: refused, or something taken away.
        String policy = health.policy();
        boolean refuses = policy.isEmpty() || policy.equals("noeviction");
        String full = refuses ? t("when full: writes refused") : policy.startsWith("allkeys")
                ? t("when full: any key goes") : t("when full: keys with an expiry go");
        Color fullInk = refuses && share > 0.9 ? KuboCard.RED : refuses && ceiling ? KuboCard.AMBER : MUTED;
        write(gc, ceiling ? full : t("it grows until the server is out of memory"), x, top + tall + 30,
                ceiling ? fullInk : KuboCard.AMBER, SMALL);
        if (health.evicted() > 0) {
            write(gc, health.evicted() == 1 ? t("1 key taken away for room") : t("{0} keys taken away for room",
                    health.evicted()), x, top + tall + 46, KuboCard.AMBER, SMALL);
        }
    }

    /** From the memory to the disk: what a stop would lose. */
    private void disk(GraphicsContext gc, RedisInfo.Health health, double x, double right) {
        double diskX = x + 22;
        double top = 34;
        boolean never = health.lastSave() <= 0;
        Color colour = health.saveFailed() ? KuboCard.RED : never ? KuboCard.AMBER : health.unsaved() > 10_000
                ? KuboCard.AMBER : Heart.LILAC;
        gc.setStroke(colour.deriveColor(0, 1, 1, 0.7));
        gc.setLineWidth(1);
        if (never) {
            gc.setLineDashes(3, 4);
        }
        gc.beginPath();
        gc.moveTo(x - 20, top + 11);
        gc.bezierCurveTo(x, top + 11, x - 4, top + 50, diskX, top + 50);
        gc.stroke();
        gc.setLineDashes();
        sign(gc, Glyph.Kind.PACKAGE, diskX + 4, top + 42, 16, colour);
        double textX = diskX + 28;
        write(gc, t("disk"), textX, 16, MUTED, SMALL);
        String saved = health.saveFailed() ? t("the last save failed") : never ? t("never saved")
                : t("saved {0} ago", Parts.duration(Math.max(0, java.time.Instant.now().getEpochSecond()
                        - health.lastSave())));
        write(gc, fit(saved, NAME, right - textX), textX, top + 42, health.saveFailed() ? KuboCard.RED : TEXT, NAME);
        String unsaved = health.unsaved() == 0 ? t("nothing waiting") : health.unsaved() == 1
                ? t("1 change not saved yet") : t("{0} changes not saved yet", health.unsaved());
        write(gc, fit(unsaved, SMALL, right - textX), textX, top + 58, health.unsaved() > 10_000 ? KuboCard.AMBER
                : QUIET, SMALL);
        if (health.aof()) {
            write(gc, t("and a log of every write"), textX, top + 74, QUIET, SMALL);
        }
    }

    /** Who asks, how much, and how often it is there. */
    private void readers(GraphicsContext gc, RedisInfo.Health health, double x, double right) {
        gc.setStroke(RULE);
        gc.setLineWidth(1);
        gc.strokeLine(x - 10.5, 8, x - 10.5, getHeight() - 10);
        sign(gc, Glyph.Kind.PEOPLE, x, 6, 14, Heart.ROSE);
        String clients = info.connectedClients() == 1 ? t("1 client") : t("{0} clients", info.connectedClients());
        write(gc, fit(clients, SMALL, right - x - 20), x + 20, 13, TEXT, SMALL);
        write(gc, fit(t("{0} commands a second", info.opsPerSec()), SMALL, right - x), x, 32, MUTED, SMALL);
        double found = health.found();
        double top = 52;
        double wide = right - x;
        if (found >= 0) {
            gc.setFill(KuboCard.AMBER.deriveColor(0, 1, 1, 0.5));
            gc.fillRect(x, top, wide, 3);
            gc.setFill(Heart.ICE);
            gc.fillRect(x, top, wide * found, 3);
            write(gc, fit(t("{0} of reads find their key", percent(found)), SMALL, wide), x, top + 16,
                    found < 0.5 ? KuboCard.AMBER : TEXT, SMALL);
        } else {
            write(gc, t("no read yet"), x, top + 16, QUIET, SMALL);
        }
        String role = health.role().equals("slave") ? t("a copy of another redis") : health.replicas() > 0
                ? health.replicas() == 1 ? t("1 copy follows it") : t("{0} copies follow it", health.replicas()) : "";
        if (!role.isEmpty()) {
            write(gc, fit(role, SMALL, wide), x, top + 36, Heart.LILAC, SMALL);
        }
    }

    private static String percent(double share) {
        String said = String.format(Locale.ROOT, "%.0f", share * 100);
        return com.kubo.i18n.Words.french() ? said + " %" : said + "%";
    }

    private static void write(GraphicsContext gc, String words, double x, double y, Color colour, Font font) {
        gc.setFont(font);
        gc.setFill(colour);
        gc.fillText(words, x, y);
    }
}
