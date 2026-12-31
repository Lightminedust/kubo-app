package com.kubo.ui.look;

import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.text.Font;

import java.util.ArrayList;
import java.util.List;

/**
 * The red slash of Gemmie: black paper that was cut open along it, with red paper under it. Smaller cuts open here and there, and where the
 * pointer goes.
 */
final class SlashDrop implements Backdrop {

    /** The colour of the look is that of what is written; what stands out is as red as the slash, until the user picks another one. */
    static final Color CREAM = Color.web("#f0ede6");
    static final Color RED = Color.web("#ff2600");
    /** How far the slash goes to the right for each point it goes up. */
    static final double LEAN = 0.4;
    private static final Color INK = Color.web("#0a0a0a");
    private static final double SHARE = 0.72;
    private static final int CUTS = 8;
    /** How thick the slash of the logo is for its height. */
    private static final double THICK = 0.136;

    private double toX = -1000;
    private double toY = -1000;
    private double nearX;
    private double nearY;
    private double before;
    /** The small cuts, each where its middle is and how high it is, and what they were placed for. */
    private final List<double[]> cuts = new ArrayList<>();
    private Object placed;
    private final double[] open = new double[CUTS];
    /** Whether it still follows the pointer. */
    private boolean follows;
    private final Once shade = new Once();
    private final Once letter = new Once();
    private final Once name = new Once();

    static Color accent(Color ink) {
        return ink.equals(CREAM) ? RED : ink;
    }

    private static Mark.At at(Ground ground) {
        return Mark.in(ground, SHARE);
    }

    @Override
    public void still(Brush gc, Ground ground) {
        paper(gc, ground);
    }

    /** Black paper: what light there is comes from its top. */
    private static void paper(Brush gc, Ground ground) {
        gc.setFill(new LinearGradient(0, 0, ground.w() * 0.35, ground.h(), false, CycleMethod.NO_CYCLE, new Stop(0, Color.web("#181716")), new Stop(0.5, Color.web("#0f0f0e")), new Stop(1, INK)));
        gc.fillRect(0, 0, ground.w(), ground.h());
        Light.grain(gc, ground);
    }

    @Override
    public double pace() {
        return follows ? 30 : 18;
    }

    @Override
    public void look(double x, double y) {
        toX = x;
        toY = y;
    }

    @Override
    public Voice voice(Ground ground) {
        Mark.At at = at(ground);
        double y = at.foot() + Math.min(34, (ground.y() + ground.tall() - at.foot()) * 0.3);
        return Voice.of(Voice.Kind.SLIP, at.left(), y, ground.x() + ground.wide() - at.left(), ground.y() + ground.tall() - y);
    }

    @Override
    public void far(Brush gc, Ground ground) {
        paper(gc, ground);
        band(gc, ground, Wallpaper.STILL, accent(ground.ink()), false);
    }

    @Override
    public void live(Brush gc, Ground ground, double time) {
        Mark.At at = at(ground);
        double passed = Math.max(0, Math.min(0.2, time - before));
        before = time;
        double goes = 1 - Math.exp(-passed * 4);
        boolean there = toX > -999;
        double farX = (there ? (toX - ground.w() / 2) / ground.w() * 2 : 0) - nearX;
        double farY = (there ? (toY - ground.h() / 2) / ground.h() * 2 : 0) - nearY;
        nearX += farX * goes;
        nearY += farY * goes;
        follows = Math.abs(farX) + Math.abs(farY) > 0.01;
        Color red = accent(ground.ink());
        band(gc, ground, time, red, true);
        cuts(gc, ground, at, time, passed, red);
        Color cursor = ground.lit().equals(ground.ink()) ? red : ground.lit();
        double deep = 5 + 9 * at.k() * 0.7;
        shade.logo(gc, ground, at, Math.ceil(deep) + 2, -nearX * 2, -nearY * 2, its -> {
            for (int i = 6; i > 0; i--) {
                its.save();
                its.translate(deep * i / 6 * 0.7, deep * i / 6);
                Mark.letter(its, at, Color.gray(0, 0.13));
                Mark.cursor(its, at, Color.gray(0, 0.13));
                its.restore();
            }
        });
        letter.logo(gc, ground, at, 2, 0, 0, its -> Mark.letter(its, at, CREAM));
        Mark.cursor(gc, at, cursor);
    }

    /** The middle of the slash at that height. */
    private static double middle(Ground ground, Mark.At at, double y) {
        return at.x(262) - (y - at.y(-Mark.TALL / 2)) * LEAN;
    }

    private void band(Brush gc, Ground ground, double time, Color red, boolean words) {
        Mark.At at = at(ground);
        double h = ground.h();
        double half = Math.max(34, ground.wide() * 0.17);
        double breath = 1 + 0.045 * Math.sin(time * 0.55);
        double[][] rims = {{-1.00, 1.00}, {-0.90, 0.95}, {-0.76, 0.86}};
        Color[] papers = {red.interpolate(INK, 0.70), red.interpolate(INK, 0.36), red};
        double topX = middle(ground, at, 0);
        double footX = middle(ground, at, h);
        for (int i = 0; i < 3; i++) {
            double much = breath + 0.02 * Math.sin(time * 0.8 + i * 1.9);
            double shift = -nearX * (i + 1) * 3.2;
            double a = rims[i][0] * half * much + shift;
            double b = rims[i][1] * half * much + shift;
            gc.setFill(papers[i]);
            slanted(gc, topX + a, b - a, h);
            if (i == 2 && words) {
                words(gc, ground, at, time, red, a, b, (rims[i][1] - rims[i][0]) * half);
            }
            // The paper over it throws its shadow on it, away from the light.
            double deep = half * (i == 0 ? 0.085 : 0.15);
            gc.setFill(new LinearGradient(0, 0, deep, 0, false, CycleMethod.NO_CYCLE, new Stop(0, Color.gray(0, i == 0 ? 0.46 : 0.58)), new Stop(0.4, Color.gray(0, 0.24)), new Stop(1, Color.gray(0, 0))));
            slanted(gc, topX + a, deep, h);
        }
        // The light catches the far edge of the cut.
        double b = half * (breath + 0.02 * Math.sin(time * 0.8)) - nearX * 3.2;
        gc.setStroke(Color.gray(1, 0.16));
        gc.setLineWidth(1);
        gc.strokeLine(topX + b + 0.5, 0, footX + b + 0.5, h);
    }

    /** A strip as steep as the slash from the top to the foot, with what is set to fill it: a rectangle that leans, which costs nothing. */
    private static void slanted(Brush gc, double left, double wide, double h) {
        gc.save();
        gc.translate(left, 0);
        gc.lean(-LEAN);
        gc.fillRect(0, 0, wide, h);
        gc.restore();
    }

    /**
     * Its name goes up along the slash, red on red, cut by its edges.
     *
     * @param usual how wide the slash is when it does not breathe
     */
    private void words(Brush gc, Ground ground, Mark.At at, double time, Color red, double a, double b, double usual) {
        double upright = Math.cos(Math.atan(LEAN));
        double size = usual * upright * 1.28;
        Font font = Letters.tall(size);
        if (font == null) {
            return;
        }
        double tall = usual * upright;
        double each = size * 2.36;
        WritableImage its = name.of(List.of(tall, red, ground.scale()), each, tall, ground.scale(), brush -> {
            brush.setFont(font);
            brush.setFill(red.interpolate(INK, 0.10));
            brush.fillText("GEMMIE", 0, tall / 2 + size * 0.035);
        });
        double h = ground.h();
        double large = (b - a) / usual;
        double from = time * 9 % each * large;
        gc.save();
        gc.translate(middle(ground, at, h / 2) + (a + b) / 2, h / 2);
        gc.rotate(-Math.toDegrees(Math.atan2(1, LEAN)));
        gc.setImageSmoothing(true);
        for (double x = -h * 0.75 - each * large + from; x < h * 0.75; x += each * large) {
            gc.drawImage(its, x, -tall / 2 * large, its.getWidth() / ground.scale() * large, its.getHeight() / ground.scale() * large);
        }
        gc.restore();
    }

    /** Where nothing else stands: beside the slash and the logo, and never half under a pane. */
    private void place(Ground ground, Mark.At at) {
        Object now = List.of(ground.w(), ground.h(), ground.x(), ground.y(), ground.wide(), ground.tall());
        if (now.equals(placed)) {
            return;
        }
        placed = now;
        cuts.clear();
        double half = ground.wide() * 0.17;
        for (int i = 0; i < 90 && cuts.size() < CUTS; i++) {
            double tall = ground.tall() * (0.13 + 0.17 * Light.any(i * 13 + 3));
            double aside = tall / 2 * LEAN + 8;
            double x = ground.x() + aside + (ground.wide() - 2 * aside) * ((i * 0.618034 + 0.86) % 1);
            double y = ground.y() + tall / 2 + (ground.tall() - tall) * Light.any(i * 13 + 2);
            boolean free = Math.abs(x - middle(ground, at, y)) > half + 34 && !touches(at, x, y, tall, 0, Mark.CURSOR, Mark.TALL) && !touches(at, x, y, tall, Mark.CURSOR, Mark.WIDE, Mark.CURSOR_TALL);
            // Where something may be said stays whole.
            free &= y + tall / 2 < at.foot() || y - tall / 2 > at.foot() + 140 || x + aside < at.left() - 10 || x - aside > at.left() + 350;
            for (double[] one : cuts) {
                free &= Math.abs(x + y * LEAN - one[0] - one[1] * LEAN) > 30 || Math.abs(y - one[1]) > (tall + one[2]) / 2 + 20;
            }
            if (free) {
                cuts.add(new double[]{x, y, tall});
            }
        }
    }

    /** Whether it comes near a part of the logo, given in the measure of that. */
    private static boolean touches(Mark.At at, double x, double y, double tall, double left, double right, double high) {
        double near = 26;
        double aside = tall / 2 * LEAN;
        return y + tall / 2 > at.y(-high) - near && y - tall / 2 < at.foot() + near && x + aside > at.x(left) - near && x - aside < at.x(right) + near;
    }

    /** Small ones, shut until something goes by. */
    private void cuts(Brush gc, Ground ground, Mark.At at, double time, double passed, Color red) {
        place(ground, at);
        gc.setLineCap(StrokeLineCap.BUTT);
        for (int i = 0; i < cuts.size(); i++) {
            double x = cuts.get(i)[0];
            double y = cuts.get(i)[1];
            double tall = cuts.get(i)[2];
            // One or two of them are open at a time, and those the pointer goes by.
            double wave = Light.soft((Math.sin(time * 0.30 + i * 2.4) - 0.62) / 0.38);
            double near = Light.soft(1.3 - Math.hypot(toX - x, toY - y) / 170);
            double to = Math.max(wave, near) * tall * THICK;
            open[i] = passed == 0 ? to : open[i] + (to - open[i]) * (1 - Math.exp(-passed * 5));
            cut(gc, x, y, tall, open[i], red);
        }
    }

    /** One of them: a line while it is shut. */
    static void cut(Brush gc, double x, double y, double tall, double open, Color red) {
        double dx = tall / 2 * LEAN;
        double top = y - tall / 2;
        double foot = y + tall / 2;
        if (open > 0.6) {
            gc.setFill(red);
            gc.beginPath();
            gc.moveTo(x + dx, top);
            gc.lineTo(x + dx + open, top);
            gc.lineTo(x - dx + open, foot);
            gc.lineTo(x - dx, foot);
            gc.closePath();
            gc.fill();
            double deep = Math.min(open, 2.2 + open * 0.28);
            gc.setFill(Color.gray(0, 0.45));
            gc.beginPath();
            gc.moveTo(x + dx, top);
            gc.lineTo(x + dx + deep, top);
            gc.lineTo(x - dx + deep, foot);
            gc.lineTo(x - dx, foot);
            gc.closePath();
            gc.fill();
        }
        gc.setLineWidth(1);
        gc.setStroke(Color.gray(0, 0.9));
        gc.strokeLine(x + dx, top, x - dx, foot);
        gc.setStroke(Color.gray(1, 0.13));
        gc.strokeLine(x + dx + open + 1, top, x - dx + open + 1, foot);
    }
}
