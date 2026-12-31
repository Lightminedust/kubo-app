package com.kubo.ui.files;

import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.MapSigns;
import com.kubo.ui.look.Brush;
import javafx.animation.AnimationTimer;
import javafx.geometry.VPos;
import javafx.scene.canvas.Canvas;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;

/**
 * The page of a file on its way: its lines are written one after the other behind the cursor, where the text will stand, with what
 * is read and for how long. A file that comes at once shows nothing of it.
 */
final class GhostPage extends Region {

    private static final double GUTTER = 62;
    private static final double LINE = 19;
    /** Nothing is drawn before that, in seconds. */
    private static final double SOON = 0.15;
    /** How many letters a second. */
    private static final double SPEED = 620;
    private static final double LETTER = 7.7;
    private static final Color INK = Color.web("#1c1c27");
    private static final Color WORD = Color.web("#262634");

    private final Canvas canvas = new Canvas();
    private final AnimationTimer timer = new AnimationTimer() {
        @Override
        public void handle(long now) {
            if (from < 0) {
                from = now;
            }
            draw((now - from) / 1e9);
        }
    };
    private String word = "";
    private String path = "";
    private long from = -1;

    GhostPage() {
        getChildren().add(canvas);
        setMouseTransparent(true);
        setMinSize(0, 0);
        setVisible(false);
        com.kubo.ui.OnScreen.closing(this, timer::stop);
        sceneProperty().addListener((observable, before, scene) -> {
            if (scene == null) {
                timer.stop();
            }
        });
    }

    void run(boolean on, String word, String path) {
        this.word = word;
        this.path = path;
        setVisible(on);
        if (on) {
            from = -1;
            Brush.of(canvas).clearRect(0, 0, canvas.getWidth(), canvas.getHeight());
            timer.start();
        } else {
            timer.stop();
        }
    }

    /** For the previews: as it stands this long after the click. */
    void showForPreview(String word, String path, double seconds) {
        run(true, word, path);
        timer.stop();
        layout();
        draw(seconds);
    }

    @Override
    protected void layoutChildren() {
        canvas.setWidth(getWidth());
        canvas.setHeight(getHeight());
    }

    /** How far this line is set in, and how long each of its words is: the look of a file, and always the same one. */
    private static int[] words(int line) {
        long seed = (line * 2654435761L) >>> 7 & 0xffffff;
        if (seed % 6 == 0) {
            return new int[]{0};
        }
        int[] words = new int[2 + (int) (seed % 4)];
        words[0] = new int[]{0, 0, 2, 4, 4, 2, 2, 0}[line % 8];
        for (int i = 1; i < words.length; i++) {
            words[i] = 3 + (int) ((seed >> i * 3) % 11);
        }
        return words;
    }

    private void draw(double seconds) {
        double w = getWidth();
        double h = getHeight();
        Brush gc = Brush.of(canvas);
        gc.clearRect(0, 0, w, h);
        if (seconds < SOON || w < GUTTER || h < LINE * 2) {
            return;
        }
        gc.setTextBaseline(VPos.CENTER);
        gc.setFill(Flow.WELL);
        gc.fillRect(0, 0, w, h);
        double left = (seconds - SOON) * SPEED;
        double y = 14;
        double cursor = GUTTER;
        double foot = y;
        for (int line = 0; y < h - LINE * 2.5 && left > 0; line++, y += LINE) {
            FineSigns.text(gc, String.valueOf(line + 1), GUTTER - 18 - Flow.width(String.valueOf(line + 1), FineSigns.LINE), y, WORD, FineSigns.LINE);
            int[] words = words(line);
            double x = GUTTER + words[0] * LETTER;
            cursor = x;
            for (int i = 1; i < words.length && left > 0; i++) {
                double wide = Math.min(words[i], left) * LETTER;
                gc.setFill(i == 1 ? WORD : INK);
                gc.fillRect(x, y - 4, wide, 8);
                x += wide;
                left -= words[i];
                cursor = x + 4;
                x += LETTER;
            }
            // An empty line takes its time too.
            left -= 3;
            foot = y;
        }
        // Where it is at: steady while it writes, and beating once the page is full.
        if (left <= 0 || seconds % 1 < 0.55) {
            gc.setFill(MapSigns.ALERT);
            gc.fillRect(cursor, foot - 8, 8, 16);
        }
        double at = Math.min(h - 20, foot + LINE * 1.6);
        double x = GUTTER + FineSigns.text(gc, word, GUTTER, at, MapSigns.GREEN, FineSigns.HEAD) + 12;
        x += FineSigns.text(gc, path, x, at, Flow.TEXT, FineSigns.PLAIN) + 14;
        if (seconds >= 1) {
            FineSigns.text(gc, (int) seconds + " s", x, at, MapSigns.MUTED, FineSigns.LINE);
        }
    }
}
