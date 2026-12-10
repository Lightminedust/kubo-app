package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;

import com.kubo.files.FileFacts;
import com.kubo.files.Reach;
import com.kubo.files.Reach.Pass;
import com.kubo.model.files.RemoteEntry;
import com.kubo.ui.Flow;
import com.kubo.ui.KuboCard;
import javafx.geometry.VPos;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.TextAlignment;

import java.util.ArrayList;
import java.util.List;

/**
 * Who reaches an entry, drawn as where it lives: the folders of its path as frames one inside the other, "/" outside,
 * the entry innermost. Each account stands where the kernel leaves it: outside the first folder that does not let it
 * through, against that folder's edge, or inside the entry with what it may do there, and the part of the mode that
 * gives it: owner, group, others. A folder that could not be read is dashed and amber; so is a right that an ACL or
 * that folder leaves unknown.
 */
final class AccessNest extends Flow {

    /** An account and how it is drawn. */
    record Walker(Reach.Lane lane, Color colour) {
    }

    private static final double ROW = 20;
    private static final double HEAD = 18;
    private static final double PAD = 4;
    private static final double INSET = 5;
    private static final double MIN_BAND = 12;
    private static final double BOXES = 58;
    private static final Color FRAME = Color.web("#33334a");
    private static final Color ENTRY = Color.web("#9a8cff");
    private static final Color DIM = Color.web("#3a3a4e");

    private final List<FileFacts.Step> steps;
    private final List<List<Walker>> stoppedAt = new ArrayList<>();
    private final List<Walker> inside = new ArrayList<>();
    private final double[] bands;

    AccessNest(List<FileFacts.Step> steps, List<Walker> walkers) {
        super(height(steps, walkers), false);
        this.steps = List.copyOf(steps);
        int gates = Math.max(0, steps.size() - 1);
        for (int i = 0; i < gates; i++) {
            stoppedAt.add(new ArrayList<>());
        }
        for (Walker walker : walkers) {
            int stopped = walker.lane().stopped();
            if (stopped >= 0 && stopped < gates) {
                stoppedAt.get(stopped).add(walker);
            } else {
                inside.add(walker);
            }
        }
        bands = new double[gates];
        for (int i = 0; i < gates; i++) {
            double widest = 0;
            for (Walker walker : stoppedAt.get(i)) {
                widest = Math.max(widest, width(walker.lane().who().label(), SMALL));
            }
            bands[i] = widest > 0 ? widest + 26 : i == 0 ? 0 : MIN_BAND;
        }
    }

    /** Room for one label row per frame, then as many rows as the longest column of accounts. */
    private static double height(List<FileFacts.Step> steps, List<Walker> walkers) {
        int gates = Math.max(0, steps.size() - 1);
        int[] counts = new int[gates + 1];
        for (Walker walker : walkers) {
            int stopped = walker.lane().stopped();
            counts[stopped >= 0 && stopped < gates ? stopped : gates]++;
        }
        int rows = 1;
        for (int count : counts) {
            rows = Math.max(rows, count);
        }
        return PAD * 2 + (gates + 1) * HEAD + 8 + rows * ROW + 6 + gates * INSET;
    }

    @Override
    protected void paint(GraphicsContext gc, double w, double h, double t) {
        if (steps.isEmpty()) {
            text(gc, t("the way to it could not be read"), 8, h / 2, MUTED);
            return;
        }
        int gates = steps.size() - 1;
        double[] left = new double[gates + 1];
        double x = PAD;
        for (int k = 0; k < gates; k++) {
            x += bands[k];
            left[k] = x;
        }
        // The entry sits just inside the last folder.
        left[gates] = gates == 0 ? PAD : left[gates - 1] + MIN_BAND;
        double rows = HEAD * (gates + 1) + PAD + 8;

        for (int k = 0; k <= gates; k++) {
            FileFacts.Step step = steps.get(k);
            double top = PAD + k * HEAD;
            double right = w - PAD - k * INSET;
            double bottom = h - PAD - k * INSET;
            boolean entry = k == gates;
            boolean unknown = !step.known() || step.mode() < 0;
            Color colour = unknown ? KuboCard.AMBER : entry ? ENTRY : FRAME;
            gc.setStroke(colour.deriveColor(0, 1, 1, entry ? 0.75 : 1));
            gc.setLineWidth(1);
            gc.setLineDashes(unknown ? new double[]{3, 3} : null);
            gc.strokeRoundRect(Math.round(left[k]) + 0.5, Math.round(top) + 0.5, Math.round(right - left[k]),
                    Math.round(bottom - top), 8, 8);
            gc.setLineDashes((double[]) null);
            label(gc, step, k, left[k] + 8, top + HEAD / 2 + 1, right - left[k] - 16, entry);
        }

        // Outside a folder that does not let them through, against its edge.
        for (int k = 0; k < gates; k++) {
            List<Walker> stopped = stoppedAt.get(k);
            for (int r = 0; r < stopped.size(); r++) {
                Walker walker = stopped.get(r);
                double y = rows + r * ROW + ROW / 2;
                double edge = Math.round(left[k]) + 0.5;
                gc.setFont(SMALL);
                gc.setTextAlign(TextAlignment.RIGHT);
                gc.setTextBaseline(VPos.CENTER);
                gc.setFill(walker.colour().deriveColor(0, 0.8, 0.85, 0.9));
                gc.fillText(walker.lane().who().label(), edge - 12, y);
                gc.setTextAlign(TextAlignment.LEFT);
                gc.setStroke(KuboCard.RED);
                gc.setLineWidth(2);
                gc.strokeLine(edge, y - 6, edge, y + 6);
                gc.setLineWidth(1);
                gc.setStroke(KuboCard.RED.deriveColor(0, 1, 1, 0.5));
                gc.strokeLine(edge - 8, y + 0.5, edge - 2, y + 0.5);
            }
        }

        // Inside: who they are to the entry, then what they may do.
        double boxLeft = left[gates];
        double boxRight = w - PAD - gates * INSET;
        FileFacts.Step last = steps.get(gates);
        double nameRoom = 0;
        for (Walker walker : inside) {
            nameRoom = Math.max(nameRoom, width(walker.lane().who().label(), SMALL));
        }
        nameRoom = Math.min(nameRoom, Math.max(60, (boxRight - boxLeft) * 0.4));
        for (int r = 0; r < inside.size(); r++) {
            Walker walker = inside.get(r);
            Reach.Lane lane = walker.lane();
            double y = rows + r * ROW + ROW / 2;
            text(gc, fit(lane.who().label(), SMALL, nameRoom), boxLeft + 12, y, walker.colour());
            String part = part(lane.who(), last);
            text(gc, fit(part, SMALL, Math.max(0, boxRight - boxLeft - nameRoom - BOXES - 40)),
                    boxLeft + 24 + nameRoom, y, QUIET);
            double boxes = boxRight - 10 - BOXES;
            right(gc, boxes, y, "r", lane.read());
            right(gc, boxes + 21, y, "w", lane.write());
            right(gc, boxes + 42, y, "x", lane.run());
            // A folder on the way whose answer is not known: a "?" on its edge, on this account's row.
            for (int k = 0; k < lane.through().size() && k < gates; k++) {
                if (lane.through().get(k) == Pass.UNKNOWN) {
                    gc.setTextAlign(TextAlignment.CENTER);
                    text(gc, "?", Math.round(left[k]) - 2, y, KuboCard.AMBER);
                    gc.setTextAlign(TextAlignment.LEFT);
                }
            }
        }
        if (inside.isEmpty()) {
            text(gc, t("nobody reaches it"), boxLeft + 12, rows + ROW / 2, MUTED);
        }
    }

    /** A frame's name, its rights for owner, group and others, and its owners. */
    private static void label(GraphicsContext gc, FileFacts.Step step, int k, double x, double y, double room,
                              boolean entry) {
        String name = k == 0 ? "/" : RemoteEntry.folder(step.path()).name();
        boolean known = step.known() && step.mode() >= 0;
        String rights = known ? symbolic(step.mode()) + "  " + step.owner() + ":" + step.group() : t("needs root");
        double nameWidth = Math.min(width(name, SMALL), room * 0.6);
        text(gc, fit(name, SMALL, nameWidth + 1), x, y, entry ? TEXT : MUTED);
        text(gc, fit(rights, SMALL, Math.max(0, room - nameWidth - 14)), x + nameWidth + 14, y,
                known ? QUIET : KuboCard.AMBER);
    }

    /** "rwxr-x---" from a mode. */
    static String symbolic(int mode) {
        StringBuilder out = new StringBuilder(9);
        for (int shift = 6; shift >= 0; shift -= 3) {
            int bits = mode >> shift & 7;
            out.append((bits & 4) != 0 ? 'r' : '-').append((bits & 2) != 0 ? 'w' : '-')
                    .append((bits & 1) != 0 ? 'x' : '-');
        }
        return out.toString();
    }

    /** Which part of the entry's mode speaks for this account. */
    static String part(Reach.Who who, FileFacts.Step entry) {
        if (who.root()) {
            return t("root, past the mode");
        }
        if (who.uid() >= 0 && who.uid() == entry.uid()) {
            return t("as its owner");
        }
        if (entry.acl()) {
            return t("by its ACL");
        }
        return who.groups().contains(entry.group()) ? t("as its group {0}", entry.group()) : t("as others");
    }

    /** One right: lit when given, dark when not, amber and asked when unknown. */
    private static void right(GraphicsContext gc, double x, double y, String letter, Pass pass) {
        Color colour = switch (pass) {
            case YES -> KuboCard.GREEN;
            case NO -> DIM;
            case UNKNOWN -> KuboCard.AMBER;
        };
        gc.setStroke(colour.deriveColor(0, 1, 1, pass == Pass.NO ? 1 : 0.7));
        gc.setLineWidth(1);
        gc.strokeRect(Math.round(x) + 0.5, Math.round(y - 7) + 0.5, 15, 14);
        gc.setTextAlign(TextAlignment.CENTER);
        gc.setTextBaseline(VPos.CENTER);
        gc.setFont(SMALL);
        gc.setFill(colour);
        gc.fillText(pass == Pass.UNKNOWN ? "?" : letter, Math.round(x) + 8, y);
        gc.setTextAlign(TextAlignment.LEFT);
    }
}
