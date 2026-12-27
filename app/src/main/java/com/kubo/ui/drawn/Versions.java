package com.kubo.ui.drawn;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.Registry;
import com.kubo.docker.Shelf;
import java.io.IOException;
import java.util.List;
import java.util.function.Consumer;
import javafx.application.Platform;

/** The versions of an image, asked of the registry it comes from by this computer. */
public final class Versions {

    /** What is asked, which may take its time. */
    public interface Asking<T> {
        T ask() throws IOException;
    }

    private Versions() {
    }

    /** Those somebody may want: finished ones of the same make, the newest first. */
    public static void some(String image, Consumer<List<String>> got, Consumer<String> missed) {
        ask(() -> new Shelf(new Registry()).versions(image), got, missed);
    }

    /** All there are, of whatever kind. */
    public static void all(String image, Consumer<List<String>> got, Consumer<String> missed) {
        ask(() -> new Shelf(new Registry()).all(image), got, missed);
    }

    /** Out of the way of everything else. @param missed gets why nothing came, in words */
    public static <T> void ask(Asking<T> asking, Consumer<T> got, Consumer<String> missed) {
        Thread thread = new Thread(() -> {
            try {
                T found = asking.ask();
                Platform.runLater(() -> got.accept(found));
            } catch (IOException | RuntimeException e) {
                Platform.runLater(() -> missed.accept(why(e)));
            }
        }, "kubo-docker-shelf");
        thread.setDaemon(true);
        thread.start();
    }

    /** Why a registry said nothing. */
    public static String why(Exception e) {
        if (!(e instanceof Registry.Refused refused)) {
            return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        }
        return switch (refused.why()) {
            case PRIVATE -> t("its registry only answers those who sign in");
            case UNREACHABLE -> t("its registry does not answer");
            case BUSY -> t("its registry says it was asked too often, later");
            case ABSENT -> t("no such image");
        };
    }
}
