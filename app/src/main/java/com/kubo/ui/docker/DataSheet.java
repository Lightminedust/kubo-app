package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.docker.Jobs;
import com.kubo.docker.Remake;
import com.kubo.docker.Volumes;
import com.kubo.i18n.Words;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.DockerDisk;
import com.kubo.model.docker.Moment;
import com.kubo.model.docker.Mount;
import com.kubo.model.docker.Yard;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import com.kubo.ui.docker.YardStrip.Sign;
import com.kubo.ui.docker.YardStrip.Stop;
import com.kubo.ui.docker.YardStrip.Tie;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

/** What a container keeps in one place: copied to somewhere safe, and put back as it was in a copy. */
final class DataSheet extends Sheet {

    private enum Place { VOLUME, SERVER, COMPUTER }

    private static final int MOST = 6;

    private final YardDesk desk;
    private final Box box;
    private final Mount mount;
    /** The volume or the folder. */
    private final String from;
    private final YardStrip strip = new YardStrip();
    private final Segments<Place> place;
    private final Field path;
    private final Segments<Boolean> pause;
    private final VBox copies = new VBox();
    private final VBox copiesRow;
    private List<Volumes.Kept> kept = List.of();
    private volatile boolean stopped;

    DataSheet(YardDesk desk, Box box, Mount mount) {
        super(t("data of {0}", box.called()), desk::hide);
        this.desk = desk;
        this.box = box;
        this.mount = mount;
        from = mount.isBind() ? mount.source() : mount.volume();
        setSubtitle(box.stack());
        pin(strip);
        List<Node> where = new ArrayList<>(List.of(quiet(mount.isBind() ? from : t("in it at {0}", mount.destination()))));
        List<Node> does = new ArrayList<>(List.of(link(t("its files"), () -> {
            desk.hide(this);
            desk.files(box, mount.destination());
        })));
        if (mount.isNameless()) {
            does.add(link(t("give it a name"), () -> {
                desk.hide(this);
                desk.show(new NameSheet(desk, box, mount));
            }));
        }
        section(t("where"), line(where.get(0), does.toArray(new Node[0])));
        List<Box> with = users(false).stream().filter(one -> !one.id().equals(box.id())).toList();
        if (!with.isEmpty()) {
            section(t("shared with"), words(String.join(", ", with.stream().map(one -> BoxWords.among(desk.yard(), one)).toList())));
        }
        path = Field.text(null, "", "/srv/copies/" + file());
        place = new Segments<>(List.of(new Cell<>(Place.VOLUME, t("beside it"), t("a volume of this server")),
                new Cell<>(Place.SERVER, t("a file of the server")),
                new Cell<>(Place.COMPUTER, t("this computer"))), Place.VOLUME, value -> draw());
        section(t("copy to"), new VBox(8, place, path));
        boolean database = box.database();
        pause = new Segments<>(List.of(new Cell<>(true, t("stopped"), t("nothing is written in the middle of the copy")),
                new Cell<>(false, t("still running"), database ? t("a database copied while it writes may not start again") : "")),
                database && box.runs(), value -> { });
        if (!users(true).isEmpty()) {
            section(t("meanwhile"), pause);
        }
        copiesRow = row(t("copies"), copies);
        add(copiesRow);
        show(copiesRow, false);
        primary(t("copy"), this::copy);
        secondary(t("put back a file of this computer"), this::putFile);
        draw();
        read();
    }

    private String file() {
        return shown() + "-" + LocalDate.now() + ".tar.gz";
    }

    private String shown() {
        return mount.isNameless() ? box.called() + "-data" : BoxStore.name(mount, box.stack()).replaceAll("[^A-Za-z0-9_.-]+", "-");
    }

    /** Those that use the same place. */
    private List<Box> users(boolean running) {
        return desk.yard().boxes().stream().filter(one -> (!running || one.container().state().isRunning())
                && one.facts().mounts().stream().anyMatch(its -> (its.isBind() ? its.source() : its.volume()).equals(from))).toList();
    }

    private List<String> paused() {
        return pause.chosen() ? users(true).stream().map(Box::id).toList() : List.of();
    }

    private void draw() {
        show(path, place.chosen() == Place.SERVER);
        Yard yard = desk.yard();
        long size = mount.isBind() ? -1 : yard.size(from);
        List<Stop> stops = new ArrayList<>(List.of(Stop.box(BoxWords.colour(box), box.called(), "", BoxWords.share(yard, box)),
                Stop.of(mount.isBind() ? Sign.FOLDER : Sign.DISC, mount.isNameless() ? MapSigns.AMBER : FineSigns.VIOLET,
                mount.isNameless() ? t("nameless data")
                        : BoxStore.name(mount, box.stack()), size > 0 ? BoxWords.size(size) : "")));
        stops.add(switch (place.chosen()) {
            case VOLUME -> Stop.of(Sign.DISC, MapSigns.GREEN, Words.context("data", "copy"), BoxWords.day(yard.at()));
            case SERVER -> Stop.of(Sign.FILE, MapSigns.GREEN, Words.context("data", "copy"), ".tar.gz");
            case COMPUTER -> Stop.of(Sign.COMPUTER, MapSigns.GREEN, t("this computer"), ".tar.gz");
        });
        strip.show(stops, List.of(Tie.of(FineSigns.VIOLET), Tie.dashed(MapSigns.GREEN)));
    }

    // The copies there are

    private void read() {
        if (desk.docker() == null) {
            return;
        }
        desk.reader().opened().execute(() -> {
            try {
                List<Volumes.Kept> all = desk.docker().copies();
                Platform.runLater(() -> kept(all));
            } catch (RuntimeException e) {
                Platform.runLater(() -> say(Tone.PROBLEM, YardReader.reason(e)));
            }
        });
    }

    void kept(List<Volumes.Kept> all) {
        kept = all.stream().filter(one -> one.of().equals(from)).toList();
        copies.getChildren().clear();
        List<Node> lines = new ArrayList<>();
        for (Volumes.Kept one : kept.subList(0, Math.min(MOST, kept.size()))) {
            long size = desk.yard().size(one.copy());
            String when = one.at() == null ? one.copy() : BoxWords.day(one.at()) + "  " + BoxWords.hour(one.at());
            lines.add(line(name(when), quiet((one.before().isEmpty() || one.before().matches("\\d{4}-\\d\\d-\\d\\d") ? ""
                    : t("before {0}", one.before()))
                    + (size > 0 ? "  " + BoxWords.size(size) : "")), link(t("put back"), () -> put(one.copy(), when, false)),
                    link(t("delete"), () -> drop(one, when))));
        }
        copies.getChildren().add(lines(lines));
        if (kept.size() > MOST) {
            copies.getChildren().add(quiet(t("{0} older ones", kept.size() - MOST)));
        }
        show(copiesRow, !kept.isEmpty());
    }

    private void drop(Volumes.Kept one, String when) {
        desk.ask(go -> new YardAsk(t("delete the copy of {0}?", when), t("delete"), true, go, desk::hide)
                        .picture(List.of(Stop.of(Sign.DISC, MapSigns.GREEN, Words.context("data", "copy"), when).gone()), List.of()), t("delete"),
                () -> desk.docker().removeVolume(one.copy()), t("{0} deleted", one.copy()), null);
        desk.hide(this);
    }

    // Copying

    private Map<String, String> labels() {
        return Jobs.labels(box.name(), "");
    }

    private Set<String> taken() {
        return desk.yard().disk().volumes().stream().map(DockerDisk.Volume::name).collect(Collectors.toCollection(HashSet::new));
    }

    private String copied() {
        return Remake.copyName(from, box, LocalDate.now().toString(), taken());
    }

    private void copy() {
        if (desk.taken(this)) {
            return;
        }
        if (place.chosen() == Place.COMPUTER) {
            pour();
            return;
        }
        String to = place.chosen() == Place.VOLUME ? copied() : path.text().strip();
        String script;
        try {
            script = Jobs.save(from, to, paused(), labels(), box.facts().image());
        } catch (IllegalArgumentException refused) {
            path.say(t("a whole path, ending in .tar.gz"), false);
            return;
        }
        path.say("", true);
        desk.withRoot(() -> {
            begins();
            desk.job(t("copying {0}", shown()), script, "cp " + from + " " + to, this::step, outcome -> {
                if (outcome.good()) {
                    ended(t("{0} copied to {1}", shown(), to), outcome.away());
                } else {
                    failed(JobWords.ended(outcome, ""));
                }
            });
        }, () -> say(Tone.PROBLEM, t("needs root")));
    }

    private void begins() {
        body().setDisable(true);
        primaryButton().setDisable(true);
        say(Tone.WORKING, t("sending"));
        strip.at(1);
    }

    private void step(Jobs.Told told) {
        String doing = JobWords.doing(told, box.stack());
        if (doing != null) {
            say(Tone.WORKING, doing);
        }
    }

    private void ended(String told, int away) {
        desk.note(desk.moment(Moment.What.COPIED, box, "", Math.max(0, mount.isBind() ? 0 : desk.yard().size(from))));
        String cut = JobWords.cut(away);
        desk.hide(this);
        desk.say(true, told + (cut.isEmpty() ? "" : "  ·  " + cut));
    }

    private void failed(String why) {
        strip.at(-1);
        body().setDisable(false);
        say(Tone.PROBLEM, why);
        desk.say(false, t("{0}: {1}", box.called(), why));
    }

    /** Into a file of this computer. */
    private void pour() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(t("copy"));
        chooser.setInitialFileName(file());
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(t("compressed folder"), "*.tar.gz"));
        File file = chooser.showSaveDialog(getScene().getWindow());
        if (file == null) {
            return;
        }
        List<String> paused = paused();
        desk.withRoot(() -> {
            begins();
            desk.busy(+1, t("copying {0}", shown()));
            thread(() -> {
                String why = null;
                File part = new File(file.getPath() + ".part");
                try (OutputStream out = new FileOutputStream(part)) {
                    CommandEntry entry = desk.docker().pour(from, paused, box.facts().image(), out, this::moved, () -> stopped);
                    why = entry.success() ? null : DockerWords.problem(entry);
                } catch (IOException | RuntimeException e) {
                    why = e.getMessage();
                }
                try {
                    if (why == null) {
                        Files.move(part.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    } else {
                        Files.deleteIfExists(part.toPath());
                    }
                } catch (IOException e) {
                    why = e.getMessage();
                }
                String trouble = why;
                Platform.runLater(() -> {
                    desk.busy(-1, null);
                    if (trouble == null) {
                        ended(t("{0} copied to {1}", shown(), file.getName()), -1);
                    } else {
                        failed(trouble);
                    }
                    desk.refresh();
                });
            });
        }, () -> say(Tone.PROBLEM, t("needs root")));
    }

    private long told;

    private void moved(long bytes) {
        long now = System.nanoTime();
        if (now - told > 200_000_000L) {
            told = now;
            Platform.runLater(() -> say(Tone.WORKING, t("{0} received", BoxWords.size(bytes))));
        }
    }

    private static void thread(Runnable work) {
        Thread thread = new Thread(work, "kubo-docker-copy");
        thread.setDaemon(true);
        thread.start();
    }

    // Putting back

    /** @param passing the copy was only brought there for this */
    private void put(String copy, String when, boolean passing) {
        if (desk.taken(this)) {
            return;
        }
        if (mount.isBind() && !Jobs.own(from)) {
            say(Tone.PROBLEM, t("{0} belongs to the server itself: it is not emptied from here", from));
            return;
        }
        List<Box> users = users(true);
        Segments<Boolean> safe = new Segments<>(List.of(new Cell<>(true, t("copied first")), new Cell<>(false, t("lost"))), true, null);
        YardAsk[] card = new YardAsk[1];
        card[0] = new YardAsk(t("put back the copy of {0}?", when), t("put back"), true, done -> desk.withRoot(() -> {
            String script = Jobs.put(copy, from, users.stream().map(Box::id).toList(), safe.chosen() ? copied() : "", passing, labels(),
                    box.facts().image());
            desk.job(t("putting back {0}", shown()), script, "cp " + copy + " " + from, told -> {
                String doing = JobWords.doing(told, box.stack());
                if (doing != null) {
                    card[0].say(Tone.WORKING, doing);
                }
            }, outcome -> {
                if (outcome.good()) {
                    desk.note(desk.moment(Moment.What.PUT_BACK, box, "", 0));
                    desk.hide(card[0]);
                    String cut = JobWords.cut(outcome.away());
                    desk.say(true, t("{0} is as it was {1}", shown(), when) + (cut.isEmpty() ? "" : "  ·  " + cut));
                } else {
                    done.accept(JobWords.ended(outcome, ""));
                }
            });
        }, () -> done.accept(t("needs root"))), desk::hide);
        card[0].picture(List.of(Stop.of(Sign.DISC, MapSigns.GREEN, Words.context("data", "copy"), when),
                Stop.of(mount.isBind() ? Sign.FOLDER : Sign.DISC, FineSigns.VIOLET, shown(), ""),
                Stop.box(BoxWords.colour(box), box.called(), "", BoxWords.share(desk.yard(), box))),
                List.of(Tie.of(MapSigns.GREEN), Tie.of(FineSigns.VIOLET)));
        card[0].section(t("what it holds now"), safe);
        if (!users.isEmpty()) {
            card[0].tell(users.size() == 1 ? t("{0} is stopped meanwhile", users.get(0).called())
                    : t("{0} are stopped meanwhile", String.join(", ", users.stream().map(Box::called).toList())));
        }
        desk.hide(this);
        desk.show(card[0]);
    }

    /** From a file of this computer: it is sent into a volume of its own first. */
    private void putFile() {
        if (desk.docker() == null || desk.taken(this)) {
            return;
        }
        FileChooser chooser = new FileChooser();
        chooser.setTitle(t("put back"));
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(t("compressed folder"), "*.tar.gz", "*.tgz"));
        File file = chooser.showOpenDialog(getScene().getWindow());
        if (file == null) {
            return;
        }
        String passing = "kubo-received-" + Long.toString(System.currentTimeMillis(), 36);
        desk.withRoot(() -> {
            begins();
            desk.busy(+1, t("sending {0}", file.getName()));
            thread(() -> {
                String why;
                try (InputStream in = new FileInputStream(file)) {
                    CommandEntry entry = desk.docker().receive(passing, Map.of(), in, bytes -> sent(bytes, file.length()), () -> stopped);
                    why = entry.success() ? null : DockerWords.problem(entry);
                } catch (IOException | RuntimeException e) {
                    why = e.getMessage();
                }
                String trouble = why;
                Platform.runLater(() -> {
                    desk.busy(-1, null);
                    if (trouble == null) {
                        body().setDisable(false);
                        put(passing, file.getName(), true);
                    } else {
                        failed(trouble);
                    }
                });
            });
        }, () -> say(Tone.PROBLEM, t("needs root")));
    }

    private void sent(long bytes, long all) {
        long now = System.nanoTime();
        if (now - told > 200_000_000L) {
            told = now;
            Platform.runLater(() -> say(Tone.WORKING, t("{0} of {1} sent", BoxWords.size(bytes), BoxWords.size(all))));
        }
    }

    /** Only for the previews. */
    void chooseForPreview(int index) {
        place.choose(Place.values()[index]);
        draw();
    }
}
