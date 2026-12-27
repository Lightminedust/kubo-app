package com.kubo.ui;

import static com.kubo.i18n.Words.t;

import com.kubo.ui.scope.Format;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/** The way of a version from where it is published to this computer: brought over, checked, put in place of the one that runs. */
final class UpdateWay extends Flow {

    enum Step { LOOKING, CURRENT, NONE, UNREACHED, FOUND, COMING, CHECKING, READY, INSTALLING }

    static final double TALL = 108;
    private static final double LINE = 38;
    private static final double SIDE = 48;

    private final String installed;
    private Step step = Step.LOOKING;
    private String version = "";
    private long size;
    private double done;
    /** Whether the version can be put in place by Kubo; otherwise only its page is opened. */
    private boolean able = true;

    UpdateWay(String installed) {
        super(TALL);
        this.installed = installed;
        getStyleClass().remove("kdiagram");
    }

    void show(Step step) {
        this.step = step;
        paint();
    }

    void found(String version, long size, boolean able) {
        this.version = version;
        this.size = size;
        this.able = able;
        show(Step.FOUND);
    }

    void coming(double done) {
        this.done = done;
        if (step != Step.COMING) {
            step = Step.COMING;
        }
        paint();
    }

    @Override
    protected double beyond() {
        return 4;
    }

    @Override
    protected void paint(GraphicsContext gc, double w, double h, double t) {
        boolean short_ = step == Step.LOOKING || step == Step.CURRENT || step == Step.NONE || step == Step.UNREACHED || step == Step.FOUND && !able;
        double breath = 0.5 + 0.4 * Math.sin(t * 3.2);
        Color out = step == Step.UNREACHED ? FineSigns.FAULT : step == Step.LOOKING ? MapSigns.CYAN : MapSigns.GREEN;
        station(gc, SIDE, Glyph.Kind.BRANCH, "github", step == Step.LOOKING || step == Step.NONE || step == Step.UNREACHED ? ""
                : step == Step.CURRENT ? installed : version, step == Step.UNREACHED ? FineSigns.DEAD : out);
        MapSigns.laptop(gc, w - SIDE - 4, LINE, 56, step != Step.UNREACHED, false);
        under(gc, w - SIDE - 4, "kubo", installed, step == Step.CURRENT ? MapSigns.GREEN : TEXT);
        double from = SIDE + 26;
        double to = w - SIDE - 42;
        if (short_) {
            if (step == Step.UNREACHED || step == Step.NONE) {
                double middle = (from + to) / 2;
                FineSigns.dashed(gc, Strand.line(from, LINE, middle - 10, LINE), FineSigns.DEAD, 1.2);
                FineSigns.dashed(gc, Strand.line(middle + 10, LINE, to, LINE), FineSigns.DEAD, 1.2);
                Answers.mark(gc, middle, LINE, step == Step.UNREACHED ? Answers.Told.FAILED : Answers.Told.NONE);
                return;
            }
            Color colour = step == Step.FOUND ? MapSigns.AMBER : out;
            FineSigns.cable(gc, Strand.line(from, LINE, to, LINE), MapSigns.faded(colour, step == Step.LOOKING ? breath : 0.9), 1.6);
            MapSigns.arrow(gc, to + 6, LINE, 1, colour);
            if (step == Step.CURRENT) {
                double middle = (from + to) / 2;
                gc.setFill(WELL);
                gc.fillRect(middle - 12, LINE - 9, 24, 18);
                Answers.mark(gc, middle, LINE, Answers.Told.DONE);
            }
            return;
        }
        // The file, then its check, on the way from there to here.
        double file = from + (to - from) * 0.5;
        double check = from + (to - from) * 0.78;
        boolean here = step == Step.CHECKING || step == Step.READY || step == Step.INSTALLING;
        boolean sure = step == Step.READY || step == Step.INSTALLING;
        ribs(gc, from + 6, file - 26, here ? 1 : step == Step.COMING ? done : 0);
        if (step == Step.COMING) {
            String said = Math.round(done * 100) + " %";
            double middle = (from + file) / 2 - 10;
            FineSigns.text(gc, said, middle - width(said, FineSigns.STRONG) / 2, LINE + 24, MapSigns.CYAN, FineSigns.STRONG);
        }
        station(gc, file, Glyph.Kind.PACKAGE, Format.bytes(size), "", here ? MapSigns.GREEN : step == Step.COMING ? MapSigns.CYAN : FineSigns.DEAD);
        leg(gc, file + 24, check - 24, here ? step == Step.CHECKING ? breath : 1 : 0);
        station(gc, check, Glyph.Kind.SHIELD_CHECK, "sha-256", sure ? t("verified") : "",
                sure ? MapSigns.GREEN : step == Step.CHECKING ? MapSigns.CYAN : FineSigns.DEAD);
        leg(gc, check + 24, to, sure ? step == Step.INSTALLING ? breath : 1 : 0);
    }

    /** From one place to the next; dark while nothing went through. */
    private static void leg(GraphicsContext gc, double from, double to, double light) {
        if (light <= 0) {
            FineSigns.dashed(gc, Strand.line(from, LINE, to, LINE), FineSigns.UNDER, 1.2);
            return;
        }
        FineSigns.cable(gc, Strand.line(from, LINE, to, LINE), MapSigns.faded(MapSigns.GREEN, light), 1.6);
        MapSigns.arrow(gc, to + 4, LINE, 1, MapSigns.faded(MapSigns.GREEN, light));
    }

    /** What came over, in ribs on the line itself. */
    private static void ribs(GraphicsContext gc, double from, double to, double done) {
        for (double x = from; x < to; x += 5) {
            gc.setFill((x - from) / (to - from) < done ? done >= 1 ? MapSigns.GREEN : MapSigns.CYAN : FineSigns.UNDER);
            gc.fillRect(Math.round(x), LINE - 6, 3, 12);
        }
    }

    private static void station(GraphicsContext gc, double x, Glyph.Kind sign, String name, String said, Color colour) {
        FineSigns.sign(gc, x - 18, LINE, 36, 32, sign, colour, colour != FineSigns.DEAD);
        under(gc, x, name, said, colour == FineSigns.DEAD ? MUTED : TEXT);
    }

    private static void under(GraphicsContext gc, double x, String name, String said, Color colour) {
        FineSigns.text(gc, name, x - width(name, FineSigns.SAID) / 2, LINE + 32, MUTED, FineSigns.SAID);
        FineSigns.text(gc, said, x - width(said, FineSigns.HEAD) / 2, LINE + 49, colour, FineSigns.HEAD);
    }
}
