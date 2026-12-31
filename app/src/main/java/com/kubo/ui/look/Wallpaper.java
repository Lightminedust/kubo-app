package com.kubo.ui.look;

import com.kubo.ui.LiveTimer;
import javafx.animation.FadeTransition;
import javafx.application.ConditionalFeature;
import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.beans.WeakInvalidationListener;
import javafx.geometry.Rectangle2D;
import javafx.geometry.VPos;
import javafx.scene.SnapshotParameters;
import javafx.scene.canvas.Canvas;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.paint.ImagePattern;
import javafx.stage.Window;
import javafx.util.Duration;

import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Supplier;

/**
 * The picture behind the home, the one the user chose, and the panes of frosted glass that stand on it.
 *
 * <p>What does not move is drawn once for each size, and so is the light that goes through the glass: a frame is only what moves, where
 * it moves. It stands still behind another window, and once nobody has touched the window for a while.
 */
public final class Wallpaper extends Region {

    /** A pane of glass standing on it. */
    public record Pane(double x, double y, double wide, double tall) {
    }

    /**
     * What is said now, and where.
     *
     * @param act what a click there does, null for nothing
     */
    public record Spoken(Rectangle2D where, Runnable act) {
    }

    /** Nobody touched the window for that long: it stands still until someone does. */
    private static final long REST = 180_000_000_000L;
    private static final long SAID = 30_000_000_000L;
    /** What is shown when it does not move: a moment where everything is there. */
    static final double STILL = 20.9;

    private final Looks looks;
    private final Supplier<Facts> facts;
    private final Canvas still = new Canvas();
    private final Canvas live = new Canvas();
    private final Canvas glass = new Canvas();
    /** What the picture says. */
    private final Canvas voice = new Canvas();
    private final Speech speech = new Speech();
    private Spoken spoken;
    private Runnable onSaid = () -> { };
    /** What the logo is lit with now. */
    private Color lit = Color.BLACK;
    /** The picture that was there before, while it goes. */
    private final ImageView before = new ImageView();
    private Backdrop drop = new PlainDrop();
    private final LiveTimer clock = new LiveTimer(this, () -> drop.pace(), this::turn);
    /** Letters come fast; between them there is hardly anything to look after. */
    private final LiveTimer talk = new LiveTimer(this, () -> this.speech.typing() ? LiveTimer.AMBIENT : 5, this::talk);
    /** Without a graphics card every frame would be worked out by the processor: the picture stays still there. */
    private final boolean moves = Platform.isSupported(ConditionalFeature.SCENE3D);
    private final InvalidationListener changed = observable -> dress();
    private Look shown;
    private Image image;
    private Ground ground;
    private Frost frost;
    private Supplier<List<Pane>> panes = List::of;
    /** The face the picture had when it was drawn. */
    private int face;
    /** Those whose glass is drawn. */
    private List<Pane> glazed = List.of();
    private BiFunction<Double, Double, Rectangle2D> room = (w, h) -> new Rectangle2D(0, 0, w, h);
    /** Where it is, and when it last moved: it goes on from where it stood, however long that was. */
    private double time = STILL;
    private double moved;
    private double talked;
    private long touched = System.nanoTime();
    private boolean resting;

    public Wallpaper(Looks looks, Supplier<Facts> facts) {
        this.looks = looks;
        this.facts = facts;
        for (Canvas one : List.of(still, live, glass, voice)) {
            one.setManaged(false);
            Brush.of(one).setTextBaseline(VPos.CENTER);
        }
        before.setManaged(false);
        before.setVisible(false);
        getChildren().addAll(still, live, glass, before, voice);
        setMinSize(0, 0);
        setMouseTransparent(true);
        looks.nowProperty().addListener(new WeakInvalidationListener(changed));
        looks.imageProperty().addListener(new WeakInvalidationListener(changed));
        dress();
    }

    /** @param panes what stands on it, asked again each time something changed place */
    public void setPanes(Supplier<List<Pane>> panes) {
        this.panes = panes;
    }

    /** @param room the part nothing stands on, for a width and a height: the subject of the picture goes there */
    public void setRoom(BiFunction<Double, Double, Rectangle2D> room) {
        this.room = room;
    }

    /** Someone is there. */
    public void touched() {
        touched = System.nanoTime();
        wake();
    }

    private void wake() {
        if (resting) {
            resting = false;
            pace();
        }
    }

    // What it says

    /**
     * What there is to say when nothing happens.
     *
     * @param calm  how things are
     * @param wrong what is not as it should be, the worst first
     */
    public void know(List<Saying> calm, List<Saying> wrong) {
        if (speech.know(calm, wrong) && !looks.now().quiet()) {
            heeded();
        }
        pace();
    }

    /** Nobody may have been there for a while: it moves for as long as this takes to be said, then stands still again. */
    private void heeded() {
        touched = Math.max(touched, System.nanoTime() - REST + SAID);
        wake();
    }

    /** Something happened. It is said at once, also when nobody has been there for a while: then it stays to be read. */
    public void tell(Saying one) {
        if (looks.now().quiet()) {
            return;
        }
        speech.tell(one);
        heeded();
        pace();
    }

    /** @param onSaid told each time something is said somewhere, or no longer */
    public void setOnSaid(Runnable onSaid) {
        this.onSaid = onSaid;
    }

    /** What is said now, null while nothing is. */
    public Spoken spoken() {
        return spoken;
    }

    /** Whether the pointer is on what is said: it stays as long. */
    public void pointAt(boolean on) {
        if (speech.point(on)) {
            say();
        }
    }

    /** Goes on to the next thing there is to say. */
    public void next() {
        speech.skip();
        talk.start();
    }

    private void talk(double seconds) {
        double passed = Math.max(0, Math.min(0.5, seconds - talked));
        talked = seconds;
        if (speech.step(passed, moves && !looks.now().still())) {
            say();
        }
    }

    private void say() {
        Brush gc = Brush.of(voice);
        gc.clearRect(0, 0, voice.getWidth(), voice.getHeight());
        Voice.Now now = looks.now().quiet() || ground == null ? null : speech.now();
        Rectangle2D where = null;
        if (now != null) {
            gc.save();
            gc.translate(-voice.getLayoutX(), -voice.getLayoutY());
            where = drop.voice(ground).draw(gc, looks.style(), now);
            gc.restore();
        }
        drop.says(now == null ? null : now.its().mood());
        Spoken its = where == null ? null : new Spoken(where, now.its().act());
        if (!java.util.Objects.equals(its, spoken)) {
            spoken = its;
            onSaid.run();
        }
        if (ground != null && !(moves && drop.pace() > 0 && !looks.now().still() && !resting)) {
            // Nothing moves: the light of the logo changes at once.
            lit = towards();
            moving();
        }
    }

    /** What the logo is lit with while this is said. */
    private Color towards() {
        Voice.Now now = looks.now().quiet() ? null : speech.now();
        return now == null ? ground.ink() : now.its().mood().ink(looks.style());
    }

    /** The pointer went there. */
    public void pointed(double x, double y) {
        drop.look(x, y);
    }

    private void pace() {
        if (moves && drop.pace() > 0 && !looks.now().still() && !resting) {
            clock.start();
        } else {
            clock.stop();
        }
        if (looks.now().quiet() || resting) {
            talk.stop();
        } else {
            talk.start();
        }
    }

    /** Shows the picture that was chosen. */
    private void dress() {
        Look look = looks.now();
        Image its = looks.imageProperty().get();
        if (shown != null && its == image && look.signs(shown.signs()).quiet(shown.quiet()).equals(shown)) {
            // Only the signs changed, or whether it says something.
            shown = look;
            pace();
            if (ground != null) {
                say();
            }
            return;
        }
        if (shown != null && !(look.backdrop().equals(shown.backdrop()) && look.image().equals(shown.image()) && (image == null || its == image))) {
            fade();
        }
        shown = look;
        image = its;
        drop = Drop.of(look.backdrop()).make(look, image, facts);
        if (drop instanceof ImageDrop own) {
            own.moves(looks.moving());
        }
        if (looks.now().still()) {
            time = STILL;
        }
        ground = null;
        requestLayout();
        pace();
    }

    /** What was there goes softly, over what comes. */
    private void fade() {
        if (!moves || getScene() == null || getWidth() < 1 || getHeight() < 1) {
            return;
        }
        SnapshotParameters how = new SnapshotParameters();
        how.setViewport(new Rectangle2D(0, 0, getWidth(), getHeight()));
        before.setImage(snapshot(how, null));
        before.setOpacity(1);
        before.setVisible(true);
        FadeTransition goes = new FadeTransition(Duration.millis(380), before);
        goes.setToValue(0);
        goes.setOnFinished(event -> {
            before.setVisible(false);
            before.setImage(null);
        });
        goes.play();
    }

    private void turn(double seconds) {
        if (System.nanoTime() - touched > REST) {
            resting = true;
            clock.stop();
            talk.stop();
            speech.settle();
            say();
            return;
        }
        double passed = Math.max(0, Math.min(0.25, seconds - moved));
        time += passed;
        moved = seconds;
        if (ground != null && drop.face() != face) {
            fade();
            ground = null;
            requestLayout();
        }
        if (ground != null) {
            Color to = towards();
            lit = Math.abs(lit.getRed() - to.getRed()) + Math.abs(lit.getGreen() - to.getGreen()) + Math.abs(lit.getBlue() - to.getBlue()) < 0.02 ? to
                    : lit.interpolate(to, 1 - Math.exp(-passed * 7));
        }
        moving();
    }

    @Override
    protected void layoutChildren() {
        double w = getWidth();
        double h = getHeight();
        if (w < 10 || h < 10) {
            return;
        }
        Window window = getScene() == null ? null : getScene().getWindow();
        Rectangle2D free = room.apply(w, h);
        Ground now = new Ground(w, h, free.getMinX(), free.getMinY(), free.getWidth(), free.getHeight(), looks.ink(), window == null ? 1 : Math.max(1, window.getOutputScaleX()), false);
        if (!now.equals(ground)) {
            ground = now;
            face = drop.face();
            size(still, 0, 0, w, h);
            size(glass, 0, 0, w, h);
            drop.still(Brush.of(still), ground);
            Rectangle2D where = drop.where(ground);
            double left = Math.max(0, Math.floor(where.getMinX()));
            double top = Math.max(0, Math.floor(where.getMinY()));
            size(live, left, top, Math.max(1, Math.min(w, where.getMaxX()) - left), Math.max(1, Math.min(h, where.getMaxY()) - top));
            size(voice, Math.max(0, Math.floor(ground.x() - 12)), Math.max(0, Math.floor(ground.y() - 12)), Math.ceil(ground.wide() + 24), Math.ceil(ground.tall() + 24));
            // Before the rest: some pictures are drawn again and again into the same dots.
            frost = new Frost(drop, ground, STILL);
            glazed = null;
            lit = towards();
            moving();
            say();
        }
        List<Pane> its = panes.get();
        if (!its.equals(glazed)) {
            glazed = its;
            glaze();
        }
    }

    private static void size(Canvas canvas, double x, double y, double w, double h) {
        canvas.relocate(x, y);
        canvas.setWidth(w);
        canvas.setHeight(h);
        Brush.of(canvas).clearRect(0, 0, w, h);
    }

    private void moving() {
        if (ground == null) {
            return;
        }
        Brush gc = Brush.of(live);
        gc.clearRect(0, 0, live.getWidth(), live.getHeight());
        gc.save();
        gc.translate(-live.getLayoutX(), -live.getLayoutY());
        drop.live(gc, ground.lit(lit), time);
        gc.restore();
    }

    private void glaze() {
        Brush gc = Brush.of(glass);
        gc.clearRect(0, 0, glass.getWidth(), glass.getHeight());
        glazed.forEach(pane -> glaze(gc, pane, 0));
    }

    /** @param least how little is seen through it at least, from 0 to 1 */
    private void glaze(Brush gc, Pane pane, double least) {
        Style style = looks.style();
        gc.setFill(new ImagePattern(frost.image(), 0, 0, ground.w(), ground.h(), false));
        Dress.fill(gc, style, pane.x(), pane.y(), pane.wide(), pane.tall());
        // The lighter it is behind, the darker the glass: what is written on it is always read.
        double light = frost.light(pane.x(), pane.y(), pane.wide(), pane.tall());
        double thick = Math.max(least, Math.max(style.thick(), Math.min(0.80, style.thick() + 0.55 * light)));
        gc.setFill(style.pane().interpolate(style.ground(), Math.min(1, light * 1.2)).deriveColor(0, 1, 1, thick));
        Dress.fill(gc, style, pane.x(), pane.y(), pane.wide(), pane.tall());
        Dress.frame(gc, style, pane.x(), pane.y(), pane.wide(), pane.tall());
    }

    /** The same glass for a pane that comes over the picture for a while, drawn on something that is as large as the picture. */
    public void glass(Brush gc, Pane pane) {
        if (frost != null && ground != null) {
            glaze(gc, pane, 0.78);
        }
    }

    /** Only for the previews: this is said, all of it. */
    public void saidForPreview(Saying one) {
        speech.know(List.of(), List.of());
        speech.skip();
        speech.tell(one);
        speech.step(1, false);
    }

    /** Only for the previews and the tests: drawn now, at this moment. */
    public void drawnAt(double time) {
        this.time = time;
        ground = null;
        layoutChildren();
    }
}
