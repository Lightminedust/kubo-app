package com.kubo.ui.look;

import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import javafx.geometry.Rectangle2D;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** The logo cut out of a block that turns, drawn with nothing but characters. */
final class AsciiDrop implements Backdrop {

    private static final String TONES = ".:-=+*xo#%@@";
    private static final double DEEP = 105;
    private static final double STEP = 8;
    private static final int COLUMNS = 84;
    /** Of the block: where each of its points is, and which way it faces. Then which part it belongs to. */
    private static final float[][] POINTS = points();
    private static final double MIDDLE_X = Mark.WIDE / 2;
    private static final double MIDDLE_Y = -Mark.TALL / 2;

    private int rows;
    private int columns;
    private float[] near = new float[0];
    private char[][] letter = new char[0][];
    private char[][] cursor = new char[0][];

    private static float[][] points() {
        List<float[]> all = new ArrayList<>();
        for (double x = STEP / 2; x < Mark.WIDE; x += STEP) {
            for (double y = -Mark.TALL + STEP / 2; y < 0; y += STEP) {
                int part = Mark.inside(x, y);
                if (part > 0) {
                    all.add(new float[]{(float) x, (float) y, (float) -DEEP, 0, 0, -1, part});
                    all.add(new float[]{(float) x, (float) y, (float) DEEP, 0, 0, 1, part});
                }
            }
        }
        side(all, Mark.LETTER, 1);
        side(all, new double[][]{{Mark.CURSOR, 0}, {Mark.CURSOR, -Mark.CURSOR_TALL}, {Mark.WIDE, -Mark.CURSOR_TALL}, {Mark.WIDE, 0}}, 2);
        return all.toArray(float[][]::new);
    }

    private static void side(List<float[]> all, double[][] outline, int part) {
        for (int i = 0; i < outline.length; i++) {
            double[] a = outline[i];
            double[] b = outline[(i + 1) % outline.length];
            double length = Math.hypot(b[0] - a[0], b[1] - a[1]);
            float nx = (float) ((b[1] - a[1]) / length);
            float ny = (float) (-(b[0] - a[0]) / length);
            for (double at = 0; at <= length; at += STEP) {
                for (double z = -DEEP; z <= DEEP; z += STEP) {
                    all.add(new float[]{(float) (a[0] + (b[0] - a[0]) * at / length), (float) (a[1] + (b[1] - a[1]) * at / length), (float) z, -nx, -ny, 0, part});
                }
            }
        }
    }

    @Override
    public void still(Brush gc, Ground ground) {
        gc.setFill(Color.web("#0a0b0d").interpolate(ground.ink(), 0.04));
        gc.fillRect(0, 0, ground.w(), ground.h());
        Light.round(gc, ground.cx(), ground.cy(), ground.w() * 0.55, ground.ink(), 0.15);
        Light.grain(gc, ground);
    }

    @Override
    public double pace() {
        return 14;
    }

    @Override
    public void far(Brush gc, Ground ground) {
        still(gc, ground);
    }

    @Override
    public Voice voice(Ground ground) {
        return Voice.of(Voice.Kind.CENTRED, ground.x(), ground.y() + ground.tall() * 0.895, ground.wide(), ground.tall() * 0.105);
    }

    @Override
    public Rectangle2D where(Ground ground) {
        return new Rectangle2D(ground.x(), ground.y(), ground.wide(), ground.tall());
    }

    @Override
    public void live(Brush gc, Ground ground, double time) {
        int many = ground.small() ? COLUMNS / 2 : COLUMNS;
        Font font = FineSigns.bold(ground.wide() / many / 0.55);
        double cell = Flow.width("MMMMMMMMMM", font) / 10;
        double line = font.getSize() * 1.02;
        columns = (int) (ground.wide() / cell);
        rows = (int) (ground.tall() / line);
        if (columns < 4 || rows < 4) {
            return;
        }
        turn(time, cell, line, Math.min(ground.wide() * 0.80 / Mark.WIDE, ground.tall() * 0.62 / Mark.TALL));
        double left = ground.cx() - columns * cell / 2;
        double top = ground.cy() - rows * line / 2;
        for (int row = 0; row < rows; row++) {
            double y = top + (row + 0.5) * line;
            FineSigns.text(gc, new String(letter[row]).stripTrailing(), left, y, Color.web("#f1f1f5"), font);
            FineSigns.text(gc, new String(cursor[row]).stripTrailing(), left, y, ground.lit(), font);
        }
    }

    private void turn(double time, double cell, double line, double k) {
        if (near.length != rows * columns) {
            near = new float[rows * columns];
            letter = new char[rows][columns];
            cursor = new char[rows][columns];
        }
        Arrays.fill(near, Float.NEGATIVE_INFINITY);
        for (int row = 0; row < rows; row++) {
            Arrays.fill(letter[row], ' ');
            Arrays.fill(cursor[row], ' ');
        }
        // It swings rather than turns round: it can be read all the time.
        double turn = 0.86 * Math.sin(time * 0.55);
        double lean = 0.30 * Math.sin(time * 0.37 + 1);
        double sin = Math.sin(turn);
        double cos = Math.cos(turn);
        double up = Math.sin(lean);
        double flat = Math.cos(lean);
        // The light goes to and fro in front of it.
        double lightX = -sin * 620 + 380 * Math.sin(time * 0.8 + 0.6);
        double lightY = -300 + 160 * Math.cos(time * 0.5);
        for (float[] one : POINTS) {
            double x = one[0] - MIDDLE_X;
            double y = one[1] - MIDDLE_Y;
            double z = one[2];
            double x1 = x * cos + z * sin;
            double z1 = -x * sin + z * cos;
            double y1 = y * flat - z1 * up;
            double z2 = y * up + z1 * flat;
            double far = 1 / (1 + z2 / 2600);
            int column = (int) Math.floor(x1 * k * far / cell + columns / 2.0);
            int row = (int) Math.floor(y1 * k * far / line + rows * 0.46);
            if (column < 0 || row < 0 || column >= columns || row >= rows || far <= near[row * columns + column]) {
                continue;
            }
            near[row * columns + column] = (float) far;
            double nx = one[3] * cos + one[5] * sin;
            double nz = -one[3] * sin + one[5] * cos;
            double ny = one[4] * flat - nz * up;
            double nzz = one[4] * up + nz * flat;
            double dx = lightX - x1;
            double dy = lightY - y1;
            double dz = -560 * cos - z2;
            double away = Math.sqrt(dx * dx + dy * dy + dz * dz);
            double lit = 0.10 + Math.max(0, (nx * dx + ny * dy + nzz * dz) / away) * Math.min(1.1, 860 / away);
            char tone = TONES.charAt((int) Math.min(TONES.length() - 1, lit * TONES.length()));
            letter[row][column] = one[6] == 1 ? tone : ' ';
            cursor[row][column] = one[6] == 2 ? tone : ' ';
        }
    }
}
