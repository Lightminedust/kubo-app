package com.kubo.ui.docker;

import static com.kubo.ui.files.ScreenDriver.drawn;
import static com.kubo.ui.files.ScreenDriver.fieldOf;
import static com.kubo.ui.files.ScreenDriver.find;

import com.kubo.model.docker.Stack;
import com.kubo.model.network.Way;
import java.util.List;
import javafx.scene.Parent;

/** What the Docker screen holds behind its drawings, for the tests of the other screens. */
public final class DockerEyes {

    private DockerEyes() {
    }

    private static Object of(Parent window, String field) {
        try {
            return fieldOf(find(window, "DockerScope"), field);
        } catch (ReflectiveOperationException changed) {
            throw new IllegalStateException(changed);
        }
    }

    /** The stack that is chosen, as its file and Docker tell it; null while no screen is there or nothing was read. */
    public static Stack stack(Parent window) {
        return find(window, "DockerScope") == null ? null : ((StackWork) of(window, "stacks")).known((String) of(window, "openStack"));
    }

    /** The names people type that lead to a container. */
    public static List<Way> ways(Parent window) {
        return ((YardReader) of(window, "reader")).yard().ways();
    }

    /** The stacks that have a file and nothing running. */
    public static List<Stack> asleep(Parent window) {
        return ((YardReader) of(window, "reader")).yard().asleep();
    }

    /** Nothing is being done to a stack or to a container. */
    public static boolean idle(Parent window) {
        return !((StackWork) of(window, "stacks")).working((String) of(window, "openStack")) && !((YardJobs) of(window, "jobs")).running();
    }

    /** The words of the panel of a stack. */
    public static List<String> told(Parent window) {
        return drawn(window, "StackRoute");
    }
}
