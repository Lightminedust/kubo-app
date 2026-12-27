package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.DockerService;
import com.kubo.docker.Draft;
import com.kubo.docker.EngineFile;
import com.kubo.docker.Jobs;
import com.kubo.docker.Overhaul;
import com.kubo.docker.Recipe;
import com.kubo.docker.Shift;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.ComposeFile.Log;
import com.kubo.model.docker.ComposeFile.Service;
import com.kubo.model.docker.Stack;
import com.kubo.model.docker.Yard;
import com.kubo.ui.Parts;
import com.kubo.ui.Pulse;
import com.kubo.ui.drawn.Versions;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.layout.StackPane;

/**
 * The workshop on the screen of the containers: one for each stack, and for each container started by hand, that was opened.
 *
 * <p>What was changed in one and not applied yet stays there for as long as the session lasts.
 */
final class Workshops {

    /** Where it stands on the screen. */
    interface Place {
        /** In the place of the map and of what is beside it. */
        void show(Node page);

        /** The map again. */
        void away();
    }

    /**
     * What was read of one before it is opened.
     *
     * @param stack  null for a container started by hand, whose {@code recipe} says how it was made
     * @param shut   whether there is a .env this account may not read
     * @param usual  what Docker does with a log nobody says anything of
     * @param why    why it cannot be opened, empty when it can
     */
    private record Read(Stack stack, Recipe recipe, List<Jobs.Text> files, Jobs.Text env, boolean shut, Log usual, String why) {
        static Read closed(String why) {
            return new Read(null, null, List.of(), null, false, null, why);
        }
    }

    private static final System.Logger LOG = System.getLogger(Workshops.class.getName());

    private final YardDesk desk;
    private final Place place;
    private final Map<String, One> all = new HashMap<>();
    /** What a registry said of an image is not asked twice. */
    private final Map<String, List<String>> tags = new HashMap<>();
    /** The one that is opened or on its way to be, empty for none. */
    private String wanted = "";
    private One open;

    Workshops(YardDesk desk, Place place) {
        this.desk = desk;
        this.place = place;
    }

    /** Whether one is on the screen. */
    boolean open() {
        return !wanted.isEmpty();
    }

    /** How many changes of a stack, or of a container started by hand, wait to be applied. */
    int waiting(String key) {
        One one = all.get(key);
        return one == null || !one.bench.draft().touched() ? 0 : Math.max(1, Shift.of(one.bench.draft()).size());
    }

    // Opening

    /** @param service the one that is looked at, null for the whole stack; @param instead what is opened when its files cannot be */
    void stack(String name, String service, Runnable instead) {
        read(name, () -> readStack(name), read -> new Files(name, read.stack()), name, service, instead);
    }

    /** One started by hand. @param instead what is opened when Docker does not say how it was made */
    void alone(Box box, Runnable instead) {
        read(key(box), () -> readAlone(box), read -> new Alone(box, read.recipe()), box.called(), box.called(), instead);
    }

    static String key(Box box) {
        return box.stack().isEmpty() ? "/" + box.name() : box.stack();
    }

    private void read(String key, java.util.function.Supplier<Read> read, java.util.function.Function<Read, One> made, String name, String service,
                      Runnable instead) {
        if (desk.docker() == null) {
            return;
        }
        wanted = key;
        StackPane waits = new StackPane(Pulse.waiting(t("reading")));
        waits.setAlignment(Pos.CENTER);
        place.show(waits);
        desk.reader().opened().execute(() -> {
            Read its;
            try {
                its = read.get();
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.WARNING, "Opening the workshop failed", e);
                its = Read.closed(Parts.lower(YardReader.reason(e)));
            }
            Read told = its;
            Platform.runLater(() -> {
                if (!wanted.equals(key)) {
                    return;
                }
                if (!told.why().isEmpty()) {
                    out();
                    desk.say(false, name + "  ·  " + told.why());
                    instead.run();
                    return;
                }
                opened(key, told, made, name, service);
            });
        });
    }

    private void opened(String key, Read read, java.util.function.Function<Read, One> made, String name, String service) {
        List<Jobs.Text> texts = new ArrayList<>(read.files());
        texts.add(read.env());
        One before = all.get(key);
        boolean same = before != null && before.bench.draft().read().equals(texts);
        if (before == null || !same && !before.bench.draft().touched()) {
            One fresh = made.apply(read);
            fresh.bench = new Bench(fresh, name, new Draft(read.files(), read.env(), read.shut()).usual(read.usual()));
            all.put(key, fresh);
            before = fresh;
            same = true;
        }
        open = before;
        before.bench.look(service);
        place.show(before.bench);
        if (!same) {
            // What was changed here was changed in another text: somebody has to choose.
            before.bench.stale(t("its file changed on the server since"), () -> {
                all.remove(key);
                opened(key, read, made, name, service);
            });
        }
    }

    private Read readStack(String name) {
        DockerService docker = desk.docker();
        Stack stack = docker.stack(name, desk.known(name));
        String why = stack.access() == Stack.Access.ELSEWHERE ? t("its file is not on this server")
                : stack.access() == Stack.Access.CLOSED ? t("its file is closed to this account")
                : stack.files().isEmpty() || stack.access() == Stack.Access.UNKNOWN ? t("no file known")
                : stack.tool() == Stack.Tool.NONE ? t("no compose on this server") : "";
        if (!why.isEmpty()) {
            return Read.closed(why);
        }
        List<Jobs.Text> files = new ArrayList<>();
        for (String path : stack.files()) {
            String text = docker.text(path);
            if (text == null) {
                return Read.closed(t("its file is closed to this account"));
            }
            files.add(new Jobs.Text(path, text));
        }
        String env = stack.envFiles().isEmpty() ? stack.folder() + "/.env" : stack.envFiles().get(stack.envFiles().size() - 1);
        String values = docker.text(env);
        return new Read(stack, null, files, new Jobs.Text(env, values), values == null && docker.there(env), usual(), "");
    }

    private Log usual() {
        String text = desk.docker().text(EngineFile.PATH);
        return text == null ? null : EngineFile.of(text).log();
    }

    private Read readAlone(Box box) {
        // By its name: made again since the map was read, it has another number.
        Recipe recipe = desk.docker().recipe(box.name(), "");
        if (recipe == null) {
            return Read.closed(t("docker does not say how it was made"));
        }
        if (recipe.passing()) {
            return Read.closed(t("made to go away once it stops"));
        }
        return new Read(null, recipe, List.of(new Jobs.Text("", recipe.compose(recipe.image().isEmpty() ? box.facts().image() : recipe.image(),
                box.called()))), new Jobs.Text("", null), false,
                usual(), "");
    }

    // On the screen

    /** The containers were read again. */
    void read() {
        if (open != null) {
            open.bench.read();
        }
    }

    /** One step back: from a container to its stack, from there to the map. */
    void back() {
        if (open == null) {
            out();
        } else {
            open.bench.back();
        }
    }

    void out() {
        wanted = "";
        open = null;
        place.away();
    }

    /** A workshop and what it is of. */
    private abstract class One implements Bench.Host {
        private Bench bench;

        abstract Overhaul overhaul(Draft draft);

        /** The container of one of its services, or null. */
        abstract Box box(String service);

        @Override
        public Yard yard() {
            return desk.yard();
        }

        @Override
        public Map<String, String> newer(Draft draft) {
            Map<String, String> newer = new HashMap<>();
            for (Service its : draft.file().services()) {
                Box box = box(its.name());
                var found = box == null || !box.facts().image().equals(its.image()) ? null : desk.reader().news().of(box);
                if (found != null && !found.next().isEmpty()) {
                    newer.put(its.name(), found.next());
                }
            }
            return newer;
        }

        @Override
        public double[] busy(String service) {
            Box box = box(service);
            return box == null ? new double[0] : desk.reader().busy(box);
        }

        @Override
        public void tags(String image, Consumer<List<String>> got, Consumer<String> missed) {
            String program = Box.program(image) + "/" + image.replaceFirst(":[^:/]*$", "");
            List<String> known = tags.get(program);
            if (known != null) {
                got.accept(known);
                return;
            }
            Versions.ask(() -> desk.docker().shelf().versions(image), found -> {
                tags.put(program, found);
                got.accept(found);
            }, missed);
        }

        @Override
        public void add(Bench bench) {
            AddSheet[] sheet = new AddSheet[1];
            sheet[0] = new AddSheet(bench, (image, got, missed) -> Versions.ask(() -> desk.docker().shelf().inside(image), got, missed), () ->
                    desk.hide(sheet[0]));
            desk.show(sheet[0]);
        }

        @Override
        public void versions(String image, Consumer<List<String>> got, Consumer<String> missed) {
            Versions.ask(() -> desk.docker().shelf().all(image), got, missed);
        }

        @Override
        public Runnable engine() {
            return !desk.mayRoot() ? null : () -> desk.asRoot(() -> desk.edit(EngineFile.PATH, () -> desk.reader().opened().execute(() -> {
                Log now = Workshops.this.usual();
                Platform.runLater(() -> {
                    bench.usual(now);
                });
            })));
        }

        @Override
        public boolean around() {
            return true;
        }

        @Override
        public String outside() {
            return t("all the containers");
        }

        @Override
        public String verb() {
            return bench != null && overhaul(bench.draft()).quiet() ? t("save") : t("apply");
        }

        @Override
        public void apply(Bench bench) {
            bench.draft().rest();
            desk.show(new ApplySheet(desk, () -> overhaul(bench.draft()), bench::kept));
        }

        @Override
        public void out() {
            Workshops.this.out();
        }
    }

    /** Only for the previews. */
    Bench fill(Stack stack, List<Jobs.Text> files, Jobs.Text env, String service) {
        wanted = stack.name();
        opened(stack.name(), new Read(stack, null, files, env, false, null, ""), read -> new Files(stack.name(), stack), stack.name(), service);
        return open.bench;
    }

    private final class Files extends One {
        private final String name;
        private final Stack stack;

        Files(String name, Stack stack) {
            this.name = name;
            this.stack = stack;
        }

        @Override
        Overhaul overhaul(Draft draft) {
            return new Overhaul(desk.yard(), stack, draft);
        }

        @Override
        Box box(String service) {
            return desk.yard().of(name).stream().filter(one -> one.container().service().equals(service)).findFirst().orElse(null);
        }
    }

    private final class Alone extends One {
        private final Box box;
        private final Recipe recipe;

        Alone(Box box, Recipe recipe) {
            this.box = box;
            this.recipe = recipe;
        }

        /** Made again, it is another container of the same name. */
        private Box now() {
            Box its = desk.yard().named(box.name());
            return its == null ? box : its;
        }

        @Override
        Overhaul overhaul(Draft draft) {
            return Overhaul.alone(desk.yard(), now(), recipe, draft);
        }

        @Override
        Box box(String service) {
            return now();
        }

        @Override
        public Board board(String name, Draft draft) {
            return Board.alone(now(), draft, yard(), newer(draft));
        }

        /** What it is made by is another recipe from now on: it is read again, and stays open. */
        @Override
        public void apply(Bench bench) {
            bench.draft().rest();
            desk.show(new ApplySheet(desk, () -> overhaul(bench.draft()), () -> {
                all.remove(key(box));
                alone(box, () -> { });
            }));
        }
    }
}
