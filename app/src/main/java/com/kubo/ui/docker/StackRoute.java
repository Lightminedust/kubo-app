package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.ComposeCommands.Doing;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.Moment;
import com.kubo.model.docker.Mount;
import com.kubo.model.docker.Stack;
import com.kubo.model.docker.Stack.Access;
import com.kubo.model.docker.Stack.Fit;
import com.kubo.model.docker.Stack.Service;
import com.kubo.model.docker.Stack.Tool;
import com.kubo.model.docker.Yard;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/** One stack: its file and what that says against what runs, what it takes of the server, its services one by one, and what happened. */
final class StackRoute extends SideMap {

    /**
     * What is known of it.
     *
     * @param stack   its file against its containers, null while that is read
     * @param doing   what each service is at, while something is done to the stack
     * @param reading its file is being read again
     */
    record Seen(String name, Stack stack, Yard yard, Map<String, Doing> doing, News news, List<Moment> moments, boolean reading) {
        List<Box> own() {
            return yard.of(name);
        }
    }

    private static final double SERVICE = 32;
    private static final double BLOCK = 78;
    private static final double FILE = 21;
    private static final double SAID = 16;
    private static final int MOST_FILES = 3;
    private static final int FEWEST = 2;
    private static final int MOST = 14;
    private static final Color SHADE = Color.web("#101019");

    private Seen seen;
    private StackHands hands;

    void setHands(StackHands hands) {
        this.hands = hands;
    }

    void show(Seen now) {
        boolean other = seen == null || now == null || !seen.name().equals(now.name());
        seen = now;
        if (other) {
            scrollTo(0);
        }
        paint();
    }

    private Runnable can(Runnable act) {
        return hands == null ? null : act;
    }

    private List<String> files() {
        return seen.stack() == null ? List.of() : seen.stack().files();
    }

    /** What keeps the file from being applied, then what it lacks. */
    private List<String> problems() {
        Stack stack = seen.stack();
        if (stack == null) {
            return List.of();
        }
        List<String> all = new ArrayList<>();
        if (stack.access() == Access.ELSEWHERE) {
            all.add(t("its file is not on this server"));
        } else if (stack.access() == Access.CLOSED) {
            all.add(t("its file is closed to this account"));
        } else if (stack.tool() == Tool.NONE && stack.started()) {
            all.add(t("no compose on this server"));
        } else if (!stack.problem().isEmpty()) {
            all.add(t("compose refuses the file") + ": " + stack.problem());
        }
        if (!stack.unset().isEmpty()) {
            all.add(stack.unset().size() == 1 ? t("{0} has no value", stack.unset().get(0))
                    : t("{0} have no value", String.join(", ", stack.unset())));
        }
        return all.stream().flatMap(words -> wrapped(words, FineSigns.LINE, getWidth(), 4, " :/,").stream()).toList();
    }

    private double block() {
        int files = Math.max(1, Math.min(MOST_FILES, files().size()));
        List<String> problems = problems();
        return 25 + 21 + (files - 1) * FILE + (problems.isEmpty() ? 0 : 5 + problems.size() * SAID) + 19;
    }

    private double services() {
        return block() + BLOCK + 24;
    }

    private int many() {
        return seen.stack() == null ? seen.own().size() : seen.stack().services().size();
    }

    private double under() {
        return services() + TITLE + 2 + Math.max(1, many()) * SERVICE + 8;
    }

    private int lines(double h) {
        return (int) Math.max(FEWEST, Math.min(MOST, Math.floor((h - under() - 26) / 17)));
    }

    @Override
    protected double content(double width) {
        return seen == null ? 0 : under() + 26 + Math.max(1, Math.min(seen.moments().size(), lines(getHeight()))) * 17;
    }

    // Drawing

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        if (seen == null) {
            return;
        }
        double up = -Math.round(offset());
        title(gc, w, up);
        block(gc, w, up + block());
        double y = up + services();
        List<Service> drifted = seen.stack() == null ? List.of() : seen.stack().drifted();
        head(gc, t("services"), MapSigns.CYAN, String.valueOf(many()), w, y);
        if (!drifted.isEmpty()) {
            writeTo(gc, drifted.size() == 1 ? t("1 to apply") : t("{0} to apply", drifted.size()), w, y, MapSigns.AMBER, FineSigns.SAID);
        }
        y += TITLE + 2;
        if (seen.stack() == null) {
            for (Box box : seen.own()) {
                service(gc, box.called(), List.of(box), "", null, w, y);
                y += SERVICE;
            }
        } else {
            for (Service one : seen.stack().services()) {
                List<Box> its = one.containers().stream().map(id -> box(id)).filter(java.util.Objects::nonNull).toList();
                service(gc, one.name(), its, one.image(), one, w, y);
                y += SERVICE;
            }
        }
        if (many() == 0) {
            write(gc, seen.reading() ? t("reading") : t("no container"), 0, y, QUIET, FineSigns.LINE);
        }
        moments(gc, seen.moments(), seen.yard(), w, up + under(), lines(h), can(() -> hands.past(seen.name())));
    }

    private Box box(String id) {
        return seen.yard().boxes().stream().filter(box -> box.id().startsWith(id) || id.startsWith(box.id())).findFirst().orElse(null);
    }

    private void title(GraphicsContext gc, double w, double up) {
        double y = up + 8;
        List<Box> own = seen.own();
        long running = own.stream().filter(Box::runs).count();
        long broken = own.stream().filter(Box::broken).count();
        String said = own.isEmpty() ? t("not started") : broken == 1 ? com.kubo.i18n.Words.context("containers", "1 in trouble")
                : broken > 1 ? com.kubo.i18n.Words.context("containers", "{0} in trouble", broken)
                : t("{0} of {1} up", running, own.size());
        Color ink = own.isEmpty() ? MUTED : broken > 0 ? FineSigns.FAULT : running == own.size() ? MapSigns.GREEN : MapSigns.AMBER;
        double room = w - width(said, FineSigns.PLAIN) - 12;
        double x = write(gc, cut(seen.name(), FineSigns.TITLE, room), 0, y, MapSigns.CYAN, FineSigns.TITLE) + 12;
        write(gc, said, x, y + 1, ink, FineSigns.PLAIN);
        if (seen.reading()) {
            writeTo(gc, t("reading"), w, y + 1, QUIET, FineSigns.SAID);
        }
        line(gc, 0, y + 18, w, y + 18, FineSigns.HAIR);
        double at = up + 25 + 21;
        List<String> files = files();
        Stack stack = seen.stack();
        if (files.isEmpty()) {
            write(gc, stack == null ? t("reading its file") : t("no file known"), 0, at, QUIET, FineSigns.LINE);
        }
        for (int i = 0; i < Math.min(MOST_FILES, files.size()); i++) {
            double right = w;
            if (i == 0) {
                if (!stack.folder().isEmpty() && stack.access() != Access.ELSEWHERE) {
                    right -= wordTo(gc, t("its folder"), w, at, MUTED, can(() -> hands.files(stack))) + 14;
                }
            }
            FineSigns.folder(gc, 0, at, FineSigns.VIOLET);
            boolean opens = i == 0 && (stack.access() == Access.HERE || stack.access() == Access.CLOSED);
            word(gc, DockerMap.tail(files.get(i), FineSigns.LINE, right - 24), 22, at, MapSigns.DIM, FineSigns.LINE,
                    opens ? can(() -> hands.edit(stack)) : null);
            at += FILE;
        }
        if (files.isEmpty()) {
            at += FILE;
        }
        boolean grave = stack != null && !stack.problem().isEmpty();
        for (String one : problems()) {
            write(gc, one, 0, at + 1, grave ? FineSigns.FAULT : MapSigns.AMBER, FineSigns.LINE);
            at += SAID;
        }
    }

    /** What all of it takes. */
    private void block(GraphicsContext gc, double w, double p) {
        List<Box> own = seen.own();
        gc.setFill(SHADE);
        gc.fillRoundRect(-6, p, w + 12, BLOCK, 6, 6);
        write(gc, own.isEmpty() ? t("no container") : own.size() == 1 ? t("1 container") : t("{0} containers", own.size()), 0, p + 15, TEXT,
                FineSigns.STRONG);
        long memory = own.stream().mapToLong(Box::memory).sum();
        double cores = own.stream().mapToDouble(box -> Math.max(0, box.cores())).sum();
        List<Mount> volumes = own.stream().flatMap(box -> box.data().stream()).filter(mount -> !mount.isBind()).distinct().toList();
        long kept = volumes.stream().mapToLong(mount -> Math.max(0, seen.yard().size(mount.volume()))).sum();
        String data = volumes.isEmpty() ? "" : volumes.size() == 1 ? t("1 volume, {0}", BoxWords.size(kept)) : t("{0} volumes, {1}", volumes.size(),
                BoxWords.size(kept));
        writeTo(gc, data, w, p + 15, MUTED, FineSigns.SAID);
        long all = seen.yard().machine().memory();
        List<BoxSigns.Part> parts = new ArrayList<>();
        List<BoxSigns.Part> busy = new ArrayList<>();
        List<Box> sorted = own.stream().sorted(java.util.Comparator.comparingLong(Box::memory).reversed()).toList();
        for (int i = 0; i < sorted.size(); i++) {
            Color colour = BoxWords.colour(sorted.get(i));
            parts.add(new BoxSigns.Part(sorted.get(i).memory(), colour, i % 2 == 0 ? 1 : 0.6, "", MUTED, false));
            if (sorted.get(i).cores() > 0) {
                busy.add(new BoxSigns.Part(sorted.get(i).cores(), colour, i % 2 == 0 ? 1 : 0.6, "", MUTED, false));
            }
        }
        write(gc, t("memory"), 0, p + 39, MUTED, FineSigns.SAID);
        String taken = all > 0 ? BoxRoute.of(memory, all) : BoxWords.size(memory);
        double bar = Math.min(204, Math.floor((w - width(taken, FineSigns.SAID) - 12 - 58) / 6) * 6);
        BoxSigns.ribs(gc, 58, p + 33, bar, 13, parts, all, 6);
        writeTo(gc, taken, w, p + 39, TEXT, FineSigns.SAID);
        write(gc, t("cores"), 0, p + 60, MUTED, FineSigns.SAID);
        BoxSigns.ribs(gc, 58, p + 55, bar, 9, busy, Math.max(1, seen.yard().machine().cores()), 6);
        writeTo(gc, t("{0} of {1}", cores <= 0 ? "0" : BoxWords.cores(cores, 1), seen.yard().machine().cores()), w, p + 60, TEXT, FineSigns.SAID);
    }

    /**
     * One service with how it stands: what it is at while something is done, what the file says of it, or what it takes.
     *
     * @param service null while the file was not read
     */
    private void service(GraphicsContext gc, String name, List<Box> its, String image, Service service, double w, double y) {
        Box box = its.stream().filter(Box::broken).findFirst().orElse(its.isEmpty() ? null : its.get(0));
        boolean hot = box != null && hands != null && hit(0, y - 15, w, 30, () -> hands.open(box));
        Doing doing = seen.doing().get(name);
        Color colour = box == null ? BoxSigns.OFF : BoxWords.colour(box);
        BoxSigns.box(gc, 0, y, 32, 22, colour, box == null ? 0 : BoxWords.share(seen.yard(), box),
                box == null ? BoxSigns.Look.OFF : BoxWords.look(box, hot),
                BoxSigns.Cut.SMALL);
        String said;
        Color ink = MapSigns.AMBER;
        if (doing != null) {
            said = words(doing);
            ink = doing == Doing.FAILED ? FineSigns.FAULT : doing == Doing.DONE ? MapSigns.GREEN : MapSigns.CYAN;
        } else {
            // One that never started is told so under its name.
            said = service == null || box == null && service.fit() == Fit.ABSENT ? "" : words(service.fit());
            if (service != null && service.fit() == Fit.NEWER_IMAGE) {
                ink = FineSigns.VIOLET;
            }
        }
        double right = w;
        if (!said.isEmpty()) {
            right -= writeTo(gc, said, w, y - 7, ink, FineSigns.SAID) + 12;
        } else if (box != null) {
            long memory = its.stream().mapToLong(Box::memory).sum();
            right -= writeTo(gc, memory > 0 ? BoxWords.size(memory) : "", w, y - 7, MUTED, FineSigns.SAID) + 12;
        }
        write(gc, cut(name + (its.size() > 1 ? " ×" + its.size() : ""), NAME, right - 43), 43, y - 7, hot ? Color.WHITE : box == null ? MUTED : TEXT,
                NAME);
        String state = box == null ? service == null ? "" : words(Fit.ABSENT) : BoxWords.state(seen.yard(), box);
        String runs = box == null ? image.isEmpty() ? "" : (BoxWords.program(image) + " " + Box.tag(image)).strip() : BoxWords.runs(box);
        double x = 43;
        if (!state.isEmpty()) {
            x += write(gc, cut(state, FineSigns.SAID, w - x), x, y + 8, box == null || colour == BoxSigns.OFF ? MUTED : colour, FineSigns.SAID) + 10;
        }
        double end = w;
        if (box != null && seen.news().newer(box)) {
            String newer = t("{0} is out", seen.news().of(box).tag());
            end -= writeTo(gc, newer, w, y + 8, FineSigns.VIOLET, FineSigns.SAID) + 12;
        }
        if (end - x > 20) {
            write(gc, cut(runs, FineSigns.SAID, end - x), x, y + 8, QUIET, FineSigns.SAID);
        }
    }

    static String words(Fit fit) {
        return switch (fit) {
            case CHANGED -> t("the file changed");
            case NEWER_IMAGE -> t("newer image here");
            case ABSENT -> t("never started");
            case DROPPED -> t("no longer in the file");
            case OTHER_FILE -> t("from another file");
            case SAME, UNKNOWN -> "";
        };
    }

    static String words(Doing doing) {
        return switch (doing) {
            case FETCHING -> t("downloading");
            case MAKING -> t("making");
            case STARTING -> t("starting");
            case STOPPING -> t("stopping");
            case REMOVING -> t("removing");
            case WAITING -> t("waiting");
            case DONE -> t("done");
            case FAILED -> t("failed");
        };
    }
}
