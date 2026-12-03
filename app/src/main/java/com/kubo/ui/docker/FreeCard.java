package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.model.docker.DockerContainer;
import com.kubo.model.docker.DockerDisk;
import com.kubo.model.docker.DockerImage;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Pulse;
import com.kubo.ui.scope.Format;
import javafx.scene.control.Button;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Room on the disk: what nothing uses, each kind to be taken or left, with the disk drawn as it would be after. Only
 * what is listed here goes, never what appeared since. Volumes are not here: what they hold cannot be made again.
 */
final class FreeCard extends KuboCard {

    enum Part { LEFTOVERS, UNUSED, CACHE, STOPPED }

    /** What goes, by name: nothing the card did not show. */
    record Taken(List<DockerImage> images, List<DockerContainer> stopped, boolean cache) {
    }

    private final DiskCut cut = new DiskCut();
    private final Pulse pulse = new Pulse();
    private final BiConsumer<Taken, Consumer<String>> onGo;
    private final Set<Part> picked = EnumSet.noneOf(Part.class);
    private DockerDisk disk = DockerDisk.EMPTY;
    private List<DockerContainer> containers = List.of();
    private Button go;

    /** @param onGo receives what to take, and a callback for null once done or for what went wrong */
    FreeCard(BiConsumer<Taken, Consumer<String>> onGo, Runnable onClose) {
        super(Glyph.Kind.TRASH, AMBER, t("free space"), "", onClose);
        this.onGo = onGo;
        setMark(t("disk"));
        setPrefWidth(620);
        pulse.setText(t("measuring"));
        pulse.setRunning(true);
        add(pulse);
        secondary(t("close"), onClose);
    }

    /** What is on the disk, once Docker has measured it. */
    void show(DockerDisk disk, List<DockerContainer> containers) {
        this.disk = disk;
        this.containers = containers;
        pulse.setRunning(false);
        clearBody();
        List<Option<Part>> options = new ArrayList<>();
        List<DockerImage> leftovers = leftovers();
        if (!leftovers.isEmpty()) {
            options.add(new Option<>(Part.LEFTOVERS, Glyph.Kind.BOX, t("leftovers of builds"), counted(leftovers.size(),
                    size(leftovers)), AMBER));
            picked.add(Part.LEFTOVERS);
        }
        List<DockerImage> unused = unused();
        if (!unused.isEmpty()) {
            options.add(new Option<>(Part.UNUSED, Glyph.Kind.BOX, t("images nobody uses"), counted(unused.size(),
                    size(unused)), AMBER));
        }
        if (disk.full() && disk.idle() > 0) {
            options.add(new Option<>(Part.CACHE, Glyph.Kind.WRENCH, t("build cache"), Format.bytes(disk.idle()), AMBER));
            picked.add(Part.CACHE);
        }
        List<DockerContainer> stopped = stopped();
        if (!stopped.isEmpty()) {
            options.add(new Option<>(Part.STOPPED, Glyph.Kind.TERMINAL, t("stopped containers"), names(stopped), RED));
        }
        if (options.isEmpty()) {
            cut.show(total(), List.of());
            pin(cut);
            showBody(false);
            say(Tone.DONE, t("nothing to free"));
            return;
        }
        pin(cut);
        section(t("what goes"), new Toggles<>(options, picked, (part, on) -> {
            if (on) {
                picked.add(part);
            } else {
                picked.remove(part);
            }
            draw();
        }));
        go = primary(t("free it"), this::send);
        draw();
    }

    private void draw() {
        List<DiskCut.Slice> taken = new ArrayList<>();
        if (picked.contains(Part.LEFTOVERS)) {
            taken.add(new DiskCut.Slice(t("leftovers of builds"), size(leftovers())));
        }
        if (picked.contains(Part.UNUSED)) {
            taken.add(new DiskCut.Slice(t("images nobody uses"), size(unused())));
        }
        if (picked.contains(Part.CACHE)) {
            taken.add(new DiskCut.Slice(t("build cache"), disk.idle()));
        }
        cut.show(total(), taken);
        if (go != null) {
            go.setDisable(picked.isEmpty());
        }
    }

    private void send() {
        List<DockerImage> images = new ArrayList<>();
        if (picked.contains(Part.LEFTOVERS)) {
            images.addAll(leftovers());
        }
        if (picked.contains(Part.UNUSED)) {
            images.addAll(unused());
        }
        go.setDisable(true);
        say(Tone.WORKING, t("sending"));
        onGo.accept(new Taken(images, picked.contains(Part.STOPPED) ? stopped() : List.of(),
                picked.contains(Part.CACHE)), trouble -> {
            if (trouble != null) {
                go.setDisable(false);
                say(Tone.PROBLEM, trouble);
            }
        });
    }

    /** Only for the previews: one more kind picked. */
    void pickForPreview(Part part) {
        picked.add(part);
        draw();
    }

    private long total() {
        return disk.imagesSize() + disk.volumesSize() + Math.max(0, disk.cache());
    }

    private List<DockerImage> leftovers() {
        return disk.images().stream().filter(image -> image.dangling() && DockerDisk.using(image, containers).isEmpty())
                .toList();
    }

    private List<DockerImage> unused() {
        return disk.images().stream().filter(image -> !image.dangling() && DockerDisk.using(image, containers)
                .isEmpty()).toList();
    }

    private List<DockerContainer> stopped() {
        return containers.stream().filter(one -> one.state().canStart()).toList();
    }

    private static long size(List<DockerImage> images) {
        return images.stream().mapToLong(DockerImage::own).sum();
    }

    private static String counted(int count, long size) {
        return count + "  ·  " + Format.bytes(size);
    }

    private static String names(List<DockerContainer> stopped) {
        String first = stopped.stream().limit(3).map(DockerContainer::name).reduce((a, b) -> a + ", " + b).orElse("");
        return stopped.size() > 3 ? first + "  +" + (stopped.size() - 3) : first;
    }
}
