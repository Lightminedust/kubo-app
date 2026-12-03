package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.model.docker.DockerContainer;
import com.kubo.model.docker.DockerDisk;
import com.kubo.model.docker.DockerImage;
import com.kubo.ui.Fibers;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.Heart;
import com.kubo.ui.KuboCard;
import com.kubo.ui.scope.Format;
import javafx.geometry.VPos;
import javafx.scene.Cursor;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Stop;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;

import java.util.ArrayList;
import java.util.List;

/**
 * Docker's disk, as a core drilled through it: a column whose strata are the images, as thick as what they weigh, then
 * the volumes and the build cache. From each stratum a thin line to what it is, and from there to the containers made
 * from it. What nothing uses is amber, with what removing it would free; the sum of it stands on top.
 */
final class ImagesMap extends Flow {

    /** What a click asks for. */
    interface Hands {
        void pick(DockerContainer container);

        void remove(DockerImage image);

        void removeUnused(List<DockerImage> images, long freed);

        void removeVolume(DockerDisk.Volume volume);

        void emptyCache(long freed);
    }

    private static final double HEAD = 82;
    private static final double ROW = 46;
    private static final double TITLE = 30;
    private static final double CORE_X = 6;
    private static final double CORE_W = 46;
    private static final double TEXT_X = 124;
    private static final int OLD = 6;
    private static final Font NAME = Font.font("Consolas", FontWeight.BOLD, 12.5);
    private static final Font BIG = Font.font("Consolas", FontWeight.BOLD, 19);
    private static final Color RULE = Color.web("#24242f");
    private static final Color HOVER = Color.rgb(255, 255, 255, 0.022);

    private record Hit(double x0, double y0, double x1, double y1, Runnable act) {
        boolean holds(double x, double y) {
            return x >= x0 && x <= x1 && y >= y0 && y <= y1;
        }
    }

    /** One thing on the disk, with where its line stands. */
    private record Layer(DockerImage image, DockerDisk.Volume volume, boolean cache, long size, List<DockerContainer> users,
                         boolean unused, double y) {
    }

    private DockerDisk disk = DockerDisk.EMPTY;
    private List<DockerContainer> containers = List.of();
    private boolean read;
    private boolean measuring;
    private boolean canAct;
    private Hands hands;
    private boolean volumesShown;
    private final List<Hit> hits = new ArrayList<>();
    private double offset;
    private double pointerX = -1;
    private double pointerY = -1;

    ImagesMap() {
        super(200, false);
        getStyleClass().remove("kdiagram");
        setMinSize(0, 0);
        setOnMouseMoved(event -> {
            pointerX = event.getX();
            pointerY = event.getY();
            setCursor(hitAt(pointerX, pointerY) == null ? Cursor.DEFAULT : Cursor.HAND);
            paint();
        });
        setOnMouseExited(event -> {
            pointerX = -1;
            pointerY = -1;
            paint();
        });
        setOnScroll(event -> {
            scrollTo(offset - event.getDeltaY());
            event.consume();
            paint();
        });
        setOnMouseClicked(event -> {
            Hit hit = hitAt(event.getX(), event.getY());
            if (hit != null) {
                hit.act().run();
            }
        });
    }

    void setHands(Hands hands, boolean canAct) {
        this.hands = hands;
        this.canAct = canAct;
    }

    /** The sizes are being measured: what is drawn is already true, its shares are not known yet. */
    void setMeasuring(boolean measuring) {
        this.measuring = measuring;
        paint();
    }

    void show(DockerDisk disk, List<DockerContainer> containers) {
        this.disk = disk;
        this.containers = List.copyOf(containers);
        this.read = true;
        scrollTo(offset);
        paint();
    }

    /** Who runs now; the disk itself is measured far less often. */
    void setContainers(List<DockerContainer> containers) {
        this.containers = List.copyOf(containers);
        paint();
    }

    /** Only for the previews: the volumes out. */
    void unfoldForPreview() {
        volumesShown = true;
        scrollTo(content());
        paint();
    }

    private void scrollTo(double wanted) {
        offset = Fibers.clamp(wanted, 0, Math.max(0, content() - getHeight()));
    }

    @Override
    protected void layoutChildren() {
        scrollTo(offset);
        super.layoutChildren();
    }

    private Hit hitAt(double x, double y) {
        for (Hit hit : List.copyOf(hits)) {
            if (hit.holds(x, y)) {
                return hit;
            }
        }
        return null;
    }

    private double content() {
        List<Layer> layers = layers();
        return (layers.isEmpty() ? HEAD : layers.get(layers.size() - 1).y() + ROW) + 16
                + (disk.full() && !disk.volumes().isEmpty() && !volumesShown ? TITLE : 0);
    }

    private List<Layer> layers() {
        List<Layer> layers = new ArrayList<>();
        double y = HEAD;
        for (DockerImage image : disk.images()) {
            List<DockerContainer> users = DockerDisk.using(image, containers);
            layers.add(new Layer(image, null, false, image.sizeBytes(), users, users.isEmpty(), y));
            y += ROW;
        }
        if (disk.full()) {
            if (disk.cache() > 0) {
                layers.add(new Layer(null, null, true, disk.cache(), List.of(), disk.idle() > 0, y));
                y += ROW;
            }
            if (!disk.volumes().isEmpty()) {
                y += TITLE;
                if (volumesShown) {
                    for (DockerDisk.Volume volume : disk.volumes()) {
                        layers.add(new Layer(null, volume, false, Math.max(0, volume.size()), List.of(),
                                volume.links() == 0, y));
                        y += ROW;
                    }
                }
            }
        }
        return layers;
    }

    // Drawing

    @Override
    protected void paint(GraphicsContext gc, double w, double h, double t) {
        hits.clear();
        if (!read) {
            write(gc, t("reading"), CORE_X, 20, QUIET, SMALL);
            return;
        }
        List<Layer> layers = layers();
        head(gc, w);
        if (disk.images().isEmpty()) {
            write(gc, t("no image"), CORE_X, HEAD + 20, QUIET, SMALL);
        }
        gc.save();
        gc.beginPath();
        gc.rect(0, HEAD - 4, w, h - HEAD + 4);
        gc.closePath();
        gc.clip();
        core(gc, layers, w, h);
        if (disk.full() && !disk.volumes().isEmpty()) {
            volumesTitle(gc, layers, w);
        }
        gc.restore();
        double content = content();
        if (content > h + 1) {
            double track = h - HEAD;
            double size = Math.max(24, track * track / (content - HEAD));
            gc.setFill(Color.web("#262633"));
            gc.fillRect(w - 4, HEAD + (track - size) * Math.min(1, offset / Math.max(1, content - h)), 4, size);
        }
    }

    /** What Docker takes, what of it nothing uses, and the one click that gives it back. */
    private void head(GraphicsContext gc, double w) {
        long images = disk.imagesSize();
        long volumes = disk.volumesSize();
        long cache = Math.max(0, disk.cache());
        long all = images + volumes + cache;
        long unused = disk.reclaimable(containers);
        String total = Format.bytes(all);
        write(gc, total, CORE_X, 16, TEXT, BIG);
        double x = CORE_X + width(total, BIG) + 16;
        String what = disk.images().size() == 1 ? t("1 image") : t("{0} images", disk.images().size());
        write(gc, what, x, 17, MUTED, SMALL);
        x += width(what, SMALL) + 18;
        if (measuring) {
            write(gc, t("measuring"), x, 17, QUIET, SMALL);
        }
        // The share of each, on one line.
        double bar = w - CORE_X - 14;
        double y = 42;
        gc.setFill(RULE);
        gc.fillRect(CORE_X, y, bar, 3);
        double at = CORE_X;
        at = part(gc, at, y, bar, all, images - Math.min(images, unused), Heart.LILAC);
        at = part(gc, at, y, bar, all, Math.min(images, unused), KuboCard.AMBER);
        at = part(gc, at, y, bar, all, volumes, Heart.ICE);
        part(gc, at, y, bar, all, cache, Heart.BLUE);
        // What each colour is, under it.
        double said = CORE_X;
        said = legend(gc, said, t("images"), images - Math.min(images, unused), Heart.LILAC);
        said = legend(gc, said, com.kubo.i18n.Words.context("images", "unused"), Math.min(images, unused), KuboCard.AMBER);
        if (disk.full()) {
            said = legend(gc, said, t("volumes"), volumes, Heart.ICE);
            legend(gc, said, t("build cache"), cache, Heart.BLUE);
        }

        if (unused > 0) {
            List<DockerImage> spare = disk.images().stream().filter(image -> DockerDisk.using(image, containers)
                    .isEmpty()).toList();
            String words = t("{0} of it unused", Format.bytes(unused));
            String verb = t("free it");
            double right = w - 14;
            if (canAct) {
                verb(gc, verb, right - width(verb, SMALL), 17, KuboCard.AMBER, () -> hands.removeUnused(spare, unused));
                right -= width(verb, SMALL) + 14;
            }
            write(gc, words, right - width(words, SMALL), 17, KuboCard.AMBER, SMALL);
        }
    }

    private static double legend(GraphicsContext gc, double x, String what, long size, Color colour) {
        if (size <= 0) {
            return x;
        }
        gc.setFill(colour);
        gc.fillOval(x, 57.5, 5, 5);
        write(gc, what, x + 10, 60, MUTED, SMALL);
        x += 10 + width(what, SMALL) + 6;
        String bytes = Format.bytes(size);
        write(gc, bytes, x, 60, TEXT, SMALL);
        return x + width(bytes, SMALL) + 18;
    }

    private static double part(GraphicsContext gc, double x, double y, double bar, long all, long size, Color colour) {
        if (size <= 0 || all <= 0) {
            return x;
        }
        double wide = Math.max(2, bar * size / all);
        gc.setFill(colour.deriveColor(0, 1, 1, 0.8));
        gc.fillRect(x, y, wide - 1, 3);
        return x + wide;
    }

    /** The column of strata, and the line each one gives. */
    private void core(GraphicsContext gc, List<Layer> layers, double w, double h) {
        if (layers.isEmpty()) {
            return;
        }
        // The column stays whole in sight while the rows go by.
        double top = HEAD + 6;
        double tall = Math.max(60, Math.min(h - HEAD - 14, layers.get(layers.size() - 1).y() + ROW - HEAD - 12));
        long all = Math.max(1, layers.stream().mapToLong(Layer::size).sum());
        // Thin ones stay seen; the rest is shared out by weight.
        double least = Math.min(7, tall / layers.size());
        double free = Math.max(0, tall - least * layers.size());
        double y = top;
        for (Layer layer : layers) {
            double thick = least + free * layer.size() / all;
            Color colour = colour(layer);
            boolean hot = pointerY >= HEAD && pointerY >= layer.y() - offset && pointerY < layer.y() - offset + ROW;
            gc.setFill(new LinearGradient(CORE_X, 0, CORE_X + CORE_W, 0, false, CycleMethod.NO_CYCLE,
                    new Stop(0, colour.deriveColor(0, 1, 1, hot ? 0.16 : 0.05)),
                    new Stop(1, colour.deriveColor(0, 1, 1, hot ? 0.5 : 0.28))));
            gc.fillRect(CORE_X, y, CORE_W, thick - 1);
            gc.setStroke(colour.deriveColor(0, 1, 1, hot ? 1 : 0.6));
            gc.setLineWidth(1);
            gc.strokeLine(CORE_X, Math.round(y) + 0.5, CORE_X + CORE_W, Math.round(y) + 0.5);
            // A stratum nobody stands on is drawn with a broken edge.
            double rowY = layer.y() - offset + ROW / 2;
            if (rowY < HEAD - ROW / 2 || rowY > h + ROW / 2) {
                y += thick;
                continue;
            }
            gc.beginPath();
            gc.moveTo(CORE_X + CORE_W, y + thick / 2);
            gc.bezierCurveTo(CORE_X + CORE_W + 34, y + thick / 2, TEXT_X - 50, rowY, TEXT_X - 34, rowY);
            if (layer.unused()) {
                gc.setLineDashes(3, 3);
            }
            gc.stroke();
            gc.setLineDashes();
            row(gc, layer, rowY, w, hot);
            y += thick;
        }
        gc.setStroke(RULE);
        gc.strokeLine(CORE_X, Math.round(y) + 0.5, CORE_X + CORE_W, Math.round(y) + 0.5);
    }

    private static Color colour(Layer layer) {
        return layer.unused() ? KuboCard.AMBER : layer.volume() != null ? Heart.ICE : layer.cache() ? Heart.BLUE
                : Heart.LILAC;
    }

    private void row(GraphicsContext gc, Layer layer, double y, double w, boolean hot) {
        if (hot) {
            gc.setFill(HOVER);
            gc.fillRect(TEXT_X - 40, y - ROW / 2 + 2, w - TEXT_X + 30, ROW - 4);
        }
        Color colour = colour(layer);
        Glyph.Kind sign = layer.volume() != null ? Glyph.Kind.FOLDER : layer.cache() ? Glyph.Kind.WRENCH
                : Glyph.Kind.BOX;
        sign(gc, sign, TEXT_X - 28, y - 8, 16, colour);

        double sizeX = TEXT_X + Math.max(150, Math.min(290, (w - TEXT_X) * 0.42));
        double room = sizeX - TEXT_X - 14;
        String name;
        String under;
        Color underInk = QUIET;
        if (layer.image() != null) {
            DockerImage image = layer.image();
            name = image.dangling() ? t("untagged") : image.reference().endsWith(":latest")
                    ? image.repository() : image.reference();
            String age = DockerWords.age(image.createdSince());
            boolean old = image.months() >= OLD;
            under = age;
            if (image.unique() >= 0 && image.sizeBytes() - image.unique() > 1 << 20) {
                under += "  ·  " + t("shares {0}", Format.bytes(image.sizeBytes() - image.unique()));
            }
            if (image.dangling() && width(under, SMALL) + 90 < room) {
                under += "  ·  " + image.shortId();
            }
            underInk = old ? KuboCard.AMBER : QUIET;
        } else if (layer.cache()) {
            name = t("build cache");
            under = disk.idle() > 0 ? t("{0} idle", Format.bytes(disk.idle())) : t("in use");
        } else {
            name = layer.volume().name().matches("[0-9a-f]{64}") ? layer.volume().name().substring(0, 12)
                    : layer.volume().name();
            under = t("volume");
        }
        write(gc, cut(name, NAME, room), TEXT_X, y - 8, layer.unused() && layer.image() != null
                && layer.image().dangling() ? MUTED : TEXT, NAME);
        write(gc, cut(under, SMALL, room), TEXT_X, y + 8, underInk, SMALL);

        String size = Format.bytes(layer.size());
        write(gc, size, sizeX, y, TEXT, LABEL);
        double usersX = sizeX + 88;
        users(gc, layer, usersX, y, w);
    }

    /** Who stands on it: a line to each container, or that nobody does and the way to remove it. */
    private void users(GraphicsContext gc, Layer layer, double x, double y, double w) {
        if (layer.unused()) {
            String words = layer.cache() ? "" : t("nobody");
            gc.setStroke(KuboCard.AMBER.deriveColor(0, 1, 1, 0.5));
            gc.setLineWidth(1);
            gc.setLineDashes(3, 3);
            gc.strokeLine(x - 24, Math.round(y) + 0.5, x - 6, Math.round(y) + 0.5);
            gc.setLineDashes();
            double at = x;
            if (!words.isEmpty()) {
                write(gc, words, at, y, KuboCard.AMBER, SMALL);
                at += width(words, SMALL) + 14;
            }
            if (canAct) {
                Runnable act = layer.image() != null ? () -> hands.remove(layer.image())
                        : layer.cache() ? () -> hands.emptyCache(disk.idle()) : () -> hands.removeVolume(layer.volume());
                verb(gc, layer.cache() ? com.kubo.i18n.Words.context("log", "empty") : t("delete"), at, y, KuboCard.RED,
                        act);
            }
            return;
        }
        if (layer.volume() != null) {
            int links = layer.volume().links();
            write(gc, links < 0 ? "—" : links == 1 ? t("1 container") : t("{0} containers", links), x, y, MUTED, SMALL);
            return;
        }
        if (layer.cache()) {
            return;
        }
        List<DockerContainer> users = layer.users();
        int shown = Math.min(users.size() > 2 ? 1 : 2, users.size());
        double spread = shown == 1 ? 0 : 18;
        for (int i = 0; i < shown; i++) {
            DockerContainer user = users.get(i);
            double at = y + (i - (shown - 1) / 2.0) * spread;
            Color colour = DockerWords.colour(user);
            gc.setStroke(colour.deriveColor(0, 1, 1, 0.6));
            gc.setLineWidth(1);
            gc.beginPath();
            gc.moveTo(x - 26, y);
            gc.bezierCurveTo(x - 16, y, x - 16, at, x - 4, at);
            gc.stroke();
            gc.setFill(WELL);
            gc.fillOval(x - 3, at - 3.5, 7, 7);
            gc.strokeOval(x - 2.5, at - 3, 6, 6);
            String name = cut(user.name() + (i == shown - 1 && users.size() > shown ? "  +" + (users.size() - shown)
                    : ""), SMALL, w - x - 24);
            double wide = width(name, SMALL);
            Hit hit = new Hit(x - 6, at - 9, x + 12 + wide, at + 9, () -> hands.pick(user));
            write(gc, name, x + 12, at, hit.holds(pointerX, pointerY) ? Color.WHITE : TEXT, SMALL);
            hits.add(hit);
        }
    }

    private void volumesTitle(GraphicsContext gc, List<Layer> layers, double w) {
        long before = layers.stream().filter(layer -> layer.volume() == null).count();
        double y = HEAD + before * ROW + TITLE / 2 - offset;
        long spare = disk.volumes().stream().filter(volume -> volume.links() == 0).count();
        String words = t("volumes");
        write(gc, words, TEXT_X - 28, y, KuboCard.RED, SMALL);
        double x = TEXT_X - 28 + width(words, SMALL) + 8;
        String count = disk.volumes().size() + "  ·  " + Format.bytes(disk.volumesSize());
        write(gc, count, x, y, QUIET, SMALL);
        x += width(count, SMALL) + 12;
        if (spare > 0) {
            String lone = spare == 1 ? t("1 unused") : t("{0} unused", spare);
            write(gc, lone, x, y, KuboCard.AMBER, SMALL);
            x += width(lone, SMALL) + 12;
        }
        String verb = volumesShown ? t("hide") : t("show");
        double vx = w - 16 - width(verb, SMALL);
        gc.setStroke(RULE);
        gc.setLineWidth(1);
        gc.strokeLine(x, Math.round(y) + 0.5, vx - 12, Math.round(y) + 0.5);
        verb(gc, verb, vx, y, TEXT, () -> {
            volumesShown = !volumesShown;
            scrollTo(offset);
            paint();
        });
    }

    private void verb(GraphicsContext gc, String words, double x, double y, Color colour, Runnable act) {
        double wide = width(words, SMALL);
        Hit hit = new Hit(x - 5, y - 10, x + wide + 5, y + 11, act);
        boolean hot = hit.holds(pointerX, pointerY);
        write(gc, words, x, y, hot ? colour : MUTED, SMALL);
        gc.setStroke(hot ? colour : RULE);
        gc.setLineWidth(1);
        gc.strokeLine(x, y + 8.5, x + wide, y + 8.5);
        hits.add(hit);
    }

    private static void write(GraphicsContext gc, String words, double x, double y, Color colour, Font font) {
        gc.setTextAlign(TextAlignment.LEFT);
        gc.setTextBaseline(VPos.CENTER);
        gc.setFont(font);
        gc.setFill(colour);
        gc.fillText(words, x, y);
    }

    private static String cut(String words, Font font, double room) {
        if (width(words, font) <= room) {
            return words;
        }
        String kept = words;
        while (kept.length() > 1 && width(kept + "…", font) > room) {
            kept = kept.substring(0, kept.length() - 1);
        }
        return room < 14 ? "" : kept + "…";
    }
}
