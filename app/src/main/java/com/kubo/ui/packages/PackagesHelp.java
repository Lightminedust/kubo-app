package com.kubo.ui.packages;

import static com.kubo.i18n.Words.t;

import com.kubo.model.packages.PackageRole;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Label;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.ArcType;

/**
 * What the packages map means: the six branches, and the marks a dot wears.
 *
 * <p>The marks are drawn here the way the map draws them, from the same palette: a legend that only says "an
 * amber arc" is one more thing to decode.
 */
final class PackagesHelp extends KuboCard {

    PackagesHelp(Runnable onClose) {
        super(Glyph.Kind.EYE, CYAN, t("reading the map"), t("click a branch to open it, again to close it"), onClose);
        setPrefWidth(600);

        GridPane branches = grid();
        int row = 0;
        for (PackageRole role : PackageRole.values()) {
            put(branches, row++, swatch(PackagePalette.of(role)), role.title(), role.note());
        }
        section(t("the six branches"), t("the server is the root. it branches into what packages are for, a branch "
                + "opens into its dpkg sections, a section into its packages."), branches);

        GridPane marks = grid();
        put(marks, 0, dot(-1, -1, false), t("its size"), t("how many packages it holds; for one package, its disk"));
        put(marks, 1, dot(0.62, -1, false), t("the ring"), t("the share somebody asked for; the rest came as "
                + "dependencies"));
        put(marks, 2, dot(0.4, 0.45, false), t("amber arc"), t("updates waiting, as a share of the branch"));
        put(marks, 3, dot(0.4, 0.6, true), t("red arc"), t("one of them at least is a security fix"));
        section(t("what a dot says"), null, marks);

        GridPane list = grid();
        put(list, 0, swatch(PackagePalette.ALERT), t("red"), t("a security fix is waiting"));
        put(list, 1, swatch(PackagePalette.AMBER), t("amber"), t("an ordinary update is waiting"));
        put(list, 2, swatch(PackagePalette.QUIET), t("grey"), t("came in as a dependency, or nothing needs it now"));
        put(list, 3, swatch(PackagePalette.LIVE), t("green"), t("up to date, and asked for by somebody"));
        section(t("the list"), t("the counts above the map choose what it shows: click one, and again to let go."),
                list);

        add(new VBox(6, line(t("every change is asked of apt as a simulation first and shown before it runs. "
                + "nothing runs as root until root is on."))));
    }

    private static void put(GridPane grid, int row, Node mark, String name, String meaning) {
        grid.add(mark, 0, row);
        Label label = new Label(name);
        label.getStyleClass().add("ktile-title");
        label.setMinWidth(104);
        grid.add(label, 1, row);
        grid.add(line(meaning), 2, row);
    }

    /**
     * A dot exactly as the map draws it: the disc, the ring for the share asked for, the arc for what is waiting.
     *
     * @param asked   share of the inner ring, or -1 for none
     * @param waiting share of the outer arc, or -1 for none
     */
    private static Canvas dot(double asked, double waiting, boolean security) {
        Canvas canvas = new Canvas(40, 30);
        GraphicsContext gc = canvas.getGraphicsContext2D();
        Color colour = PackagePalette.of(PackageRole.SERVICES);
        double x = 20;
        double y = 15;
        double r = 5.5;
        gc.setFill(colour.deriveColor(0, 1, 1, 0.20));
        gc.fillOval(x - r * 2, y - r * 2, r * 4, r * 4);
        gc.setFill(colour);
        gc.fillOval(x - r, y - r, r * 2, r * 2);
        if (asked > 0) {
            double ring = r + 3;
            gc.setStroke(colour);
            gc.setLineWidth(1.8);
            gc.strokeArc(x - ring, y - ring, ring * 2, ring * 2, 90, -360 * asked, ArcType.OPEN);
        }
        if (waiting > 0) {
            double ring = r + 7;
            gc.setStroke(security ? PackagePalette.ALERT : PackagePalette.AMBER);
            gc.setLineWidth(1.8);
            gc.strokeArc(x - ring, y - ring, ring * 2, ring * 2, 90, -360 * waiting, ArcType.OPEN);
        }
        return canvas;
    }

    private static Node swatch(Color colour) {
        Canvas canvas = new Canvas(40, 26);
        GraphicsContext gc = canvas.getGraphicsContext2D();
        gc.setFill(colour.deriveColor(0, 1, 1, 0.22));
        gc.fillOval(9, 2, 22, 22);
        gc.setFill(colour);
        gc.fillOval(15, 8, 10, 10);
        return canvas;
    }

    private static GridPane grid() {
        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(6);
        grid.setAlignment(Pos.CENTER_LEFT);
        return grid;
    }
}
