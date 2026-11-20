package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;

import com.kubo.ui.BranchCamera;

import com.kubo.model.files.RemoteEntry;
import com.kubo.ui.files.BranchCanvas.MenuRequest;
import com.kubo.ui.files.BranchTree.Column;
import com.kubo.ui.files.BranchTree.Ghost;
import com.kubo.ui.files.BranchTree.Hit;
import com.kubo.ui.files.BranchTree.SortKey;
import javafx.geometry.VPos;
import javafx.scene.Scene;
import javafx.scene.SnapshotParameters;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Paint;
import javafx.scene.paint.RadialGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.ArcType;
import javafx.scene.text.Font;
import javafx.scene.text.TextAlignment;
import javafx.stage.Window;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static com.kubo.ui.files.BranchStyle.ALERT;
import static com.kubo.ui.files.BranchStyle.BACKGROUND;
import static com.kubo.ui.files.BranchStyle.CHIP_FONT;
import static com.kubo.ui.files.BranchStyle.CODE;
import static com.kubo.ui.files.BranchStyle.DENIED_TEXT;
import static com.kubo.ui.files.BranchStyle.FAINT;
import static com.kubo.ui.files.BranchStyle.FILE_TEXT;
import static com.kubo.ui.files.BranchStyle.FOLDER;
import static com.kubo.ui.files.BranchStyle.FOLDER_TEXT;
import static com.kubo.ui.files.BranchStyle.HEADER_FONT;
import static com.kubo.ui.files.BranchStyle.LINK;
import static com.kubo.ui.files.BranchStyle.LOCAL;
import static com.kubo.ui.files.BranchStyle.MUTED;
import static com.kubo.ui.files.BranchStyle.SMALL_FONT;
import static com.kubo.ui.files.BranchStyle.TAU;
import static com.kubo.ui.files.BranchStyle.TEXT;
import static com.kubo.ui.files.BranchStyle.TOOLTIP_FONT;
import static com.kubo.ui.files.BranchStyle.bezier;
import static com.kubo.ui.files.BranchStyle.clamp;
import static com.kubo.ui.files.BranchStyle.color;
import static com.kubo.ui.files.BranchStyle.easeOutBack;
import static com.kubo.ui.files.BranchStyle.hash;
import static com.kubo.ui.files.BranchStyle.radius;
import static com.kubo.ui.files.BranchTree.COLUMN_GAP;
import static com.kubo.ui.files.BranchTree.LABEL_MIN_FONT;
import static com.kubo.ui.files.BranchTree.ROW;
import static com.kubo.ui.files.BranchTree.columnX;
import static com.kubo.ui.files.BranchTree.indexOf;

/**
 * Draws the tree as seen through the camera: guides, fibers, dots and names, sticky column titles, and the marks
 * the canvas sets (hover, selection, open card, drop target, transfers).
 */
final class BranchPainter {

    private static final int GRADIENT_LIMIT = 160;
    private static final int OFFSCREEN_FIBERS = 60;
    /**
     * Frames the fibers must stay the same before they are kept as a picture: a third of a second at the idle
     * rate. Keeping them costs more than one ordinary frame, so it is only worth doing once the view has really
     * stopped — not between two entries the mouse passes over, each of which lights its own fiber.
     */
    private static final int SETTLE_FRAMES = 10;
    /** Beyond this the picture would cost more memory than redrawing saves: an 8K screen, say. */
    private static final long MAX_CACHE_PIXELS = 24_000_000;
    private static final double HEADER_HEIGHT = BranchCamera.HEADER_HEIGHT;

    record SortChip(int column, SortKey key, double x, double y, double width, double height) {
        boolean contains(double px, double py) {
            return px >= x && px <= x + width && py >= y && py <= y + height;
        }
    }

    private final BranchTree tree;
    private final BranchCamera camera;
    private final List<SortChip> chips = new ArrayList<>();
    private final Map<Integer, Font> labelFonts = new HashMap<>();
    private double clock;
    private double height;

    // The fibers of the last settled frame, kept as one picture, and how sure we are that they have settled.
    private final Canvas cacheCanvas = new Canvas();
    private WritableImage cache;
    private long cacheHash;
    private long previousHash;
    private int stableFrames;

    // Marks set by the canvas.
    Hit hovered;
    String selectedPath;
    String measuringPath;
    MenuRequest menuTarget;
    int shownSpace = -1;
    double spaceAlpha;
    RemoteEntry dropTarget;
    String dropProblem;
    Set<String> incoming = Set.of();
    Set<String> outgoing = Set.of();
    String carried;
    double mouseX = -1;
    double mouseY = -1;

    BranchPainter(BranchTree tree, BranchCamera camera) {
        this.tree = tree;
        this.camera = camera;
    }

    /**
     * The sort control under a screen point, from the last frame drawn.
     */
    SortChip chipAt(double x, double y) {
        for (SortChip chip : chips) {
            if (chip.contains(x, y)) {
                return chip;
            }
        }
        return null;
    }

    void paint(GraphicsContext gc, double width, double height) {
        this.clock = tree.clock;
        this.height = height;
        List<Column> columns = tree.columns();
        gc.setGlobalAlpha(1);
        gc.setFill(BACKGROUND);
        gc.fillRect(0, 0, width, height);
        gc.setFill(new RadialGradient(0, 0, width * 0.62, height * 1.08, height * 0.85, false, CycleMethod.NO_CYCLE,
                new Stop(0, FOLDER.deriveColor(0, 1, 1, 0.12)), new Stop(1, Color.TRANSPARENT)));
        gc.fillRect(0, 0, width, height);

        drawGuides(gc);
        int dropColumn = dropTarget == null ? -1 : tree.columnOf(dropTarget);
        Color dropColor = dropProblem == null ? LOCAL : ALERT;
        String dropCaption = dropTarget == null ? "" : dropProblem != null ? "·  " + dropProblem
                : t("·  drop to send here");
        boolean space = dropTarget == null && shownSpace >= 1 && shownSpace < columns.size() && spaceAlpha > 0.01;
        String spaceCaption = t("·  click: new file  ·  new folder  ·  permissions");
        if (space) {
            drawSpace(gc, shownSpace, width, true, FOLDER, spaceAlpha, spaceCaption);
        }
        if (dropColumn >= 1) {
            drawSpace(gc, dropColumn, width, true, dropColor, 1, dropCaption);
        }
        paintFibres(gc, width, height);
        for (int k = 1; k < columns.size(); k++) {
            drawBranchMarks(gc, k);
        }
        drawTravellingLights(gc);
        for (int k = 0; k < columns.size(); k++) {
            drawNodes(gc, k, width);
        }
        if (space) {
            drawSpace(gc, shownSpace, width, false, FOLDER, spaceAlpha, spaceCaption);
        }
        if (dropColumn >= 1) {
            drawSpace(gc, dropColumn, width, false, dropColor, 1, dropCaption);
        } else if (dropTarget != null) {
            drawDropNode(gc, dropColor, dropCaption);
        }
        drawTransfers(gc);
        drawHeaders(gc, width);
        drawHoverName(gc);
        gc.setGlobalAlpha(1);
    }

    private double sx(double worldX) {
        return camera.sx(worldX);
    }

    private double sy(double worldY) {
        return camera.sy(worldY);
    }

    private int firstVisible(Column column) {
        double worldTop = camera.camY + (HEADER_HEIGHT - 40) / camera.zoom;
        return (int) clamp(Math.floor((worldTop - column.top) / ROW), 0, column.visible.size());
    }

    private int lastVisible(Column column) {
        double worldBottom = camera.camY + (height + 40) / camera.zoom;
        return (int) clamp(Math.ceil((worldBottom - column.top) / ROW), -1, column.visible.size() - 1);
    }

    private void drawGuides(GraphicsContext gc) {
        gc.setStroke(FAINT);
        gc.setLineWidth(1);
        gc.setGlobalAlpha(0.9);
        List<Column> columns = tree.columns();
        for (int k = 0; k < columns.size(); k++) {
            Column column = columns.get(k);
            if (column.loading) {
                // The reading stands where the column will: no ruler under it yet.
                continue;
            }
            double x = Math.floor(sx(columnX(k))) + 0.5;
            double top = clamp(sy(column.top - ROW), HEADER_HEIGHT, height);
            double bottom = sy(column.top + Math.max(1, column.visible.size()) * ROW);
            // A folder the user cannot read turns its whole line red.
            boolean denied = !column.error.isEmpty();
            gc.setStroke(denied ? ALERT : FAINT);
            gc.setGlobalAlpha(denied ? 0.75 : 0.9);
            gc.strokeLine(x, denied ? HEADER_HEIGHT : top, x, denied ? height : clamp(bottom, HEADER_HEIGHT, height));
            if (bottom > HEADER_HEIGHT && bottom < height - 8) {
                for (int tick = 0; tick <= 30; tick++) {
                    double tickX = Math.floor(x + tick * 6) + 0.5;
                    gc.strokeLine(tickX, bottom, tickX, bottom + (tick % 5 == 0 ? 6 : 3));
                }
            }
        }
    }

    /**
     * A folder's space: a faint field behind its fibers, then crop marks and a caption over them.
     */
    private void drawSpace(GraphicsContext gc, int k, double width, boolean behind, Color color, double alpha,
                           String caption) {
        double[] bounds = tree.spaceBounds(k);
        boolean last = k == tree.size() - 1;
        double left = Math.max(-4, sx(columnX(k - 1) + ROW));
        double right = Math.min(width + 4, sx(columnX(k) + (last ? COLUMN_GAP * 0.85 : ROW)));
        double top = Math.max(HEADER_HEIGHT - 4, sy(bounds[0]));
        double bottom = Math.min(height + 4, sy(bounds[1]));
        if (right - left < 8 || bottom - top < 8) {
            return;
        }
        if (behind) {
            gc.setGlobalAlpha(0.06 * alpha);
            gc.setFill(color);
            gc.fillRect(left, top, right - left, bottom - top);
            return;
        }
        gc.setGlobalAlpha(0.85 * alpha);
        gc.setStroke(color);
        gc.setLineWidth(1);
        double mark = 12;
        double[][] corners = {{left, top, 1, 1}, {right, top, -1, 1}, {left, bottom, 1, -1}, {right, bottom, -1, -1}};
        for (double[] corner : corners) {
            double x = Math.floor(corner[0]) + 0.5;
            double y = Math.floor(corner[1]) + 0.5;
            gc.strokeLine(x, y, x + mark * corner[2], y);
            gc.strokeLine(x, y, x, y + mark * corner[3]);
        }
        Column column = tree.column(k);
        String name = column.directory.path().equals("/") ? "root" : column.directory.name();
        // Above the folder's first entry, where no name of this column or the previous one reaches.
        double captionX = Math.max(left + 12, sx(columnX(k)) - 6);
        double captionY = Math.max(top + 18, HEADER_HEIGHT + 14);
        gc.setFont(CHIP_FONT);
        gc.setTextAlign(TextAlignment.LEFT);
        gc.setTextBaseline(VPos.BOTTOM);
        gc.setGlobalAlpha(alpha);
        gc.setFill(color);
        gc.fillText(name, captionX, captionY);
        gc.setFill(color == FOLDER ? MUTED : color);
        gc.setFont(SMALL_FONT);
        gc.fillText(caption, captionX + 6 + name.length() * 6.4, captionY);
    }

    /**
     * A drop onto a folder that is not open: a ring on its dot and the caption beside it.
     */
    private void drawDropNode(GraphicsContext gc, Color color, String caption) {
        double[] point = screenPoint(dropTarget.path());
        if (point == null) {
            return;
        }
        double ring = 14 + Math.sin(clock * 6) * 2;
        gc.setStroke(color);
        gc.setLineWidth(1.5);
        gc.setGlobalAlpha(0.95);
        gc.strokeOval(point[0] - ring, point[1] - ring, ring * 2, ring * 2);
        gc.setGlobalAlpha(0.3);
        gc.strokeOval(point[0] - ring - 8, point[1] - ring - 8, (ring + 8) * 2, (ring + 8) * 2);
        gc.setGlobalAlpha(1);
        gc.setFill(color);
        gc.setFont(CHIP_FONT);
        gc.setTextAlign(TextAlignment.LEFT);
        gc.setTextBaseline(VPos.CENTER);
        gc.fillText(dropTarget.name() + "  " + caption, point[0] + ring + 12, point[1] - ring - 4);
    }

    /**
     * Uploads and downloads in progress, and an entry being carried out of the tree.
     */
    private void drawTransfers(GraphicsContext gc) {
        for (String folder : incoming) {
            drawStream(gc, folder, true);
        }
        for (String path : outgoing) {
            drawStream(gc, path, false);
        }
        if (carried != null) {
            double[] point = screenPoint(carried);
            if (point != null) {
                double ring = 10 + Math.sin(clock * 8) * 2;
                gc.setStroke(CODE);
                gc.setLineWidth(1.4);
                gc.setGlobalAlpha(0.9);
                gc.strokeOval(point[0] - ring, point[1] - ring, ring * 2, ring * 2);
            }
        }
    }

    /**
     * A stream between an entry and the bottom-left corner, where this computer's card sits: toward the entry
     * for an upload, away from it for a download.
     */
    private void drawStream(GraphicsContext gc, String path, boolean inward) {
        double[] point = screenPoint(path);
        if (point == null) {
            return;
        }
        double cornerX = -10;
        double cornerY = height - 40;
        Color main = inward ? LOCAL : CODE;
        Color accent = inward ? CODE : LOCAL;
        for (int i = 0; i < 34; i++) {
            double phase = (clock * 0.55 + i / 34.0 + hash(path, i) * 0.05) % 1;
            double t = inward ? phase : 1 - phase;
            double jitter = (hash(path, i + 7) - 0.5) * 60;
            double[] p = bezier(cornerX, cornerY, point[0], point[1], jitter, t);
            double size = 1.2 + 2.2 * t;
            gc.setFill(i % 4 == 0 ? accent : main);
            gc.setGlobalAlpha(Math.sin(Math.PI * t) * 0.85);
            gc.fillOval(p[0] - size / 2, p[1] - size / 2, size, size);
        }
        double pulse = (clock * 1.4) % 1;
        double ring = inward ? 6 + pulse * 22 : 28 - pulse * 22;
        gc.setStroke(main);
        gc.setLineWidth(1.2);
        gc.setGlobalAlpha(inward ? (1 - pulse) * 0.8 : pulse * 0.8);
        gc.strokeOval(point[0] - ring, point[1] - ring, ring * 2, ring * 2);
    }

    private double[] screenPoint(String path) {
        double[] world = tree.nodePoint(path);
        return world == null ? null : new double[]{sx(world[0]), sy(world[1])};
    }

    /**
     * What a branch shows besides its fibers: the loading animation, the single fiber to a folder that failed or
     * is empty, and the spinning mark on a folder being read again. All of it moves or is cheap, so it is drawn on
     * every frame; the fibers themselves go through {@link #paintFibres}.
     */
    private void drawBranchMarks(GraphicsContext gc, int k) {
        Column parentColumn = tree.column(k - 1);
        Column column = tree.column(k);
        int parentIndex = indexOf(parentColumn.visible, parentColumn.openedPath);
        if (parentIndex < 0) {
            return;
        }
        double px = sx(columnX(k - 1));
        double py = sy(tree.nodeY(parentColumn, parentIndex));
        double cx = sx(columnX(k));
        double scale = clamp(camera.zoom, 0.45, 1.3);

        if (column.loading) {
            drawLoading(gc, px, py, cx, clock - column.loadingStart, scale,
                    column.directory == null ? "" : column.directory.path());
            return;
        }
        if (!column.error.isEmpty() || column.visible.isEmpty()) {
            boolean failed = !column.error.isEmpty();
            fiber(gc, px, py, cx, py, 0, 1, failed ? ALERT : MUTED, failed ? 0.7 : 0.35, 1);
            gc.setGlobalAlpha(1);
            gc.setFill(failed ? ALERT : MUTED);
            gc.fillOval(cx - 3, py - 3, 6, 6);
            gc.setFont(SMALL_FONT);
            gc.setTextAlign(TextAlignment.LEFT);
            gc.setTextBaseline(VPos.CENTER);
            String message = failed ? column.error
                    : column.entries.isEmpty() ? t("empty folder") : t("nothing to show with this filter");
            gc.fillText(message, cx + 12, py);
            return;
        }
        if (column.refreshing) {
            // Reading the folder again after a change: a spinning mark on it.
            double ring = 14 * scale;
            gc.setStroke(CODE);
            gc.setLineWidth(1.5);
            gc.setGlobalAlpha(0.9);
            gc.strokeArc(px - ring, py - ring, ring * 2, ring * 2, -((clock - column.loadingStart) * 420) % 360, 120,
                    ArcType.OPEN);
        }
    }

    /**
     * The fibers from an open folder to each of its children, handed one by one to a sink: a pen that draws them,
     * or a fingerprint that only notes what would be drawn.
     */
    private void columnFibres(int k, FibreSink sink) {
        Column parentColumn = tree.column(k - 1);
        Column column = tree.column(k);
        int parentIndex = indexOf(parentColumn.visible, parentColumn.openedPath);
        if (parentIndex < 0 || column.loading || !column.error.isEmpty() || column.visible.isEmpty()) {
            return;
        }
        RemoteEntry parent = parentColumn.visible.get(parentIndex);
        double zoom = camera.zoom;
        double px = sx(columnX(k - 1));
        double py = sy(tree.nodeY(parentColumn, parentIndex));
        double cx = sx(columnX(k));
        double scale = clamp(zoom, 0.45, 1.3);

        int count = column.visible.size();
        int first = firstVisible(column);
        int last = lastVisible(column);
        int onScreen = Math.max(0, last - first + 1);
        // Off-screen children still get a sample of fibers, so the fan keeps its shape.
        int step = Math.max(1, (count - onScreen) / OFFSCREEN_FIBERS);
        boolean gradients = count <= GRADIENT_LIMIT;
        int strands = count <= 40 ? 3 : count <= 120 ? 2 : 1;
        double baseAlpha = clamp(12.0 / count + 0.1, 0.08, 0.45);
        double lineWidth = 0.8 * clamp(zoom, 0.6, 1.4);
        Color parentColor = color(parent);

        for (int i = 0; i < count; i++) {
            boolean visible = i >= first && i <= last;
            if (!visible && i % step != 0) {
                continue;
            }
            double progress = tree.progress(column, i);
            if (progress <= 0) {
                continue;
            }
            RemoteEntry child = column.visible.get(i);
            double y = sy(tree.nodeY(column, i));
            Color childColor = color(child);
            boolean denied = child.isDirectory() && !child.readable();
            boolean highlighted = child.path().equals(column.openedPath) || child.path().equals(selectedPath)
                    || hovered != null && hovered.entry().path().equals(child.path());
            // A gradient from the parent's colour, a solid colour, or the red of a folder that cannot be opened.
            Color from = denied || !gradients ? null : parentColor;
            Color to = denied ? ALERT : childColor;
            int drawn = highlighted || denied ? 1 : strands;
            double alpha = highlighted ? 0.95 : denied ? Math.max(0.55, baseAlpha) : baseAlpha * (visible ? 1 : 0.6);
            for (int strand = 0; strand < drawn; strand++) {
                double jitter = drawn == 1 ? 0 : (hash(child.path(), strand) - 0.5) * 18 * scale;
                sink.fibre(px, py, cx, y, jitter, progress, from, to, alpha * (strand == 0 ? 1 : 0.55),
                        highlighted ? lineWidth * 2 : lineWidth);
            }
        }
    }

    private void eachFibre(FibreSink sink) {
        for (int k = 1; k < tree.size(); k++) {
            columnFibres(k, sink);
        }
    }

    /**
     * The fibers: the costly part of a frame, every one a stroked curve that the renderer rasterizes on the CPU.
     *
     * <p>Once nothing about them has changed for a few frames, they are drawn a last time into a picture, and from
     * then on that picture is laid down instead — one operation. Whether anything changed is decided by running the
     * very code that draws them against a fingerprint instead of a pen: the same positions, colours, opacities and
     * widths. So the picture is reused exactly when drawing again would give the same result, and never otherwise.
     * While the view moves, a column unfolds or the hover changes, the fibers are drawn directly, as they always
     * were.
     */
    private void paintFibres(GraphicsContext gc, double width, double height) {
        double scale = renderScale(gc);
        Fingerprint print = new Fingerprint(width, height, scale);
        eachFibre(print);
        if (cache != null && print.hash == cacheHash) {
            gc.setGlobalAlpha(1);
            gc.drawImage(cache, 0, 0, width, height);
            return;
        }
        eachFibre(pen(gc));
        stableFrames = print.hash == previousHash ? stableFrames + 1 : 0;
        previousHash = print.hash;
        if (stableFrames >= SETTLE_FRAMES) {
            cache = drawCache(width, height, scale);
            cacheHash = print.hash;
        }
    }

    /**
     * Draws the fibers into a picture at the screen's own pixel density, so laying it down is not a blur.
     */
    private WritableImage drawCache(double width, double height, double scale) {
        int pixelsWide = (int) Math.ceil(width * scale);
        int pixelsHigh = (int) Math.ceil(height * scale);
        if (pixelsWide < 1 || pixelsHigh < 1 || (long) pixelsWide * pixelsHigh > MAX_CACHE_PIXELS) {
            return null;
        }
        cacheCanvas.setWidth(pixelsWide);
        cacheCanvas.setHeight(pixelsHigh);
        GraphicsContext cg = cacheCanvas.getGraphicsContext2D();
        cg.setTransform(1, 0, 0, 1, 0, 0);
        cg.clearRect(0, 0, pixelsWide, pixelsHigh);
        cg.setTransform(scale, 0, 0, scale, 0, 0);
        eachFibre(pen(cg));
        cg.setTransform(1, 0, 0, 1, 0, 0);
        cg.setGlobalAlpha(1);
        SnapshotParameters parameters = new SnapshotParameters();
        parameters.setFill(Color.TRANSPARENT);
        boolean sameSize = cache != null && cache.getWidth() == pixelsWide && cache.getHeight() == pixelsHigh;
        return cacheCanvas.snapshot(parameters, sameSize ? cache : null);
    }

    private static double renderScale(GraphicsContext gc) {
        Scene scene = gc.getCanvas().getScene();
        Window window = scene == null ? null : scene.getWindow();
        return window == null ? 1 : Math.max(1, window.getRenderScaleX());
    }

    private static FibreSink pen(GraphicsContext gc) {
        return (x1, y1, x2, y2, jitter, progress, from, to, alpha, width) -> fiber(gc, x1, y1, x2, y2, jitter,
                progress, from == null ? to : new LinearGradient(x1, 0, x2, 0, false, CycleMethod.NO_CYCLE,
                        new Stop(0, from), new Stop(1, to)), alpha, width);
    }

    @FunctionalInterface
    private interface FibreSink {
        void fibre(double x1, double y1, double x2, double y2, double jitter, double progress, Color from, Color to,
                   double alpha, double width);
    }

    /**
     * A sink that draws nothing: it folds every value a fiber would be drawn with into one number.
     *
     * <p>Values are rounded to what can change a pixel — positions to a sixty-fourth of one, far finer than the
     * rasterizer resolves. Exact values would never settle: the camera eases toward its target and keeps closing a
     * gap of a billionth of a pixel for seconds, so the fingerprint changed on every frame and the picture was never
     * reused.
     */
    private static final class Fingerprint implements FibreSink {

        private static final double POSITION = 64;
        private static final double FRACTION = 1024;

        private long hash = 0xcbf29ce484222325L;

        Fingerprint(double width, double height, double scale) {
            mix(width, POSITION);
            mix(height, POSITION);
            mix(scale, FRACTION);
        }

        @Override
        public void fibre(double x1, double y1, double x2, double y2, double jitter, double progress, Color from,
                          Color to, double alpha, double width) {
            mix(x1, POSITION);
            mix(y1, POSITION);
            mix(x2, POSITION);
            mix(y2, POSITION);
            mix(jitter, POSITION);
            mix(progress, FRACTION);
            mix(alpha, FRACTION);
            mix(width, POSITION);
            mix(from == null ? 0 : from.hashCode());
            mix(to.hashCode());
        }

        private void mix(double value, double steps) {
            mix(Math.round(value * steps));
        }

        private void mix(long value) {
            hash = (hash ^ value) * 0x100000001b3L;
        }
    }

    /**
     * A folder being read, the way Kubo shows every reading: a ring breathing on the folder, one fiber reaching to
     * where its column will stand with light running along it, and there a red block with what is read, a braille
     * spinner and the time it has taken. A folder read quicker than the eye shows only the fiber.
     */
    private void drawLoading(GraphicsContext gc, double px, double py, double nextX, double t, double scale,
                             String path) {
        double phase = (t * 0.8) % 1;
        double ring = (8 + phase * 18) * scale;
        gc.setLineWidth(1);
        gc.setStroke(FOLDER);
        gc.setGlobalAlpha((1 - phase) * 0.5);
        gc.strokeOval(px - ring, py - ring, ring * 2, ring * 2);

        double reach = clamp(t / 0.35, 0, 1);
        double reached = 1 - Math.pow(1 - reach, 3);
        double from = px + 9 * scale;
        double endX = from + (nextX - from) * reached;
        gc.setGlobalAlpha(0.32);
        gc.setStroke(FOLDER);
        gc.strokeLine(from, py, endX, py);
        for (int k = 0; k < 2; k++) {
            double run = (t * 0.9 + k * 0.5) % 1;
            double x = from + (endX - from) * run;
            gc.setFill(FOLDER);
            gc.setGlobalAlpha(0.2 * Math.sin(Math.PI * run));
            gc.fillOval(x - 5, py - 5, 10, 10);
            gc.setGlobalAlpha(Math.sin(Math.PI * run));
            gc.fillOval(x - 1.8, py - 1.8, 3.6, 3.6);
        }
        if (t < 0.14 || reach < 1) {
            return;
        }

        double size = clamp(11.5 * scale, 9, 13);
        Font plain = Font.font("Consolas", size);
        Font bold = Font.font("Consolas", javafx.scene.text.FontWeight.BOLD, size);
        double x = nextX + 4;
        double first = py;
        double second = py + size * 1.9;
        gc.setGlobalAlpha(1);
        gc.setFill(ALERT);
        gc.fillRect(x, first - size * 0.62, size * 0.52, size * 1.24);
        double wordX = x + size * 1.25;
        gc.setTextAlign(TextAlignment.LEFT);
        gc.setTextBaseline(VPos.CENTER);
        gc.setFont(bold);
        gc.setFill(TEXT);
        gc.fillText(t("reading"), wordX, first);
        gc.setFont(plain);
        gc.setFill(FOLDER_TEXT);
        gc.fillText(path, wordX + textWidth(t("reading"), bold) + size * 0.9, first);
        gc.setFill(Color.web("#e8c35a"));
        gc.fillText(com.kubo.ui.Spinner.glyph(t), x, second);
        gc.setFill(MUTED);
        gc.fillText(t("waiting for the server"), wordX, second);
        gc.setFill(FOLDER_TEXT);
        gc.fillText(String.format(com.kubo.i18n.Words.french() ? Locale.FRANCE : Locale.ROOT, "%.1f s", t),
                wordX + textWidth(t("waiting for the server"), plain) + size, second);
    }

    private static double textWidth(String text, Font font) {
        javafx.scene.text.Text probe = new javafx.scene.text.Text(text);
        probe.setFont(font);
        return probe.getLayoutBounds().getWidth();
    }

    /**
     * A light running along the opened path, so the current branch reads at a glance.
     */
    private void drawTravellingLights(GraphicsContext gc) {
        for (int k = 1; k < tree.size(); k++) {
            Column parentColumn = tree.column(k - 1);
            Column column = tree.column(k);
            int parentIndex = indexOf(parentColumn.visible, parentColumn.openedPath);
            int childIndex = indexOf(column.visible, column.openedPath);
            if (parentIndex < 0 || childIndex < 0 || tree.progress(column, childIndex) < 1) {
                continue;
            }
            double t = (clock * 0.45 + k * 0.23) % 1;
            double[] point = bezier(sx(columnX(k - 1)), sy(tree.nodeY(parentColumn, parentIndex)),
                    sx(columnX(k)), sy(tree.nodeY(column, childIndex)), 0, t);
            gc.setFill(Color.WHITE);
            gc.setGlobalAlpha(0.2);
            gc.fillOval(point[0] - 6, point[1] - 6, 12, 12);
            gc.setGlobalAlpha(0.95);
            gc.fillOval(point[0] - 1.8, point[1] - 1.8, 3.6, 3.6);
        }
    }

    private void drawNodes(GraphicsContext gc, int k, double width) {
        Column column = tree.column(k);
        double zoom = camera.zoom;
        double x = sx(columnX(k));
        if (x < -COLUMN_GAP * zoom || x > width + 40) {
            return;
        }
        double row = ROW * zoom;
        double maxRadius = Math.max(1.2, row * 0.42);
        double fontSize = Math.min(11, row * 0.5);
        boolean labels = fontSize >= LABEL_MIN_FONT;
        Font font = labelFont(fontSize);
        double labelX = x + Math.min(maxRadius, 10) + 7;
        int maxCharacters = Math.max(6, (int) ((COLUMN_GAP * zoom - 60) / (fontSize * 0.55)));

        int first = firstVisible(column);
        int last = lastVisible(column);
        for (int i = first; i <= last; i++) {
            double progress = k == 0 ? 1 : tree.progress(column, i);
            if (progress <= 0) {
                continue;
            }
            RemoteEntry entry = column.visible.get(i);
            double y = sy(tree.nodeY(column, i));
            Color color = color(entry);
            boolean opened = entry.path().equals(column.openedPath);
            boolean selected = entry.path().equals(selectedPath);
            boolean hover = hovered != null && hovered.column() == k && hovered.entry().path().equals(entry.path());
            double radius = Math.max(0.8, Math.min(radius(entry) * zoom, maxRadius)) * easeOutBack(progress);

            if (opened || selected || hover) {
                gc.setFill(color);
                gc.setGlobalAlpha(0.22);
                gc.fillOval(x - radius * 2.3, y - radius * 2.3, radius * 4.6, radius * 4.6);
            }
            if (entry.isDirectory() && !entry.readable() || entry.type() == RemoteEntry.Type.LINK) {
                gc.setStroke(entry.type() == RemoteEntry.Type.LINK ? LINK : ALERT);
                gc.setLineWidth(1.2);
                gc.setGlobalAlpha(0.95 * progress);
                gc.strokeOval(x - radius, y - radius, radius * 2, radius * 2);
            } else {
                gc.setFill(color);
                gc.setGlobalAlpha(0.95 * progress);
                gc.fillOval(x - radius, y - radius, radius * 2, radius * 2);
            }
            if (selected) {
                gc.setStroke(TEXT);
                gc.setLineWidth(1);
                gc.setGlobalAlpha(0.9);
                gc.strokeOval(x - radius - 4, y - radius - 4, (radius + 4) * 2, (radius + 4) * 2);
            }
            if (entry.path().equals(measuringPath)) {
                double ring = radius + 8;
                gc.setStroke(CODE);
                gc.setLineWidth(1.5);
                gc.setGlobalAlpha(0.9);
                gc.strokeArc(x - ring, y - ring, ring * 2, ring * 2, -(clock * 360) % 360, 110, ArcType.OPEN);
            }
            Double born = column.born.get(entry.path());
            if (born != null && clock - born < 1.4) {
                // Just created, copied or moved here.
                double t = (clock - born) / 1.4;
                double ring = radius + 4 + t * 26 * clamp(zoom, 0.5, 1.3);
                gc.setStroke(CODE);
                gc.setLineWidth(1.4);
                gc.setGlobalAlpha(1 - t);
                gc.strokeOval(x - ring, y - ring, ring * 2, ring * 2);
            }
            if (menuTarget != null && !menuTarget.onSpace() && entry.path().equals(menuTarget.entry().path())) {
                double ring = radius + 7 + Math.sin(clock * 5) * 1.5;
                gc.setStroke(FOLDER);
                gc.setLineWidth(1.2);
                gc.setGlobalAlpha(0.95);
                gc.strokeOval(x - ring, y - ring, ring * 2, ring * 2);
                gc.strokeLine(x - ring - 6, y, x - ring - 2, y);
                gc.strokeLine(x, y - ring - 6, x, y - ring - 2);
                gc.strokeLine(x, y + ring + 2, x, y + ring + 6);
            }
            if (labels) {
                drawLabel(gc, entry, labelX, y, font, fontSize, maxCharacters, opened || selected || hover, progress);
            }
        }
        drawGhosts(gc, column, x);
    }

    /**
     * Deleted or moved away: the dot bursts into particles that fade.
     */
    private void drawGhosts(GraphicsContext gc, Column column, double x) {
        column.ghosts.removeIf(ghost -> clock - ghost.start() > 1.0);
        double scale = clamp(camera.zoom, 0.5, 1.3);
        for (Ghost ghost : column.ghosts) {
            double t = (clock - ghost.start()) / 1.0;
            double y = sy(ghost.worldY());
            Color color = color(ghost.entry());
            for (int i = 0; i < 16; i++) {
                double angle = i * TAU / 16 + hash(ghost.entry().path(), i) * 0.8;
                double distance = (4 + t * (18 + 22 * hash(ghost.entry().path(), i + 31))) * scale;
                double size = 2.4 * (1 - t) + 0.4;
                gc.setFill(i % 3 == 0 ? ALERT : color);
                gc.setGlobalAlpha((1 - t) * 0.9);
                gc.fillOval(x + Math.cos(angle) * distance - size / 2, y + Math.sin(angle) * distance - size / 2, size, size);
            }
        }
    }

    private void drawLabel(GraphicsContext gc, RemoteEntry entry, double x, double y, Font font, double fontSize,
                           int maxCharacters, boolean emphasized, double progress) {
        String name = entry.name().replace('\n', ' ');
        if (name.length() > maxCharacters) {
            name = name.substring(0, maxCharacters - 1) + "…";
        }
        String count = entry.isDirectory() && entry.childCount() > 0 ? String.valueOf(entry.childCount()) : "";
        double nameWidth = name.length() * fontSize * 0.54;

        gc.setGlobalAlpha(0.6 * progress);
        gc.setFill(BACKGROUND);
        gc.fillRect(x - 2, y - fontSize * 0.7, nameWidth + (count.isEmpty() ? 4 : count.length() * fontSize * 0.5 + 10),
                fontSize * 1.4);

        gc.setFont(font);
        gc.setTextAlign(TextAlignment.LEFT);
        gc.setTextBaseline(VPos.CENTER);
        gc.setGlobalAlpha(progress);
        boolean denied = entry.isDirectory() && !entry.readable();
        gc.setFill(denied ? DENIED_TEXT : emphasized ? TEXT : entry.isDirectory() ? FOLDER_TEXT : FILE_TEXT);
        gc.fillText(name, x, y);
        if (!count.isEmpty()) {
            gc.setFill(MUTED);
            gc.fillText(count, x + nameWidth + 6, y);
        }
    }

    /**
     * Sticky column titles with their own sort controls.
     */
    private void drawHeaders(GraphicsContext gc, double width) {
        chips.clear();
        gc.setGlobalAlpha(1);
        gc.setFill(new LinearGradient(0, 0, 0, HEADER_HEIGHT + 18, false, CycleMethod.NO_CYCLE,
                new Stop(0, BACKGROUND), new Stop(0.78, BACKGROUND.deriveColor(0, 1, 1, 0.94)),
                new Stop(1, Color.TRANSPARENT)));
        gc.fillRect(0, 0, width, HEADER_HEIGHT + 18);

        double columnWidth = COLUMN_GAP * camera.zoom;
        gc.setTextAlign(TextAlignment.LEFT);
        gc.setTextBaseline(VPos.BASELINE);
        for (int k = 0; k < tree.size(); k++) {
            Column column = tree.column(k);
            double x = sx(columnX(k)) - 4;
            // Too close together to title every column: keep the last one.
            if (x > width || x + Math.max(columnWidth, 120) < 0 || columnWidth < 70 && k < tree.size() - 1) {
                continue;
            }
            int maxCharacters = Math.max(3, (int) ((Math.min(columnWidth, 300) - 40) / 6.2));
            String title = k == 0 ? t("server") : column.directory.path().equals("/") ? "root"
                    : column.directory.name();
            if (title.length() > maxCharacters) {
                title = title.substring(0, maxCharacters - 1) + "…";
            }
            boolean system = k == 0 || tree.isSystemSide(column.directory);

            gc.setGlobalAlpha(1);
            gc.setFont(SMALL_FONT);
            gc.setFill(system ? MUTED : FOLDER);
            gc.fillText(system ? "sys" : "usr", x - 6, 30);
            gc.setFont(HEADER_FONT);
            gc.setFill(column.error.isEmpty() ? TEXT : ALERT);
            gc.fillText(title, x + 18, 30);
            if (columnWidth < 150) {
                continue;
            }

            gc.setFont(SMALL_FONT);
            gc.setFill(column.error.isEmpty() ? MUTED : ALERT);
            gc.fillText(headerDetail(k, column), x + 18, 45);

            if (k == 0 || column.loading || !column.error.isEmpty() || column.entries.isEmpty() || columnWidth < 200) {
                continue;
            }
            double chipX = x + 18;
            gc.setFill(MUTED);
            gc.fillText(t("sort"), chipX, 66);
            chipX += 32;
            gc.setFont(CHIP_FONT);
            for (SortKey key : SortKey.values()) {
                boolean active = column.sortKey == key;
                String text = t(key.label) + (active ? (column.ascending ? " ↑" : " ↓") : "");
                double textWidth = text.length() * 5.6;
                gc.setFill(active ? TEXT : MUTED);
                gc.fillText(text, chipX, 66);
                if (active) {
                    gc.setStroke(FOLDER);
                    gc.setLineWidth(1);
                    gc.strokeLine(chipX, 70.5, chipX + textWidth, 70.5);
                }
                chips.add(new SortChip(k, key, chipX - 4, 55, textWidth + 8, 18));
                chipX += textWidth + 12;
            }
        }
    }

    private static String headerDetail(int k, Column column) {
        if (k == 0) {
            return "/";
        }
        if (column.loading) {
            return t("reading…");
        }
        if (column.refreshing) {
            return t("reading again…");
        }
        if (!column.error.isEmpty()) {
            return t("permission denied");
        }
        int filtered = column.entries.size() - column.visible.size();
        return (column.entries.size() == 1 ? t("1 item") : t("{0} items", column.entries.size()))
                + (filtered > 0 ? "  ·  " + t("{0} filtered", filtered) : "")
                + (column.truncated ? "  ·  " + t("first {0}", column.entries.size()) : "");
    }

    /**
     * When zoomed too far out for names, the entry under the cursor still shows its name.
     */
    private void drawHoverName(GraphicsContext gc) {
        if (hovered == null || ROW * camera.zoom * 0.5 >= LABEL_MIN_FONT || mouseX < 0) {
            return;
        }
        String name = hovered.entry().name().replace('\n', ' ');
        double textWidth = name.length() * 6.2;
        gc.setGlobalAlpha(0.92);
        gc.setFill(Color.web("#14141b"));
        gc.fillRect(mouseX + 14, mouseY - 22, textWidth + 14, 20);
        gc.setGlobalAlpha(1);
        gc.setFont(TOOLTIP_FONT);
        gc.setFill(TEXT);
        gc.setTextAlign(TextAlignment.LEFT);
        gc.setTextBaseline(VPos.CENTER);
        gc.fillText(name, mouseX + 21, mouseY - 12);
    }

    private Font labelFont(double size) {
        return labelFonts.computeIfAbsent((int) Math.round(size * 2), key -> Font.font("Segoe UI", key / 2.0));
    }

    private static void fiber(GraphicsContext gc, double x1, double y1, double x2, double y2, double jitter,
                              double progress, Paint paint, double alpha, double width) {
        gc.setStroke(paint);
        gc.setGlobalAlpha(alpha);
        gc.setLineWidth(width);
        gc.beginPath();
        gc.moveTo(x1, y1);
        if (progress >= 1) {
            double dx = x2 - x1;
            gc.bezierCurveTo(x1 + dx * 0.45, y1 + jitter, x2 - dx * 0.55, y2 - jitter * 0.4, x2, y2);
        } else {
            int segments = 24;
            int last = (int) Math.ceil(segments * progress);
            for (int s = 1; s <= last; s++) {
                double[] point = bezier(x1, y1, x2, y2, jitter, Math.min(progress, (double) s / segments));
                gc.lineTo(point[0], point[1]);
            }
        }
        gc.stroke();
    }
}
