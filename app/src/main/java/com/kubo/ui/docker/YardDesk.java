package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.docker.ComposeCommands.Order;
import com.kubo.docker.DockerCommands;
import com.kubo.docker.DockerService;
import com.kubo.docker.Jobs;
import com.kubo.docker.Overhaul;
import com.kubo.docker.Versions;
import com.kubo.i18n.Words;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.ContainerState;
import com.kubo.model.docker.DockerNetwork;
import com.kubo.model.docker.Moment;
import com.kubo.model.docker.Mount;
import com.kubo.model.docker.PortMapping;
import com.kubo.model.docker.Stack;
import com.kubo.model.docker.Trouble;
import com.kubo.model.docker.Yard;
import com.kubo.ui.ActionPreview;
import com.kubo.ui.Parts;
import com.kubo.ui.Sheet;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;

/** Opens the windows of the Docker screen and sends what they ask for. What is only looked at is left to the screen. */
abstract class YardDesk implements YardHands, StackHands {

    /** Null in the previews. */
    private final DockerService docker;
    private final YardReader reader;
    private final StackWork stacks;
    private final YardJobs jobs;
    /** The window of all the versions, told of each answer as it comes. */
    private VersionsSheet versions;
    private ContextMenu menu;

    YardDesk(DockerService docker, YardReader reader, StackWork stacks, YardJobs jobs) {
        this.docker = docker;
        this.reader = reader;
        this.stacks = stacks;
        this.jobs = jobs;
    }

    // What the screen does

    abstract void withRoot(Runnable go, Runnable refused);

    /** Whether this account can become root at all. */
    abstract boolean mayRoot();

    /** What only root may do, even where the account speaks to Docker by itself. */
    abstract void asRoot(Runnable go);

    /** Over the screen, and over the window that is there already. */
    abstract void show(Node card);

    /** Puts away the window on top. */
    abstract void hide();

    /** Puts this one away, when it is still there. */
    abstract void hide(Node card);

    abstract void say(boolean good, String words);

    abstract void busy(int by, String what);

    /** Everything is read again. */
    abstract void refresh();

    abstract void edit(String path, Runnable after);

    abstract void browse(String url);

    /** Something is being done to it, or no longer. */
    abstract void making(Box box, boolean on);

    /** Where a menu is shown. */
    abstract Node owner();

    // What the windows need

    YardReader reader() {
        return reader;
    }

    DockerService docker() {
        return docker;
    }

    YardJobs jobs() {
        return jobs;
    }

    Yard yard() {
        return reader.yard();
    }

    Stack known(String stack) {
        return stack.isEmpty() ? null : stacks.known(stack);
    }

    Maker maker(Box box) {
        return new Maker(docker, reader.opened(), box);
    }

    void edit(String path) {
        edit(path, this::refresh);
    }

    void note(Moment moment) {
        reader.note(moment);
    }

    Moment moment(Moment.What what, Box box, String said, long count) {
        return new Moment(Instant.now(), what, box.called(), box.stack(), said, count);
    }

    /** Where what is new in an image is written, told only when that is known. */
    void notes(Box box, Consumer<String> take) {
        reader.local(box, its -> {
            String notes = Versions.notes(its.source());
            if (!notes.isEmpty()) {
                take.accept(notes);
            }
        });
    }

    /** Runs something that takes a while on the server, step by step. */
    void job(String what, String script, String plain, Consumer<Jobs.Told> onStep, Consumer<YardJobs.Outcome> onEnd) {
        if (docker == null) {
            return;
        }
        busy(+1, what);
        jobs.run(script, plain, onStep, outcome -> {
            busy(-1, null);
            onEnd.accept(outcome);
            reader.unmeasured();
            refresh();
        });
    }

    /** Has a container made again. */
    void make(Box box, Jobs.Change change, Consumer<Jobs.Told> onStep, Consumer<YardJobs.Outcome> onEnd) {
        making(box, true);
        reader.working(box.stack());
        job(box.called(), Jobs.change(change), Jobs.plain(change), onStep, outcome -> {
            making(box, false);
            reader.working("");
            stacks.forget(box.stack());
            onEnd.accept(outcome);
        });
    }

    /**
     * Has the changes of a whole stack written and applied, once it is sure that its files are still those they were made in.
     *
     * @param refused told why nothing was sent
     */
    void overhaul(Overhaul all, Jobs.Change change, Consumer<Jobs.Told> onStep, Consumer<YardJobs.Outcome> onEnd, Consumer<String> refused) {
        if (docker == null) {
            return;
        }
        reader.opened().execute(() -> {
            String why = null;
            try {
                for (Jobs.Text one : all.alone() ? List.<Jobs.Text>of() : all.draft().read()) {
                    String now = docker.text(one.path());
                    if (!java.util.Objects.equals(now, one.content())) {
                        why = t("{0} changed on the server since", one.path().substring(one.path().lastIndexOf('/') + 1));
                    }
                }
            } catch (RuntimeException e) {
                why = Parts.lower(YardReader.reason(e));
            }
            String problem = why;
            Platform.runLater(() -> {
                if (problem != null) {
                    refused.accept(problem);
                    return;
                }
                String stack = all.alone() ? "" : all.name();
                all.cut().forEach(one -> making(one, true));
                reader.working(stack);
                job(all.name(), Jobs.change(change), Jobs.plain(change), onStep, outcome -> {
                    all.cut().forEach(one -> making(one, false));
                    reader.working("");
                    stacks.forget(stack);
                    onEnd.accept(outcome);
                });
            });
        });
    }

    /**
     * Sends what a window asked for: the window hears of a refusal, the screen of the rest.
     *
     * @param moment what is written down once it is done, null for nothing
     */
    void send(Node card, String what, Supplier<CommandEntry> call, String told, Moment moment, Consumer<String> done) {
        if (docker == null) {
            return;
        }
        withRoot(() -> reader.send(what, call, entry -> {
            if (!entry.success()) {
                String why = DockerWords.problem(entry);
                done.accept(why);
                say(false, why);
            } else {
                done.accept(null);
                hide(card);
                if (moment != null) {
                    note(moment);
                }
                long freed = DockerCommands.parseReclaimed(entry.output());
                say(true, freed > 0 ? told + "  ·  " + t("{0} freed", BoxWords.size(freed)) : told);
            }
            reader.unmeasured();
            refresh();
        }), () -> done.accept(t("needs root")));
    }

    /** Asks before it is sent. @param ask makes the window, given what its button does */
    void ask(java.util.function.Function<Consumer<Consumer<String>>, YardAsk> ask, String what, Supplier<CommandEntry> call, String told,
             Moment moment) {
        YardAsk[] card = new YardAsk[1];
        card[0] = ask.apply(done -> send(card[0], what, call, told, moment, done));
        show(card[0]);
    }

    /** Something else is known: the window that shows it is drawn again. */
    void changed() {
        if (versions != null) {
            versions.changed();
        }
    }

    // One container as it is

    @Override
    public void act(Box box, Verb verb) {
        String id = box.id();
        switch (verb) {
            case START -> order(box, t("start"), Moment.What.STARTED, () -> docker.start(id));
            case STOP -> order(box, t("stop"), Moment.What.STOPPED, () -> docker.stop(id));
            case RESTART -> order(box, t("restart"), Moment.What.STARTED, () -> docker.restart(id));
            case RESUME -> order(box, Words.context("container", "resume"), null, () -> docker.unpause(id));
            case DELETE -> delete(box);
        }
    }

    private void order(Box box, String verb, Moment.What what, Supplier<CommandEntry> call) {
        if (docker == null) {
            return;
        }
        withRoot(() -> {
            making(box, true);
            reader.send(verb + "  " + box.called(), call, entry -> {
                making(box, false);
                if (entry.success()) {
                    if (what != null) {
                        note(moment(what, box, reader.account(), 0));
                    }
                    say(true, box.called() + "  ·  " + t("{0}: done", verb));
                } else {
                    say(false, box.called() + "  ·  " + DockerWords.problem(entry));
                }
                refresh();
            });
        }, () -> say(false, t("needs root")));
    }

    private void delete(Box box) {
        String lost = box.data().stream().noneMatch(Mount::isNameless) ? "" : Leftovers.lost(List.of(box.called()));
        ask(go -> new YardAsk(t("delete {0}?", box.called()), t("delete"), true, go, this::hide)
                        .drawn(ActionPreview.picture(BoxFoot.scene(ActionPreview.Verb.REMOVE, box)))
                        .tell(box.stack().isEmpty() ? "" : t("its file makes it again the next time it is applied")).lose(lost).typed(box.called()),
                t("delete"), () -> docker.remove(box.id()), t("{0} deleted", box.called()), moment(Moment.What.GONE, box, reader.account(), 0));
    }

    @Override
    public void settings(Box box) {
        show(new LimitSheet(this, box, false, false));
    }

    @Override
    public void door(Box box, PortMapping port) {
        show(new PortSheet(this, box, port));
    }

    @Override
    public void openPort(Box box) {
        show(new PortSheet(this, box, null));
    }

    @Override
    public void plug(Box box) {
        PlugSheet sheet = new PlugSheet(this, box);
        show(sheet);
        networks(sheet::take, sheet::lose);
    }

    /** The networks there are, read now. */
    void networks(Consumer<List<DockerNetwork>> take, Consumer<String> lose) {
        if (docker == null) {
            return;
        }
        reader.opened().execute(() -> {
            try {
                List<DockerNetwork> all = docker.networks();
                Platform.runLater(() -> take.accept(all));
            } catch (RuntimeException e) {
                Platform.runLater(() -> lose.accept(YardReader.reason(e)));
            }
        });
    }

    @Override
    public void unplug(Box box, String network) {
        ask(go -> new YardAsk(t("unplug {0} from {1}?", box.called(), network), t("unplug"), true, go, this::hide)
                        .picture(PlugSheet.stops(yard(), box, network), List.of(YardStrip.Tie.cut(), YardStrip.Tie.of(BoxWords.colour(box))))
                        .tell(box.stack().isEmpty() ? "" : t("its file plugs it in again the next time it is applied")), t("unplug"),
                () -> docker.disconnect(network, box.name()), t("{0} unplugged", box.called()),
                moment(Moment.What.CHANGED, box, t("unplugged from {0}", network), 0));
    }

    @Override
    public void data(Box box, Mount mount) {
        show(new DataSheet(this, box, mount));
    }

    @Override
    public void give(Box box) {
        show(new GiveSheet(this, box));
    }

    @Override
    public void emptyLog(Box box) {
        show(new LogSheet(this, box));
    }

    // Versions

    @Override
    public void update(Box box) {
        Versions.Found found = reader.news().of(box);
        if (found != null) {
            update(box, found);
            return;
        }
        if (docker == null) {
            return;
        }
        busy(+1, t("looking for what is newer"));
        reader.version(box, its -> {
            busy(-1, null);
            update(box, its);
        });
    }

    private void update(Box box, Versions.Found found) {
        String why = VersionsSheet.kept(found.state());
        show(why.isEmpty() ? new UpdateSheet(this, box, found) : YardAsk.refusal(t("update {0}", box.called()), why, this::hide));
    }

    @Override
    public void updateAll() {
        versions();
    }

    @Override
    public void versions() {
        versions = new VersionsSheet(this);
        show(versions);
        if (reader.news().at() == null) {
            reader.versions();
        }
        versions.changed();
    }

    // The whole server

    @Override
    public void cure(Trouble trouble) {
        Box box = trouble.box();
        switch (trouble.kind()) {
            case AGAIN, SLOW, ENDED -> log(box);
            case KILLED, TIGHT -> show(new LimitSheet(this, box, true, false));
            case STAYS_OFF -> show(new LimitSheet(this, box, false, true));
            case UNWELL -> act(box, Verb.RESTART);
            case FULL -> free();
            case OPEN, AROUND -> {
                PortMapping port = box == null ? null : box.doors().stream().filter(one -> one.hostPort() == trouble.figure()).findFirst()
                        .orElse(box.doors().isEmpty() ? null : box.doors().get(0));
                if (port == null) {
                    wall();
                } else {
                    door(box, port);
                }
            }
            case LOG -> emptyLog(box);
            case NAMELESS -> box.data().stream().filter(Mount::isNameless).findFirst().ifPresent(mount -> show(new NameSheet(this, box, mount)));
            case PAUSED -> act(box, Verb.RESUME);
        }
    }

    @Override
    public void compose() {
        List<Box> alone = yard().of("");
        if (!alone.isEmpty()) {
            show(new HandOverSheet(this, alone));
        }
    }

    @Override
    public void wall() {
        show(new WallSheet(this));
    }

    @Override
    public void past(Box box) {
        show(new PastSheet(yard(), box == null ? t("what happened") : box.called(), box == null ? reader.moments() : reader.moments(box), box == null,
                this::hide));
    }

    @Override
    public void past(String stack) {
        show(new PastSheet(yard(), stack, reader.moments(stack), true, this::hide));
    }

    @Override
    public void free() {
        FreeSheet sheet = new FreeSheet(this);
        show(sheet);
        sheet.measure();
    }

    void run() {
        show(new RunSheet(this));
    }

    // A whole stack

    @Override
    public void edit(Stack stack) {
        edit(stack.file(), () -> stacks.read(stack.name()));
    }

    @Override
    public void order(Stack stack, Order order) {
        List<Stack.Service> dropped = stack.services().stream().filter(service -> service.fit() == Stack.Fit.DROPPED).toList();
        YardAsk[] card = new YardAsk[1];
        Consumer<Consumer<String>> go = done -> {
            hide(card[0]);
            stacks.order(stack, order);
        };
        if (order == Order.TAKE_DOWN) {
            card[0] = new YardAsk(t("take down {0}?", stack.name()), t("take down"), true, go, this::hide)
                    .drawn(ActionPreview.picture(StackFoot.takenDown(stack, Math.max(1, stack.services().size())))).lose(StackFoot.lost(stack));
        } else if ((order == Order.APPLY || order == Order.UPDATE) && !dropped.isEmpty() && !stack.sharesItsName()) {
            // What left the file is removed: said by name before it goes.
            card[0] = new YardAsk(dropped.size() == 1 ? t("remove {0}, no longer in the file?", dropped.get(0).name())
                    : t("remove {0} services no longer in the file?", dropped.size()), t("apply the file"), true, go, this::hide)
                    .drawn(ActionPreview.picture(StackFoot.scene(ActionPreview.Verb.REMOVE, stack, dropped.size()).called(t("apply the file"))))
                    .tell(dropped.size() == 1 ? "" : String.join(", ", dropped.stream().map(Stack.Service::name).toList()));
        }
        if (card[0] == null) {
            stacks.order(stack, order);
        } else {
            show(card[0]);
        }
    }

    @Override
    public void each(Stack stack, String verb) {
        stacks.each(stack, verb);
    }

    @Override
    public void goBack(Stack stack) {
        stacks.goBack(stack);
    }

    // The menu of a container

    @Override
    public void menu(Box box, double[] at) {
        if (menu != null) {
            menu.hide();
        }
        ContainerState state = box.container().state();
        List<MenuItem> items = new ArrayList<>();
        items.add(item(t("log"), () -> log(box)));
        if (state == ContainerState.RUNNING) {
            items.add(item(t("shell"), () -> shell(box)));
        }
        items.add(item(t("files"), () -> files(box, null)));
        items.add(item(t("variables"), () -> variables(box)));
        items.add(new SeparatorMenuItem());
        items.add(item(t("settings"), () -> settings(box)));
        items.add(item(t("open a port"), () -> openPort(box)));
        items.add(item(t("plug in"), () -> plug(box)));
        items.add(item(t("give more"), () -> give(box)));
        items.add(item(t("update"), () -> update(box)));
        items.add(new SeparatorMenuItem());
        if (state == ContainerState.PAUSED) {
            items.add(item(Words.context("container", "resume"), () -> act(box, Verb.RESUME)));
        }
        if (state.canStart()) {
            items.add(item(t("start"), () -> act(box, Verb.START)));
        }
        if (state.isRunning()) {
            items.add(item(t("restart"), () -> act(box, Verb.RESTART)));
        }
        if (state.canStop()) {
            items.add(item(t("stop"), () -> act(box, Verb.STOP)));
        }
        items.add(item(t("delete"), () -> act(box, Verb.DELETE)));
        menu = new ContextMenu(items.toArray(new MenuItem[0]));
        menu.getStyleClass().add("redis-context-menu");
        menu.show(owner(), at[0], at[1]);
    }

    private static MenuItem item(String words, Runnable act) {
        MenuItem item = new MenuItem(words);
        item.setMnemonicParsing(false);
        item.setOnAction(event -> act.run());
        return item;
    }

    /** Whether something is on its way that must end before another begins. */
    boolean taken(Sheet sheet) {
        if (!jobs.running()) {
            return false;
        }
        sheet.say(Sheet.Tone.PROBLEM, t("another one is being made again, one at a time"));
        return true;
    }
}
