package com.kubo.demo;

import com.kubo.demo.Machines.Machine;
import com.kubo.i18n.Words;
import com.kubo.ui.files.ScreenDriver;
import javafx.application.Platform;
import javafx.scene.image.WritableImage;
import javafx.scene.input.KeyCode;
import javafx.scene.robot.Robot;
import javafx.stage.Screen;
import javafx.stage.Stage;

import javax.imageio.ImageIO;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

/**
 * The filmed demonstrations: the real Kubo, opened on servers made up for the purpose and used by a hand everybody
 * sees. They play one after the other without a stop, a title between two, and whoever records the screen has nothing
 * to do; {@code -Ppick} chooses and starts each one with a key instead.
 *
 * <p>Run with {@code gradlew demo}, which needs Multipass and a screen; {@code -Pfilm=network,disks} picks films,
 * {@code -Plang=en} the language, {@code -Ppace=1.2} the speed. {@code -Prehearse} plays them without waiting and keeps
 * a picture of every second in build/reports/demo.
 */
public final class Demo {

    private static boolean rehearsing;
    private static Path reports;
    private static double pace;
    /** The file whose lines are played as they are written, empty when a film is. */
    private static final String LIVE = System.getProperty("kubo.demo.live", "");

    private Demo() {
    }

    public static void main(String[] args) throws Exception {
        reports = Path.of(args[0]);
        rehearsing = Boolean.getBoolean("kubo.demo.rehearse");
        pace = Double.parseDouble(System.getProperty("kubo.demo.pace", "1"));
        ScreenDriver.reportInto(reports);
        CompletableFuture<Void> up = new CompletableFuture<>();
        Platform.startup(() -> up.complete(null));
        up.get();
        Platform.setImplicitExit(false);
        Words.use(System.getProperty("kubo.language", "fr").equals("en") ? Words.Language.ENGLISH
                : Words.Language.FRENCH);
        int exit = 0;
        try {
            Machines machines = new Machines(Path.of(args[1]), Path.of(System.getProperty("jdk.net.hosts.file")));
            List<Film> films = asked(System.getProperty("kubo.demo.film", ""));
            if (rehearsing || !LIVE.isBlank() || Boolean.getBoolean("kubo.demo.pick")) {
                play(machines, films);
            } else {
                roll(machines, films);
            }
        } catch (Throwable why) {
            why.printStackTrace(System.out);
            exit = 1;
        }
        System.out.flush();
        Runtime.getRuntime().halt(exit);
    }

    private static List<Film> asked(String names) {
        if (names.isBlank()) {
            return List.of(Film.values());
        }
        return Arrays.stream(names.split(",")).map(name -> Arrays.stream(Film.values())
                .filter(film -> film.key.equals(name.strip())).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("no film " + name + " among "
                        + Arrays.stream(Film.values()).map(film -> film.key).collect(Collectors.joining(", ")))))
                .toList();
    }

    /** Every film in one go, from a title to the last picture, for a recording that is never touched. */
    private static void roll(Machines machines, List<Film> films) throws Exception {
        Films.machines = machines;
        List<Machine> all = Arrays.stream(Machine.values()).filter(machine -> films.stream()
                .anyMatch(film -> film.machines.contains(machine))).toList();
        boolean french = Words.french();
        AtomicBoolean stopped = new AtomicBoolean();
        AtomicReference<Hand> playing = new AtomicReference<>();
        Runnable stop = () -> {
            stopped.set(true);
            Hand hand = playing.get();
            if (hand != null) {
                hand.stop();
            }
        };
        Backdrop backdrop = Backdrop.open(all, stop);
        try {
            ScreenDriver.act(() -> Cue.whilePlaying(stop));
            backdrop.say(french ? "les serveurs démarrent" : "the servers are starting");
            machines.told = backdrop::tell;
            machines.up(all);
            machines.told = (machine, state) -> { };
            for (Machine machine : all) {
                backdrop.tell(machine, Machines.State.READY);
            }
            for (int left = 15; left > 0 && !stopped.get(); left--) {
                backdrop.say((french ? "lance l’enregistrement, départ dans " : "start recording, it begins in ") + left);
                Thread.sleep(1_000);
            }
            ScreenDriver.act(Demo::putTheMouseAway);
            backdrop.title();
            Thread.sleep(2_600);
            for (int i = 0; i < films.size() && !stopped.get(); i++) {
                Film film = films.get(i);
                Studio studio = new Studio();
                Hand hand = new Hand(pace);
                hand.insists = true;
                playing.set(hand);
                String title = (i + 1) + "/" + films.size() + "  " + film.key + "  ·  ";
                long since = System.nanoTime();
                try {
                    backdrop.chapter(i + 1, films.size(), french ? film.french : film.english,
                            french ? film.aboutFrench : film.aboutEnglish);
                    if (i > 0) {
                        backdrop.cover();
                    }
                    closed(playedBefore);
                    playedBefore = () -> {
                        hand.end();
                        studio.close();
                    };
                    dressed(machines, film, studio, hand);
                    hand.start();
                    // Long enough to be read, whatever the servers took.
                    Thread.sleep(Math.max(300, 3_200 - (System.nanoTime() - since) / 1_000_000));
                    say(title + "ready in " + Math.round((System.nanoTime() - since) / 1e9) + " s");
                    ScreenDriver.act(() -> RealMouse.hold(true));
                    since = System.nanoTime();
                    backdrop.uncover(ScreenDriver.fx(hand::front));
                    film.scene.play(hand);
                    hand.read(1.5);
                    say(title + Math.round((System.nanoTime() - since) / 1e9) + " s  ·  " + hand.smoothness());
                } catch (Hand.Stopped asked) {
                    say(title + "stopped");
                } catch (Exception | AssertionError why) {
                    // The recording goes on with the next one.
                    say(title + "BROKE after " + Math.round((System.nanoTime() - since) / 1e9) + " s: " + why);
                }
            }
            if (!stopped.get()) {
                backdrop.end();
                backdrop.cover();
            }
            closed(playedBefore);
            if (stopped.get()) {
                backdrop.close();
            }
            long shown = System.currentTimeMillis();
            putAway(machines, all);
            Thread.sleep(stopped.get() ? 0 : Math.max(0, 12_000 - (System.currentTimeMillis() - shown)));
        } finally {
            ScreenDriver.act(() -> RealMouse.hold(false));
            backdrop.close();
        }
    }

    /** What closes the film before: its last picture stays until the next title has come over it. */
    private static Closing playedBefore = () -> { };

    private interface Closing {
        void run() throws Exception;
    }

    private static void closed(Closing before) {
        playedBefore = () -> { };
        try {
            before.run();
        } catch (Exception why) {
            say("the film before did not close: " + why);
        }
    }

    /** The real mouse waits against the right edge. Not at the bottom: a taskbar that hides by itself would come out. */
    private static void putTheMouseAway() {
        new Robot().mouseMove(Screen.getPrimary().getBounds().getMaxX() - 1,
                Screen.getPrimary().getBounds().getMaxY() / 2);
    }

    private static void putAway(Machines machines, java.util.Collection<Machine> used) throws Exception {
        if (Boolean.getBoolean("kubo.demo.stop") && !used.isEmpty()) {
            say("putting the servers away");
            machines.stop(List.copyOf(used));
        }
    }

    private static void play(Machines machines, List<Film> films) throws Exception {
        Films.machines = machines;
        boolean alone = rehearsing || !LIVE.isBlank();
        Set<Machine> used = new LinkedHashSet<>();
        Film film = alone || films.size() == 1 ? films.get(0) : Cue.pick(films, films.get(0));
        while (film != null) {
            Cue.Wish wish = one(machines, film, films.indexOf(film) + 1, films.size(), !used.isEmpty());
            used.addAll(film.machines);
            int next = films.indexOf(film) + 1;
            film = switch (wish) {
                case AGAIN -> film;
                case NEXT -> next < films.size() ? films.get(next) : alone ? null : Cue.pick(films, film);
                case LIST -> films.size() == 1 ? null : Cue.pick(films, film);
                default -> null;
            };
        }
        putAway(machines, used);
    }

    /** The servers a film needs, running and as it finds them, then Kubo opened on them. */
    private static void ready(Machines machines, Film film, Studio studio, Hand hand, String title, boolean used)
            throws Exception {
        boolean quiet = rehearsing || !LIVE.isBlank();
        Cue.Wait wait = quiet ? null : new Cue.Wait(title, Words.french() ? film.french : film.english, film.machines);
        machines.told = quiet ? (machine, state) -> { } : wait::tell;
        try {
            machines.up(film.machines);
            // Rehearsing one film again and again, the machines are as the last one left them.
            if (used || !Boolean.getBoolean("kubo.demo.asis")) {
                dressed(machines, film);
            }
            studio.remembers(film.remembered, film.machines);
            film.prepare.with(hand, studio);
        } finally {
            if (wait != null) {
                wait.close();
            }
        }
        hand.start();
    }

    private static void dressed(Machines machines, Film film) throws Exception {
        List<CompletableFuture<Void>> dressing = new ArrayList<>();
        for (Machine machine : film.machines) {
            dressing.add(CompletableFuture.runAsync(() -> machines.dress(machine, film)));
        }
        for (CompletableFuture<Void> one : dressing) {
            one.get();
        }
    }

    private static void dressed(Machines machines, Film film, Studio studio, Hand hand) throws Exception {
        dressed(machines, film);
        studio.remembers(film.remembered, film.machines);
        film.prepare.with(hand, studio);
    }

    /** One film, from Kubo opening to its last picture; what to do next. */
    private static Cue.Wish one(Machines machines, Film film, int number, int count, boolean used) throws Exception {
        Studio studio = new Studio();
        Hand hand = new Hand(pace);
        hand.insists = !rehearsing && LIVE.isBlank();
        AtomicBoolean stopped = new AtomicBoolean();
        String title = number + "/" + count;
        boolean french = Words.french();
        try {
            say(title + "  " + film.key + "  ·  getting ready");
            ready(machines, film, studio, hand, title, used);
            if (!LIVE.isBlank()) {
                ScreenDriver.act(() -> RealMouse.hold(true));
                Live.follow(Path.of(LIVE), reports.resolve("live"), hand);
                return Cue.Wish.LEAVE;
            }
            if (!rehearsing) {
                Cue.Wish wish = Cue.ask(title, french ? film.french : film.english, french ? film.aboutFrench
                        : film.aboutEnglish, french ? List.of("F9     lancer, le film part 3 secondes après",
                        "F8     pendant le film : l’arrêter", "←      la liste des films", "Échap  quitter")
                        : List.of("F9   play, it starts 3 seconds later", "F8   while it plays: stop it",
                        "←    the list of films", "Esc  leave"), Map.of(KeyCode.F9, Cue.Wish.PLAY, KeyCode.LEFT,
                        Cue.Wish.LIST, KeyCode.ESCAPE, Cue.Wish.LEAVE));
                if (wish != Cue.Wish.PLAY) {
                    return wish;
                }
                ScreenDriver.act(() -> {
                    hand.front().toFront();
                    hand.front().requestFocus();
                    putTheMouseAway();
                    Cue.whilePlaying(() -> {
                        stopped.set(true);
                        hand.stop();
                    });
                });
                Thread.sleep(3_000);
            }
            Reel reel = rehearsing ? new Reel(reports.resolve(film.key), hand) : null;
            long since = System.nanoTime();
            ScreenDriver.act(() -> RealMouse.hold(true));
            try {
                film.scene.play(hand);
                hand.read(2.5);
                say(title + "  " + film.key + "  ·  " + Math.round((System.nanoTime() - since) / 1e9) + " s  ·  "
                        + hand.smoothness());
            } catch (Hand.Stopped asked) {
                say(title + "  " + film.key + "  ·  stopped");
            } catch (Exception | AssertionError why) {
                say(title + "  " + film.key + "  ·  BROKE after " + Math.round((System.nanoTime() - since) / 1e9)
                        + " s: " + why);
                if (rehearsing) {
                    why.printStackTrace(System.out);
                }
            } finally {
                ScreenDriver.act(() -> RealMouse.hold(false));
                if (reel != null) {
                    reel.close();
                }
            }
            if (rehearsing) {
                return Cue.Wish.NEXT;
            }
            return Cue.ask(title, french ? film.french : film.english, french ? (stopped.get() ? "arrêté"
                    : "terminé, tu peux arrêter l’enregistrement") : (stopped.get() ? "stopped"
                    : "over, the recording can stop"), french ? List.of("→      film suivant",
                    "R      refaire celui-ci", "←      la liste des films", "Échap  quitter") : List.of("→    next film",
                    "R    this one again", "←    the list of films", "Esc  leave"), Map.of(KeyCode.RIGHT, Cue.Wish.NEXT,
                    KeyCode.R, Cue.Wish.AGAIN, KeyCode.LEFT, Cue.Wish.LIST, KeyCode.ESCAPE, Cue.Wish.LEAVE));
        } finally {
            hand.end();
            studio.close();
        }
    }

    static void say(String line) {
        System.out.println("  " + line);
        System.out.flush();
    }

    /** A picture a second of what a film shows, to look at it without recording anything. */
    private static final class Reel implements AutoCloseable {

        private final Path folder;
        private final Hand hand;
        private final ExecutorService writing = Executors.newSingleThreadExecutor();
        private final Thread turning;
        private volatile boolean over;

        Reel(Path folder, Hand hand) throws IOException {
            this.folder = folder;
            this.hand = hand;
            Files.createDirectories(folder);
            try (var old = Files.list(folder)) {
                for (Path one : old.toList()) {
                    Files.delete(one);
                }
            }
            turning = new Thread(this::turn, "reel");
            turning.start();
        }

        private void turn() {
            long since = System.currentTimeMillis();
            for (int i = 0; !over; i++) {
                try {
                    long wait = since + i * 1000L - System.currentTimeMillis();
                    if (wait > 0) {
                        Thread.sleep(wait);
                    }
                    picture(i);
                } catch (InterruptedException end) {
                    return;
                } catch (Exception missed) {
                    say("no picture " + i + ": " + missed);
                }
            }
        }

        private void picture(int number) throws Exception {
            WritableImage image = ScreenDriver.fx(() -> {
                Stage front = hand.front();
                return front.getScene().snapshot(null);
            });
            writing.execute(() -> {
                try {
                    ImageIO.write(javafx.embed.swing.SwingFXUtils.fromFXImage(image, null), "png",
                            folder.resolve(String.format("%03d.png", number)).toFile());
                } catch (IOException e) {
                    say("no picture " + number + ": " + e);
                }
            });
        }

        @Override
        public void close() throws Exception {
            over = true;
            turning.join(3_000);
            writing.shutdown();
            writing.awaitTermination(60, java.util.concurrent.TimeUnit.SECONDS);
        }
    }
}
