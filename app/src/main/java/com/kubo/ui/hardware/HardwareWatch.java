package com.kubo.ui.hardware;

import com.kubo.command.CommandEntry;
import com.kubo.hardware.Hardware;
import com.kubo.hardware.HardwareService;
import com.kubo.hardware.Smart;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The machine under the server, read once for everything of Kubo that shows it: the page of its own, the heat on
 * the server page. What moves is read again every few seconds, and only while somebody looks. Used on the JavaFX
 * thread; the reading happens beside it.
 */
public final class HardwareWatch {

    private static final double EVERY = 5;
    /** A test on a disk moves by the minute. */
    private static final int TEST_TURNS = 6;

    private final HardwareService service;
    private final BooleanSupplier awake;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-hardware");
        thread.setDaemon(true);
        return thread;
    });
    private final Timeline poll = new Timeline(new KeyFrame(Duration.seconds(EVERY), event -> live()));
    private final List<Runnable> listeners = new ArrayList<>();

    private Hardware machine;
    private Hardware.Uses uses;
    private Smart.Report health;
    private Map<String, Hardware.Pace> paces = Map.of();
    private String problem = "";
    private boolean reading;
    private boolean beating;
    private final com.kubo.command.Pace pace;
    private boolean closed;
    /** Set when the server left one of these questions without an answer. */
    private volatile boolean missed;
    private int turns;
    /** The disks that said they slept and were seen at work since: asked again, once each. */
    private final Set<String> woken = new HashSet<>();

    /** @param awake whether somebody looks at what moves */
    public HardwareWatch(HardwareService service, BooleanSupplier awake, com.kubo.command.Pace pace) {
        this.service = service;
        this.awake = awake;
        this.pace = pace;
        poll.setCycleCount(Timeline.INDEFINITE);
    }

    /** Told each time something new is known. */
    public void listen(Runnable listener) {
        listeners.add(listener);
    }

    /** What the machine is, or null before it is read. */
    public Hardware machine() {
        return machine;
    }

    /** Who writes where, or null while it is not read. */
    public Hardware.Uses uses() {
        return uses;
    }

    /** What the disks say of themselves, or null while it is not read or root is off. */
    public Smart.Report health() {
        return health;
    }

    public Map<String, Hardware.Pace> paces() {
        return paces;
    }

    public String problem() {
        return problem;
    }

    public boolean reading() {
        return reading;
    }

    public boolean elevated() {
        return service != null && service.elevated();
    }

    /** True once it is known that this machine has something of its own to show. */
    public boolean worthShowing() {
        return machine != null && machine.worthShowing();
    }

    /** Reads it all: what it is, then who uses it, then the health of its disks when root is on. */
    public void read() {
        if (service == null || closed || reading) {
            return;
        }
        reading = true;
        missed = false;
        tell();
        worker.execute(() -> {
            Hardware read = null;
            String trouble = "";
            try {
                read = service.read();
            } catch (RuntimeException failed) {
                trouble = failed.getMessage() == null ? failed.getClass().getSimpleName() : failed.getMessage();
                missed = true;
            }
            Hardware answer = read;
            String said = trouble;
            Platform.runLater(() -> {
                problem = said;
                if (answer != null) {
                    machine = answer;
                    paces = Map.of();
                }
                if (worthShowing()) {
                    poll.play();
                    besides();
                } else {
                    reading = false;
                }
                tell();
            });
        });
    }

    /** The line to the server was cut and is open again: what had no answer is asked again. */
    public void lineBack() {
        if (missed) {
            read();
        }
    }

    /** Root was turned on or off: what it opens is read again. */
    public void rootChanged() {
        if (worthShowing() && !closed) {
            health = null;
            reading = true;
            tell();
            besides();
        }
    }

    /** Who uses the disks and how they are: what a rented server is never asked. */
    private void besides() {
        Hardware known = machine;
        worker.execute(() -> {
            Hardware.Uses found = quiet(() -> service.uses(known));
            Platform.runLater(() -> {
                uses = found;
                tell();
            });
            Smart.Report said = service.elevated() ? healthOf(known) : null;
            Platform.runLater(() -> {
                health = said;
                reading = false;
                tell();
            });
        });
    }

    /** How the disks are; without an answer that is what is said, not that they are well. */
    private Smart.Report healthOf(Hardware known) {
        try {
            return service.health(known);
        } catch (RuntimeException unread) {
            missed = true;
            return Smart.Report.unanswered(unread.getMessage() == null ? unread.getClass().getSimpleName()
                    : unread.getMessage());
        }
    }

    /** Asks the disks again how they are. */
    public void askHealth() {
        Hardware known = machine;
        if (known == null || closed || !elevated()) {
            return;
        }
        worker.execute(() -> {
            Smart.Report said = quiet(() -> service.health(known));
            Platform.runLater(() -> {
                health = said == null ? health : said;
                tell();
            });
        });
    }

    private void live() {
        if (closed || reading || beating || machine == null || !pace.rested() || !awake.getAsBoolean()) {
            return;
        }
        if (++turns % TEST_TURNS == 0 && health != null
                && health.disks().values().stream().anyMatch(one -> one.test() >= 0)) {
            askHealth();
        }
        beating = true;
        pace.begins();
        Hardware known = machine;
        worker.execute(() -> {
            Hardware now = quiet(() -> service.live(known));
            Platform.runLater(() -> {
                beating = false;
                pace.ends();
                if (now != null && machine == known) {
                    paces = now.since(known);
                    machine = now;
                    if (wokenSince(health, paces, woken)) {
                        askHealth();
                    }
                    tell();
                }
            });
        });
    }

    /**
     * True when a disk that said it slept works now, and was not asked about it yet.
     *
     * @param asked the ones asked already, kept up to date: one that sleeps again may be asked again
     */
    static boolean wokenSince(Smart.Report health, Map<String, Hardware.Pace> paces, Set<String> asked) {
        if (health == null) {
            return false;
        }
        asked.removeIf(name -> !asleep(health, name));
        boolean one = false;
        for (Map.Entry<String, Hardware.Pace> disk : paces.entrySet()) {
            if (disk.getValue().moving() && asleep(health, disk.getKey())) {
                one |= asked.add(disk.getKey());
            }
        }
        return one;
    }

    private static boolean asleep(Smart.Report health, String disk) {
        Smart said = health.disks().get(disk);
        return said != null && said.verdict() == Smart.Verdict.ASLEEP;
    }

    /** Does something on the server, then tells how it went: null, or what the server said. */
    public void act(Supplier<CommandEntry> action, Consumer<String> done) {
        worker.execute(() -> {
            String trouble = null;
            try {
                CommandEntry entry = action.get();
                if (!entry.success()) {
                    String said = (entry.error() + "\n" + entry.output()).strip();
                    trouble = said.isEmpty() ? "code " + entry.exitCode() : said.lines()
                            .reduce((first, second) -> second).orElse(said);
                }
            } catch (RuntimeException failed) {
                trouble = failed.getMessage();
            }
            String said = trouble;
            Platform.runLater(() -> done.accept(said));
        });
    }

    public HardwareService service() {
        return service;
    }

    public void close() {
        closed = true;
        poll.stop();
        worker.shutdownNow();
    }

    /** Only for the previews. */
    void showForPreview(Hardware machine, Hardware.Uses uses, Smart.Report health, Map<String, Hardware.Pace> paces) {
        this.machine = machine;
        this.uses = uses;
        this.health = health;
        this.paces = paces;
        tell();
    }

    private void tell() {
        if (!closed) {
            List.copyOf(listeners).forEach(Runnable::run);
        }
    }

    private <T> T quiet(Supplier<T> reading) {
        try {
            return reading.get();
        } catch (RuntimeException unread) {
            missed = true;
            return null;
        }
    }
}
