package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;

import com.kubo.model.files.RemoteEntry;
import com.kubo.ui.Flow;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

import java.util.List;

/**
 * What an archive action will do, drawn before it is done. Packing: the entries picked, each on its own fibre,
 * gathered into the archive they make. Extracting: the archive opened out, its entries carried into the folder they
 * land in, what it keeps out stopped short with a cross.
 */
final class ArchivePicture extends Flow {

    /** The archives' colour, light enough to read on the card. */
    static final Color ARCHIVE = Color.web("#8f9cf0");
    private static final Color REFUSED = Color.web("#ff2d55");
    private static final double ROW = 19;
    private static final int SHOWN = 6;

    private final boolean pack;
    private List<RemoteEntry> entries = List.of();
    private int more;
    private String archive = "";
    private String detail = "";
    private String folder = "";
    private String landing = "";
    private int refused;

    private ArchivePicture(boolean pack) {
        super(38 + ROW * SHOWN, true);
        this.pack = pack;
    }

    /** Entries gathered into an archive. */
    static ArchivePicture pack() {
        return new ArchivePicture(true);
    }

    /** An archive opened out into a folder. */
    static ArchivePicture unpack() {
        return new ArchivePicture(false);
    }

    /**
     * @param entries what goes in, or what comes out at the top of what is extracted
     * @param more    how many more there are than drawn
     * @param archive the archive's name
     * @param detail  under its name: its kind, its size
     * @param folder  the folder it all goes to
     * @param landing what it lands as there, when extracting: a new folder's name, or nothing for beside the rest
     * @param refused entries kept out
     */
    void set(List<RemoteEntry> entries, int more, String archive, String detail, String folder, String landing,
             int refused) {
        this.entries = entries.size() > SHOWN ? entries.subList(0, SHOWN) : List.copyOf(entries);
        this.more = more + Math.max(0, entries.size() - SHOWN);
        this.archive = archive;
        this.detail = detail;
        this.folder = folder;
        this.landing = landing;
        this.refused = refused;
        paint();
    }

    /** The archive: its mark, then its name and what it is, kept inside the box whatever their length. */
    private void archiveBox(GraphicsContext gc, double x, double y, double width, double height) {
        box(gc, x, y, width, height, ARCHIVE, "", "");
        com.kubo.ui.FolderSign.draw(gc, x + 9, y + height / 2, 1, ARCHIVE, BranchStyle.BACKGROUND,
                com.kubo.ui.FolderSign.State.PACKED, 1);
        gc.setGlobalAlpha(1);
        double textX = x + 32;
        double room = width - 40;
        gc.setTextAlign(javafx.scene.text.TextAlignment.LEFT);
        gc.setTextBaseline(javafx.geometry.VPos.CENTER);
        gc.setFont(LABEL);
        gc.setFill(TEXT);
        gc.fillText(fit(archive, LABEL, room), textX, y + height / 2 - (detail.isEmpty() ? 0 : 7));
        if (!detail.isEmpty()) {
            gc.setFont(SMALL);
            gc.setFill(MUTED);
            gc.fillText(fit(detail, SMALL, room), textX, y + height / 2 + 9);
        }
    }

    /** A folder is drawn before its name; a file is its name. */
    private static void sign(GraphicsContext gc, RemoteEntry entry, double x, double y) {
        if (entry.isDirectory()) {
            com.kubo.ui.FolderSign.draw(gc, x, y, 1, BranchStyle.FOLDER, BranchStyle.BACKGROUND,
                    com.kubo.ui.FolderSign.State.CLOSED, 1);
        }
    }

    @Override
    protected void paint(GraphicsContext gc, double w, double h, double t) {
        int rows = Math.max(1, entries.size() + (more > 0 ? 1 : 0));
        double top = h / 2 - (rows - 1) * ROW / 2;
        // The box grows to show the whole archive name when the picture has room for it.
        double boxW = Math.max(Math.min(210, w * 0.34), Math.min(width(archive, LABEL) + 44, w * 0.46));
        double boxH = 44;
        double middle = h / 2;
        if (pack) {
            double boxX = w - boxW - 8;
            double namesX = 30;
            double fibreX = Math.min(namesX + 170, boxX - 70);
            for (int i = 0; i < entries.size(); i++) {
                RemoteEntry entry = entries.get(i);
                double y = top + i * ROW;
                sign(gc, entry, 8, y);
                gc.setGlobalAlpha(1);
                text(gc, fit(entry.name(), SMALL, fibreX - namesX - 10), namesX, y, TEXT);
                path(gc, fibreX, y, boxX, middle, ARCHIVE, true, t, i * 0.19);
            }
            if (more > 0) {
                text(gc, t("+{0} more", more), namesX, top + entries.size() * ROW, MUTED);
            }
            if (entries.isEmpty()) {
                text(gc, t("nothing picked"), namesX, middle, MUTED);
            }
            archiveBox(gc, boxX, middle - boxH / 2, boxW, boxH);
            if (!folder.isEmpty()) {
                text(gc, fit(t("into {0}", folder), SMALL, boxW), boxX, middle + boxH / 2 + 12, MUTED);
            }
            return;
        }
        double fromX = 8;
        double toX = w - boxW - 8;
        archiveBox(gc, fromX, middle - boxH / 2, boxW, boxH);
        String into = landing.isEmpty() ? RemoteEntry.folder(folder).name() : landing;
        box(gc, toX, middle - boxH / 2, boxW, boxH, BranchStyle.FOLDER, into, landing.isEmpty()
                ? t("beside what is there") : folder);
        double out = fromX + boxW;
        double nodeX = (out + toX) / 2;
        for (int i = 0; i < entries.size(); i++) {
            RemoteEntry entry = entries.get(i);
            double y = top + i * ROW;
            path(gc, out, middle, nodeX - (entry.isDirectory() ? 14 : -4), y, ARCHIVE, true, t, i * 0.21);
            path(gc, nodeX + 70, y, toX, middle, BranchStyle.FOLDER, true, t, i * 0.21 + 0.5);
            sign(gc, entry, nodeX - 12, y);
            gc.setGlobalAlpha(1);
            text(gc, fit(entry.name(), SMALL, 60), nodeX + 10, y, TEXT);
        }
        if (more > 0) {
            text(gc, t("+{0} more", more), nodeX + 10, top + entries.size() * ROW, MUTED);
        }
        if (refused > 0) {
            // What climbs out of the archive or runs through one of its links goes nowhere.
            double y = Math.min(h - 10, middle + boxH / 2 + 16);
            gc.setStroke(REFUSED.deriveColor(0, 1, 1, 0.6));
            gc.setLineWidth(1);
            gc.setLineDashes(3, 3);
            gc.strokeLine(out - boxW / 2, middle + boxH / 2, out - boxW / 2, y);
            gc.strokeLine(out - boxW / 2, y, out - boxW / 2 + 28, y);
            gc.setLineDashes();
            stop(gc, out - boxW / 2 + 32, y, REFUSED);
            text(gc, t("{0} kept out", refused), out - boxW / 2 + 42, y, REFUSED);
        }
    }
}
