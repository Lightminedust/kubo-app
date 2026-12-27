package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.command.Pace;
import com.kubo.docker.BoxBook;
import com.kubo.docker.DockerRefused;
import com.kubo.docker.DockerService;
import com.kubo.docker.Ledger;
import com.kubo.docker.Story;
import com.kubo.docker.Troubles;
import com.kubo.docker.Versions;
import com.kubo.model.docker.Around;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.DockerDisk;
import com.kubo.model.docker.Moment;
import com.kubo.model.docker.Pulse;
import com.kubo.model.docker.Stack;
import com.kubo.model.docker.Trouble;
import com.kubo.model.docker.Yard;
import com.kubo.model.network.Way;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javafx.application.Platform;

/**
 * All that the Docker screen reads of a server, and how often: the containers every few seconds, what is around them every minute, what
 * Docker keeps on the disk and what each image could become only now and then. Used on the window's own thread; what it reads comes back there.
 */
final class YardReader {

    /** Told on the window's own thread. */
    interface Screen {

        /** There is something else to show. */
        void changed();

        /** The containers could not be read: what is shown is from before. */
        void failed(String why);

        /** The same, and it is Docker that says so: it does not run any more, or no longer knows this account. */
        void refused(String why);

        /** One part could not be read, the rest being right. */
        void missed(String why);

        /** Something somebody asked for is on its way (+1) or over (−1). */
        void busy(int by, String what);
    }

    /** What is around the containers is read again after that long. */
    private static final long AROUND_EVERY = 60_000_000_000L;
    /** Docker measures its whole disk before it answers. */
    private static final long DISK_EVERY = 300_000_000_000L;
    /** How many of those in trouble are asked for their last words at once. */
    private static final int ASKED = 4;
    private static final System.Logger LOG = System.getLogger(YardReader.class.getName());

    private final DockerService docker;
    private final Screen screen;
    private final Pace pace;
    /** Where what is done from here is written down, null in the previews. */
    private final Ledger ledger;
    /** What the server is known by in it. */
    private String server = "";
    /** Who is at work, told beside what was done from here. */
    private String account = "";
    // What somebody clicks never waits for what is read on its own; what is still asked once the screen is closed is left undone.
    /** What is read on its own, one thing after the other. */
    private final ExecutorService worker = lane("kubo-docker", 1);
    /** What takes long: the size of the disk, the versions, a day of a log. */
    private final ExecutorService aside = lane("kubo-docker-aside", 1);
    /** What somebody opened. */
    private final ExecutorService opened = lane("kubo-docker-opened", 2);
    /** What is done to a container, in the order it was asked for. */
    private final ExecutorService hands = lane("kubo-docker-hands", 1);
    /** What is under the map: a shell answers one command after the other. */
    private final ExecutorService page = lane("kubo-docker-page", 1);
    private final BoxBook book = new BoxBook();
    private Yard yard = Yard.EMPTY;
    private List<Trouble> troubles = List.of();
    private List<Moment> noted = List.of();
    private List<Moment> moments = List.of();
    /** The same, each container for itself. */
    private List<Moment> each = List.of();
    private News news = News.NONE;
    /** The last words of those in trouble, by name; and for which of their ends each was asked. */
    private final Map<String, String> words = new HashMap<>();
    private final Set<String> asked = new HashSet<>();
    /** What was taken down from here: known by its file until the folders are looked at again. */
    private final Map<String, Stack> takenDown = new LinkedHashMap<>();
    private List<Stack> asleep = List.of();
    private Map<String, String> folders = Map.of();
    private boolean quietOut;
    /** What the quiet reading that is out took of the server, without what it waited behind the others. */
    private volatile long quietTook;
    /** How many things are being done to containers: half done, none of it is looked at. */
    private int sending;
    private boolean listed;
    private boolean measured;
    private boolean measuring;
    private long aroundAt = longAgo();
    private long diskAt = longAgo();
    /** Something left the disk while Docker was measuring it: what it answers is already of the past. */
    private boolean stale;
    private long diskTook;
    /** How many readings were asked for by hand: a quiet one begun before the last of them brings back the past. */
    private int asks;
    private String lost;
    private boolean closed;
    /** The stack that is being worked on: while Compose replaces a container, the new one waits under a passing name. */
    private String working = "";
    /** What is known of each image here, by its name. */
    private final Map<String, Versions.Local> locals = new HashMap<>();
    /** The images whose versions were asked for. */
    private final Set<String> looked = new HashSet<>();
    /** The versions of all of them were asked for, not of one only. */
    private boolean wide;

    YardReader(DockerService docker, Screen screen, Pace pace) {
        this.docker = docker;
        this.screen = screen;
        this.pace = pace;
        this.ledger = docker == null ? null : Ledger.standard();
    }

    private static ExecutorService lane(String name, int wide) {
        return new ThreadPoolExecutor(wide, wide, 0, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), runnable -> {
            Thread thread = new Thread(runnable, name);
            thread.setDaemon(true);
            return thread;
        }, new ThreadPoolExecutor.DiscardPolicy());
    }

    /**
     * @param name    what the server is known by, for what is written down of it
     * @param account who is at work on it
     */
    void server(String name, String account) {
        server = name == null ? "" : name;
        this.account = account == null ? "" : account;
        noted();
    }

    String account() {
        return account;
    }

    ExecutorService opened() {
        return opened;
    }

    ExecutorService aside() {
        return aside;
    }

    ExecutorService page() {
        return page;
    }

    void close() {
        closed = true;
        List.of(worker, aside, opened, hands, page).forEach(ExecutorService::shutdownNow);
        if (docker != null) {
            Thread thread = new Thread(docker::close, "kubo-docker-close");
            thread.setDaemon(true);
            thread.start();
        }
    }

    // What is known

    Yard yard() {
        return yard;
    }

    List<Trouble> troubles() {
        return troubles;
    }

    List<Trouble> troubles(Box box) {
        return troubles.stream().filter(one -> one.box() != null && one.box().id().equals(box.id())).toList();
    }

    /** What happened to all of them, the last first. */
    List<Moment> moments() {
        return moments;
    }

    List<Moment> moments(Box box) {
        return each.stream().filter(one -> one.stack().equals(box.stack()) && one.name().equals(box.called())).toList();
    }

    List<Moment> moments(String stack) {
        return moments.stream().filter(one -> one.stack().equals(stack)).toList();
    }

    News news() {
        return news;
    }

    Map<String, String> words() {
        return words;
    }

    double[] busy(Box box) {
        return book.busy(box.id());
    }

    /** The containers were read at least once. */
    boolean listed() {
        return listed;
    }

    /** What Docker keeps on the disk was measured. */
    boolean measured() {
        return measured;
    }

    boolean measuring() {
        return measuring;
    }

    /** Why the last reading failed, null when it did not. */
    String lost() {
        return lost;
    }

    /** Each folder a stack was started from, with the name of the stack. */
    Map<String, String> folders() {
        return folders;
    }

    Stack asleep(String name) {
        return yard.asleep().stream().filter(one -> one.name().equals(name)).findFirst().orElse(takenDown.get(name));
    }

    void working(String stack) {
        working = stack;
    }

    void takenDown(Stack stack) {
        takenDown.put(stack.name(), stack);
        around(asleep);
    }

    // Reading

    /** Read by itself, when the screen is the one in front and the server had its rest. Tells whether it was time to. */
    boolean tick() {
        if (docker == null || closed || quietOut || sending > 0 || !pace.rested()) {
            return false;
        }
        quietOut = true;
        quietTook = 0;
        pace.begins();
        read(false, "", () -> {
            pace.ends(quietTook);
            quietOut = false;
        });
        return true;
    }

    /**
     * @param manual asked for by somebody: everything is read, and it shows that it is
     * @param near   a folder whose stack is looked for too, empty for none
     */
    void read(boolean manual, String near, Runnable after) {
        if (docker == null || closed) {
            return;
        }
        if (manual) {
            asks++;
            screen.busy(+1, t("reading"));
        }
        int ask = asks;
        boolean whole = manual || !listed;
        (manual ? opened : worker).execute(() -> {
            long begun = System.nanoTime();
            Pulse look;
            try {
                look = docker.look(book.key());
                took(manual, begun);
            } catch (RuntimeException e) {
                took(manual, begun);
                LOG.log(System.Logger.Level.WARNING, "Reading the containers failed", e);
                Platform.runLater(() -> {
                    if (manual) {
                        screen.busy(-1, null);
                    }
                    if (ask == asks && !closed) {
                        lost = reason(e);
                        if (e instanceof DockerRefused) {
                            screen.refused(lost);
                        } else {
                            screen.failed(lost);
                        }
                    }
                    after.run();
                });
                return;
            }
            boolean other = look.facts() != null;
            Platform.runLater(() -> {
                if (manual) {
                    screen.busy(-1, null);
                }
                if (ask == asks && !closed) {
                    take(look);
                }
            });
            // Who is there was asked for; what stands around them can wait its turn.
            worker.execute(() -> {
                long then = System.nanoTime();
                if (whole || other || System.nanoTime() - aroundAt > AROUND_EVERY) {
                    part("Reading what is around the containers failed", docker::around, this::around);
                }
                if (whole) {
                    stacks(near);
                }
                took(manual, then);
                Platform.runLater(after);
            });
        });
        if (whole && (manual || !measured) && System.nanoTime() - diskAt > DISK_EVERY / 10 || measured && System.nanoTime() - diskAt > DISK_EVERY) {
            measure();
        }
    }

    private void took(boolean manual, long since) {
        if (!manual) {
            quietTook += System.nanoTime() - since;
        }
    }

    /** What is asleep on the disk, and the names people type. */
    private void stacks(String near) {
        try {
            Map<String, String> places = docker.stackFolders();
            List<Stack> found = docker.asleepStacks(places.keySet(), near);
            List<Way> named = docker.ways();
            Platform.runLater(() -> {
                if (closed) {
                    return;
                }
                folders = places;
                book.ways(named);
                around(found);
            });
        } catch (RuntimeException e) {
            missed("Reading the stacks and the names failed", e);
        }
    }

    private <T> void part(String failed, Supplier<T> read, Consumer<T> take) {
        try {
            T answer = read.get();
            Platform.runLater(() -> {
                if (!closed) {
                    take.accept(answer);
                }
            });
        } catch (RuntimeException e) {
            missed(failed, e);
        }
    }

    private void missed(String what, RuntimeException e) {
        LOG.log(System.Logger.Level.WARNING, what, e);
        Platform.runLater(() -> {
            if (!closed) {
                screen.missed(reason(e));
            }
        });
    }

    private void take(Pulse look) {
        lost = null;
        listed = true;
        Yard now = book.take(look, Instant.now());
        if (!working.isEmpty() && now.boxes().stream().anyMatch(this::passing)) {
            now = new Yard(now.boxes().stream().filter(box -> !passing(box)).toList(), now.machine(), now.busy(), now.talks(), now.around(),
                    now.disk(),
                    now.ways(), now.asleep(), now.at());
        }
        show(now);
        lastWords();
        others();
    }

    private boolean passing(Box box) {
        return box.stack().equals(working) && box.name().matches("[0-9a-f]{12}_.+");
    }

    private void around(Around now) {
        aroundAt = System.nanoTime();
        book.around(now);
        show(book.yard());
    }

    private void around(List<Stack> found) {
        asleep = found;
        takenDown.values().removeIf(one -> found.stream().anyMatch(other -> other.folder().equals(one.folder()))
                || yard.boxes().stream().anyMatch(box -> box.stack().equals(one.name())));
        List<Stack> all = new ArrayList<>(found);
        all.addAll(takenDown.values());
        book.asleep(all);
        show(book.yard());
    }

    private void show(Yard now) {
        yard = now;
        troubles = Troubles.of(yard, words);
        moments = Story.of(yard, noted);
        each = Story.each(yard, noted);
        screen.changed();
    }

    /** Those in trouble are asked what they said last, once for each of their ends. */
    private void lastWords() {
        Map<String, String> ids = new LinkedHashMap<>();
        for (Box box : yard.boxes()) {
            String its = box.id() + box.facts().life().exitCode() + box.container().state();
            if (box.broken() && ids.size() < ASKED && asked.add(its)) {
                ids.put(box.id(), box.name());
            }
        }
        if (ids.isEmpty()) {
            return;
        }
        aside.execute(() -> part("Reading the last words failed", () -> docker.lastWords(ids.keySet()), said -> {
            said.forEach((id, one) -> ids.entrySet().stream().filter(box -> box.getKey().startsWith(id) || id.startsWith(box.getKey()))
                    .forEach(box -> words.put(box.getValue(), one)));
            show(book.yard());
        }));
    }

    /**
     * Somebody looks at the disk: a measure from a while ago is made again, and shown meanwhile.
     *
     * @param comes they just opened the page; else they have it before their eyes, and Docker is left in peace between two measures
     */
    void measureAgain(boolean comes) {
        if (!measured || System.nanoTime() - diskAt > (comes ? DISK_EVERY / 100 : Math.max(DISK_EVERY / 20, 10 * diskTook))) {
            measure();
        }
    }

    /** Has Docker measure what it keeps on the disk. */
    void measure() {
        if (docker == null || closed || measuring) {
            return;
        }
        measuring = true;
        diskAt = System.nanoTime();
        aside.execute(() -> {
            try {
                long began = System.nanoTime();
                DockerDisk disk = docker.disk();
                long took = System.nanoTime() - began;
                Platform.runLater(() -> {
                    measuring = false;
                    diskTook = took;
                    disk(disk);
                    if (stale) {
                        stale = false;
                        diskAt = longAgo();
                    }
                });
            } catch (RuntimeException e) {
                Platform.runLater(() -> {
                    measuring = false;
                    // Asked by hand it is tried again at once, by itself only much later.
                    diskAt = System.nanoTime() - DISK_EVERY / 5;
                });
                missed("Reading what Docker keeps on the disk failed", e);
            }
        });
    }

    void disk(DockerDisk disk) {
        if (closed) {
            return;
        }
        measured = true;
        diskAt = System.nanoTime();
        book.disk(disk);
        show(book.yard());
    }

    /** Something was taken off the disk or put on it: it is measured again with the next reading. */
    void unmeasured() {
        stale = measuring;
        diskAt = longAgo();
    }

    /** So far back that what it dates is read again, wherever the clock of this computer started from. */
    static long longAgo() {
        return System.nanoTime() - 2 * DISK_EVERY;
    }

    // Versions

    /** Asks where the images come from which versions there are; each answer is shown as it comes. */
    void versions() {
        if (docker == null || closed || news.working()) {
            return;
        }
        Map<String, String> images = images();
        if (images.isEmpty()) {
            return;
        }
        news = new News(Map.of(), images.size(), news.at(), true);
        wide = true;
        looked.clear();
        ask(images);
    }

    private Map<String, String> images() {
        Map<String, String> images = new LinkedHashMap<>();
        yard.boxes().stream().filter(box -> !box.facts().image().isEmpty())
                .forEach(box -> images.putIfAbsent(box.facts().image(), box.facts().imageId()));
        return images;
    }

    /** Once versions were asked for, an image that came since is asked for too: that of a container just updated. */
    private void others() {
        if (docker == null || closed || !wide || news.working()) {
            return;
        }
        Map<String, String> images = images();
        images.keySet().removeAll(news.found().keySet());
        images.keySet().removeAll(looked);
        if (!images.isEmpty()) {
            news = new News(news.found(), news.found().size() + images.size(), news.at(), true);
            ask(images);
        }
    }

    private void ask(Map<String, String> images) {
        looked.addAll(images.keySet());
        screen.changed();
        aside.execute(() -> {
            Map<String, Versions.Local> known = new LinkedHashMap<>();
            try {
                Map<String, Versions.Local> here = docker.locals(new HashSet<>(images.values()));
                images.forEach((image, id) -> known.put(image, here.getOrDefault(id, Versions.Local.UNKNOWN)));
                Platform.runLater(() -> locals.putAll(known));
            } catch (RuntimeException e) {
                missed("Reading the images failed", e);
                Platform.runLater(() -> {
                    looked.removeAll(images.keySet());
                    news = news.found().isEmpty() ? new News(Map.of(), 0, null, false)
                            : new News(news.found(), news.found().size(), news.at(), false);
                    screen.changed();
                });
                return;
            }
            docker.versions(known, found -> Platform.runLater(() -> found(found)));
            Platform.runLater(() -> {
                news = new News(news.found(), news.asked(), Instant.now(), false);
                screen.changed();
            });
        });
    }

    /** What is known of the image of one here, read when it was not yet. */
    void local(Box box, Consumer<Versions.Local> take) {
        String image = box.facts().image();
        Versions.Local known = locals.get(image);
        if (known != null || docker == null || closed) {
            if (known != null) {
                take.accept(known);
            }
            return;
        }
        opened.execute(() -> part("Reading an image failed", () -> docker.locals(Set.of(box.facts().imageId())), here -> {
            Versions.Local its = here.getOrDefault(box.facts().imageId(), Versions.Local.UNKNOWN);
            locals.put(image, its);
            take.accept(its);
        }));
    }

    /** Asks which versions there are of the image of one. */
    void version(Box box, Consumer<Versions.Found> take) {
        local(box, its -> opened.execute(() -> docker.versions(Map.of(box.facts().image(), its), found -> Platform.runLater(() -> {
            if (!closed) {
                found(found);
                take.accept(found);
            }
        }))));
    }

    /** All that is newer than the image of one. */
    void newer(Box box, Consumer<List<String>> take, Consumer<String> lose) {
        if (docker == null || closed) {
            return;
        }
        opened.execute(() -> {
            try {
                List<String> tags = docker.newer(box.facts().image());
                Platform.runLater(() -> take.accept(tags));
            } catch (IOException | RuntimeException e) {
                LOG.log(System.Logger.Level.WARNING, "Asking for the versions of an image failed", e);
                Platform.runLater(() -> lose.accept(t("its registry does not answer")));
            }
        });
    }

    /** How much there is to download of another image than the one it has; nothing is told when that is not known. */
    void load(Box box, String image, Consumer<Versions.Load> take) {
        local(box, its -> opened.execute(() -> {
            try {
                Versions.Load load = docker.load(image, its);
                Platform.runLater(() -> take.accept(load));
            } catch (IOException | RuntimeException e) {
                LOG.log(System.Logger.Level.DEBUG, "What an image weighs is not known", e);
            }
        }));
    }

    private void found(Versions.Found one) {
        Map<String, Versions.Found> all = new HashMap<>(news.found());
        all.put(one.image(), one);
        news = new News(all, Math.max(news.asked(), all.size()), Instant.now(), news.working());
        screen.changed();
    }

    // What is written down

    private void noted() {
        if (ledger == null || server.isEmpty()) {
            return;
        }
        aside.execute(() -> {
            try {
                List<Moment> read = ledger.of(server);
                Platform.runLater(() -> {
                    noted = read;
                    show(book.yard());
                });
            } catch (IOException e) {
                LOG.log(System.Logger.Level.WARNING, "What was done from here could not be read", e);
            }
        });
    }

    /** Writes down what was done from here. */
    void note(Moment one) {
        List<Moment> all = new ArrayList<>(noted);
        all.add(one);
        noted = List.copyOf(all);
        moments = Story.of(yard, noted);
        each = Story.each(yard, noted);
        if (ledger != null && !server.isEmpty()) {
            aside.execute(() -> {
                try {
                    ledger.note(server, one);
                } catch (IOException e) {
                    LOG.log(System.Logger.Level.WARNING, "What was done from here could not be written down", e);
                }
            });
        }
    }

    // Asking

    /** Sends something somebody asked for, and tells how it went. */
    void send(String what, Supplier<CommandEntry> call, Consumer<CommandEntry> done) {
        if (docker == null || closed) {
            return;
        }
        screen.busy(+1, what);
        sending++;
        hands.execute(() -> {
            CommandEntry entry = null;
            String why = null;
            try {
                entry = call.get();
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.WARNING, what + " failed", e);
                why = reason(e);
            }
            CommandEntry result = entry != null ? entry : new CommandEntry(Instant.now(), what, false, CommandEntry.NOT_RUN, "", why, Duration.ZERO);
            Platform.runLater(() -> {
                sending--;
                screen.busy(-1, null);
                if (!closed) {
                    done.accept(result);
                }
            });
        });
    }

    static String reason(RuntimeException e) {
        return e.getMessage() == null || e.getMessage().isBlank() ? e.getClass().getSimpleName() : e.getMessage();
    }

    // Previews

    void fill(Yard now, List<Moment> happened, News found, Map<String, String> said, boolean disk) {
        listed = true;
        measured = disk;
        words.putAll(said);
        noted = happened;
        news = found;
        show(now);
    }

    /** What the server knows of an image. */
    void knows(String image, Versions.Local its) {
        locals.put(image, its);
    }

    void lose(String why) {
        lost = why;
        screen.failed(why);
    }
}
