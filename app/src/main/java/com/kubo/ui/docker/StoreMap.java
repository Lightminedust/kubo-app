package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.model.docker.Box;
import com.kubo.model.docker.DockerDisk;
import com.kubo.model.docker.DockerImage;
import com.kubo.model.docker.Yard;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import java.util.Comparator;
import java.util.List;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/**
 * What Docker keeps on the disk: the images and the volumes, how big each is and which containers use it. What nothing uses comes
 * first, with the way to take it off.
 */
final class StoreMap extends SideMap {

    interface Hands {
        void open(Box box);

        void update(Box box);

        void remove(DockerImage image);

        void removeUnused(List<DockerImage> images);

        void removeVolume(DockerDisk.Volume volume);

        void emptyCache(long freed);

        void free();
    }

    private static final double HEAD = 104;
    private static final double ROW = 40;
    private static final double GROUP = 40;
    private static final double GAP = 34;

    private Yard yard = Yard.EMPTY;
    private News news = News.NONE;
    private boolean measured;
    private boolean measuring;
    private String chosen = "";
    private Hands hands;
    private List<DockerImage> unused = List.of();
    private List<DockerImage> used = List.of();
    private List<DockerDisk.Volume> alone = List.of();
    private List<DockerDisk.Volume> kept = List.of();

    void setHands(Hands hands) {
        this.hands = hands;
    }

    void show(Yard yard, News news, boolean measured, boolean measuring) {
        this.yard = yard;
        this.news = news;
        this.measured = measured;
        this.measuring = measuring;
        Comparator<DockerImage> big = Comparator.comparingLong(DockerImage::own).reversed();
        unused = yard.disk().images().stream().filter(one -> DockerDisk.using(one, yard.boxes()).isEmpty()).sorted(big).toList();
        used = yard.disk().images().stream().filter(one -> !DockerDisk.using(one, yard.boxes()).isEmpty())
                .sorted(Comparator.comparingLong(DockerImage::sizeBytes).reversed()).toList();
        Comparator<DockerDisk.Volume> bigger = Comparator.comparingLong(DockerDisk.Volume::size).reversed();
        alone = yard.disk().volumes().stream().filter(one -> users(one).isEmpty()).sorted(bigger).toList();
        kept = yard.disk().volumes().stream().filter(one -> !users(one).isEmpty()).sorted(bigger).toList();
        paint();
    }

    void choose(Box box) {
        chosen = box == null ? "" : box.id();
        paint();
    }

    int count() {
        return yard.disk().images().size();
    }

    private List<Box> users(DockerDisk.Volume volume) {
        return yard.boxes().stream().filter(box -> box.facts().mounts().stream()
                .anyMatch(one -> one.isVolume() && one.volume().equals(volume.name()))).toList();
    }

    private List<Box> users(DockerImage image) {
        return DockerDisk.using(image, yard.boxes());
    }

    private static double tall(int first, int second) {
        return (first == 0 ? 0 : GROUP + first * ROW + 12) + (second == 0 ? 0 : GROUP + second * ROW);
    }

    @Override
    protected double content(double width) {
        return HEAD + Math.max(tall(unused.size(), used.size()), tall(alone.size(), kept.size())) + 6;
    }

    private Runnable can(Runnable act) {
        return hands == null ? null : act;
    }

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        double up = -offset();
        top(gc, w, up);
        double left = Math.round((w - GAP) * 0.6);
        double y = up + HEAD;
        if (!unused.isEmpty()) {
            long freed = unused.stream().mapToLong(DockerImage::own).sum();
            head(gc, t("images nobody uses"), MapSigns.AMBER, unused.size() + "  ·  " + BoxWords.size(freed), left, y + 12);
            wordTo(gc, t("delete all"), left, y + 12, MUTED, can(() -> hands.removeUnused(unused)));
            y += GROUP;
            for (DockerImage one : unused) {
                image(gc, one, List.of(), left, y + ROW / 2);
                y += ROW;
            }
            y += 12;
        }
        if (!used.isEmpty()) {
            head(gc, t("images"), FineSigns.VIOLET, String.valueOf(used.size()), left, y + 12);
            y += GROUP;
            for (DockerImage one : used) {
                image(gc, one, users(one), left, y + ROW / 2);
                y += ROW;
            }
        }
        double x = left + GAP;
        gc.save();
        gc.translate(x, 0);
        volumes(gc, x, w - x, up + HEAD);
        gc.restore();
    }

    /** All of it at once: what is used, what is not, and what is left on the server. */
    private void top(GraphicsContext gc, double w, double up) {
        DockerDisk disk = yard.disk();
        long free = disk.reclaimable(yard.boxes());
        long images = Math.max(0, disk.imagesSize() - free);
        long cache = Math.max(0, disk.cache());
        long lost = alone.stream().mapToLong(one -> Math.max(0, one.size())).sum();
        long volumes = Math.max(0, disk.volumesSize() - lost);
        long whole = images + volumes + lost + free + cache;
        BoxSigns.layers(gc, 36, up + 52, 62, 5, 5, FineSigns.VIOLET);
        double x = 92;
        double y = up + 22;
        double end = x + write(gc, whole > 0 ? BoxWords.size(whole) : "", x, y, TEXT, FineSigns.MANY) + 12;
        String on = measuring ? t("measuring") : yard.around().size() > 0 ? t("{0} left on the server", BoxWords.size(yard.around().free())) : "";
        write(gc, on, end, y + 2, MUTED, FineSigns.LINE);
        double right = w - wordTo(gc, t("free space"), w, y, free + cache > 0 ? MapSigns.AMBER : MUTED, can(() -> hands.free())) - 18;
        if (cache > 0) {
            wordTo(gc, t("empty the build cache"), right, y, MUTED, can(() -> hands.emptyCache(cache)));
        }
        double[] sizes = {images, volumes, free, lost, cache};
        Color[] colours = {FineSigns.VIOLET, MapSigns.CYAN, MapSigns.AMBER, MapSigns.AMBER, MapSigns.AMBER};
        String[] words = {t("images"), t("volumes"), t("unused images"), t("unused volumes"), t("build cache")};
        double at = x;
        double said = x;
        double room = w - x;
        for (int i = 0; i < sizes.length; i++) {
            if (sizes[i] <= 0 || whole <= 0) {
                continue;
            }
            double wide = Math.max(3, sizes[i] / whole * room - 3);
            gc.setFill(MapSigns.faded(colours[i], i < 3 ? 0.85 : i == 3 ? 0.6 : 0.4));
            gc.fillRect(at, up + 42, Math.min(wide, w - at), 12);
            String its = words[i] + " " + BoxWords.size((long) sizes[i]);
            double from = Math.max(said, Math.min(at, w - width(its, FineSigns.SAID)));
            if (from + width(its, FineSigns.SAID) <= w + 1) {
                write(gc, its, from, up + 66, i < 2 ? MUTED : colours[i], FineSigns.SAID);
                said = from + width(its, FineSigns.SAID) + 16;
            }
            at += wide + 3;
        }
        if (whole <= 0) {
            BoxSigns.ribs(gc, x, up + 42, room, 12, List.of(), 1, 6);
        }
    }

    private void image(GraphicsContext gc, DockerImage image, List<Box> users, double w, double y) {
        boolean nobody = users.isEmpty();
        boolean on = users.stream().anyMatch(one -> one.id().equals(chosen));
        if (on) {
            gc.setFill(PICKED);
            gc.fillRoundRect(-6, y - ROW / 2 + 1, w + 12, ROW - 2, 6, 6);
        }
        Color colour = nobody ? MapSigns.AMBER : FineSigns.VIOLET;
        BoxSigns.layers(gc, 13, y + 7, 26, 3, nobody ? 0 : 3, colour);
        double who = Math.round(w * 0.62);
        double size = who - 24;
        double room = size - width(BoxWords.size(image.sizeBytes()), FineSigns.LINE) - 50;
        String name = image.dangling() ? t("without a name") : BoxWords.program(image.repository());
        double end = 36 + write(gc, cut(name, FineSigns.STRONG, room), 36, y - 7, image.dangling() ? MUTED : TEXT, FineSigns.STRONG) + 8;
        if (!image.dangling()) {
            end += write(gc, cut(DockerWords.tags(image), FineSigns.LINE, 36 + room - end + 8), end, y - 7, MapSigns.DIM, FineSigns.LINE) + 8;
        }
        Box first = nobody ? null : users.get(0);
        if (first != null && news.newer(first)) {
            String newer = news.of(first).tag();
            if (end + 14 + width(newer, FineSigns.SAID) < size - 60) {
                BoxSigns.newer(gc, end + 4, y - 7, FineSigns.VIOLET);
                word(gc, newer, end + 14, y - 7, FineSigns.VIOLET, FineSigns.SAID, can(() -> hands.update(first)));
            }
        }
        long shared = image.sizeBytes() - image.own();
        String part = shared > 1_000_000 ? t("{0} shared", BoxWords.size(shared)) : "";
        writeTo(gc, BoxWords.size(image.sizeBytes()), size, part.isEmpty() ? y : y - 7, TEXT, FineSigns.LINE);
        writeTo(gc, part, size, y + 8, QUIET, FineSigns.SAID);
        if (!image.createdSince().isEmpty()) {
            write(gc, cut(DockerWords.age(image.createdSince()), FineSigns.SAID, size - width(part, FineSigns.SAID) - 48), 36, y + 8,
                    image.months() >= 6 ? MapSigns.AMBER : QUIET, FineSigns.SAID);
        }
        if (nobody) {
            write(gc, t("nobody"), who, y, MUTED, FineSigns.LINE);
            wordTo(gc, t("delete"), w, y, MUTED, can(() -> hands.remove(image)));
        } else {
            users(gc, users, who, y, w);
        }
    }

    private void volumes(GraphicsContext gc, double x, double w, double from) {
        double y = from;
        if (!alone.isEmpty()) {
            long lost = alone.stream().mapToLong(one -> Math.max(0, one.size())).sum();
            head(gc, t("volumes nobody uses"), MapSigns.AMBER, alone.size() + "  ·  " + BoxWords.size(lost), w, y + 12);
            y += GROUP;
            for (DockerDisk.Volume one : alone) {
                volume(gc, one, List.of(), x, w, y + ROW / 2);
                y += ROW;
            }
            y += 12;
        }
        if (!kept.isEmpty() || alone.isEmpty()) {
            head(gc, t("volumes"), MapSigns.CYAN, kept.isEmpty() ? "" : String.valueOf(kept.size()), w, y + 12);
            y += GROUP;
            if (kept.isEmpty()) {
                write(gc, measured ? t("none") : t("measuring"), 0, y, QUIET, FineSigns.SAID);
            }
            for (DockerDisk.Volume one : kept) {
                volume(gc, one, users(one), x, w, y + ROW / 2);
                y += ROW;
            }
        }
    }

    /** @param x where the column begins: the clicks are not moved with the drawing */
    private void volume(GraphicsContext gc, DockerDisk.Volume volume, List<Box> users, double x, double w, double y) {
        boolean nobody = users.isEmpty();
        BoxSigns.disc(gc, 0, y, nobody ? MapSigns.AMBER : MapSigns.CYAN);
        boolean nameless = volume.name().matches("[0-9a-f]{64}");
        String size = volume.size() < 0 ? "" : BoxWords.size(volume.size());
        double room = w - 26 - width(size, FineSigns.LINE) - 14;
        String name = nameless ? t("without a name") : volume.name();
        write(gc, cut(name, FineSigns.STRONG, room), 26, y - 7, nameless ? MUTED : TEXT, FineSigns.STRONG);
        writeTo(gc, size, w, y - 7, TEXT, FineSigns.LINE);
        if (nobody) {
            write(gc, nameless ? volume.name().substring(0, 12) : t("nobody"), 26, y + 8, MUTED, FineSigns.SAID);
            double wide = width(t("delete"), FineSigns.SAID);
            boolean hot = hands != null && hit(x + w - wide - 5, y - 2, wide + 10, 21, () -> hands.removeVolume(volume));
            writeTo(gc, t("delete"), w, y + 8, hot ? TEXT : MUTED, FineSigns.SAID);
            line(gc, w - wide, y + 17, w, y + 17, hot ? MUTED : FineSigns.UNDER);
        } else {
            Box first = users.get(0);
            String names = BoxWords.among(yard, first) + (users.size() > 1 ? "  +" + (users.size() - 1) : "");
            boolean hot = hands != null && hit(x + 24, y - 2, width(names, FineSigns.SAID) + 4, 19, () -> hands.open(first));
            write(gc, cut(names, FineSigns.SAID, w - 26), 26, y + 8, hot ? Color.WHITE : first.id().equals(chosen) ? MapSigns.CYAN : MUTED,
                    FineSigns.SAID);
        }
    }

    /** Those that run it: as many as there is room for, each a way to it. */
    private void users(GraphicsContext gc, List<Box> users, double x, double y, double w) {
        line(gc, x - 14, y, x - 4, y, FineSigns.HAIR);
        double at = x;
        for (int i = 0; i < users.size(); i++) {
            Box box = users.get(i);
            String name = BoxWords.among(yard, box);
            double left = i + 1 < users.size() ? 30 : 0;
            boolean fits = at + 30 + width(name, FineSigns.LINE) + left <= w;
            if (!fits && i > 0) {
                write(gc, "+" + (users.size() - i), at, y, QUIET, FineSigns.LINE);
                return;
            }
            String said = cut(name, FineSigns.LINE, w - at - 30 - left);
            double wide = 30 + width(said, FineSigns.LINE);
            boolean hot = hands != null && hit(at - 2, y - 12, wide + 4, 24, () -> hands.open(box));
            BoxSigns.tiny(gc, at, y, BoxWords.colour(box), BoxWords.share(yard, box), BoxWords.look(box, hot));
            write(gc, said, at + 28, y, hot ? Color.WHITE : MapSigns.DIM, FineSigns.LINE);
            at += wide + 16;
        }
    }
}
