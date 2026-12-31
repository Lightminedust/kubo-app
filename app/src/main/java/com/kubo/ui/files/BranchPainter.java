package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;
import static com.kubo.ui.files.BranchStyle.ALERT;
import static com.kubo.ui.files.BranchStyle.ARCHIVE;
import static com.kubo.ui.files.BranchStyle.BACKGROUND;
import static com.kubo.ui.files.BranchStyle.CHIP_FONT;
import static com.kubo.ui.files.BranchStyle.CODE;
import static com.kubo.ui.files.BranchStyle.DENIED_TEXT;
import static com.kubo.ui.files.BranchStyle.FILE_TEXT;
import static com.kubo.ui.files.BranchStyle.FOLDER;
import static com.kubo.ui.files.BranchStyle.FOLDER_TEXT;
import static com.kubo.ui.files.BranchStyle.HEADER_FONT;
import static com.kubo.ui.files.BranchStyle.LINK;
import static com.kubo.ui.files.BranchStyle.LOCAL;
import static com.kubo.ui.files.BranchStyle.MUTED;
import static com.kubo.ui.files.BranchStyle.RULE;
import static com.kubo.ui.files.BranchStyle.SELECTED_TEXT;
import static com.kubo.ui.files.BranchStyle.SELECTION;
import static com.kubo.ui.files.BranchStyle.SMALL_FONT;
import static com.kubo.ui.files.BranchStyle.STRAND;
import static com.kubo.ui.files.BranchStyle.TEXT;
import static com.kubo.ui.files.BranchStyle.TOOLTIP_FONT;
import static com.kubo.ui.files.BranchStyle.clamp;
import static com.kubo.ui.files.BranchStyle.color;
import static com.kubo.ui.files.BranchStyle.hash;
import static com.kubo.ui.files.BranchStyle.textWidth;
import static com.kubo.ui.files.BranchTree.LABEL_MIN_FONT;
import static com.kubo.ui.files.BranchTree.NAME;
import static com.kubo.ui.files.BranchTree.ROW;
import static com.kubo.ui.files.BranchTree.indexOf;

import com.kubo.model.files.RemoteEntry;
import com.kubo.ui.BranchCamera;
import com.kubo.ui.Flow;
import com.kubo.ui.FolderSign;
import com.kubo.ui.Spinner;
import com.kubo.ui.files.BranchCanvas.MenuRequest;
import com.kubo.ui.files.BranchTree.Column;
import com.kubo.ui.files.BranchTree.Ghost;
import com.kubo.ui.files.BranchTree.Hit;
import com.kubo.ui.files.BranchTree.SortKey;
import com.kubo.ui.look.Brush;
import com.kubo.ui.look.Letters;
import com.kubo.ui.look.Worn;
import com.kubo.ui.scope.Format;
import javafx.geometry.VPos;
import javafx.scene.Scene;
import javafx.scene.SnapshotParameters;
import javafx.scene.canvas.Canvas;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Paint;
import javafx.scene.paint.Stop;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;
import javafx.stage.Window;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Draws the tree as seen through the camera, in Kubo's hand: hair-thin lines, few colours, a terminal's type.
 *
 * <p>Each column has one row per entry. What opens has the drawing of a folder, the only one there is; a file is its
 * name at the end of its own fibre, the ending in the colour of what it is; a link says where it leads. Beside the name
 * stands what the entry is for on this server when that is known, and on the right of the lane what the column is
 * sorted by. An opened folder's row is plugged into a cable that leaves the end of its lane and opens, at a ferrule,
 * into one fibre per entry of the next column; a signal runs along the open path from the server root to where the
 * user is. Opening a folder plays like a listing coming in: the cable reaches out while the folder is read, the
 * fibres grow and each name is typed. What the canvas marks (pointer, selection, an open card, a drop, a transfer) is
 * said with inverse video, crop marks and lines, never with halos.
 */
final class BranchPainter {

    private static final int GRADIENT_LIMIT = 160;
    private static final int OFFSCREEN_FIBRES = 60;
    /**
     * Frames the fibres must stay the same before they are kept as a picture: a third of a second at the idle
     * rate. Keeping them costs more than one ordinary frame, so it is only worth doing once the view has really
     * stopped — not between two entries the mouse passes over, each of which lights its own fibre.
     */
    private static final int SETTLE_FRAMES = 10;
    /** Beyond this the picture would cost more memory than redrawing saves: an 8K screen, say. */
    private static final long MAX_CACHE_PIXELS = 24_000_000;
    private static final double HEADER_HEIGHT = BranchCamera.HEADER_HEIGHT;
    /** Where an opened folder's cable opens into fibres: this share of the way from its row to the next column. */
    private static final double SPLICE = 0.1;
    /** Names are never written smaller. */
    private static final double LEAST_FONT = 9;
    /** A fibre has reached its row by this share of the row's appearance; the mark lands, then the name is typed. */
    private static final double FIBRE_SHARE = 0.55;
    /** How fast the signal runs along the open path, in pixels a second, and its rest before the next run. */
    private static final double SIGNAL_SPEED = 170;
    private static final double SIGNAL_REST = 1.4;
    private static final Color HOVER_BAND = Color.web("#ffffff", 0.035);
    private static final Color TIP_GROUND = Color.web("#08080d");
    private static final Color TIP_LINE = Color.web("#262633");
    private static final Color WAITING = Color.web("#e8c35a");

    /**
     * A word of a column's heading that is clicked: what it is ordered by, or no key to show
     * it whole again.
     */
    record SortChip(int column, SortKey key, double x, double y, double width, double height) {
        boolean contains(double px, double py) {
            return px >= x && px <= x + width && py >= y && py <= y + height;
        }
    }

    private final BranchTree tree;
    private final BranchCamera camera;
    private final List<SortChip> chips = new ArrayList<>();
    /** The names written from afar, where they were in the last picture. */
    private final List<Name> names = new ArrayList<>();
    private final Map<Integer, Font> labelFonts = new HashMap<>();
    private double clock;
    private Instant now = Instant.now();
    private double width;
    private double height;

    // The fibres of the last settled frame, kept as one picture, and how sure we are that they have settled.
    private final Canvas cacheCanvas = new Canvas();
    private WritableImage cache;
    private long cacheHash;
    private long previousHash;
    private int stableFrames;

    // Marks set by the canvas.
    Hit hovered;
    String selectedPath;
    /** The entries picked together with the one selected, by path; empty when it is alone. */
    Set<String> together = Set.of();
    /** The server's name, over its root. */
    String serverName = "";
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

    /** What was drawn in another look is not laid down again. */
    void forget() {
        cache = null;
        stableFrames = 0;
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

    void paint(Brush gc, double width, double height) {
        this.clock = tree.clock;
        this.now = Instant.now();
        this.width = width;
        this.height = height;
        List<Column> columns = tree.columns();
        gc.setGlobalAlpha(1);
        gc.setLineDashes();
        gc.setFill(BACKGROUND);
        gc.fillRect(0, 0, width, height);

        int dropColumn = dropTarget == null ? -1 : tree.columnOf(dropTarget);
        Color dropColor = dropProblem == null ? LOCAL : ALERT;
        String dropCaption = dropTarget == null ? "" : dropProblem != null ? "·  " + dropProblem
                : t("·  drop to send here");
        boolean space = dropTarget == null && shownSpace >= 1 && shownSpace < columns.size() && spaceAlpha > 0.01;
        if (space) {
            drawSpace(gc, shownSpace, true, FOLDER, spaceAlpha, "");
        }
        if (dropColumn >= 1) {
            drawSpace(gc, dropColumn, true, dropColor, 1, dropCaption);
        }
        paintFibres(gc, width, height);
        for (int k = 1; k < columns.size(); k++) {
            drawTrunk(gc, k);
        }
        drawPath(gc);
        names.clear();
        for (int k = 0; k < columns.size(); k++) {
            drawRows(gc, k);
        }
        if (space) {
            drawSpace(gc, shownSpace, false, FOLDER, spaceAlpha, "");
        }
        if (dropColumn >= 1) {
            drawSpace(gc, dropColumn, false, dropColor, 1, dropCaption);
        } else if (dropTarget != null) {
            drawDropNode(gc, dropColor, dropCaption);
        }
        drawTransfers(gc);
        drawHeaders(gc);
        drawHoverName(gc);
        gc.setGlobalAlpha(1);
    }

    // Where things are on screen

    private double sx(double worldX) {
        return camera.sx(worldX);
    }

    private double sy(double worldY) {
        return camera.sy(worldY);
    }

    /** Where a column's rows start: the end of the fibres that reach it. */
    private double spine(int k) {
        return sx(tree.columnX(k));
    }

    /** The end of a column's lane: where an opened folder's cable leaves its row. */
    private double port(int k) {
        return sx(tree.columnX(k) + tree.reach(k, camera.zoom));
    }

    /** Where the cable to column k opens into its entries' fibres. */
    private double splice(int k) {
        double from = port(k - 1);
        return from + (spine(k) - from) * SPLICE;
    }

    /** How big a folder is drawn, from the room a row has: names shrink less than the tree, and so does what is by them. */
    private double signScale() {
        return clamp(BranchTree.nameSize(camera.zoom) / 11, 0.35, 1);
    }

    /** Where a row's name starts, from where its fibre ends. */
    private double nameLeft() {
        return NAME * signScale();
    }

    /** The box of an entry's row on screen: its folder, its name and what stands on its right. */
    private double[] rowBox(double left, double y, int k) {
        double row = ROW * camera.zoom;
        return new double[]{left - 4, y - row * 0.46, port(k) - 4, y + row * 0.46};
    }

    /** Where an entry's row starts on screen, and which column it is in. */
    private double[] screenPoint(String path) {
        double[] world = tree.nodePoint(path);
        return world == null ? null : new double[]{sx(world[0]), sy(world[1]), world[2]};
    }

    private int firstVisible(Column column) {
        double worldTop = camera.camY + (HEADER_HEIGHT - 40) / camera.zoom;
        return (int) clamp(Math.floor((worldTop - column.top) / ROW), 0, column.visible.size());
    }

    private int lastVisible(Column column) {
        double worldBottom = camera.camY + (height + 40) / camera.zoom;
        return (int) clamp(Math.ceil((worldBottom - column.top) / ROW), -1, column.visible.size() - 1);
    }

    private static double crisp(double value) {
        return Math.floor(value) + 0.5;
    }

    // The structure

    /**
     * A folder's space: a faint field behind its branch, then crop marks and a caption over it.
     */
    private void drawSpace(Brush gc, int k, boolean behind, Color color, double alpha, String caption) {
        double[] bounds = tree.spaceBounds(k);
        double left = Math.max(-4, port(k - 1) - 6);
        double right = Math.min(width + 4, port(k) + 6);
        double top = Math.max(HEADER_HEIGHT - 4, sy(bounds[0]));
        double bottom = Math.min(height + 4, sy(bounds[1]));
        if (right - left < 8 || bottom - top < 8) {
            return;
        }
        if (behind) {
            gc.setGlobalAlpha(0.045 * alpha);
            gc.setFill(color);
            gc.fillRect(left, top, right - left, bottom - top);
            return;
        }
        corners(gc, left, top, right, bottom, 12, color, 0.85 * alpha);
        Column column = tree.column(k);
        String name = column.directory.path().equals("/") ? "root" : column.directory.name();
        // Above the folder's first entry, where no name of this column or the previous one reaches.
        double captionX = Math.max(left + 12, spine(k) - 6);
        double captionY = Math.max(top + 18, HEADER_HEIGHT + 14);
        gc.setFont(CHIP_FONT);
        gc.setTextAlign(TextAlignment.LEFT);
        gc.setTextBaseline(VPos.BOTTOM);
        gc.setGlobalAlpha(alpha);
        gc.setFill(color);
        gc.fillText(name, captionX, captionY);
        gc.setFill(color == FOLDER ? MUTED : color);
        gc.setFont(SMALL_FONT);
        gc.fillText(caption, captionX + 8 + textWidth(name, CHIP_FONT), captionY);
        gc.setTextBaseline(VPos.CENTER);
    }

    /** Crop marks at the four corners of a box: how a space or a row is pointed at. */
    private static void corners(Brush gc, double left, double top, double right, double bottom, double arm,
                                Color color, double alpha) {
        if (alpha <= 0.01) {
            return;
        }
        double l = crisp(left);
        double r = crisp(right);
        double up = crisp(top);
        double down = crisp(bottom);
        double a = Math.min(arm, Math.max(2, (down - up) / 2));
        gc.setGlobalAlpha(alpha);
        gc.setStroke(color);
        gc.setLineWidth(1);
        gc.setLineDashes();
        gc.strokeLine(l, up, l + a, up);
        gc.strokeLine(l, up, l, up + a);
        gc.strokeLine(r, up, r - a, up);
        gc.strokeLine(r, up, r, up + a);
        gc.strokeLine(l, down, l + a, down);
        gc.strokeLine(l, down, l, down - a);
        gc.strokeLine(r, down, r - a, down);
        gc.strokeLine(r, down, r, down - a);
    }

    /**
     * A drop onto a folder that is not open: crop marks around its row and the caption beside it.
     */
    private void drawDropNode(Brush gc, Color color, String caption) {
        double[] point = screenPoint(dropTarget.path());
        if (point == null) {
            return;
        }
        double[] box = rowBox(point[0], point[1], (int) point[2]);
        corners(gc, box[0], box[1], box[2], box[3], 6, color, 0.95);
        gc.setGlobalAlpha(1);
        gc.setFill(color);
        gc.setFont(CHIP_FONT);
        gc.setTextAlign(TextAlignment.LEFT);
        gc.setTextBaseline(VPos.CENTER);
        gc.fillText(dropTarget.name() + "  " + caption, box[2] + 10, point[1]);
    }

    // Transfers

    /**
     * Uploads and downloads in progress, and an entry being carried out of the tree.
     */
    private void drawTransfers(Brush gc) {
        for (String folder : incoming) {
            drawStream(gc, folder, true);
        }
        for (String path : outgoing) {
            drawStream(gc, path, false);
        }
        if (carried != null) {
            double[] point = screenPoint(carried);
            if (point != null) {
                double[] box = rowBox(point[0], point[1], (int) point[2]);
                corners(gc, box[0], box[1], box[2], box[3], 6, CODE, 0.9);
            }
        }
    }

    /**
     * A fibre between an entry and the bottom-left corner, where this computer's card sits, with light running in
     * along it for an upload and out along it for a download.
     */
    private void drawStream(Brush gc, String path, boolean inward) {
        double[] point = screenPoint(path);
        if (point == null) {
            return;
        }
        double cornerX = -10;
        double cornerY = height - 40;
        double endX = point[0] - 3;
        double reach = endX - cornerX;
        Flow.Strand strand = Flow.Strand.cubic(cornerX, cornerY, cornerX + reach * 0.5, cornerY,
                endX - reach * 0.5, point[1], endX, point[1]);
        Color colour = inward ? LOCAL : CODE;
        gc.setGlobalAlpha(1);
        gc.setLineDashes();
        gc.setLineWidth(3.4);
        gc.setStroke(colour.deriveColor(0, 1, 1, 0.08));
        strand.stroke(gc);
        gc.setLineWidth(1);
        gc.setStroke(colour.deriveColor(0, 1, 1, 0.45));
        strand.stroke(gc);
        Flow.light(gc, inward ? strand : strand.reversed(), colour, 3, clock, hash(path, 3));
        double[] box = rowBox(point[0], point[1], (int) point[2]);
        corners(gc, box[0], box[1], box[2], box[3], 6, colour, 0.9);
    }

    // Cables and fibres

    /**
     * What leaves an opened folder's row: while the folder is read, a cable reaching out with light running along
     * it; once read, the cable to its ferrule, or cut by a cross where the folder refused, or ending on the word
     * that says it is empty.
     */
    private void drawTrunk(Brush gc, int k) {
        Column parentColumn = tree.column(k - 1);
        Column column = tree.column(k);
        int parentIndex = indexOf(parentColumn.visible, parentColumn.openedPath);
        if (parentIndex < 0) {
            return;
        }
        double py = sy(tree.nodeY(parentColumn, parentIndex));
        double from = port(k - 1);
        double splice = splice(k);
        Color cableColour = column.tag != null ? ARCHIVE : FOLDER;
        if (column.loading) {
            // While read, the cable reaches all the way to the red block standing where the column will open.
            drawLoading(gc, from, py, spine(k), spine(k), clock - column.loadingStart, clamp(camera.zoom, 0.45, 1.3),
                    column.directory == null ? "" : column.directory.path(), cableColour, column.counted);
            return;
        }
        boolean failed = !column.error.isEmpty();
        if (failed || column.visible.isEmpty()) {
            Color colour = failed ? ALERT : MUTED;
            // The cable reaches the place of the column, under its title, and is cut there when the folder did not open.
            double at = spine(k);
            cable(gc, from, failed ? at - 5 : at, py, colour, 1, failed ? 0.85 : 0.5);
            if (failed) {
                gc.setGlobalAlpha(1);
                Flow.stop(gc, at, py, ALERT);
            }
            gc.setGlobalAlpha(1);
            gc.setFont(labelFont(Math.max(LEAST_FONT, BranchTree.nameSize(camera.zoom)), false));
            gc.setTextAlign(TextAlignment.LEFT);
            gc.setTextBaseline(VPos.CENTER);
            gc.setFill(colour);
            String message = !failed ? column.entries.isEmpty() ? t("empty folder") : t("all hidden")
                    : column.tag == null && column.missed.isEmpty() ? t("permission denied") : column.error;
            gc.fillText(message, at + 12, py);
            return;
        }
        double sheath = cable(gc, from, splice, py, cableColour, column.visible.size(), 0.8);
        // The ferrule, where the cable opens into one fibre per entry.
        double half = sheath / 2 + 2.5;
        gc.setGlobalAlpha(0.75);
        gc.setStroke(cableColour);
        gc.setLineWidth(1);
        gc.strokeLine(crisp(splice), py - half, crisp(splice), py + half);
    }

    /**
     * A cable: a faint sheath as thick as the strands it holds, around a hair-thin core.
     *
     * @return the sheath's width
     */
    private double cable(Brush gc, double x1, double x2, double y, Color colour, int strands,
                         double alpha) {
        double sheath = (2 + Math.min(6, Math.log(1 + strands) / Math.log(2))) * clamp(camera.zoom, 0.6, 1.2);
        if (x2 - x1 < 1) {
            return sheath;
        }
        gc.setLineDashes();
        gc.setLineCap(StrokeLineCap.BUTT);
        gc.setStroke(colour);
        gc.setGlobalAlpha(0.1);
        gc.setLineWidth(sheath);
        gc.strokeLine(x1, y, x2, y);
        gc.setGlobalAlpha(alpha);
        gc.setLineWidth(1);
        gc.strokeLine(x1, crisp(y), x2, crisp(y));
        gc.setLineCap(StrokeLineCap.SQUARE);
        return sheath;
    }

    /**
     * A folder being read, the way Kubo shows every reading: the cable reaches out to where the folder will open
     * with light running along it, and where its column will stand a red block says what is read, with a braille
     * spinner and the time it has taken. A folder read quicker than the eye shows only the cable.
     */
    private void drawLoading(Brush gc, double px, double py, double spliceX, double nextX, double t,
                             double scale, String path, Color colour, int counted) {
        double reach = clamp(t / 0.35, 0, 1);
        double reached = 1 - Math.pow(1 - reach, 3);
        double endX = px + (spliceX - px) * reached;
        cable(gc, px, endX, py, colour, 1, 0.5);
        if (endX - px > 4) {
            gc.setGlobalAlpha(1);
            Flow.light(gc, Flow.Strand.line(px, py, endX, py), colour, 2, t, 0);
        }
        if (t < 0.14 || reach < 1) {
            return;
        }

        double size = clamp(11.5 * scale, 9, 13);
        Font plain = Font.font("Consolas", size);
        Font bold = Font.font("Consolas", FontWeight.BOLD, size);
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
        gc.fillText(path, wordX + textWidth(t("reading"), bold) + size * 0.6, first);
        gc.setFill(WAITING);
        gc.fillText(Spinner.glyph(t), x, second);
        gc.setFill(MUTED);
        // An archive says how many of its entries are read already.
        String doing = counted > 0 ? t("{0} entries read", Format.count(counted)) : t("waiting for the answer");
        gc.fillText(doing, wordX, second);
        gc.setFill(FOLDER_TEXT);
        gc.fillText(String.format(com.kubo.i18n.Words.french() ? Locale.FRANCE : Locale.ROOT, "%.1f s", t),
                wordX + textWidth(doing, plain) + size * 1.1, second);
    }

    /**
     * The open path: each opened folder's row plugged into its cable, from its mark to the end of its lane, and a
     * signal running from the server root down to where the user is, then resting a moment. It runs under the
     * names, so it is seen between them, along the cables and the fibres.
     */
    private void drawPath(Brush gc) {
        List<double[]> points = new ArrayList<>();
        gc.setLineDashes();
        for (int k = 0; k < tree.size() - 1; k++) {
            Column column = tree.column(k);
            int index = indexOf(column.visible, column.openedPath);
            if (index < 0 || k > 0 && tree.progress(column, index) < 1) {
                break;
            }
            double y = sy(tree.nodeY(column, index));
            double end = port(k);
            gc.setGlobalAlpha(0.6);
            gc.setStroke(FOLDER);
            gc.setLineWidth(1);
            gc.strokeLine(spine(k) + nameLeft(), crisp(y), end, crisp(y));
            if (points.isEmpty()) {
                points.add(new double[]{spine(k), y});
            }
            add(points, end, y);
            Column next = tree.column(k + 1);
            if (next.loading || !next.error.isEmpty() || next.visible.isEmpty()) {
                break;
            }
            double splice = splice(k + 1);
            add(points, splice, y);
            int nextIndex = indexOf(next.visible, next.openedPath);
            if (nextIndex < 0) {
                nextIndex = indexOf(next.visible, selectedPath);
            }
            if (nextIndex < 0 || tree.progress(next, nextIndex) < 1) {
                break;
            }
            double ny = sy(tree.nodeY(next, nextIndex));
            double target = spine(k + 1);
            for (int step = 1; step <= 18; step++) {
                double[] point = curve(splice, y, target, ny, step / 18.0);
                add(points, point[0], point[1]);
            }
        }
        if (points.size() < 2) {
            return;
        }
        double[] xs = new double[points.size()];
        double[] ys = new double[points.size()];
        for (int i = 0; i < points.size(); i++) {
            xs[i] = points.get(i)[0];
            ys[i] = points.get(i)[1];
        }
        Flow.Strand path = Flow.Strand.of(xs, ys);
        double length = path.length();
        if (length < 20) {
            return;
        }
        double tail = clamp(length * 0.12, 26, 80);
        double period = (length + tail) / SIGNAL_SPEED + SIGNAL_REST;
        double head = (clock % period) * SIGNAL_SPEED;
        if (head < length + tail) {
            gc.setGlobalAlpha(1);
            Flow.pulse(gc, path, head, tail, FOLDER);
        }
    }

    private static void add(List<double[]> points, double x, double y) {
        double[] last = points.get(points.size() - 1);
        if (Math.hypot(x - last[0], y - last[1]) > 0.5) {
            points.add(new double[]{x, y});
        }
    }

    /**
     * The fibres from an open folder's ferrule to each of its entries, handed one by one to a sink: a pen that draws
     * them, or a fingerprint that only notes what would be drawn.
     */
    private void columnFibres(int k, FibreSink sink) {
        Column parentColumn = tree.column(k - 1);
        Column column = tree.column(k);
        int parentIndex = indexOf(parentColumn.visible, parentColumn.openedPath);
        if (parentIndex < 0 || column.loading || !column.error.isEmpty() || column.visible.isEmpty()) {
            return;
        }
        double py = sy(tree.nodeY(parentColumn, parentIndex));
        double from = splice(k);
        double to = spine(k);
        double name = to + nameLeft() - 5;
        if (to - from < 2) {
            return;
        }
        int count = column.visible.size();
        int first = firstVisible(column);
        int last = lastVisible(column);
        int onScreen = Math.max(0, last - first + 1);
        // Off-screen entries still get a sample of fibres, so the fan keeps its shape.
        int step = Math.max(1, (count - onScreen) / OFFSCREEN_FIBRES);
        boolean gradients = count <= GRADIENT_LIMIT;
        double baseAlpha = clamp(10.0 / count + 0.12, 0.1, 0.5);
        double lineWidth = clamp(camera.zoom, 0.7, 1.2);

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
            boolean denied = child.isDirectory() && !child.readable();
            boolean lit = child.path().equals(column.openedPath) || child.path().equals(selectedPath)
                    || hovered != null && hovered.entry().path().equals(child.path());
            // From the plain strand's grey to the colour of what it reaches, in the colour alone when lit, in red
            // to a folder that cannot be opened.
            Color end = denied ? ALERT : color(child);
            Color start = gradients && !denied && !lit ? STRAND : null;
            double alpha = lit ? 0.9 : denied ? Math.max(0.5, baseAlpha) : baseAlpha * (visible ? 1 : 0.6);
            double thick = lit ? lineWidth * 1.3 : lineWidth;
            sink.fibre(from, py, to, y, Math.min(1, progress / FIBRE_SHARE), start, end, alpha, thick);
            if (visible && !tree.opens(child) && progress >= FIBRE_SHARE) {
                // Nothing stands between a file's name and its fibre: the line goes on to it.
                sink.fibre(to, y, name, y, 1, null, end, alpha, thick);
            }
        }
    }

    private void eachFibre(FibreSink sink) {
        for (int k = 1; k < tree.size(); k++) {
            columnFibres(k, sink);
        }
    }

    /**
     * The fibres: the costly part of a frame, every one a stroked curve that the renderer rasterizes on the CPU.
     *
     * <p>Once nothing about them has changed for a few frames, they are drawn a last time into a picture, and from
     * then on that picture is laid down instead — one operation. Whether anything changed is decided by running the
     * very code that draws them against a fingerprint instead of a pen: the same positions, colours, opacities and
     * widths. So the picture is reused exactly when drawing again would give the same result, and never otherwise.
     * While the view moves, a column unfolds or the hover changes, the fibres are drawn directly, as they always
     * were.
     */
    private void paintFibres(Brush gc, double width, double height) {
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
     * Draws the fibres into a picture at the screen's own pixel density, so laying it down is not a blur.
     */
    private WritableImage drawCache(double width, double height, double scale) {
        int pixelsWide = (int) Math.ceil(width * scale);
        int pixelsHigh = (int) Math.ceil(height * scale);
        if (pixelsWide < 1 || pixelsHigh < 1 || (long) pixelsWide * pixelsHigh > MAX_CACHE_PIXELS) {
            return null;
        }
        cacheCanvas.setWidth(pixelsWide);
        cacheCanvas.setHeight(pixelsHigh);
        Brush cg = Brush.of(cacheCanvas);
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

    private static double renderScale(Brush gc) {
        Scene scene = gc.getCanvas().getScene();
        Window window = scene == null ? null : scene.getWindow();
        return window == null ? 1 : Math.max(1, window.getRenderScaleX());
    }

    private static FibreSink pen(Brush gc) {
        return (x1, y1, x2, y2, progress, from, to, alpha, width) -> strokeFibre(gc, x1, y1, x2, y2, progress,
                from == null ? to : new LinearGradient(x1, 0, x2, 0, false, CycleMethod.NO_CYCLE,
                        new Stop(0, from), new Stop(1, to)), alpha, width);
    }

    @FunctionalInterface
    private interface FibreSink {
        void fibre(double x1, double y1, double x2, double y2, double progress, Color from, Color to, double alpha,
                   double width);
    }

    /**
     * A sink that draws nothing: it folds every value a fibre would be drawn with into one number.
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
        public void fibre(double x1, double y1, double x2, double y2, double progress, Color from, Color to,
                          double alpha, double width) {
            mix(x1, POSITION);
            mix(y1, POSITION);
            mix(x2, POSITION);
            mix(y2, POSITION);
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

    /** A fibre, drawn only part of the way while it is still growing out of its ferrule. */
    private static void strokeFibre(Brush gc, double x1, double y1, double x2, double y2, double progress,
                                    Paint paint, double alpha, double width) {
        gc.setStroke(paint);
        gc.setGlobalAlpha(alpha);
        gc.setLineWidth(width);
        gc.setLineDashes();
        gc.beginPath();
        gc.moveTo(x1, y1);
        double dx = x2 - x1;
        if (progress >= 1) {
            gc.bezierCurveTo(x1 + dx * 0.5, y1, x2 - dx * 0.5, y2, x2, y2);
        } else {
            int segments = 24;
            int last = (int) Math.ceil(segments * progress);
            for (int s = 1; s <= last; s++) {
                double[] point = curve(x1, y1, x2, y2, Math.min(progress, (double) s / segments));
                gc.lineTo(point[0], point[1]);
            }
        }
        gc.stroke();
    }

    /** A point on a fibre: it leaves its ferrule and reaches its entry both lying flat, like a strand pulled taut. */
    private static double[] curve(double x1, double y1, double x2, double y2, double t) {
        double dx = x2 - x1;
        double c1x = x1 + dx * 0.5;
        double c2x = x2 - dx * 0.5;
        double u = 1 - t;
        double x = u * u * u * x1 + 3 * u * u * t * c1x + 3 * u * t * t * c2x + t * t * t * x2;
        double y = u * u * u * y1 + 3 * u * u * t * y1 + 3 * u * t * t * y2 + t * t * t * y2;
        return new double[]{x, y};
    }

    // The rows

    private void drawRows(Brush gc, int k) {
        Column column = tree.column(k);
        double zoom = camera.zoom;
        double x = spine(k);
        if (port(k) < -20 || x > width + 40) {
            return;
        }
        double row = ROW * zoom;
        double scale = signScale();
        double fontSize = BranchTree.nameSize(zoom);
        // From afar only some names are written, large enough to be read; the others are the end of their line.
        double tall = nameTall(gc);
        boolean thin = row < tall;
        fontSize = Math.max(fontSize, LEAST_FONT);
        double letter = textWidth("nnnnnnnnnn", labelFont(fontSize, false)) / 10;
        double letters = (port(k) - 4 - x - nameLeft()) / letter;
        boolean[] written = RowNames.written(column.visible.size(), (int) Math.ceil(tall / row), i -> {
            String path = column.visible.get(i).path();
            return path.equals(column.openedPath) || path.equals(selectedPath);
        }, i -> tree.opens(column.visible.get(i)), i -> {
            // A long one may be cut, never a short one.
            int length = column.visible.get(i).name().length();
            return length <= letters || letters > 11 && length * 0.6 < letters;
        });
        RowFonts fonts = new RowFonts(fontSize, labelFont(fontSize, false), labelFont(fontSize, true),
                labelFont(Math.max(LABEL_MIN_FONT, fontSize * 0.9), false));
        double nameX = x + nameLeft();
        double laneEnd = port(k) - (thin ? 4 : 10);
        double beyond = k + 1 < tree.size() ? spine(k + 1) - 8 : width;
        Column next = k + 1 < tree.size() ? tree.column(k + 1) : null;
        gc.setTextBaseline(VPos.CENTER);

        int first = firstVisible(column);
        int last = lastVisible(column);
        // Names are typed in order, and like a terminal's, only the line being written has the cursor.
        int front = -1;
        for (int i = last; k > 0 && i >= first; i--) {
            double progress = tree.progress(column, i);
            if (progress >= 1) {
                break;
            }
            if (progress > 0.6) {
                front = i;
                break;
            }
        }
        double heaviest = column.sortKey == SortKey.SIZE ? heaviest(column) : 0;
        for (int i = first; i <= last; i++) {
            double progress = k == 0 ? 1 : tree.progress(column, i);
            if (progress <= 0) {
                continue;
            }
            RemoteEntry entry = column.visible.get(i);
            double y = sy(tree.nodeY(column, i));
            boolean opened = entry.path().equals(column.openedPath);
            boolean selected = entry.path().equals(selectedPath) || together.contains(entry.path());
            boolean hover = hovered != null && hovered.column() == k && hovered.entry().path().equals(entry.path());
            // The fibre arrives, the folder appears at its end, then the name is typed.
            double landed = k == 0 ? 1 : clamp((progress - FIBRE_SHARE + 0.05) / 0.2, 0, 1);

            if (hover && !thin) {
                gc.setGlobalAlpha(1);
                gc.setFill(HOVER_BAND);
                gc.fillRect(x - 4, y - row * 0.46, laneEnd + 6 - (x - 4), row * 0.92);
            }
            if (tree.opens(entry)) {
                Color colour = entry.isDirectory() && !entry.readable() ? ALERT : color(entry);
                FolderSign.draw(gc, x, y, scale, colour, BACKGROUND, opened ? FolderSign.State.OPEN
                        : entry.isDirectory() ? FolderSign.State.CLOSED : FolderSign.State.PACKED, landed);
            }
            if (progress > 0.6 && written[i]) {
                boolean busy = entry.path().equals(measuringPath) || opened && next != null && next.refreshing
                        || column.weighing && entry.isDirectory() && entry.readable();
                drawLabel(gc, k, entry, nameX, thin && (opened || selected) ? beyond : laneEnd, y, tall, fonts, progress, i == front, opened, selected, hover,
                        busy, heaviest);
            }
            Double born = column.born.get(entry.path());
            if (born != null && clock - born < 1.4) {
                // Just created, copied or moved here.
                double[] box = rowBox(x, y, k);
                corners(gc, box[0], box[1], box[2], box[3], 5, CODE, 1 - (clock - born) / 1.4);
            }
            if (menuTarget != null && !menuTarget.onSpace() && entry.path().equals(menuTarget.entry().path())) {
                double[] box = rowBox(x, y, k);
                corners(gc, box[0], box[1], box[2], box[3], 6, FOLDER, 0.95);
            }
        }
        drawGhosts(gc, column, x, nameX, fonts.plain(), !thin);
    }

    /** The least room from one name to the next: those made of dots have a single small size, the others are written down to this one. */
    private static double nameTall(Brush gc) {
        return gc.style().letters() == Letters.DOTS ? 10.6 : LEAST_FONT * 1.16;
    }

    /** The entry whose name is written at a point of the screen, where the names are taller than their rows. */
    BranchTree.Hit nameAt(double x, double y) {
        for (Name name : names) {
            if (x >= name.left() && x <= name.right() && Math.abs(y - name.y()) <= name.half()) {
                return name.hit();
            }
        }
        return null;
    }

    private record Name(BranchTree.Hit hit, double left, double right, double y, double half) {
    }

    /** The fonts of a column's rows at the zoom of the moment. */
    private record RowFonts(double size, Font plain, Font bold, Font small) {
    }

    /** What the heaviest entry of a column holds, which every gauge is measured against. */
    private static double heaviest(Column column) {
        double most = 0;
        for (RemoteEntry entry : column.visible) {
            most = Math.max(most, bytes(column, entry));
        }
        return most;
    }

    /** What an entry holds in bytes, or -1 for a folder that was not weighed. */
    private static double bytes(Column column, RemoteEntry entry) {
        return switch (entry.type()) {
            case DIRECTORY -> column.weights.getOrDefault(entry.path(), -1L);
            case FILE -> entry.sizeBytes();
            default -> -1;
        };
    }

    /**
     * An entry's row: its name, typed in as it appears, its ending in the colour of what it is, where a link leads,
     * what it is for on this server, and on the right what the column is sorted by. Picked, the name is in inverse
     * video; opened, it is in bold over the line of the open path. What a row has no room for is left out rather than
     * cut, the name last of all.
     */
    private void drawLabel(Brush gc, int k, RemoteEntry entry, double nameX, double laneEnd, double y, double least,
                           RowFonts fonts, double progress, boolean cursor, boolean opened, boolean selected,
                           boolean hover, boolean busy, double heaviest) {
        double fontSize = fonts.size();
        double row = ROW * camera.zoom;
        boolean thin = row < least;
        Column column = tree.column(k);
        boolean denied = entry.isDirectory() && !entry.readable();
        String value = busy ? Spinner.glyph(clock) : thin ? "" : RowWords.value(column, entry, now);
        Font font = opened || selected ? fonts.bold() : fonts.plain();
        String whole = entry.name().replace('\n', ' ');
        double valueWidth = textWidth(value, fonts.small());
        double room = laneEnd - nameX - (value.isEmpty() ? 0 : valueWidth + 12);
        double gauge = heaviest > 0 && bytes(column, entry) >= 0 && camera.zoom > 0.6 ? BranchTree.GAUGE * camera.zoom : 0;
        double nameWide = textWidth(whole, font);
        if (gauge > 0) {
            room -= gauge + 8;
        }
        if (nameWide > room && gauge > 0) {
            room += gauge + 8;
            gauge = 0;
        }
        if (nameWide > room && !value.isEmpty()) {
            value = "";
            room = laneEnd - nameX;
        }
        String name = fit(whole, room, font);
        int typed = progress >= 1 ? name.length()
                : (int) Math.ceil(name.length() * clamp((progress - 0.6) / 0.4, 0, 1));
        double fullWidth = textWidth(name, font);
        double letter = name.isEmpty() ? fontSize * 0.55 : fullWidth / name.length();
        double nameWidth = typed >= name.length() ? fullWidth : typed * letter;
        double wordsEnd = nameX + nameWidth;
        if (thin) {
            names.add(new Name(new BranchTree.Hit(entry, k), nameX - 4, wordsEnd + 4, y, least / 2));
        }

        if (opened || selected) {
            // The open path's line runs under the row: it stops at the words.
            gc.setGlobalAlpha(1);
            gc.setFill(selected ? SELECTION : BACKGROUND);
            double tall = Math.max(fontSize * 1.45, Math.min(row, fontSize * 1.56));
            gc.fillRect(nameX - 4, y - tall / 2, nameWidth + 8, tall);
        }
        double faint = entry.isHidden() && !selected && !opened && !hover ? 0.7 : 1;
        Color colour = selected ? SELECTED_TEXT : denied ? DENIED_TEXT : opened || hover ? TEXT
                : tree.opens(entry) ? FOLDER_TEXT : FILE_TEXT;
        int ending = name.equals(whole) ? Math.min(RowWords.ending(entry), typed) : typed;
        String stem = name.substring(0, ending);
        gc.setGlobalAlpha(faint);
        gc.setFont(font);
        gc.setTextAlign(TextAlignment.LEFT);
        gc.setFill(colour);
        gc.fillText(stem, nameX, y);
        if (ending < typed) {
            gc.setFill(selected ? SELECTED_TEXT : color(entry));
            gc.fillText(name.substring(ending, typed), nameX + textWidth(stem, font), y);
        }
        if (cursor && typed < name.length()) {
            // A terminal's cursor, while the name comes in.
            gc.setGlobalAlpha(0.85);
            gc.setFill(TEXT);
            gc.fillRect(nameX + nameWidth + 1, y - fontSize * 0.5, letter * 0.85, fontSize);
        }
        double after = clamp((progress - 0.85) / 0.15, 0, 1);
        if (after <= 0 || thin && value.isEmpty()) {
            return;
        }
        double free = nameX + room;
        if (!entry.linkTarget().isEmpty()) {
            wordsEnd = aside(gc, "→ " + entry.linkTarget(), wordsEnd + 8, free, y, fonts.small(), LINK, after * 0.85,
                    opened);
        }
        PlaceWords.Use use = opened ? tree.use(entry).opened() : tree.use(entry);
        if (!use.words().isEmpty()) {
            tags(gc, use, wordsEnd + 12, free, y, Math.min(row - 4, least + 2), fonts.small(), after, opened);
        }
        if (!value.isEmpty()) {
            if (opened) {
                gc.setGlobalAlpha(1);
                gc.setFill(BACKGROUND);
                gc.fillRect(laneEnd - valueWidth - 4, y - fontSize * 0.7, valueWidth + 8, fontSize * 1.4);
            }
            gc.setGlobalAlpha(after);
            gc.setFont(fonts.small());
            gc.setFill(busy ? WAITING : denied ? ALERT : opened ? FOLDER : MUTED);
            gc.setTextAlign(TextAlignment.RIGHT);
            gc.fillText(value, laneEnd, y);
            gc.setTextAlign(TextAlignment.LEFT);
        }
        if (gauge > 0) {
            // Every gauge of the column starts at the same place: the heavy ones are seen without reading a figure.
            double left = laneEnd - 58 * camera.zoom - gauge;
            double line = crisp(y);
            gc.setLineWidth(1);
            gc.setGlobalAlpha(after);
            gc.setStroke(RULE);
            gc.strokeLine(left, line, left + gauge, line);
            gc.setLineWidth(2);
            gc.setStroke(color(entry));
            gc.strokeLine(left, line, left + Math.max(1, gauge * bytes(column, entry) / heaviest), line);
            gc.setLineWidth(1);
        }
    }

    /**
     * Words beside a name, written only where they fit whole.
     *
     * @return where the row's words end
     */
    private double aside(Brush gc, String text, double left, double end, double y, Font font, Color colour,
                         double alpha, boolean over) {
        double wide = textWidth(text, font);
        if (left + wide > end) {
            return left - 8;
        }
        if (over) {
            gc.setGlobalAlpha(1);
            gc.setFill(BACKGROUND);
            gc.fillRect(left - 4, y - 7, wide + 8, 14);
        }
        gc.setGlobalAlpha(alpha);
        gc.setFont(font);
        gc.setFill(colour);
        gc.fillText(text, left, y);
        return left + wide;
    }

    /**
     * What a row is for: each thing on a ground of its own colour, as many as fit whole.
     *
     * @return where they end
     */
    private double tags(Brush gc, PlaceWords.Use use, double left, double end, double y, double tall, Font font,
                        double alpha, boolean over) {
        if (!use.tagged()) {
            return aside(gc, use.words(), left, end, y, font, use.colour(), alpha, over);
        }
        double at = left;
        for (String word : use.parts()) {
            double wide = Math.ceil(textWidth(word, font)) + 8;
            if (at + wide > end) {
                break;
            }
            double x = Math.round(at);
            // Letters made of dots stand lower than their middle.
            double top = Math.round(y - tall / 2) + (gc.style().letters() == Letters.DOTS ? 2 : 0);
            if (over) {
                gc.setGlobalAlpha(1);
                gc.setFill(BACKGROUND);
                gc.fillRect(x - 4, top, wide + 8, Math.round(tall));
            }
            gc.setGlobalAlpha(alpha * 0.24);
            gc.setFill(use.colour());
            gc.fillRect(x, top, wide, Math.round(tall));
            gc.setGlobalAlpha(alpha);
            gc.setFont(font);
            gc.fillText(word, x + 4, y);
            at = x + wide + 5;
        }
        return at;
    }

    /**
     * Deleted or moved away: the name is struck through in red and fades.
     */
    private void drawGhosts(Brush gc, Column column, double x, double nameX, Font font, boolean labels) {
        column.ghosts.removeIf(ghost -> clock - ghost.start() > 1.0);
        for (Ghost ghost : column.ghosts) {
            double t = (clock - ghost.start()) / 1.0;
            double y = sy(ghost.worldY());
            RemoteEntry entry = ghost.entry();
            if (tree.opens(entry)) {
                FolderSign.draw(gc, x, y, signScale(), ALERT, BACKGROUND, FolderSign.State.CLOSED, 1 - t);
            }
            if (!labels) {
                continue;
            }
            String name = entry.name().replace('\n', ' ');
            gc.setGlobalAlpha(1 - t);
            gc.setFont(font);
            gc.setFill(ALERT);
            gc.setTextAlign(TextAlignment.LEFT);
            gc.setTextBaseline(VPos.CENTER);
            gc.fillText(name, nameX, y);
            gc.setStroke(ALERT);
            gc.setLineWidth(1);
            double struck = clamp(t / 0.35, 0, 1) * (textWidth(name, font) + 4);
            gc.strokeLine(nameX - 2, crisp(y), nameX - 2 + struck, crisp(y));
        }
    }

    /**
     * A name cut to the room it has in a font, in its middle: files side by side often start alike, and it is the
     * date or the extension at their end that tells them apart.
     */
    private static String fit(String name, double room, Font font) {
        double whole = textWidth(name, font);
        if (whole <= room || name.length() <= 3) {
            return name;
        }
        int most = Math.clamp((int) Math.floor(room / (whole / name.length())), 3, name.length() - 1);
        // Made of dots, the three of an ellipsis run into a line.
        String gap = Worn.letters(font).getFamily().equals("VT323") ? ".." : "…";
        String cut = cutMiddle(name, most).replace("…", gap);
        while (most > 3 && textWidth(cut, font) > room) {
            cut = cutMiddle(name, --most).replace("…", gap);
        }
        return cut;
    }

    /** A name in so many characters, the ellipsis included. */
    static String cutMiddle(String name, int most) {
        if (name.length() <= most) {
            return name;
        }
        int end = (most - 1) / 2;
        return name.substring(0, most - 1 - end) + "…" + name.substring(name.length() - end);
    }

    // Titles

    /**
     * Sticky column titles over a plain band: the folder's name and what it is for, how many entries it has, and its
     * own order, the one in force in inverse video.
     */
    private void drawHeaders(Brush gc) {
        chips.clear();
        gc.setGlobalAlpha(1);
        gc.setFill(BACKGROUND);
        gc.fillRect(0, 0, width, HEADER_HEIGHT);
        gc.setStroke(RULE);
        gc.setLineWidth(1);
        gc.strokeLine(0, HEADER_HEIGHT - 0.5, width, HEADER_HEIGHT - 0.5);

        gc.setTextBaseline(VPos.BASELINE);
        for (int k = 0; k < tree.size(); k++) {
            Column column = tree.column(k);
            double x = spine(k);
            boolean lastOne = k == tree.size() - 1;
            double columnWidth = lastOne ? Math.max(360, width - x) : spine(k + 1) - x;
            // Too close together to title every column: keep the last one.
            if (x > width || x + Math.max(columnWidth, 120) < 0 || columnWidth < 70 && !lastOne) {
                continue;
            }
            double titleX = x;
            String title = k == 0 ? serverName.isEmpty() ? t("server") : serverName
                    : column.directory.path().equals("/") ? "/" : column.directory.name();
            // Up to the next column's own title.
            double titleRoom = Math.min(columnWidth - 24, 460);
            title = fit(title, titleRoom, HEADER_FONT);
            boolean failed = !column.error.isEmpty();

            gc.setTextAlign(TextAlignment.LEFT);
            gc.setFont(HEADER_FONT);
            gc.setFill(failed ? ALERT : TEXT);
            gc.fillText(title, titleX, 30);
            if (columnWidth < 150) {
                continue;
            }
            double titleEnd = titleX + textWidth(title, HEADER_FONT) + 12;
            // Said already beside the folder's name when the column holding it is in sight.
            PlaceWords.Use what = k <= 1 || spine(k - 1) >= 0 ? PlaceWords.Use.NONE : tree.use(column.directory).opened();
            String use = column.tag != null ? column.tag : what.words();
            if (!use.isEmpty() && titleEnd + textWidth(use, SMALL_FONT) < titleX + titleRoom) {
                gc.setTextBaseline(VPos.CENTER);
                tags(gc, column.tag != null ? new PlaceWords.Use(use, ARCHIVE) : what, titleEnd, titleX + titleRoom, 26, 14,
                        SMALL_FONT, 1, false);
                gc.setTextBaseline(VPos.BASELINE);
                gc.setGlobalAlpha(1);
            }

            gc.setFont(SMALL_FONT);
            String detail = headerDetail(k, column);
            if (column.loading || column.refreshing || column.weighing) {
                gc.setFill(WAITING);
                gc.fillText(Spinner.glyph(clock), titleX, 47);
                gc.setFill(MUTED);
                gc.fillText(column.weighing ? t("weighing its folders") + "  " + seconds(clock - column.weighStart)
                        : detail, titleX + 14, 47);
            } else if (!column.narrow.isEmpty()) {
                // What is being typed to narrow the folder, as a terminal shows a search.
                double typed = textWidth(column.narrow, CHIP_FONT);
                gc.setFill(SELECTION);
                gc.fillRect(titleX, 36, typed + 14, 15);
                gc.setFill(SELECTED_TEXT);
                gc.setFont(CHIP_FONT);
                gc.fillText(column.narrow + "_", titleX + 4, 47);
                gc.setFont(SMALL_FONT);
                gc.setFill(column.visible.isEmpty() ? ALERT : MUTED);
                String count = t("{0} of {1}", Format.count(column.visible.size()), Format.count(column.entries.size()));
                gc.fillText(count, titleX + typed + 24, 47);
                String whole = t("show all");
                double at = titleX + typed + 24 + textWidth(count, SMALL_FONT) + 14;
                SortChip all = new SortChip(k, null, at - 5, 36, textWidth(whole, SMALL_FONT) + 10, 16);
                gc.setFill(all.contains(mouseX, mouseY) ? SELECTION : LOCAL);
                gc.fillText(whole, at, 47);
                chips.add(all);
            } else {
                boolean old = !failed && !column.missed.isEmpty();
                String again = t("not read again");
                double room = titleX + textWidth(detail, SMALL_FONT) + 12;
                boolean both = old && room + textWidth(again, SMALL_FONT) < x + columnWidth - 8;
                gc.setFill(failed || old && !both ? ALERT : MUTED);
                gc.fillText(old && !both ? again : detail, titleX, 47);
                if (both) {
                    gc.setFill(ALERT);
                    gc.fillText(again, room, 47);
                }
            }

            if (k == 0 || column.loading || failed || column.entries.isEmpty() || columnWidth < 230) {
                continue;
            }
            double chipX = titleX;
            gc.setFont(CHIP_FONT);
            for (SortKey key : SortKey.values()) {
                boolean active = column.sortKey == key;
                String text = active ? RowWords.order(key, column.ascending) : t(key.label);
                double chipWidth = textWidth(text, CHIP_FONT);
                double pad = active ? 4 : 0;
                if (active) {
                    // The order in force, in inverse video, as a terminal shows what is picked.
                    gc.setFill(SELECTION);
                    gc.fillRect(chipX, 59, chipWidth + 8, 15);
                    gc.setFill(SELECTED_TEXT);
                } else {
                    gc.setFill(MUTED);
                }
                gc.fillText(text, chipX + pad, 70);
                chips.add(new SortChip(k, key, chipX - 4, 57, chipWidth + pad * 2 + 8, 19));
                chipX += chipWidth + pad * 2 + 14;
            }
        }
        gc.setTextBaseline(VPos.CENTER);
    }

    private static String seconds(double t) {
        return String.format(com.kubo.i18n.Words.french() ? Locale.FRANCE : Locale.ROOT, "%.1f s", t);
    }

    private static String headerDetail(int k, Column column) {
        if (k == 0) {
            return "/";
        }
        if (column.loading) {
            return column.counted > 0 ? t("reading… {0}", Format.count(column.counted)) : t("reading…");
        }
        if (column.refreshing) {
            return t("reading again…");
        }
        if (!column.error.isEmpty()) {
            // An archive says what stopped it: a program missing, a damaged file.
            return column.tag != null ? column.error.lines().findFirst().orElse("")
                    : column.missed.isEmpty() ? t("permission denied") : t("not read");
        }
        int filtered = column.entries.size() - column.visible.size();
        return (column.entries.size() == 1 ? t("1 item") : t("{0} items", column.entries.size()))
                + (filtered > 0 ? "  ·  " + t("{0} filtered", filtered) : "")
                + (column.truncated ? "  ·  " + t("first {0}", column.entries.size()) : "");
    }

    /**
     * When zoomed too far out for names, the entry under the cursor still says its name and what it weighs.
     */
    private void drawHoverName(Brush gc) {
        if (hovered == null || ROW * camera.zoom >= nameTall(gc) || mouseX < 0) {
            return;
        }
        String name = hovered.entry().name().replace('\n', ' ');
        String weight = RowWords.value(tree.column(hovered.column()), hovered.entry(), now);
        String text = weight.isEmpty() ? name : name + "   " + weight;
        double wide = textWidth(text, TOOLTIP_FONT);
        double left = mouseX + 14;
        double top = mouseY - 24;
        gc.setGlobalAlpha(1);
        gc.setFill(TIP_GROUND);
        gc.fillRect(left, top, wide + 16, 20);
        gc.setStroke(TIP_LINE);
        gc.setLineWidth(1);
        gc.strokeRect(crisp(left), crisp(top), Math.round(wide + 15), 19);
        gc.setFont(TOOLTIP_FONT);
        gc.setFill(TEXT);
        gc.setTextAlign(TextAlignment.LEFT);
        gc.setTextBaseline(VPos.CENTER);
        gc.fillText(text, left + 8, top + 10);
    }

    private Font labelFont(double size, boolean bold) {
        int half = (int) Math.round(size * 2);
        return labelFonts.computeIfAbsent(half * 2 + (bold ? 1 : 0),
                key -> Font.font("Consolas", bold ? FontWeight.BOLD : FontWeight.NORMAL, half / 2.0));
    }
}
