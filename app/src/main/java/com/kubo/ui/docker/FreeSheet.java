package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.DockerContainer;
import com.kubo.model.docker.DockerDisk;
import com.kubo.model.docker.DockerImage;
import com.kubo.ui.Sheet;
import java.util.ArrayList;
import java.util.List;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.layout.VBox;

/** Room on the disk: each kind of thing nothing uses, to be taken or left. */
final class FreeSheet extends Sheet {

    /** @param images only for those that are images */
    private record Part(String name, String said, long size, List<DockerImage> images, List<String> stopped, boolean cache, Check check) {
    }

    private final YardDesk desk;
    private final DiskCut cut = new DiskCut();
    private final List<Part> parts = new ArrayList<>();
    private DockerDisk disk = DockerDisk.EMPTY;

    FreeSheet(YardDesk desk) {
        super(t("free space"), desk::hide);
        this.desk = desk;
        pin(cut);
        cut.show(disk, List.of());
        primary(t("free it"), this::go).setDisable(true);
        say(Tone.WORKING, t("measuring"));
    }

    /** Has Docker measure its disk now: what goes is what is not used at this moment. */
    void measure() {
        if (desk.docker() == null) {
            return;
        }
        desk.reader().opened().execute(() -> {
            try {
                List<DockerContainer> containers = desk.docker().containers();
                DockerDisk read = desk.docker().disk();
                Platform.runLater(() -> {
                    desk.reader().disk(read);
                    show(read, containers.stream().map(this::known).toList());
                });
            } catch (RuntimeException e) {
                Platform.runLater(() -> say(Tone.PROBLEM, YardReader.reason(e)));
            }
        });
    }

    /** One that is there now, with what was already read of it. */
    private Box known(DockerContainer container) {
        Box before = desk.yard().box(container.id());
        return new Box(container, before == null ? Box.unknown(container) : before.facts());
    }

    static long total(DockerDisk disk) {
        return disk.imagesSize() + disk.volumesSize() + Math.max(0, disk.cache());
    }

    void show(DockerDisk read, List<Box> boxes) {
        disk = read;
        parts.clear();
        List<DockerImage> free = read.images().stream().filter(image -> DockerDisk.using(image, boxes).isEmpty()).toList();
        images(t("leftovers of builds"), free.stream().filter(DockerImage::dangling).toList(), true);
        images(t("images nobody uses"), free.stream().filter(image -> !image.dangling()).toList(), false);
        if (read.full() && read.idle() > 0) {
            part(t("build cache"), BoxWords.size(read.idle()), read.idle(), List.of(), List.of(), true, true);
        }
        List<DockerContainer> stopped = boxes.stream().map(Box::container).filter(one -> one.state().canStart()).toList();
        if (!stopped.isEmpty()) {
            String first = String.join(", ", stopped.stream().limit(3).map(DockerContainer::name).toList());
            part(t("stopped containers"), stopped.size() > 3 ? first + " +" + (stopped.size() - 3) : first, 0, List.of(),
                    stopped.stream().map(DockerContainer::id).toList(), false, false);
        }
        clearBody();
        say(parts.isEmpty() ? Tone.DONE : Tone.NOTE, parts.isEmpty() ? t("nothing to free") : "");
        if (!parts.isEmpty()) {
            List<Node> lines = new ArrayList<>();
            for (Part one : parts) {
                lines.add(line(one.check(), quiet(one.said())));
            }
            VBox all = lines(lines);
            section(t("what goes"), all);
        }
        draw();
    }

    private void images(String name, List<DockerImage> images, boolean on) {
        long size = images.stream().mapToLong(DockerImage::own).sum();
        if (!images.isEmpty()) {
            part(name, images.size() + "  ·  " + BoxWords.size(size), size, images, List.of(), false, on);
        }
    }

    private void part(String name, String said, long size, List<DockerImage> images, List<String> stopped, boolean cache, boolean on) {
        parts.add(new Part(name, said, size, images, stopped, cache, new Check(name, "", on, value -> draw())));
    }

    private void draw() {
        List<Part> taken = parts.stream().filter(one -> one.check().on()).toList();
        cut.show(disk, taken.stream().map(one -> new DiskCut.Slice(one.name(), one.size(), one.cache() ? DiskCut.Of.CACHE : DiskCut.Of.IMAGES))
                .toList());
        primaryButton().setDisable(taken.isEmpty());
    }

    static List<String> references(List<DockerImage> images) {
        return images.stream().flatMap(image -> image.names().stream()).toList();
    }

    private void go() {
        List<Part> taken = parts.stream().filter(one -> one.check().on()).toList();
        long before = total(disk);
        desk.withRoot(() -> {
            body().setDisable(true);
            primaryButton().setDisable(true);
            say(Tone.WORKING, t("sending"));
            desk.busy(+1, t("free space"));
            desk.reader().opened().execute(() -> {
                String why = null;
                DockerDisk after = null;
                try {
                    for (Part one : taken) {
                        CommandEntry entry = one.cache() ? desk.docker().pruneCache() : one.stopped().isEmpty()
                                ? desk.docker().removeImages(references(one.images())) : desk.docker().removeStopped(one.stopped());
                        why = why == null && !entry.success() ? DockerWords.problem(entry) : why;
                    }
                    after = desk.docker().disk();
                } catch (RuntimeException e) {
                    why = why == null ? YardReader.reason(e) : why;
                }
                DockerDisk now = after;
                String trouble = why;
                Platform.runLater(() -> over(now, trouble, before));
            });
        }, () -> say(Tone.PROBLEM, t("needs root")));
    }

    private void over(DockerDisk now, String trouble, long before) {
        desk.busy(-1, null);
        body().setDisable(false);
        String freed = now == null ? "" : t("{0} freed", BoxWords.size(Math.max(0, before - total(now))));
        if (now != null) {
            desk.reader().disk(now);
        }
        if (trouble == null) {
            desk.hide(this);
            desk.say(true, freed);
        } else {
            primaryButton().setDisable(false);
            say(Tone.PROBLEM, trouble);
            desk.say(false, trouble);
        }
        desk.refresh();
    }
}
