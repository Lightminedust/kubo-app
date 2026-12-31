package com.kubo.ui.look;

import com.fasterxml.jackson.databind.ObjectMapper;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.WeakChangeListener;
import javafx.scene.Scene;
import javafx.scene.image.Image;
import javafx.scene.paint.Color;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.function.Consumer;

/**
 * The look the user chose, the same for every server, kept on this computer only. What is changed is seen at once in every window.
 */
public final class Looks {

    private static final System.Logger LOG = System.getLogger(Looks.class.getName());
    private static final String NAME = "wallpaper";
    private static Looks shared;

    private final Path folder;
    private final ObjectMapper mapper = new ObjectMapper();
    private final ReadOnlyObjectWrapper<Look> now;
    private final ReadOnlyObjectWrapper<Image> image = new ReadOnlyObjectWrapper<>();
    private boolean asked;
    /** The style of this look, made once. */
    private Look styled;
    private Style style;

    Looks(Path folder) {
        this.folder = folder;
        this.now = new ReadOnlyObjectWrapper<>(read());
    }

    /** The one of this computer. */
    public static synchronized Looks shared() {
        if (shared == null) {
            shared = new Looks(Path.of(System.getProperty("user.home"), ".kubo"));
        }
        return shared;
    }

    private Path file() {
        return folder.resolve("look.json");
    }

    private Look read() {
        try {
            if (Files.exists(file())) {
                Look its = mapper.readValue(file().toFile(), Look.class);
                // Its picture may have been removed by hand.
                return !its.image().isEmpty() && !Files.isRegularFile(folder.resolve(its.image())) ? its.image("").on(its.backdrop().equals(Drop.IMAGE.key())
                        ? Drop.KUBO : Drop.of(its.backdrop())) : its;
            }
        } catch (IOException | RuntimeException e) {
            LOG.log(System.Logger.Level.WARNING, "The look was not read, the first one is shown", e);
        }
        return Look.FIRST;
    }

    public ReadOnlyObjectProperty<Look> nowProperty() {
        return now.getReadOnlyProperty();
    }

    public Look now() {
        return now.get();
    }

    /** The colour of the theme: the one that was picked, or the one that goes with the picture. */
    public Color ink() {
        return ink(now.get());
    }

    /** What everything that follows the look is drawn with. */
    public Style style() {
        Look its = now.get();
        if (style == null || !its.equals(styled)) {
            styled = its;
            style = Drop.of(its.backdrop()).style(ink(its), its.coloured());
        }
        return style;
    }

    /** Gives a window the colours and the letters of the look, for what is of the class "dressed" in it, each time another one is chosen too. */
    public void follow(Scene scene) {
        String[] sheet = {null};
        ChangeListener<Look> dress = (observable, before, chosen) -> {
            scene.getStylesheets().remove(sheet[0]);
            sheet[0] = style().sheet();
            scene.getStylesheets().add(sheet[0]);
        };
        scene.getProperties().put(Looks.class, dress);
        now.addListener(new WeakChangeListener<>(dress));
        dress.changed(now, null, now.get());
    }

    static Color ink(Look look) {
        return look.ink().isEmpty() ? Drop.of(look.backdrop()).ink() : Color.web(look.ink());
    }

    /** Whether what stands on this colour has to be dark to be seen. */
    public static boolean light(Color ink) {
        return 0.2126 * ink.getRed() + 0.7152 * ink.getGreen() + 0.0722 * ink.getBlue() > 0.62;
    }

    /** Shown at once, and kept. */
    void change(Look look) {
        show(look);
        keep();
    }

    /** Shown at once, not kept yet: what is still being slid. */
    public void show(Look look) {
        now.set(look);
    }

    void keep() {
        try {
            Files.createDirectories(folder);
            Path next = folder.resolve("look.json.new");
            mapper.writerWithDefaultPrettyPrinter().writeValue(next.toFile(), now.get());
            Files.move(next, file(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            LOG.log(System.Logger.Level.WARNING, "The look was not kept", e);
        }
    }

    // The user's own picture

    /** Read the first time it is asked for; null until then, and while there is none. */
    ReadOnlyObjectProperty<Image> imageProperty() {
        if (!asked && !now.get().image().isEmpty()) {
            asked = true;
            Path its = folder.resolve(now.get().image());
            work(() -> {
                Image read = Pictures.read(its);
                Platform.runLater(() -> image.set(read));
            }, done -> { });
        }
        return image.getReadOnlyProperty();
    }

    /**
     * Takes this file as the picture: a copy of it is kept, so that the file itself may go.
     *
     * @param done told whether it could be read, on the JavaFX thread
     */
    void take(Path file, Consumer<Boolean> done) {
        work(() -> {
            Image read = Pictures.read(file);
            Files.createDirectories(folder);
            String name = NAME + "." + Pictures.end(file);
            Path next = folder.resolve(name + ".new");
            Files.copy(file, next, StandardCopyOption.REPLACE_EXISTING);
            Files.move(next, folder.resolve(name), StandardCopyOption.REPLACE_EXISTING);
            // The one before it, when it was of another kind.
            try (DirectoryStream<Path> old = Files.newDirectoryStream(folder, NAME + ".*")) {
                for (Path one : old) {
                    if (!one.getFileName().toString().equals(name)) {
                        Files.deleteIfExists(one);
                    }
                }
            }
            Platform.runLater(() -> {
                asked = true;
                image.set(read);
                change(now.get().image(name));
            });
        }, done);
    }

    /** Whether the user's own picture moves. */
    boolean moving() {
        return Pictures.moves(Path.of(now.get().image().isEmpty() ? "none" : now.get().image()));
    }

    private interface Work {
        void run() throws IOException;
    }

    private static void work(Work work, Consumer<Boolean> done) {
        Thread thread = new Thread(() -> {
            boolean well = true;
            try {
                work.run();
            } catch (IOException | RuntimeException e) {
                well = false;
                LOG.log(System.Logger.Level.INFO, "The picture was not read", e);
            }
            boolean so = well;
            Platform.runLater(() -> done.accept(so));
        }, "kubo-wallpaper");
        thread.setDaemon(true);
        thread.start();
    }
}
