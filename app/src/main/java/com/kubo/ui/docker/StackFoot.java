package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.ComposeCommands.Order;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.Mount;
import com.kubo.model.docker.Stack;
import com.kubo.model.docker.Stack.Access;
import com.kubo.model.docker.Stack.Service;
import com.kubo.model.docker.Stack.Tool;
import com.kubo.ui.ActionPreview;
import com.kubo.ui.ActionPreview.Verb;
import com.kubo.ui.Glyph;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Region;

/**
 * What can be asked of a stack as it is now. A button is there when it would do something: "apply the file" only when the server no
 * longer matches the file, "start" only when something is down.
 */
final class StackFoot extends FlowPane {

    private String drawnFor = "";

    StackFoot() {
        super(16, 6);
        setAlignment(Pos.CENTER_LEFT);
        getStyleClass().add("route-foot");
        setMinHeight(Region.USE_PREF_SIZE);
    }

    /**
     * @param stack   as last read, or null while it is read for the first time
     * @param own     its containers
     * @param earlier the images it had before the last update are still known
     * @param working something is being done to it: nothing else can be asked
     * @param waiting how many changes made in its settings are not applied yet
     */
    void show(Stack stack, List<Box> own, StackHands hands, boolean earlier, boolean working, int waiting) {
        setDisable(working || hands == null);
        int up = (int) own.stream().filter(one -> one.container().state().isRunning()).count();
        String now = stack == null ? "" : stack.name() + stack.access() + stack.tool() + stack.problem() + own.size() + "/" + up
                + stack.drifted().stream().map(one -> one.name() + one.fit()).collect(Collectors.joining()) + earlier + waiting;
        if (now.equals(drawnFor)) {
            return;
        }
        drawnFor = now;
        getChildren().clear();
        if (stack == null) {
            return;
        }
        List<Service> drifted = stack.drifted();
        boolean compose = stack.tool() != Tool.NONE;
        int services = Math.max(1, stack.services().size());
        if (stack.canApply()) {
            if (own.isEmpty()) {
                key(t("start"), () -> scene(Verb.START, stack, services), () -> hands.order(stack, Order.APPLY));
            } else if (!drifted.isEmpty()) {
                key(t("apply the file"), () -> scene(Verb.RECREATE, stack, drifted.size()), () -> hands.order(stack, Order.APPLY));
            } else if (up < own.size()) {
                key(t("start"), () -> scene(Verb.START, stack, own.size() - up), () -> hands.order(stack, Order.APPLY));
            }
        } else if (!compose && up < own.size()) {
            add(t("start"), () -> scene(Verb.START, stack, own.size() - up), () -> hands.each(stack, "start"));
        }
        if (!own.isEmpty()) {
            getChildren().add(BoxFoot.word(com.kubo.i18n.Words.context("container", "log"), () -> hands.log(stack)));
        }
        if (stack.access() == Access.HERE && compose) {
            Button settings = BoxFoot.key(waiting == 0 ? t("settings") : t("settings") + "  " + waiting, () -> hands.settings(stack));
            if (waiting > 0) {
                settings.getStyleClass().add("route-waiting");
            }
            getChildren().add(0, settings);
        }
        if (stack.access() == Access.HERE || stack.access() == Access.CLOSED) {
            getChildren().add(BoxFoot.word(t("edit"), () -> hands.edit(stack)));
        }
        if (stack.canApply() && !own.isEmpty()) {
            add(t("update"), () -> scene(Verb.RECREATE, stack, services).says(t("replaces and cuts only what has a newer image")),
                    () -> hands.order(stack, Order.UPDATE));
        }
        if (earlier && stack.canApply() && !own.isEmpty()) {
            add(t("back to the version before"), () -> scene(Verb.RECREATE, stack, services)
                    .says(t("the image before comes back, cut while it starts")), () -> hands.goBack(stack));
        }
        if (up > 0) {
            // Compose restarts them all together, Docker alone one after the other.
            add(t("restart"), () -> scene(compose ? Verb.RESTART : Verb.RESTART_EACH, stack, up).named(own.stream()
                    .filter(one -> one.container().state().isRunning()).map(Box::called).toList()), () -> {
                        if (compose) {
                            hands.order(stack, Order.RESTART);
                        } else {
                            hands.each(stack, "restart");
                        }
                    });
            add(t("stop"), () -> scene(Verb.STOP, stack, up), () -> {
                if (compose) {
                    hands.order(stack, Order.STOP);
                } else {
                    hands.each(stack, "stop");
                }
            });
        }
        if (compose && !own.isEmpty()) {
            add(t("take down"), () -> takenDown(stack, own.size()), () -> hands.order(stack, Order.TAKE_DOWN)).getStyleClass().add("route-danger");
        }
    }

    private void key(String words, Supplier<ActionPreview.Scene> scene, Runnable act) {
        Button button = BoxFoot.key(words, act);
        ActionPreview.on(button, scene);
        getChildren().add(button);
    }

    private Button add(String words, Supplier<ActionPreview.Scene> scene, Runnable act) {
        Button button = BoxFoot.word(words, act);
        ActionPreview.on(button, scene);
        getChildren().add(button);
        return button;
    }

    /**
     * What an order would do to the stack: taken down, its file, its images, its folders and its volumes stay. A
     * container that is replaced loses the same things as one that is deleted.
     */
    static ActionPreview.Scene scene(Verb verb, Stack stack, int units) {
        boolean removed = verb == Verb.REMOVE;
        boolean replaced = verb == Verb.RECREATE;
        List<String> kept = new ArrayList<>(removed ? List.of(t("compose file"), t("images")) : List.of());
        if (removed || replaced) {
            kept.addAll(Leftovers.kept(stack.services().stream().flatMap(one -> one.mounts().stream()).toList()));
        }
        return ActionPreview.Scene.of(verb, stack.name(), Glyph.Kind.BOX).units(units, DockerWords::containers)
                .running(verb != Verb.START)
                .ports(stack.services().stream().flatMap(one -> one.ports().stream()).filter(port -> port.isPublished())
                        .map(port -> port.hostPort()).toList())
                .deleting(!removed && !replaced ? List.of() : units == 1 ? List.of(t("its log"), t("what it wrote inside"))
                        : List.of(t("their logs"), t("what they wrote inside")))
                .keeping(kept);
    }

    /** The whole stack taken down: its file makes its containers again when it is asked to. */
    static ActionPreview.Scene takenDown(Stack stack, int units) {
        return scene(Verb.REMOVE, stack, units).called(t("take down")).says(t("deleted, its file can start them again"));
    }

    /** What a stack taken down would not find again, or nothing. */
    static String lost(Stack stack) {
        return Leftovers.lost(stack.services().stream().filter(one -> one.mounts().stream().anyMatch(Mount::isNameless)).map(Service::name)
                .toList());
    }
}
