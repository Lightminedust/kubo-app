package com.kubo.ui.look;

import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Stop;

import java.time.LocalTime;
import java.util.function.Supplier;
import java.util.stream.IntStream;

/** Waves of colour that lie on each other and move slowly, with the colours of the hour it is. */
final class WavesDrop implements Backdrop {

    static final Color BLUE = Color.web("#0a84ff");
    private static final double SHARE = 0.72;
    /** One dot of a wave stands for so many of the picture. */
    private static final int COARSE = 2;
    private static final int FAR = 4;
    /** How far a wave goes to each side of where it stands. */
    private static final int ROAM = 44;
    private static final int STEPS = 8;

    /**
     * The colours of an hour.
     *
     * @param sky   from the top to the horizon
     * @param waves of each wave, the farthest first: at the left, at the right, and what it goes to further down
     */
    private record Hour(Color[] sky, Color[][] waves) {

        static Hour of(String sky, String... waves) {
            Color[][] all = new Color[waves.length][];
            for (int i = 0; i < waves.length; i++) {
                all[i] = colours(waves[i]);
            }
            return new Hour(colours(sky), all);
        }

        private static Color[] colours(String words) {
            return java.util.Arrays.stream(words.split(" ")).map(Color::web).toArray(Color[]::new);
        }

        Hour to(Hour other, double k) {
            Color[][] all = new Color[waves.length][];
            for (int i = 0; i < waves.length; i++) {
                all[i] = between(waves[i], other.waves[i], k);
            }
            return new Hour(between(sky, other.sky, k), all);
        }

        private static Color[] between(Color[] from, Color[] to, double k) {
            Color[] all = new Color[from.length];
            for (int i = 0; i < from.length; i++) {
                all[i] = from[i].interpolate(to[i], k);
            }
            return all;
        }
    }

    private static final Hour NIGHT = Hour.of("#050818 #131a45", "#1b2566 #33246f #0c1236", "#142a78 #4a2a86 #0a1238", "#24247a #6a2f8c #10123f", "#151c5c #45267a #090d2e", "#0c1240 #2c1a58 #060920",
            "#070b28 #180f38 #03050f");
    private static final Hour DAWN = Hour.of("#2a3a80 #c98a9a", "#5563b8 #d98a94 #3a4690", "#3f66c0 #e79a7e #2c4490", "#7a5cb8 #ee8f86 #4a3a8c", "#4a53a8 #c9698a #2a3074", "#30408c #8a4a86 #1a2456",
            "#1a265c #4c2f64 #0c1230");
    private static final Hour DAY = Hour.of("#1753ab #4a93d2", "#2b78d2 #2f98c6 #1f56a8", "#1f6bd2 #238fb4 #184a9c", "#3a63d0 #229c8c #1c3f94", "#1c4fb4 #1a7f9a #10326f", "#133a8c #14647f #0a2350",
            "#0a2358 #0c3f58 #051230");
    private static final Hour DUSK = Hour.of("#1a1f5c #c0567c", "#4a3fb0 #e0607c #2a2674", "#2f56d0 #f07a5c #23307e", "#7a3fc0 #f4586e #43247c", "#4a34a8 #d0418a #241c64", "#2a2684 #8a2f8a #141344",
            "#151650 #43205e #080a26");

    private final Supplier<LocalTime> clock;
    private int coarse = COARSE;
    private WritableImage[] waves;
    private double wavesWide;
    private double wavesTall;
    private int wavesFace;
    private double toX = Double.NaN;
    private double toY;
    private double nearX;
    private double nearY;
    private double before;
    /** Whether it still follows the pointer. */
    private boolean follows;
    private final Once letter = new Once();

    WavesDrop() {
        this(LocalTime::now);
    }

    WavesDrop(Supplier<LocalTime> clock) {
        this.clock = clock;
    }

    private static Mark.At at(Ground ground) {
        return Mark.in(ground, SHARE);
    }

    // The hour

    /** The day in steps: it stays the same for hours, then turns to the next in some of them. */
    @Override
    public int face() {
        double hour = clock.get().toSecondOfDay() / 3600.0;
        double[] turns = {5.5, 8.5, 16.5, 19.5};
        double[] lasts = {1.2, 1.8, 1.8, 1.8};
        int face = 0;
        for (int i = 0; i < turns.length; i++) {
            face += (int) Math.round(STEPS * Math.max(0, Math.min(1, (hour - turns[i]) / lasts[i])));
        }
        return face % (turns.length * STEPS);
    }

    private static Hour of(int face) {
        Hour[] all = {NIGHT, DAWN, DAY, DUSK, NIGHT};
        return all[face / STEPS].to(all[face / STEPS + 1], face % STEPS / (double) STEPS);
    }

    // The waves

    /** Where the crest of a wave is at that place, both as shares of the picture. */
    private static double crest(int wave, double x) {
        return switch (wave) {
            case 0 -> 0.30 + 0.13 * Math.sin(x * 3.7 + 0.6) + 0.030 * Math.sin(x * 8.3 + 1.2);
            case 1 -> 0.44 - 0.15 * Math.sin(x * 4.1 + 0.2) + 0.028 * Math.sin(x * 9.1 + 2.5);
            case 2 -> 0.55 + 0.14 * Math.sin(x * 4.6 - 0.9) - 0.026 * Math.sin(x * 10.3);
            case 3 -> 0.70 - 0.12 * Math.sin(x * 4.3 - 0.5) + 0.022 * Math.sin(x * 11.0 + 1);
            case 4 -> 0.82 + 0.09 * Math.sin(x * 5.2 + 0.4) + 0.018 * Math.sin(x * 12.0);
            default -> 0.94 - 0.06 * Math.sin(x * 4.8 + 1.0) + 0.012 * Math.sin(x * 13.0 + 2);
        };
    }

    private void ready(Ground ground) {
        int face = face();
        if (waves != null && wavesWide == ground.w() && wavesTall == ground.h() && wavesFace == face) {
            return;
        }
        wavesWide = ground.w();
        wavesTall = ground.h();
        wavesFace = face;
        Hour hour = of(face);
        waves = new WritableImage[hour.waves().length];
        IntStream.range(0, waves.length).parallel().forEach(i -> waves[i] = wave(i, hour.waves()[i], wavesWide, wavesTall, coarse));
    }

    private static WritableImage wave(int which, Color[] colours, double w, double h, int coarse) {
        int wide = (int) Math.ceil((w + 2 * ROAM) / coarse);
        int tall = (int) Math.ceil((h + 2 * ROAM) / coarse);
        int[] dots = new int[wide * tall];
        double reach = h * 0.055;
        for (int i = 0; i < wide; i++) {
            double x = (i * coarse - ROAM) / w;
            double crest = crest(which, x) * h + ROAM;
            double slope = (crest(which, x + 0.004) - crest(which, x - 0.004)) * h / (0.008 * w);
            double lean = 1 / Math.sqrt(1 + slope * slope);
            Color its = colours[0].interpolate(colours[1], Light.soft((x + 0.05) / 1.1));
            for (int j = 0; j < tall; j++) {
                double down = (j * coarse - crest) * lean;
                // Its shadow on the wave behind it.
                double shadow = down < -reach || down > coarse ? 0 : 0.34 * Math.pow(Math.min(1, 1 + down / reach), 2.2);
                double rim = Math.max(0, Math.min(1, down / (1.5 * coarse) + 0.5));
                if (rim == 0) {
                    dots[j * wide + i] = (int) (shadow * 255) << 24;
                    continue;
                }
                double depth = Math.max(0, down) / (h * 0.40);
                Color colour = its.interpolate(colours[2], Light.soft(depth));
                // Light lies on the crest, and folds under it.
                double light = 0.26 * Math.exp(-Math.max(0, down) / (h * 0.030)) * (0.55 + 0.45 * Math.sin(x * 5 + which)) + 0.055 * Math.sin(down / h * 26 + x * 6 + which * 2) * Math.exp(-depth * 1.6);
                colour = light > 0 ? colour.interpolate(Color.WHITE, Math.min(1, light)) : colour.interpolate(Color.BLACK, Math.min(1, -light * 1.4));
                double all = rim + shadow * (1 - rim);
                if (all < 1) {
                    // Over its own shadow, where its edge goes through a dot.
                    colour = Color.BLACK.interpolate(colour, rim / all);
                }
                dots[j * wide + i] = Dotted.argb(colour) & 0xffffff | (int) (all * 255) << 24;
            }
        }
        WritableImage image = new WritableImage(wide, tall);
        image.getPixelWriter().setPixels(0, 0, wide, tall, PixelFormat.getIntArgbInstance(), dots, 0, wide);
        return image;
    }

    private void sky(Brush gc, Ground ground) {
        Hour hour = of(face());
        gc.setFill(new LinearGradient(0, 0, ground.w() * 0.10, ground.h() * 0.55, false, CycleMethod.NO_CYCLE, new Stop(0, hour.sky()[0]), new Stop(1, hour.sky()[1])));
        gc.fillRect(0, 0, ground.w(), ground.h());
    }

    private void waves(Brush gc, Ground ground, double time) {
        ready(ground);
        gc.setImageSmoothing(true);
        for (int i = 0; i < waves.length; i++) {
            double near = (i + 1.0) / waves.length;
            double x = ROAM * 0.72 * Math.sin(time * (0.055 + 0.016 * i) + i * 2.1) - nearX * 9 * near;
            double y = ROAM * 0.30 * Math.sin(time * (0.075 + 0.013 * i) + i * 1.3) - nearY * 6 * near;
            gc.drawImage(waves[i], x - ROAM, y - ROAM, waves[i].getWidth() * coarse, waves[i].getHeight() * coarse);
        }
    }

    @Override
    public void still(Brush gc, Ground ground) {
        sky(gc, ground);
    }

    @Override
    public void far(Brush gc, Ground ground) {
        // Less is seen of it, and every window that opens has its own.
        coarse = FAR;
        sky(gc, ground);
        waves(gc, ground, Wallpaper.STILL);
    }

    @Override
    public double pace() {
        return follows ? 30 : 15;
    }

    @Override
    public void look(double x, double y) {
        toX = x;
        toY = y;
    }

    @Override
    public Voice voice(Ground ground) {
        return Voice.of(Voice.Kind.BANNER, ground.x(), ground.y() + 4, ground.wide(), ground.tall());
    }

    @Override
    public void live(Brush gc, Ground ground, double time) {
        double passed = Math.max(0, Math.min(0.2, time - before));
        before = time;
        double goes = 1 - Math.exp(-passed * 3);
        boolean there = !Double.isNaN(toX);
        double farX = (there ? (toX / ground.w() - 0.5) * 2 : 0) - nearX;
        double farY = (there ? (toY / ground.h() - 0.5) * 2 : 0) - nearY;
        nearX += farX * goes;
        nearY += farY * goes;
        follows = Math.abs(farX) + Math.abs(farY) > 0.01;
        waves(gc, ground, time);
        Mark.At at = at(ground);
        double r = 24;
        letter.logo(gc, ground, at, Math.ceil(35 * at.k()) + 2, 0, 0, its -> {
            for (int i = 5; i > 0; i--) {
                its.save();
                its.translate(0, i * at.k() * 7);
                Mark.rounded(its, at, r, Color.gray(0, 0.05), Color.gray(0, 0.05));
                its.restore();
            }
            Mark.rounded(its, at, r, new LinearGradient(0, -Mark.TALL, 0, 0, false, CycleMethod.NO_CYCLE, new Stop(0, Color.gray(1, 0.97)), new Stop(1, Color.gray(1, 0.84))), null);
        });
        Mark.rounded(gc, at, r, null, ground.lit());
    }
}
