package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.docker.ComposeCommands;
import com.kubo.docker.ComposeCommands.Doing;
import com.kubo.docker.ComposeCommands.Order;
import com.kubo.docker.DockerService;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.Moment;
import com.kubo.model.docker.Stack;
import com.kubo.ui.Parts;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import javafx.application.Platform;

/** What is known of each stack, read from its files when it is looked at, and what is done to a whole one, with Compose. */
final class StackWork {

    /** Told on the window's own thread. */
    interface Screen {

        void withRoot(Runnable go, Runnable refused);

        /** A stack was read, or something moved in one. */
        void changed(String stack);

        /** Compose begins on it: what it says is shown from here on. */
        void composing(String stack, String first);

        void line(String line, boolean wrong);

        void busy(int by, String what);

        void say(boolean good, String words);

        /** It is over: everything is read again. */
        void over(String stack);
    }

    private static final System.Logger LOG = System.getLogger(StackWork.class.getName());

    private final DockerService docker;
    private final YardReader reader;
    private final Screen screen;
    private final Map<String, Stack> read = new LinkedHashMap<>();
    /** The images each had before the last update from here, so that it can be undone. */
    private final Map<String, Map<String, String>> earlier = new LinkedHashMap<>();
    private final Map<String, Doing> doing = new LinkedHashMap<>();
    private String working = "";
    private String reading = "";
    /** Asked for while another reading was out: that one may have begun before the file changed. */
    private String next = "";
    private boolean closed;

    StackWork(DockerService docker, YardReader reader, Screen screen) {
        this.docker = docker;
        this.reader = reader;
        this.screen = screen;
    }

    void close() {
        closed = true;
    }

    /** As last read, null before that. */
    Stack stack(String name) {
        return read.get(name);
    }

    /** What is known of it without reading anything. */
    Stack known(String name) {
        Stack asleep = reader.asleep(name);
        return asleep != null ? asleep : read.get(name);
    }

    boolean reading(String name) {
        return reading.equals(name);
    }

    /** Something is being done to it. */
    boolean working(String name) {
        return !working.isEmpty() && working.equals(name);
    }

    /** What Compose is at with each of its services, empty when it is at none. */
    Map<String, Doing> doing(String name) {
        return working(name) ? Map.copyOf(doing) : Map.of();
    }

    boolean earlier(String name) {
        return earlier.containsKey(name);
    }

    /** Reads it from its files; one at a time, and the last one asked for meanwhile right after. */
    void read(String name) {
        if (docker == null || name.isEmpty()) {
            return;
        }
        if (!reading.isEmpty()) {
            next = name;
            return;
        }
        reading = name;
        Stack known = known(name);
        reader.opened().execute(() -> {
            Stack answer = null;
            String trouble = null;
            try {
                answer = docker.stack(name, known);
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.WARNING, "Reading a stack failed", e);
                trouble = YardReader.reason(e);
            }
            Stack now = answer;
            String why = trouble;
            Platform.runLater(() -> {
                String then = next;
                reading = "";
                next = "";
                if (closed) {
                    return;
                }
                if (now != null) {
                    read.put(name, now);
                } else {
                    screen.say(false, name + "  ·  " + why);
                }
                screen.changed(name);
                read(then);
            });
        });
    }

    /** The containers were read again: one that no longer has the same ones is read again too. */
    void follow(String name) {
        Stack stack = read.get(name);
        if (stack == null) {
            read(name);
            return;
        }
        List<String> now = reader.yard().of(name).stream().map(Box::id).sorted().toList();
        List<String> then = stack.services().stream().flatMap(one -> one.containers().stream()).sorted().toList();
        if (!working(name) && !now.equals(then)) {
            read(name);
        }
    }

    void forget(String name) {
        read.remove(name);
    }

    // Orders

    static String words(Order order) {
        return switch (order) {
            case APPLY -> t("start");
            case UPDATE -> t("update");
            case RESTART -> t("restart");
            case STOP -> t("stop");
            case TAKE_DOWN -> t("take down");
        };
    }

    void order(Stack stack, Order order) {
        start(stack, order == Order.APPLY && !reader.yard().of(stack.name()).isEmpty() ? t("apply the file") : words(order),
                line -> docker.order(stack, order, line), after -> {
                    if (order == Order.TAKE_DOWN && !stack.files().isEmpty() && stack.access() == Stack.Access.HERE) {
                        reader.takenDown(Stack.asleep(stack.name(), stack.folder(), stack.files()));
                    }
                    if (order == Order.UPDATE && after != null) {
                        told(stack, after);
                    }
                });
    }

    void each(Stack stack, String verb) {
        List<String> ids = stack.services().stream().flatMap(service -> service.containers().stream()).toList();
        start(stack, verb.equals("start") ? t("start") : verb.equals("stop") ? t("stop") : t("restart"), line -> docker.each(verb, ids),
                after -> { });
    }

    void goBack(Stack stack) {
        Map<String, String> before = earlier.getOrDefault(stack.name(), Map.of());
        start(stack, t("back to the version before"), line -> docker.goBack(stack, before, line), after -> earlier.remove(stack.name()));
    }

    /** Which services an update gave a new image, kept so that it can be undone. */
    private void told(Stack before, Stack after) {
        Map<String, String> images = new LinkedHashMap<>();
        List<String> names = new ArrayList<>();
        for (Stack.Service was : before.services()) {
            after.services().stream().filter(now -> now.name().equals(was.name()) && !was.imageId().isEmpty() && !now.imageId().isEmpty()
                    && !now.imageId().equals(was.imageId())).findFirst().ifPresent(now -> {
                        names.add(now.name());
                        reader.note(new Moment(Instant.now(), Moment.What.UPDATED, now.name(), before.name(), t("new image"), 0));
                        if (now.image().equals(was.image())) {
                            images.put(was.image(), was.imageId());
                        }
                    });
        }
        if (images.isEmpty()) {
            earlier.remove(before.name());
        } else {
            earlier.put(before.name(), Map.copyOf(images));
        }
        screen.say(true, before.name() + "  ·  " + (names.isEmpty() ? t("already up to date") : t("new image: {0}", String.join(", ", names))));
    }

    /**
     * Does something to a whole stack, on a thread of its own: an image can take minutes to arrive, and the screen goes on reading meanwhile.
     *
     * @param after given the stack as read once it is over, when it went well; null when it could not be read
     */
    private void start(Stack stack, String what, Function<Consumer<String>, CommandEntry> call, Consumer<Stack> after) {
        if (docker == null || !working.isEmpty()) {
            return;
        }
        screen.withRoot(() -> {
            String name = stack.name();
            working = name;
            doing.clear();
            reader.working(name);
            screen.busy(+1, what + "  " + name);
            screen.composing(name, what + "  " + name);
            screen.changed(name);
            Thread thread = new Thread(() -> {
                CommandEntry result = call.apply(line -> Platform.runLater(() -> heard(stack, line)));
                Stack then = null;
                try {
                    then = result.success() ? docker.stack(name, stack) : null;
                } catch (RuntimeException e) {
                    LOG.log(System.Logger.Level.WARNING, "Reading a stack failed", e);
                }
                Stack now = then;
                Platform.runLater(() -> over(stack, what, result, now, after));
            }, "kubo-compose");
            thread.setDaemon(true);
            thread.start();
        }, () -> { });
    }

    /** One line of Compose: kept as it is, and what it says of a service shown on the service. */
    private void heard(Stack stack, String line) {
        if (closed || line.isBlank() || line.contains("level=warning")) {
            return;
        }
        ComposeCommands.Step step = ComposeCommands.step(line);
        screen.line(line.strip().replaceAll("\\s{2,}", "  "), step != null && step.doing() == Doing.FAILED);
        String service = step == null ? "" : stack.serviceOf(step.name());
        if (!service.isEmpty()) {
            doing.put(service, step.doing());
            screen.changed(stack.name());
        }
    }

    private void over(Stack stack, String what, CommandEntry result, Stack now, Consumer<Stack> after) {
        if (closed) {
            return;
        }
        working = "";
        doing.clear();
        reader.working("");
        screen.busy(-1, null);
        if (now != null) {
            read.put(stack.name(), now);
        } else {
            read.remove(stack.name());
        }
        if (result.success()) {
            screen.say(true, stack.name() + "  ·  " + t("{0}: done", what));
            after.accept(now);
        } else {
            String why = refusal(result);
            screen.line(why, true);
            screen.say(false, stack.name() + "  ·  " + why);
        }
        screen.over(stack.name());
    }

    /** Why Compose gave up: its last line, once the ones about each service are left out. */
    private static String refusal(CommandEntry entry) {
        String last = "";
        for (String line : (entry.output() + "\n" + entry.error()).split("\\R")) {
            if (!line.isBlank() && !line.contains("level=warning") && ComposeCommands.step(line) == null) {
                last = line.strip();
            }
        }
        return last.isEmpty() ? DockerWords.problem(entry) : Parts.lower(ComposeCommands.said(last));
    }

    // Previews

    void fill(Stack stack, Map<String, Doing> steps, boolean before) {
        read.put(stack.name(), stack);
        if (!steps.isEmpty()) {
            working = stack.name();
            doing.putAll(steps);
        }
        if (before) {
            earlier.put(stack.name(), Map.of("", ""));
        }
    }
}
