package com.kubo.ui.server;

import com.kubo.health.Finding;
import com.kubo.health.Finding.Item;
import com.kubo.health.Gauge;
import com.kubo.health.Space;
import com.kubo.model.server.DiskPartition;
import com.kubo.ui.ClickMap;
import com.kubo.ui.Figures;
import com.kubo.ui.MapSigns;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.shape.ArcType;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static com.kubo.i18n.Words.t;

/**
 * What a finding is about: each thing it names, which opens in its own screen; what was counted, for what is well; and for a
 * disk, how full each one is with what it could be rid of beside it.
 */
final class FindingPicture extends ClickMap {

    /**
     * The disks, and what can go.
     *
     * @param more  what each holds more than at the last visit, in bytes, by where it is
     * @param since when that was, in words; empty when there was no visit to compare with
     * @param rooms what can go, null while it is not read
     */
    record Disks(List<DiskPartition> all, String picked, Map<String, Long> more, String since, List<Space.Room> rooms, boolean reading,
                 Space.Room going) {
    }

    private static final double ROW = 24;
    private static final double THIN = 22;
    private static final double COLUMN = 420;

    private Finding finding;
    private Gauge gauge = Gauge.NONE;
    private Disks disks;
    private Consumer<Item> onItem = item -> {
    };
    private Consumer<Space.Room> onRoom = room -> {
    };

    FindingPicture() {
        super(true);
    }

    void setOnItem(Consumer<Item> onItem) {
        this.onItem = onItem;
    }

    void setOnRoom(Consumer<Space.Room> onRoom) {
        this.onRoom = onRoom;
    }

    void show(Finding finding, Gauge gauge) {
        this.finding = finding;
        this.gauge = gauge == null ? Gauge.NONE : gauge;
        this.disks = null;
        scrollTo(0);
        paint();
    }

    void show(Disks disks) {
        boolean same = this.disks != null;
        this.disks = disks;
        finding = null;
        if (!same) {
            scrollTo(0);
        }
        paint();
    }

    private int across(double width, int count) {
        return count <= 4 ? 1 : (int) Math.max(1, Math.min(3, Math.floor(width / 280)));
    }

    @Override
    protected double content(double width) {
        if (disks != null) {
            return 5 + THIN * Math.max(disks.all().size() + 0.6, disks.rooms() == null ? 1 : disks.rooms().size() + 1);
        }
        if (finding == null || finding.items().isEmpty()) {
            return 0;
        }
        int across = across(width, finding.items().size());
        return 8 + ROW * Math.ceil(finding.items().size() / (double) across);
    }

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        if (disks != null) {
            disks(gc, w, t);
        } else if (finding != null && !finding.items().isEmpty()) {
            items(gc, w);
        } else if (finding != null) {
            counted(gc, w);
        }
    }

    // The things it is about

    private void items(GraphicsContext gc, double w) {
        List<Item> items = finding.items();
        int across = across(w, items.size());
        int down = (int) Math.ceil(items.size() / (double) across);
        double wide = (w - 6) / across;
        double names = Math.min(wide * 0.6, items.stream().mapToDouble(one -> width(one.name(), NAME)).max().orElse(0));
        Color colour = StateList.colour(finding.severity());
        for (int i = 0; i < items.size(); i++) {
            Item item = items.get(i);
            double x = i / down * wide;
            double top = 4 + i % down * ROW - offset();
            double y = top + ROW / 2;
            boolean opens = !item.focus().isEmpty();
            double room = wide - 36;
            double said = names + 18 + width(item.why(), SMALL);
            boolean hot = opens && hit(x, top, Math.min(wide - 10, Math.max(160, said + 34)), ROW, () -> onItem.accept(item));
            if (hot) {
                gc.setFill(HOVER);
                gc.fillRect(x, top, Math.min(wide - 10, Math.max(160, said + 34)), ROW);
            }
            MapSigns.start(gc, x + 7, y, colour);
            write(gc, cut(item.name(), NAME, room), x + 22, y, hot ? MapSigns.CYAN : TEXT, NAME);
            if (!item.why().isEmpty()) {
                write(gc, cut(item.why(), SMALL, room - names - 18), x + 22 + names + 18, y, MUTED, SMALL);
            }
        }
    }

    // What was counted

    private void counted(GraphicsContext gc, double w) {
        double x = 7;
        double y = 14;
        for (Gauge.Mark mark : gauge.marks()) {
            Color colour = tone(mark.tone());
            double wide = gauge.named() ? 20 + width(mark.label(), SMALL) + 12 : 15;
            if (x + wide > w) {
                x = 7;
                y += gauge.named() ? 20 : 15;
            }
            MapSigns.start(gc, x, y, colour);
            if (gauge.named()) {
                write(gc, mark.label(), x + 12, y, MapSigns.DIM, SMALL);
            }
            x += wide;
        }
    }

    private static Color tone(Gauge.Tone tone) {
        return switch (tone) {
            case GOOD -> MapSigns.GREEN;
            case WARN -> MapSigns.AMBER;
            case BAD -> MapSigns.ALERT;
            case UNKNOWN -> MapSigns.MUTED;
        };
    }

    // The disks

    private void disks(GraphicsContext gc, double w, double t) {
        double half = Math.min(COLUMN, (w - 40) / 2);
        double label = Math.min(150, disks.all().stream().mapToDouble(one -> width(one.mountPoint(), SMALL)).max().orElse(0)) + 14;
        double y = 12 - offset();
        for (DiskPartition disk : disks.all()) {
            double used = disk.usedBytes() / (double) Math.max(1, disk.totalBytes());
            boolean on = disk.mountPoint().equals(disks.picked());
            Color colour = used >= 0.95 ? MapSigns.ALERT : used >= 0.85 ? MapSigns.AMBER : MapSigns.GREEN;
            write(gc, cut(disk.mountPoint(), SMALL, label - 8), 0, y, on ? TEXT : MUTED, SMALL);
            double graph = half - label - 150;
            gc.setFill(RULE);
            gc.fillRect(label, Math.round(y) - 2, graph, 5);
            gc.setFill(faded(colour, on ? 1 : 0.6));
            gc.fillRect(label, Math.round(y) - 2, Math.max(1, graph * Math.min(1, used)), 5);
            // What it filled since the last visit, at the end of what is used.
            long more = disks.more().getOrDefault(disk.mountPoint(), 0L);
            double grown = more / (double) Math.max(1, disk.totalBytes()) * graph;
            if (grown >= 1) {
                gc.setFill(TEXT);
                gc.fillRect(label + graph * Math.min(1, used) - grown, Math.round(y) - 2, grown, 5);
            }
            writeTo(gc, Figures.percent(used * 100), label + graph + 44, y, on ? TEXT : MUTED, SMALL);
            writeTo(gc, t("{0} left", Figures.bytes(disk.availableBytes())), half, y, MUTED, SMALL);
            if (on && more > 50L << 20 && !disks.since().isEmpty()) {
                write(gc, t("{0} more since {1}", Figures.bytes(more), disks.since()), label, y + 15, TEXT, SMALL);
            }
            y += on && more > 50L << 20 && !disks.since().isEmpty() ? THIN + 13 : THIN;
        }
        rooms(gc, half + 40, w, t);
    }

    private void rooms(GraphicsContext gc, double x, double w, double t) {
        double y = 12 - offset();
        List<Space.Room> rooms = disks.rooms();
        if (rooms == null) {
            if (disks.reading()) {
                turning(gc, x + 5, y, t);
                write(gc, t("looking for what can be freed"), x + 18, y, MUTED, SMALL);
            }
            return;
        }
        long whole = rooms.stream().mapToLong(Space.Room::bytes).sum();
        write(gc, rooms.isEmpty() ? t("nothing to free here") : t("{0} can be freed", Figures.bytes(whole)), x, y, rooms.isEmpty() ? MUTED
                : MapSigns.GREEN, HEADING);
        double most = Math.max(1, rooms.stream().mapToLong(Space.Room::bytes).max().orElse(1));
        double names = rooms.stream().mapToDouble(one -> width(one.kind().words(), SMALL)).max().orElse(0) + 14;
        String verb = t("remove");
        double graph = Math.max(20, w - x - names - 70 - width(verb, SMALL) - 34);
        for (Space.Room room : rooms) {
            y += THIN;
            write(gc, room.kind().words(), x, y, TEXT, SMALL);
            gc.setFill(RULE);
            gc.fillRect(x + names, Math.round(y) - 2, graph, 5);
            gc.setFill(faded(MapSigns.GREEN, 0.7));
            gc.fillRect(x + names, Math.round(y) - 2, Math.max(1, graph * room.bytes() / most), 5);
            writeTo(gc, Figures.bytes(room.bytes()), x + names + graph + 66, y, TEXT, SMALL);
            double at = w - 8 - width(verb, SMALL);
            if (room.equals(disks.going())) {
                turning(gc, w - 20, y, t);
            } else if (disks.going() == null) {
                verb(gc, verb, at, y, MapSigns.CYAN, () -> onRoom.accept(room));
            } else {
                write(gc, verb, at, y, MapSigns.MUTED, SMALL);
            }
        }
    }

    private static void turning(GraphicsContext gc, double x, double y, double t) {
        gc.setStroke(MapSigns.CYAN);
        gc.setLineWidth(1.2);
        gc.strokeArc(x - 4, y - 4, 8, 8, -t * 260, 250, ArcType.OPEN);
    }
}
