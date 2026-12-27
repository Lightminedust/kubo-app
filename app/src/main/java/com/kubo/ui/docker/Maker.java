package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.conf.LineDiff;
import com.kubo.docker.ComposeEdit;
import com.kubo.docker.DockerService;
import com.kubo.docker.Jobs;
import com.kubo.docker.Recipe;
import com.kubo.docker.Remake;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.Stack;
import com.kubo.model.docker.Yard;
import com.kubo.ui.Parts;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.Executor;
import javafx.application.Platform;

/** Gets a container ready to be made again: reads what it was made by, says what stands in the way, and writes what is wished in it. */
final class Maker {

    /**
     * What would be done.
     *
     * @param change null when it cannot be done
     * @param lines  what changes in the files, without what stays
     * @param file   the file that changes, empty for one that has none
     * @param why    why it cannot be done, empty when it can
     */
    record Planned(Jobs.Change change, List<LineDiff.Line> lines, String file, String why) {
    }

    private final DockerService docker;
    private final Executor worker;
    private final Box box;
    private Stack stack;
    private List<Jobs.Text> files = List.of();
    private Recipe recipe;
    private String trouble = "";
    private boolean ready;

    Maker(DockerService docker, Executor worker, Box box) {
        this.docker = docker;
        this.worker = worker;
        this.box = box;
    }

    /** It belongs to a stack, whose file says how it is made. */
    boolean byFile() {
        return !box.stack().isEmpty();
    }

    boolean ready() {
        return ready;
    }

    /** Why it cannot be made again from here, empty when it can. */
    String trouble() {
        return trouble;
    }

    /** The file somebody can change by hand instead, empty when there is none to be read. */
    String file() {
        return stack == null || stack.access() == Stack.Access.ELSEWHERE ? "" : stack.file();
    }

    Stack stack() {
        return stack;
    }

    Recipe recipe() {
        return recipe;
    }

    /** Reads what is needed, and tells when it is there. */
    void prepare(Yard yard, Stack known, Runnable done) {
        if (docker == null) {
            done.run();
            return;
        }
        List<Box> sharing = byFile() ? List.of() : Remake.sharing(yard, box);
        worker.execute(() -> {
            try {
                if (byFile()) {
                    readFiles(known);
                } else {
                    recipe = docker.recipe(box.id(), box.facts().imageId());
                    trouble = recipe == null ? t("docker does not say how it was made") : recipe.passing() ? t("made to go away once it stops")
                            : sharing.isEmpty() ? "" : t("{0} uses its network", String.join(", ", sharing.stream().map(Box::called).toList()));
                }
            } catch (RuntimeException e) {
                trouble = Parts.lower(YardReader.reason(e));
            }
            Platform.runLater(() -> {
                ready = true;
                done.run();
            });
        });
    }

    private void readFiles(Stack known) {
        stack = docker.stack(box.stack(), known);
        trouble = why(stack, box.container().service());
        if (!trouble.isEmpty()) {
            return;
        }
        List<Jobs.Text> read = new ArrayList<>();
        for (String path : stack.files()) {
            String text = docker.text(path);
            if (text == null) {
                trouble = t("its file is closed to this account");
                return;
            }
            read.add(new Jobs.Text(path, text));
        }
        files = List.copyOf(read);
    }

    /** What keeps Compose from making one of a stack again, empty when nothing does. */
    static String why(Stack stack, String service) {
        if (stack.access() == Stack.Access.ELSEWHERE) {
            return t("its file is not on this server");
        }
        if (stack.access() == Stack.Access.CLOSED) {
            return t("its file is closed to this account");
        }
        if (stack.files().isEmpty() || stack.access() == Stack.Access.UNKNOWN) {
            return t("no file known");
        }
        if (stack.tool() == Stack.Tool.NONE) {
            return t("no compose on this server");
        }
        if (!stack.problem().isEmpty()) {
            return t("compose refuses the file") + ": " + stack.problem();
        }
        return stack.services().stream().anyMatch(one -> one.name().equals(service) && one.fit() == Stack.Fit.DROPPED) ? t("no longer in its file")
                : stack.services().stream().anyMatch(one -> one.name().equals(service) && one.fit() == Stack.Fit.OTHER_FILE)
                ? t("it comes from another file") : "";
    }

    /**
     * @param services those that change with it, by their names in the file; only used for one of a stack
     * @param back     whether what was there comes back when the new one does not hold
     */
    Planned plan(Yard yard, Collection<String> services, List<Remake.Wish> wishes, List<Jobs.Copy> copies, boolean back) {
        if (!trouble.isEmpty()) {
            return new Planned(null, List.of(), "", trouble);
        }
        if (byFile()) {
            try {
                List<Jobs.Text> written = Remake.written(files, services, wishes);
                List<LineDiff.Line> lines = new ArrayList<>();
                for (Jobs.Text one : written) {
                    String before = files.stream().filter(file -> file.path().equals(one.path())).findFirst().orElseThrow().content();
                    LineDiff.of(before, one.content()).stream().filter(line -> line.change() != LineDiff.Change.SAME).forEach(lines::add);
                }
                return new Planned(Remake.byFile(yard, stack, box, services, written, wishes, copies, back), lines, written.isEmpty() ? ""
                        : written.get(0).path(), "");
            } catch (ComposeEdit.Refused refused) {
                return new Planned(null, List.of(), "", why(refused));
            }
        }
        if (recipe == null) {
            return new Planned(null, List.of(), "", "");
        }
        return new Planned(Remake.byHand(box, recipe.copy(), wishes, copies, back), List.of(), "", "");
    }

    /** Why a file is left as it is. */
    static String why(ComposeEdit.Refused refused) {
        return switch (refused.why()) {
            case NO_SERVICE -> t("no longer in its file");
            case VARIABLE -> t("the file takes it from a variable");
            case SHAPE -> t("written another way in the file, to be changed by hand");
            case ABSENT -> t("not found in the file");
            case CLOSED -> t("{0} is closed to this account", refused.getMessage());
        };
    }

    // Previews

    void fill(Stack its, List<Jobs.Text> texts, Recipe told) {
        stack = its;
        files = List.copyOf(texts);
        recipe = told;
        ready = true;
    }
}
