package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.ImageName;
import com.kubo.docker.Jobs;
import com.kubo.docker.Remake;
import com.kubo.docker.Tags;
import com.kubo.docker.Versions;
import com.kubo.i18n.Words;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.Moment;
import com.kubo.model.docker.Mount;
import com.kubo.model.docker.Yard;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.docker.YardStrip.Sign;
import com.kubo.ui.docker.YardStrip.Stop;
import com.kubo.ui.docker.YardStrip.Tie;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

/** Another version of a container: the one it has, what is downloaded, the new one, and its data copied before anything is touched. */
final class UpdateSheet extends MakeSheet {

    /** Copies bigger than this are only made when they are asked for. */
    private static final long BIG = 5L << 30;
    private static final String OTHER = "\0other";

    private final Versions.Found found;
    private final Map<String, Check> along = new LinkedHashMap<>();
    private final VBox versions = new VBox(10);
    private Segments<String> all;
    private Segments<String> few;
    /** Why the last of them cannot be chosen, empty when it can. */
    private final String closed;
    private Segments<Boolean> data;
    private Segments<Boolean> fails;
    /** The tag it is given. */
    private String to;
    private Versions.Load load;
    private boolean copy;
    private boolean back = true;

    /** @param found what there is of its image; there is something newer */
    UpdateSheet(YardDesk desk, Box box, Versions.Found found) {
        super(desk, box, t("update {0}", box.called()), t("update"));
        this.found = found;
        String now = box.version();
        to = !found.next().isEmpty() ? found.next() : found.again() ? Box.tag(found.image()) : found.leap();
        List<Cell<String>> cells = new ArrayList<>();
        if (!found.next().isEmpty()) {
            cells.add(new Cell<>(found.next(), found.next()));
        }
        if (found.again()) {
            String tag = Box.tag(found.image());
            cells.add(new Cell<>(tag, found.version().isEmpty() ? t("{0}, made again", tag) : found.version()));
        }
        if (!found.leap().isEmpty() && !found.leap().equals(found.next())) {
            cells.add(leap(found.leap(), found.step(), now));
        }
        cells.add(new Cell<>(OTHER, t("another")));
        few = new Segments<>(cells, to, this::pick);
        closed = cells.stream().map(Cell::locked).filter(java.util.Objects::nonNull).findFirst().orElse("");
        warn();
        versions.getChildren().add(few);
        section(t("version"), versions);

        Yard yard = desk.yard();
        for (Box other : box.stack().isEmpty() ? List.<Box>of() : yard.of(box.stack())) {
            String service = other.container().service();
            if (!service.equals(box.container().service()) && other.facts().image().equals(box.facts().image()) && !along.containsKey(service)) {
                along.put(service, new Check(service, t("the same image"), true, on -> planned()));
            }
        }
        if (!along.isEmpty()) {
            section(t("with it"), new VBox(8, along.values().toArray(new Check[0])));
        }
        List<Jobs.Copy> kept = kept();
        if (!kept.isEmpty()) {
            long size = size(kept);
            long free = yard.around().free();
            boolean room = free <= 0 || size < free * 0.9;
            copy = room && size < BIG;
            String sizes = size <= 0 ? "" : free <= 0 ? BoxWords.size(size) : t("{0}, {1} free", BoxWords.size(size), BoxWords.size(free));
            data = new Segments<>(List.of(new Cell<>(true, t("copy first"), sizes, room ? null : t("not enough room: {0}", sizes)),
                    new Cell<>(false, t("without a copy"), found.step() == Tags.Step.FREE ? "" : t("the new version writes in the data it finds"))),
                    copy, on -> {
                        copy = on;
                        planned();
                    });
            section(t("data"), data);
        }
        fails = new Segments<>(List.of(new Cell<>(true, t("go back to {0}", now)), new Cell<>(false, t("leave it so"))), true, on -> {
            back = on;
            planned();
        });
        section(t("if it fails"), fails);
        desk.notes(box, notes -> secondary(t("release notes"), () -> desk.browse(notes)));
        begin();
        measure();
    }

    /** Why the next big one cannot be chosen is said at once: it is seen beside the others. */
    private void warn() {
        if (!closed.isEmpty()) {
            few.tell(closed, "warn");
        }
    }

    /** A big step: what keeps the data of others is not always read by the next one. */
    private Cell<String> leap(String tag, Tags.Step step, String now) {
        String next = major(tag);
        return switch (step) {
            case CLOSED -> new Cell<>(tag, tag, "", t("{0} cannot read the data of {1}", next, major(now)));
            case STEP_BY_STEP -> new Cell<>(tag, tag, t("one big version at a time, or it does not start"));
            case ONE_WAY -> new Cell<>(tag, tag, t("once {0} has run, {1} no longer reads the data", next, major(now)));
            default -> new Cell<>(tag, tag, t("a big step: read its notes first"));
        };
    }

    private static String major(String tag) {
        String figures = tag.replaceFirst("^[^0-9]*", "");
        return figures.split("[.-]")[0];
    }

    private void pick(String tag) {
        if (tag.equals(OTHER)) {
            choose();
            return;
        }
        if (all != null) {
            versions.getChildren().remove(all);
            all = null;
        }
        to = tag;
        load = null;
        warn();
        planned();
        measure();
    }

    /** All that is newer, to choose from. */
    private void choose() {
        few.tell(t("reading"), "");
        desk.reader().newer(box, tags -> {
            List<String> some = tags.subList(0, Math.min(12, tags.size()));
            if (some.isEmpty()) {
                few.tell(t("nothing else is newer"), "warn");
                return;
            }
            few.tell("", "");
            List<Cell<String>> cells = new ArrayList<>();
            for (String tag : some) {
                boolean big = !major(tag).equals(major(box.version()));
                cells.add(big ? leap(tag, found.step(), box.version()) : new Cell<>(tag, tag));
            }
            if (all != null) {
                versions.getChildren().remove(all);
            }
            all = new Segments<>(cells, "", 4, tag -> {
                to = tag;
                load = null;
                planned();
                measure();
            });
            versions.getChildren().add(1, all);
        }, why -> few.tell(why, "warn"));
    }

    private String image() {
        return ImageName.with(box.facts().image(), to);
    }

    /** How much there is to download, and when it was made. */
    private void measure() {
        String asked = to;
        desk.reader().load(box, image(), its -> {
            if (asked.equals(to)) {
                load = its;
                planned();
            }
        });
    }

    private List<Jobs.Copy> kept() {
        List<Jobs.Copy> its = new ArrayList<>();
        for (Box one : changed()) {
            for (Jobs.Copy copy : Remake.copies(desk.yard(), one, to)) {
                if (its.stream().noneMatch(other -> other.from().equals(copy.from()))) {
                    its.add(copy);
                }
            }
        }
        return its;
    }

    /** It and those that change with it. */
    private List<Box> changed() {
        return box.stack().isEmpty() ? List.of(box) : desk.yard().of(box.stack()).stream()
                .filter(one -> services().contains(one.container().service())).toList();
    }

    private long size(List<Jobs.Copy> copies) {
        return copies.stream().mapToLong(one -> Math.max(0, desk.yard().size(one.from()))).sum();
    }

    @Override
    protected Collection<String> services() {
        List<String> its = new ArrayList<>(List.of(box.container().service()));
        along.forEach((service, check) -> {
            if (check.on()) {
                its.add(service);
            }
        });
        return its;
    }

    @Override
    protected List<Remake.Wish> wishes() {
        return to.isEmpty() ? List.of() : List.of(new Remake.Version(image()));
    }

    @Override
    protected List<Jobs.Copy> copies() {
        return copy ? kept() : List.of();
    }

    @Override
    protected boolean back() {
        return back;
    }

    @Override
    protected String before() {
        return box.version();
    }

    @Override
    protected String note() {
        return desk.reader().moments(box).stream().filter(one -> one.what() == Moment.What.UPDATED && one.count() > 0).findFirst()
                .map(one -> t("{0} the last time", JobWords.cut((int) one.count()))).orElse("");
    }

    @Override
    protected void draw() {
        Yard yard = desk.yard();
        Color colour = BoxWords.colour(box);
        List<Stop> stops = new ArrayList<>();
        List<Tie> ties = new ArrayList<>();
        String program = BoxWords.program(box.facts().image());
        stops.add(Stop.box(colour, (program + " " + box.version()).strip(), "", BoxWords.share(yard, box))
                .over(box.facts().life().created() == null ? "" : BoxWords.lasted(box.facts().life().created(), yard.at())));
        ties.add(Tie.of(FineSigns.VIOLET));
        String layers = load == null ? "" : load.layers() == 0 ? t("already here")
                : (load.layers() == 1 ? t("1 layer") : t("{0} layers", load.layers()))
                + (load.size() > 0 ? ", " + BoxWords.size(load.size()) : "");
        stops.add(new Stop(Sign.LAYERS, FineSigns.VIOLET, "", layers, "", load == null ? 0 : Math.min(1, load.layers() / 5.0), false));
        ties.add(Tie.of(FineSigns.VIOLET));
        java.time.Instant made = load != null && load.made() != null ? load.made() : to.equals(found.next()) ? found.made() : null;
        String shown = to.equals(Box.tag(found.image())) && !found.version().isEmpty() ? found.version() : to;
        stops.add(new Stop(Sign.BOX, FineSigns.VIOLET, (program + " " + shown).strip(), "", made == null ? "" : t("out {0} ago",
                BoxWords.lasted(made, yard.at())), 0, false));
        List<Jobs.Copy> kept = kept();
        if (!kept.isEmpty()) {
            Mount first = box.data().stream().filter(mount -> (mount.isBind() ? mount.source() : mount.volume()).equals(kept.get(0).from()))
                    .findFirst()
                    .orElse(null);
            String name = kept.size() > 1 ? t("{0} volumes", kept.size()) : first == null ? kept.get(0).from() : first.isNameless()
                    ? t("nameless data")
                    : BoxStore.name(first, box.stack());
            long size = size(kept);
            ties.add(Tie.of(FineSigns.VIOLET));
            stops.add(Stop.of(Sign.DISC, FineSigns.VIOLET, name, size > 0 ? BoxWords.size(size) : ""));
            if (copy) {
                ties.add(Tie.dashed(MapSigns.GREEN));
                stops.add(Stop.of(Sign.DISC, MapSigns.GREEN, Words.context("data", "copy"), BoxWords.day(yard.at())));
            }
        }
        strip.show(stops, ties);
    }

    @Override
    protected int tie(Jobs.Told told) {
        return switch (told.step()) {
            case FETCH -> 0;
            case COPY -> copy ? 3 : -1;
            case MAKE, START, WAIT -> 1;
            default -> -1;
        };
    }

    @Override
    protected Moment done(YardJobs.Outcome outcome) {
        for (Jobs.Copy one : copies()) {
            desk.note(desk.moment(Moment.What.COPIED, box, "", Math.max(0, desk.yard().size(one.from()))));
        }
        return desk.moment(Moment.What.UPDATED, box, box.version() + " → " + to, Math.max(0, outcome.away()));
    }

    @Override
    protected String told(YardJobs.Outcome outcome) {
        String cut = JobWords.cut(outcome.away());
        return t("{0} is on {1}", box.called(), to) + (cut.isEmpty() ? "" : "  ·  " + cut);
    }

    /** Only for the previews: what there is to download. */
    void weighForPreview(Versions.Load its) {
        load = its;
        planned();
    }
}
