package com.kubo.ui.tasks;

import com.kubo.model.tasks.Anatomy;
import com.kubo.model.tasks.Task;
import com.kubo.ui.Pulse;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import java.util.ArrayList;
import java.util.List;

/**
 * What a task is made of, down a spine: the file it is written in, the service it starts, the folder it works
 * in, the script it runs, then what that script reads, writes, logs and deletes.
 *
 * <p>Each piece says where it is and whether it is there, with what can be done with it on the same line: edit
 * it in Kubo's editor, show it in the files, change the line, or pick the new path of a script that moved. A
 * script that is not there turns the spine red below it, because that is where every run stops.
 */
final class AnatomyChain extends VBox {

    /** What the pieces can do; a null action hides its button. */
    record Actions(java.util.function.Consumer<String> edit, java.util.function.BiConsumer<String, Boolean> reveal,
                   Runnable change, java.util.function.Consumer<Anatomy.Part> repath, Runnable readAsRoot) {
    }

    private static final Color SPINE = Color.web("#3a3a4a");
    private static final Color BROKEN = TasksBoard.RED;

    AnatomyChain() {
        setSpacing(0);
        setMinWidth(0);
    }

    void reading() {
        Pulse pulse = new Pulse();
        pulse.setText("reading what it is made of");
        pulse.setRunning(true);
        getChildren().setAll(pulse);
    }

    void clear() {
        getChildren().clear();
    }

    void show(Task task, Anatomy anatomy, Actions actions) {
        getChildren().clear();
        List<Anatomy.Part> parts = anatomy.parts();
        int own = anatomy.own();
        boolean broken = false;
        for (int i = 0; i < parts.size(); i++) {
            Anatomy.Part part = parts.get(i);
            if (i == own) {
                getChildren().add(heading("what the script touches", parts.size() - own));
            }
            boolean touched = i >= own;
            boolean missing = part.seen() == Anatomy.Seen.MISSING;
            boolean breaks = missing && part.role() == Anatomy.Role.RUNS;
            boolean last = i == parts.size() - 1 || i == own - 1;
            getChildren().add(row(task, part, touched, broken, breaks || broken, i == 0 || i == own, last, actions));
            broken = broken || breaks;
        }
        // What could not be read from the script, said where the touched pieces would be.
        Anatomy.Part script = anatomy.script();
        if (script != null && own == parts.size()) {
            String said = null;
            Button button = null;
            if (script.seen() == Anatomy.Seen.FILE && !script.note().isEmpty() && !script.text()) {
                said = "the script is closed to this account: root reads what it touches";
                if (actions.readAsRoot() != null) {
                    button = Link.of("read as root", actions.readAsRoot());
                }
            } else if (script.seen() == Anatomy.Seen.FILE && !script.text()) {
                said = "a program, not a script: what it touches is not written in it";
            } else if (script.seen() == Anatomy.Seen.FOLDER) {
                said = "a folder of scripts, run one after the other";
            } else if (script.seen() == Anatomy.Seen.FILE) {
                said = "no path written in the script";
            }
            if (said != null) {
                Label line = new Label(said);
                line.getStyleClass().add("home-muted");
                line.setWrapText(true);
                line.setMinHeight(Region.USE_PREF_SIZE);
                HBox box = new HBox(10, line);
                box.setAlignment(Pos.CENTER_LEFT);
                box.setPadding(new Insets(8, 0, 0, 34));
                if (button != null) {
                    button.getStyleClass().add("apps-warn");
                    box.getChildren().add(button);
                }
                getChildren().add(box);
            }
        }
    }

    private static HBox heading(String text, int count) {
        Label title = new Label(text);
        title.getStyleClass().add("anatomy-heading");
        Label tally = new Label(String.valueOf(count));
        tally.getStyleClass().add("home-muted");
        Region rule = new Region();
        rule.getStyleClass().add("anatomy-rule");
        rule.setMinHeight(1);
        rule.setMaxHeight(1);
        HBox.setHgrow(rule, Priority.ALWAYS);
        HBox box = new HBox(8, title, tally, rule);
        box.setAlignment(Pos.CENTER_LEFT);
        box.setPadding(new Insets(12, 0, 4, 0));
        return box;
    }

    /** The colour of a role, the same on the spine and in the word. */
    static Color colour(Anatomy.Role role) {
        return switch (role) {
            case WRITTEN_IN, STARTS -> TasksBoard.VIOLET;
            case WORKS_IN -> TasksBoard.GREY;
            case RUNS -> TasksBoard.CYAN;
            case DELETES -> TasksBoard.RED;
            case WRITES -> TasksBoard.AMBER;
            case LOGS -> TasksBoard.GREEN;
            case READS -> Color.web("#8f9bb3");
        };
    }

    static String word(Anatomy.Role role) {
        return switch (role) {
            case WRITTEN_IN -> "written in";
            case STARTS -> "starts";
            case WORKS_IN -> "works in";
            case RUNS -> "runs";
            case DELETES -> "deletes";
            case WRITES -> "writes";
            case LOGS -> "logs to";
            case READS -> "reads";
        };
    }

    private HBox row(Task task, Anatomy.Part part, boolean touched, boolean redAbove, boolean redBelow,
                     boolean first, boolean last, Actions actions) {
        // A piece of the task that is not there is an alarm; a file the script deletes or has not made yet is not.
        boolean absent = part.seen() == Anatomy.Seen.MISSING;
        boolean missing = absent && !touched;
        Color colour = missing ? BROKEN : absent ? TasksBoard.GREY : colour(part.role());
        Marker marker = new Marker(colour, first ? null : redAbove ? BROKEN : SPINE, last ? null : redBelow ? BROKEN
                : SPINE, touched, missing);

        Label role = new Label(word(part.role()));
        role.setStyle("-fx-text-fill: " + hex(colour(part.role())) + ";");
        role.getStyleClass().add("anatomy-role");
        role.setMinWidth(62);
        String name;
        String where;
        if (!part.hasPath()) {
            name = part.label();
            where = "";
        } else {
            String path = part.path();
            int slash = path.lastIndexOf('/');
            name = slash >= 0 && slash < path.length() - 1 ? path.substring(slash + 1) : path;
            if (part.seen() == Anatomy.Seen.FOLDER) {
                name += "/";
            }
            where = slash > 0 ? path.substring(0, slash + 1) : "/";
        }
        Label value = new Label(name);
        value.getStyleClass().add(missing ? "anatomy-missing" : touched ? "anatomy-value-small" : "anatomy-value");
        value.setMinWidth(0);
        if (part.hasPath()) {
            value.setTooltip(new Tooltip(part.path()));
        }
        HBox top = new HBox(8, role, value);
        top.setAlignment(Pos.BASELINE_LEFT);

        List<String> facts = new ArrayList<>();
        if (!where.isEmpty()) {
            facts.add(where);
        }
        switch (part.seen()) {
            case MISSING -> facts.add(part.role() == Anatomy.Role.RUNS ? "not there: every run fails here"
                    : touched ? "not there now" : "not there");
            case FILE -> {
                if (part.size() > 0) {
                    facts.add(size(part.size()));
                }
            }
            case OTHER -> facts.add("not a plain file");
            default -> { }
        }
        if (!part.note().isEmpty()) {
            facts.add(part.note());
        }
        Label detail = new Label(String.join("  ·  ", facts));
        detail.getStyleClass().add(missing ? "card-problem" : "home-muted");
        detail.setWrapText(true);
        detail.setMinHeight(Region.USE_PREF_SIZE);
        detail.setMinWidth(0);
        VBox text = new VBox(2, top, detail);
        text.setMinWidth(0);
        text.setPadding(new Insets(touched ? 3 : 6, 0, touched ? 4 : 8, 0));
        HBox.setHgrow(text, Priority.ALWAYS);

        HBox buttons = new HBox(12);
        buttons.setAlignment(Pos.TOP_RIGHT);
        buttons.setPadding(new Insets(touched ? 3 : 6, 0, 0, 0));
        buttons.setMinWidth(Region.USE_PREF_SIZE);
        if (part.seen() == Anatomy.Seen.FILE && part.text() && actions.edit() != null) {
            Button edit = Link.of("edit", () -> actions.edit().accept(part.path()));
            if (part.role() == Anatomy.Role.RUNS || part.role() == Anatomy.Role.STARTS
                    || part.role() == Anatomy.Role.WRITTEN_IN) {
                edit.getStyleClass().add("apps-lit");
            }
            buttons.getChildren().add(edit);
        }
        if ((part.seen() == Anatomy.Seen.FILE || part.seen() == Anatomy.Seen.FOLDER) && actions.reveal() != null) {
            buttons.getChildren().add(Link.of("preview",
                    () -> actions.reveal().accept(part.path(), part.seen() == Anatomy.Seen.FOLDER)));
        }
        if (!part.hasPath() && part.role() == Anatomy.Role.WRITTEN_IN && actions.change() != null) {
            buttons.getChildren().add(Link.of("change the line", actions.change()));
        }
        if (missing && part.role() == Anatomy.Role.RUNS && task.kind() == Task.Kind.CRON && actions.repath() != null) {
            Button repath = Link.of("pick the new path", () -> actions.repath().accept(part));
            repath.getStyleClass().add("apps-warn");
            buttons.getChildren().add(repath);
        }

        HBox row = new HBox(8, marker, text, buttons);
        row.setAlignment(Pos.TOP_LEFT);
        row.getStyleClass().add("anatomy-row");
        marker.prefHeightProperty().bind(row.heightProperty());
        return row;
    }

    private static String size(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        if (bytes < 1024 * 1024) {
            return String.format("%.1f KB", bytes / 1024.0);
        }
        return String.format("%.1f MB", bytes / (1024.0 * 1024));
    }

    private static String hex(Color colour) {
        return String.format("#%02x%02x%02x", (int) Math.round(colour.getRed() * 255),
                (int) Math.round(colour.getGreen() * 255), (int) Math.round(colour.getBlue() * 255));
    }

    /** The ghost buttons of the screen, made from a runnable. */
    private static final class Link {
        static Button of(String text, Runnable action) {
            return TasksScope.action(text, event -> action.run());
        }
    }

    /** The spine through one row: the segment in, the mark, the segment out. */
    private static final class Marker extends Region {

        private final Canvas canvas = new Canvas(26, 10);
        private final Color mark;
        private final Color above;
        private final Color below;
        private final boolean small;
        private final boolean missing;

        Marker(Color mark, Color above, Color below, boolean small, boolean missing) {
            this.mark = mark;
            this.above = above;
            this.below = below;
            this.small = small;
            this.missing = missing;
            setMinWidth(26);
            setPrefWidth(26);
            setMaxWidth(26);
            getChildren().add(canvas);
            heightProperty().addListener((observable, before, now) -> draw());
        }

        @Override
        protected void layoutChildren() {
            canvas.setWidth(getWidth());
            canvas.setHeight(getHeight());
            draw();
        }

        private void draw() {
            double width = canvas.getWidth();
            double height = canvas.getHeight();
            if (width < 1 || height < 1) {
                return;
            }
            GraphicsContext gc = canvas.getGraphicsContext2D();
            gc.clearRect(0, 0, width, height);
            double x = 12.5;
            double y = small ? 12 : 16;
            double r = small ? 3.5 : 6;
            gc.setLineWidth(1.2);
            if (above != null) {
                gc.setGlobalAlpha(above == BROKEN ? 0.9 : 1);
                gc.setStroke(above);
                gc.strokeLine(x, 0, x, y - r - 2);
            }
            if (below != null) {
                gc.setGlobalAlpha(below == BROKEN ? 0.9 : 1);
                gc.setStroke(below);
                gc.strokeLine(x, y + r + 2, x, height);
            }
            gc.setGlobalAlpha(1);
            if (missing) {
                gc.setStroke(BROKEN);
                gc.setLineWidth(1.6);
                gc.strokeOval(x - r, y - r, r * 2, r * 2);
                gc.strokeLine(x - r * 0.5, y - r * 0.5, x + r * 0.5, y + r * 0.5);
                gc.strokeLine(x - r * 0.5, y + r * 0.5, x + r * 0.5, y - r * 0.5);
                return;
            }
            if (small) {
                gc.setFill(mark);
                gc.fillOval(x - r, y - r, r * 2, r * 2);
                return;
            }
            gc.setGlobalAlpha(0.25);
            gc.setFill(mark);
            gc.fillOval(x - r - 3, y - r - 3, (r + 3) * 2, (r + 3) * 2);
            gc.setGlobalAlpha(1);
            gc.setStroke(mark);
            gc.setLineWidth(1.6);
            gc.strokeOval(x - r, y - r, r * 2, r * 2);
            gc.fillOval(x - 2.5, y - 2.5, 5, 5);
        }
    }
}
