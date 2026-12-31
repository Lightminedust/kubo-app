package com.kubo.ui.home;

import com.kubo.health.Finding;
import com.kubo.ui.ClickMap;
import com.kubo.ui.Dock;
import com.kubo.ui.LiveTimer;
import com.kubo.ui.look.Brush;
import com.kubo.ui.look.Style;
import com.kubo.ui.look.Wallpaper;
import javafx.application.Platform;
import javafx.beans.value.ObservableValue;
import javafx.scene.Scene;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.stage.Window;

import java.lang.ref.WeakReference;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * What stands on the home of a server, as on a desktop: at the left what time it is, how the machine is loaded and what there is to do
 * on it; at the right the sign of each of its screens, and under them its accounts. Nothing moves by itself. What a thing has to tell
 * beyond what is always seen of it comes on a note beside it, while it is pointed at.
 */
public final class HomeMap extends ClickMap {

    /** A value on its way to another. */
    private static final class Ease {
        private final double fast;
        private double at;
        private double to;

        Ease(double fast) {
            this.fast = fast;
        }

        /** Gives back whether it has not arrived yet. */
        boolean step(double passed) {
            at = Math.abs(to - at) < 0.004 * Math.max(1, Math.abs(to)) ? to : at + (to - at) * (1 - Math.exp(-passed * fast));
            return at != to;
        }

        void set(double both) {
            at = both;
            to = both;
        }
    }

    /** The two panes that are pointed at like a screen is. */
    enum Pane {
        MACHINE, TODO
    }

    /** How long the pointer rests on something before its note comes, and how long that stays once it left. */
    private static final long REST = 170;
    private static final long STAYS = 90;
    /** Between a thing and its note. */
    private static final double APART = 14;

    private final LiveTimer clock = new LiveTimer(this, this::pace, seconds -> step());
    /** Whether it is in a window that is open. */
    private final ObservableValue<Boolean> there = sceneProperty().flatMap(Scene::windowProperty).flatMap(Window::showingProperty).orElse(false);
    private HomePlan plan = HomePlan.of(1365, 663);
    private Map<Place, Sight> sights = Map.of();
    private Machine machine = Machine.NONE;
    /** What the screens have to tell, worked out once for each reading and not for each picture. */
    private final Map<Place, List<Info>> infos = new EnumMap<>(Place.class);
    private Health health = Health.NONE;
    private Set<Place> open = Set.of();
    private Set<Place> opening = Set.of();
    private Function<Place, String> names = Place::screen;
    private Style style = Style.KUBO;
    private Consumer<String> onOpen = key -> { };
    private Consumer<Finding> onPick = finding -> { };
    private Runnable onMachine = () -> { };
    private Runnable onHealth = () -> { };
    private Runnable onCheck = () -> { };
    /** What the picture behind it says now, and where. */
    private Supplier<Wallpaper.Spoken> spoken = () -> null;
    /** What draws the glass a note is written on. */
    private BiConsumer<Brush, Wallpaper.Pane> glass = (gc, pane) -> { };
    private Supplier<LocalDateTime> now = LocalDateTime::now;
    /** How many minutes later it is on the server than here. */
    private int later;

    /** What is under the pointer, or was reached with the keys: a {@link Place} or a {@link Pane}. */
    private Object pointed;
    private Place keyed;
    private Place pressed;
    private final Map<Object, Ease> lit = new java.util.HashMap<>();
    /** What the note is about: it stays while it goes. */
    private Object noted;
    private final Ease note = new Ease(15);
    private final Ease noteY = new Ease(17);
    /** Where the note stands, nothing while there is none. */
    private HomePlan.Area noteAt = new HomePlan.Area(0, 0, 0, 0);

    /** Whether something else stands at the left now. */
    private boolean aside;
    private boolean ticking;
    private boolean still;
    private double time;
    private long stepped = -1;

    public HomeMap() {
        super(false);
        setFocusTraversable(true);
        for (Place one : Place.values()) {
            lit.put(one, new Ease(16));
        }
        for (Pane one : Pane.values()) {
            lit.put(one, new Ease(16));
        }
        there.addListener((observable, before, now) -> tick());
        addEventHandler(KeyEvent.KEY_PRESSED, this::key);
        addEventHandler(MouseEvent.MOUSE_MOVED, event -> keyed = null);
        addEventHandler(MouseEvent.MOUSE_PRESSED, event -> {
            requestFocus();
            press(pointed instanceof Place place ? place : null);
        });
        addEventHandler(MouseEvent.MOUSE_RELEASED, event -> press(null));
        addEventHandler(MouseEvent.MOUSE_EXITED, event -> press(null));
    }

    /** @param onOpen given what to open: the name of a screen, or a thing on it such as "services:nginx" */
    public void setOnOpen(Consumer<String> onOpen) {
        this.onOpen = onOpen;
    }

    public void setOnPick(Consumer<Finding> onPick) {
        this.onPick = onPick;
    }

    public void setOnMachine(Runnable onMachine) {
        this.onMachine = onMachine;
    }

    public void setOnHealth(Runnable onHealth) {
        this.onHealth = onHealth;
    }

    public void setOnCheck(Runnable onCheck) {
        this.onCheck = onCheck;
    }

    public void setSpoken(Supplier<Wallpaper.Spoken> spoken) {
        this.spoken = spoken;
    }

    public void setGlass(BiConsumer<Brush, Wallpaper.Pane> glass) {
        this.glass = glass;
    }

    /** What the screens are called. */
    public void setNames(Function<Place, String> names) {
        this.names = names;
        paint();
    }

    /** What all of it is drawn with. */
    public void setStyle(Style style) {
        this.style = style;
        paint();
    }

    public void show(Map<Place, Sight> sights) {
        this.sights = Map.copyOf(sights);
        later = apart(sights.getOrDefault(Place.TASKS, Sight.READING).hour(), now.get());
        infos.clear();
        wake();
    }

    public void show(Machine machine) {
        if (!machine.equals(this.machine)) {
            this.machine = machine;
            infos.clear();
            wake();
        }
    }

    public void show(Health health) {
        this.health = health;
        wake();
    }

    /** The ones whose window is open. */
    public void open(Set<Place> places) {
        if (!places.equals(open)) {
            open = Set.copyOf(places);
            paint();
        }
    }

    /** The ones that were clicked and whose window is still to come. */
    public void opening(Set<Place> places) {
        opening = Set.copyOf(places);
        wake();
    }

    /** Leaves its left side to something else, or takes it back. */
    public void aside(boolean aside) {
        this.aside = aside;
        paint();
    }

    /**
     * How many minutes later it is there than here, to the quarter of an hour: that is how far time zones are from each other.
     *
     * @param hour what time it is there, in hours; negative when nobody knows
     */
    static int apart(double hour, LocalDateTime here) {
        if (hour < 0) {
            return 0;
        }
        double less = hour * 60 - here.getHour() * 60 - here.getMinute();
        int quarters = (int) Math.round(less / 15);
        // The nearest way around the day.
        return Math.floorMod(quarters + 48, 96) * 15 - 720;
    }

    // By itself

    private List<Info> infos(Place place) {
        return infos.computeIfAbsent(place, one -> Infos.of(one, sights.getOrDefault(one, Sight.READING), machine));
    }

    private static void later(long millis, HomeMap its, Consumer<HomeMap> act) {
        // Held weakly: a window that is closed is not kept for its next minute.
        WeakReference<HomeMap> map = new WeakReference<>(its);
        CompletableFuture.delayedExecutor(millis, TimeUnit.MILLISECONDS).execute(() -> Platform.runLater(() -> {
            HomeMap one = map.get();
            if (one != null) {
                act.accept(one);
            }
        }));
    }

    /** It is drawn again when the minute changes. */
    private void tick() {
        if (ticking || still || !there.getValue()) {
            return;
        }
        ticking = true;
        paint();
        later(60_000 - now.get().getSecond() * 1000L - now.get().getNano() / 1_000_000 + 40, this, map -> {
            map.ticking = false;
            map.tick();
        });
    }

    /** What is pointed at changed. */
    private void points(Object to) {
        pointed = to;
        if (to != null && content(to) != null) {
            if (note.at > 0.3) {
                notes(to);
            } else {
                later(REST, this, map -> {
                    if (map.pointed == to) {
                        map.notes(to);
                        map.wake();
                    }
                });
            }
        } else if (note.to > 0) {
            later(STAYS, this, map -> {
                if (map.pointed == null || map.content(map.pointed) == null) {
                    map.note.to = 0;
                    map.wake();
                }
            });
        }
    }

    /** The note comes, or goes over to that. */
    private void notes(Object to) {
        boolean near = note.at > 0.3 && noted != null && right(noted) == right(to);
        if (!near) {
            note.at = 0;
        }
        noted = to;
        note.to = 1;
        noteY.to = noteTop(to);
        if (!near) {
            noteY.set(noteY.to);
        }
    }

    private boolean reading() {
        return !opening.isEmpty() || health.checking() && health.fix() + health.look() == 0 || machine.gauges().isEmpty()
                || HomePlan.ACCOUNTS.stream().anyMatch(one -> sights.getOrDefault(one, Sight.READING).state() == Sight.State.READING);
    }

    /** What moves by itself needs fewer pictures than what answers the pointer. */
    private double pace() {
        return pointed != null || note.at != note.to ? LiveTimer.EVERY_PULSE : LiveTimer.AMBIENT;
    }

    /** The clock runs while there is something to move, and no longer. */
    private void wake() {
        if (!still) {
            clock.start();
        }
        paint();
    }

    private void step() {
        long at = System.nanoTime();
        double passed = stepped < 0 ? 1.0 / 60 : Math.min(0.1, (at - stepped) / 1e9);
        stepped = at;
        time += passed;
        boolean moving = false;
        for (Map.Entry<Object, Ease> one : lit.entrySet()) {
            one.getValue().to = one.getKey() == pointed || one.getKey() == noted && note.to > 0 ? 1 : 0;
            moving |= one.getValue().step(passed);
        }
        moving |= note.step(passed) | noteY.step(passed);
        if (!moving && !reading()) {
            clock.stop();
            stepped = -1;
        }
        paint();
    }

    private void press(Place place) {
        if (pressed != place) {
            pressed = place;
            paint();
        }
    }

    private void key(KeyEvent event) {
        KeyCode code = event.getCode();
        if (code == KeyCode.ENTER && pointed instanceof Place place) {
            act(place).run();
        } else if (code.isArrowKey()) {
            keyed = pointed instanceof Place place ? beside(plan.boxes(), place, code) : Place.FILES;
            paint();
        } else if (code == KeyCode.ESCAPE && keyed != null) {
            keyed = null;
            paint();
        } else {
            return;
        }
        event.consume();
    }

    /** The nearest one on that side, or the same when there is none. */
    static Place beside(Map<Place, HomePlan.Box> boxes, Place from, KeyCode way) {
        HomePlan.Box its = boxes.get(from);
        if (its == null) {
            return from;
        }
        return boxes.values().stream().filter(one -> switch (way) {
            case LEFT -> one.right() <= its.x() + 1;
            case RIGHT -> one.x() >= its.right() - 1;
            case UP -> one.bottom() <= its.y() + 1;
            default -> one.y() >= its.bottom() - 1;
        }).min(Comparator.comparingDouble(one -> way == KeyCode.LEFT || way == KeyCode.RIGHT
                ? Math.abs(one.centre() - its.centre()) + 3 * apart(one.y(), one.bottom(), its.y(), its.bottom())
                // Over the wide pane of the accounts all are as near: the one in the middle.
                : Math.abs(one.middle() - its.middle()) + 3 * apart(one.x(), one.right(), its.x(), its.right()) + Math.abs(one.centre() - its.centre()) / 100))
                .map(HomePlan.Box::place).orElse(from);
    }

    /** How far two stretches are from each other; less than nothing where they meet. */
    private static double apart(double from, double to, double other, double end) {
        return Math.max(from, other) - Math.min(to, end);
    }

    /** What a click does: it opens the screen, on what is wrong there when something is. */
    private Runnable act(Place place) {
        return () -> {
            Sight sight = sights.getOrDefault(place, Sight.READING);
            onOpen.accept(sight.known() && sight.trouble() != null && !infos(place).isEmpty() ? infos(place).get(0).opens() : place.screen());
        };
    }

    // The note

    /** What a note tells of this; null when all there is to say is seen already. */
    private Notes.Content content(Object of) {
        if (of == Pane.MACHINE) {
            return machine.gauges().isEmpty() ? null : Notes.loaded(machine);
        }
        if (of == Pane.TODO) {
            int held = Cards.held(plan.todo(), health, style);
            return health.lines().size() > held ? Notes.more(health, held) : null;
        }
        Place place = (Place) of;
        Sight sight = sights.getOrDefault(place, Sight.READING);
        if (HomePlan.ACCOUNTS.contains(place)) {
            return !sight.known() || sight.items().isEmpty() ? null : place == Place.USERS ? Notes.people(sight) : Notes.clones(sight);
        }
        return Notes.screen(place, names.apply(place), sight, infos(place));
    }

    /** Whether it stands on the right side, and its note at the left of it. */
    private static boolean right(Object of) {
        return of instanceof Place;
    }

    /** Whether the pointer may go on the note: past the signs of other screens it could not. */
    private static boolean reached(Object of) {
        return !(of instanceof Place place) || HomePlan.ACCOUNTS.contains(place);
    }

    private double noteTop(Object of) {
        Notes.Content its = content(of);
        double tall = its == null ? noteAt.tall() : Notes.tall(its, style);
        double middle = of == Pane.MACHINE ? plan.machine().middle() : of == Pane.TODO ? plan.todo().middle() : of instanceof Place place && !HomePlan.ACCOUNTS.contains(place)
                ? plan.boxes().get(place).y() + 4 + plan.icon() / 2 : plan.boxes().get((Place) of).middle();
        return Math.round(Math.max(12, Math.min(getHeight() - Dock.TALL - 8 - tall, middle - tall / 2)));
    }

    // Drawing

    private final Cards.Acts acts = new Cards.Acts() {
        @Override
        public void open(String key) {
            onOpen.accept(key);
        }

        @Override
        public void pick(Health.Line line) {
            onPick.accept(line.finding());
        }

        @Override
        public void checkAgain() {
            onCheck.run();
        }
    };

    private double lit(Object of) {
        return lit.get(of).at;
    }

    private boolean over(HomePlan.Area at) {
        return over(at.x(), at.y(), at.wide(), at.tall());
    }

    @Override
    protected void draw(Brush gc, double w, double h, double t) {
        plan = HomePlan.of(w, h);
        // From the thing to its note there is a way that belongs to both.
        boolean onNote = noted != null && note.to > 0 && reached(noted) && noteAt.wide() > 0
                && over(noteAt.x() - (right(noted) ? 0 : APART), noteAt.y(), noteAt.wide() + APART, noteAt.tall());
        Wallpaper.Spoken words = spoken.get();
        if (words != null && words.act() != null) {
            hit(words.where().getMinX(), words.where().getMinY(), words.where().getWidth(), words.where().getHeight(), words.act());
        }
        Object under = keyed;
        for (HomePlan.Box box : plan.boxes().values()) {
            if (hit(box.x(), box.y(), box.wide(), box.tall(), act(box.place()))) {
                under = box.place();
            }
        }
        if (!aside && hit(plan.machine().x(), plan.machine().y(), plan.machine().wide(), plan.machine().tall(), onMachine)) {
            under = Pane.MACHINE;
        }
        if (!aside && hit(plan.todo().x(), plan.todo().y(), plan.todo().wide(), plan.todo().tall(), onHealth)) {
            under = Pane.TODO;
        }

        Cards.Hands hands = (act, x, y, wide, tall) -> hit(x, y, wide, tall, act);
        if (!aside) {
            HomeArt.clock(gc, plan.clock(), now.get(), later == 0 ? null : now.get().plusMinutes(later), style);
            Cards.machine(gc, plan.machine(), machine, style, lit(Pane.MACHINE), time);
            Cards.todo(gc, plan.todo(), health, style, lit(Pane.TODO), hands, acts, time);
        }
        for (HomePlan.Box box : plan.boxes().values()) {
            Place place = box.place();
            HomeArt.Look look = new HomeArt.Look(opening.contains(place) ? 1 : lit(place), place == pressed, open.contains(place), opening.contains(place));
            Sight sight = sights.getOrDefault(place, Sight.READING);
            if (HomePlan.ACCOUNTS.contains(place)) {
                HomeArt.account(gc, box, names.apply(place), sight, infos(place), look, style, hands, acts, time);
            } else {
                HomeArt.icon(gc, box, plan.icon(), names.apply(place), sight, look, style, time);
            }
        }
        HomeArt.between(gc, plan.accounts(), style);
        note(gc, onNote);
        if (still) {
            return;
        }
        Object found = onNote ? noted : under;
        if (found != pointed) {
            points(found);
            clock.start();
        }
    }

    private void note(Brush gc, boolean on) {
        Notes.Content its = noted == null || note.at < 0.01 ? null : content(noted);
        if (its == null) {
            noteAt = new HomePlan.Area(0, 0, 0, 0);
            return;
        }
        double tall = Notes.tall(its, style);
        boolean right = right(noted);
        double x = right ? plan.accounts().x() - APART - Notes.WIDE : plan.machine().right() + APART;
        noteAt = new HomePlan.Area(x, noteY.at, Notes.WIDE, tall);
        boolean ready = reached(noted) && note.at > 0.6;
        if (ready) {
            // What is behind it is not clicked through it.
            hit(x, noteY.at, Notes.WIDE, tall, () -> { });
        }
        gc.save();
        gc.setGlobalAlpha(note.at);
        gc.translate(Math.round((1 - note.at) * (right ? 10 : -10)), 0);
        glass.accept(gc, new Wallpaper.Pane(x, Math.round(noteY.at), Notes.WIDE, tall));
        Notes.draw(gc, its, style, x, Math.round(noteY.at), ready && on ? (act, left, top, wide, high) -> hit(left, top, wide, high, act)
                : (act, left, top, wide, high) -> false, acts);
        gc.restore();
        gc.setGlobalAlpha(1);
    }

    /** Only for the previews: this one is pointed at, at a moment that is always the same. */
    void showForPreview(Object pointed, LocalDateTime now) {
        still = true;
        clock.stop();
        time = 0.4;
        this.now = () -> now;
        later = apart(sights.getOrDefault(Place.TASKS, Sight.READING).hour(), now);
        this.pointed = pointed;
        lit.forEach((one, ease) -> ease.set(one == pointed ? 1 : 0));
        noted = pointed != null && content(pointed) != null ? pointed : null;
        note.set(noted == null ? 0 : 1);
        paint();
    }

    @Override
    protected void layoutChildren() {
        super.layoutChildren();
        if (still && noted != null && getHeight() > 0) {
            plan = HomePlan.of(getWidth(), getHeight());
            noteY.set(noteTop(noted));
            paint();
        }
    }
}
