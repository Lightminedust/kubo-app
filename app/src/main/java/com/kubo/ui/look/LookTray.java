package com.kubo.ui.look;

import com.kubo.i18n.Words;
import com.kubo.ui.FullSigns;
import javafx.beans.InvalidationListener;
import javafx.beans.WeakInvalidationListener;
import javafx.geometry.Pos;
import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.Slider;
import javafx.scene.input.DragEvent;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import javafx.stage.FileChooser;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.DoubleFunction;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.ToDoubleFunction;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

import static com.kubo.i18n.Words.t;

/**
 * Where the look is chosen: the picture behind the home, the colour, the signs. It stands at the side of the home, which is the preview:
 * what is clicked is seen there at once, and kept.
 */
public final class LookTray extends VBox {

    /** The colours to pick from. */
    private static final List<String> INKS = List.of("#a736ff", "#ffffff", "#ff7eb0", "#5b8cff", "#35c9d6", "#46d08c");
    private static final double GAP = 10;
    /** What its sides take at most, with the thickest line there is around it. */
    private static final double PAD = 18;
    private static final int ACROSS = 5;
    /** What a small picture shows of the ground, before it is made small. */
    private static final double SEEN = 440;

    private final Looks looks;
    private final Supplier<Facts> facts;
    private final Map<Drop, Button> pictures = new EnumMap<>(Drop.class);
    private final Map<Button, Predicate<Look>> choices = new LinkedHashMap<>();
    private final Button auto = new Button(Words.context("colour", "auto"));
    private final FlowPane gallery = new FlowPane(GAP, 9);
    /** What is only there for a picture of the user. */
    private final List<Node> own;
    private final Label trouble = new Label();
    private final InvalidationListener changed = observable -> dress();
    private final GridPane settings = new GridPane(10, 8);
    private double side;
    private Look drawn;
    private Object drawnImage;
    private boolean taking;

    /** @param onClose asked by its own way out */
    public LookTray(Looks looks, Supplier<Facts> facts, Runnable onClose) {
        this.looks = looks;
        this.facts = facts;
        getStyleClass().addAll("look-tray", "dressed");
        setSpacing(12);
        setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        for (Drop one : Drop.values()) {
            Button button = new Button(one.words());
            button.getStyleClass().setAll("button", "look-picture");
            button.setContentDisplay(ContentDisplay.TOP);
            button.setGraphicTextGap(6);
            StackPane frame = new StackPane(new Canvas());
            frame.getStyleClass().add("look-frame");
            button.setGraphic(frame);
            button.setOnAction(event -> pick(one));
            pictures.put(one, button);
            choices.put(button, look -> look.backdrop().equals(one.key()));
            gallery.getChildren().add(button);
        }
        Button close = new Button(t("close"));
        close.getStyleClass().setAll("button", "look-choice");
        close.setOnAction(event -> onClose.run());
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        Label name = new Label(Words.context("dock", "look"));
        name.getStyleClass().setAll("label", "look-name");
        HBox head = new HBox(name, gap, close);
        head.setAlignment(Pos.CENTER_LEFT);
        settings.addRow(0, title(t("colour")), colours());
        settings.addRow(1, title(t("signs")), either(choice(Words.context("signs", "white"), look -> !look.coloured(), look -> look.coloured(false)),
                choice(Words.context("signs", "coloured"), Look::coloured, look -> look.coloured(true))));
        Button other = new Button(t("another image"));
        other.getStyleClass().setAll("button", "look-choice");
        other.setOnAction(event -> choose());
        settings.addRow(2, title(Words.context("look", "picture")), either(choice(Words.context("backdrop", "moving"), look -> !look.still(), look -> look.still(false)),
                choice(Words.context("backdrop", "still"), Look::still, look -> look.still(true)), other));
        settings.addRow(3, title(t("messages")), either(choice(Words.context("messages", "shown"), look -> !look.quiet(), look -> look.quiet(false)),
                choice(Words.context("messages", "hidden"), Look::quiet, look -> look.quiet(true))));
        Node blur = slide(Look::blur, much -> looks.now().blur(much));
        Node dark = slide(Look::dark, much -> looks.now().dark(much));
        settings.addRow(4, title(t("blurred")), blur);
        settings.addRow(5, title(t("darker")), dark);
        own = settings.getChildren().stream().filter(one -> GridPane.getRowIndex(one) > 3).collect(Collectors.toCollection(ArrayList::new));
        own.add(other);
        trouble.getStyleClass().setAll("label", "look-trouble");
        trouble.setWrapText(true);
        getChildren().addAll(head, gallery, settings, trouble);
        setOnDragOver(this::over);
        setOnDragDropped(this::dropped);
        looks.nowProperty().addListener(new WeakInvalidationListener(changed));
        looks.imageProperty().addListener(new WeakInvalidationListener(changed));
        tell("");
    }

    /** Is as wide as that, and its pictures with it. */
    public void fit(double wide) {
        double room = wide - 2 * PAD;
        double now = Math.floor((room - (ACROSS - 1) * GAP) / ACROSS - 6);
        if (now != side) {
            side = now;
            drawn = null;
        }
        setPrefWidth(wide);
        gallery.setPrefWrapLength(room);
        settings.getStyleClass().remove("look-narrow");
        if (room < 360) {
            settings.getStyleClass().add("look-narrow");
        }
        dress();
    }

    /** The keys start on the picture that is shown. */
    public void begin() {
        pictures.get(Drop.of(looks.now().backdrop())).requestFocus();
    }

    // What there is to choose

    private Node colours() {
        HBox all = new HBox(6);
        all.setAlignment(Pos.CENTER_LEFT);
        auto.getStyleClass().setAll("button", "look-choice");
        auto.setOnAction(event -> looks.change(looks.now().ink("")));
        choices.put(auto, look -> look.ink().isEmpty());
        all.getChildren().add(auto);
        for (String ink : INKS) {
            Region square = new Region();
            square.setMinSize(16, 16);
            square.setMaxSize(16, 16);
            square.getStyleClass().add("look-square");
            square.setStyle("-fx-background-color: " + ink + ";");
            Button one = new Button(null, square);
            one.getStyleClass().setAll("button", "look-ink");
            one.setAccessibleText(ink);
            one.setOnAction(event -> looks.change(looks.now().ink(ink)));
            choices.put(one, look -> look.ink().equalsIgnoreCase(ink));
            all.getChildren().add(one);
        }
        return all;
    }

    private static Label title(String words) {
        Label title = new Label(words);
        title.getStyleClass().setAll("label", "look-title");
        return title;
    }

    private static Node either(Node... its) {
        HBox all = new HBox(6, its);
        all.setAlignment(Pos.CENTER_LEFT);
        return all;
    }

    private Button choice(String words, Predicate<Look> on, UnaryOperator<Look> change) {
        Button one = new Button(words);
        one.getStyleClass().setAll("button", "look-choice");
        one.setOnAction(event -> looks.change(change.apply(looks.now())));
        choices.put(one, on);
        return one;
    }

    /** Seen while it is slid, kept once it is let go. */
    private Slider slide(ToDoubleFunction<Look> now, DoubleFunction<Look> change) {
        Slider slider = new Slider(0, 1, now.applyAsDouble(looks.now()));
        slider.setPrefWidth(150);
        slider.setMaxWidth(Region.USE_PREF_SIZE);
        slider.setBlockIncrement(0.1);
        slider.valueProperty().addListener((observable, before, value) -> {
            looks.show(change.apply(value.doubleValue()));
            if (!slider.isValueChanging()) {
                looks.keep();
            }
        });
        slider.valueChangingProperty().addListener((observable, before, changing) -> {
            if (!changing) {
                looks.keep();
            }
        });
        return slider;
    }

    private void pick(Drop drop) {
        tell("");
        if (drop == Drop.IMAGE && looks.now().image().isEmpty()) {
            choose();
        } else {
            looks.change(looks.now().on(drop));
        }
    }

    // The user's own picture

    private void choose() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(Drop.IMAGE.words());
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(t("Images"), Pictures.ENDS.stream().map(end -> "*." + end).toList()));
        File file = chooser.showOpenDialog(getScene() == null ? null : getScene().getWindow());
        if (file != null) {
            take(file.toPath());
        }
    }

    /** Takes this file as the picture; says so when it is none that can be read. */
    public void take(Path file) {
        if (taking) {
            return;
        }
        taking = true;
        tell("");
        Button button = pictures.get(Drop.IMAGE);
        button.setText(t("reading…"));
        looks.take(file, well -> {
            taking = false;
            button.setText(Drop.IMAGE.words());
            if (!well) {
                tell(t("{0} is not an image that can be read", file.getFileName()));
            }
        });
    }

    private void tell(String words) {
        trouble.setText(words);
        trouble.setVisible(!words.isEmpty());
        trouble.setManaged(!words.isEmpty());
    }

    private static Path dragged(DragEvent event) {
        List<File> files = event.getDragboard().getFiles();
        return event.getDragboard().hasFiles() && files.size() == 1 && Pictures.ENDS.contains(Pictures.end(files.get(0).toPath())) ? files.get(0).toPath() : null;
    }

    private void over(DragEvent event) {
        if (dragged(event) != null) {
            event.acceptTransferModes(TransferMode.COPY);
            event.consume();
        }
    }

    private void dropped(DragEvent event) {
        Path file = dragged(event);
        if (file != null) {
            take(file);
            event.setDropCompleted(true);
            event.consume();
        }
    }

    // What it shows

    private void dress() {
        Look now = looks.now();
        choices.forEach((button, on) -> {
            button.getStyleClass().remove("look-on");
            if (on.test(now)) {
                button.getStyleClass().add("look-on");
            }
        });
        boolean mine = now.backdrop().equals(Drop.IMAGE.key());
        own.forEach(one -> {
            one.setVisible(mine);
            one.setManaged(mine);
        });
        // The small pictures change with the colour, and the last one with the user's own.
        if (side > 0 && getScene() != null && (drawn == null || !drawn.ink().equals(now.ink()) || drawnImage != looks.imageProperty().get())) {
            boolean image = drawn != null && drawn.ink().equals(now.ink());
            drawn = now;
            drawnImage = looks.imageProperty().get();
            pictures.forEach((drop, button) -> {
                if (!image || drop == Drop.IMAGE) {
                    draw(drop, canvas(button));
                }
            });
        }
        boolean round = looks.style().frame() == Style.Frame.ROUNDED;
        pictures.values().forEach(button -> {
            Canvas canvas = canvas(button);
            Rectangle shape = round ? new Rectangle(canvas.getWidth(), canvas.getHeight()) : null;
            if (round) {
                shape.setArcWidth(13);
                shape.setArcHeight(13);
            }
            canvas.setClip(shape);
        });
    }

    private static Canvas canvas(Button picture) {
        return (Canvas) ((StackPane) picture.getGraphic()).getChildren().get(0);
    }

    private void draw(Drop drop, Canvas canvas) {
        double tall = Math.round(side * 0.6);
        canvas.setWidth(side);
        canvas.setHeight(tall);
        Brush gc = Brush.of(canvas);
        gc.setTextBaseline(VPos.CENTER);
        Look now = looks.now();
        if (drop == Drop.IMAGE && looks.imageProperty().get() == null) {
            gc.setFill(Color.web("#17171d"));
            gc.fillRect(0, 0, side, tall);
            FullSigns.white(gc, "look", side / 2, tall / 2, tall * 0.42, 0.8);
            return;
        }
        double k = side / SEEN;
        double h = tall / k;
        Color ink = now.ink().isEmpty() ? drop.ink() : Color.web(now.ink());
        Ground ground = new Ground(SEEN, h, SEEN * 0.11, h * 0.05, SEEN * 0.78, h * 0.90, ink, 1, true);
        Backdrop its = drop.make(new Look(drop.key(), "", "", true, true, "", 0, 0), looks.imageProperty().get(), facts);
        gc.save();
        gc.scale(k, k);
        its.still(gc, ground);
        its.live(gc, ground, Wallpaper.STILL);
        gc.restore();
    }
}
