package com.kubo.wiring;

import com.kubo.command.AdminPath;
import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService.Origin;
import com.kubo.command.CommandService;
import com.kubo.command.OnlyReading;
import com.kubo.connection.ServerConnection;
import com.kubo.docker.BoxBook;
import com.kubo.docker.DockerService;
import com.kubo.docker.Jobs;
import com.kubo.docker.Recipe;
import com.kubo.model.docker.Around;
import com.kubo.model.docker.DockerStatus;
import com.kubo.model.docker.Stack;
import com.kubo.model.network.NetworkMap;
import com.kubo.model.wiring.Node;
import com.kubo.model.wiring.Wiring;
import com.kubo.network.NetworkService;
import com.kubo.privilege.Privilege;
import com.kubo.wiring.WiringJob.End;
import com.kubo.wiring.WiringJob.Kind;
import com.kubo.wiring.WiringJob.Told;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/** Reads the networks of a server for somebody to redraw, and makes the server as it was drawn. Its methods block. */
public final class WiringService {

    private static final Duration READING = Duration.ofSeconds(40);
    /** How long ago a screen next to this one may have read the network for it not to be asked again. */
    private static final Duration JUST = Duration.ofSeconds(5);
    private static final Duration WORKING = Duration.ofMinutes(40);
    /** How long a job is looked for again once its line was cut. */
    private static final long PATIENCE = 10 * 60_000L;

    private final ServerConnection connection;
    private final CommandService commands;
    private final Privilege privilege;
    private final NetworkService network;
    private final DockerService docker;
    private final BoxBook book = new BoxBook();
    private DockerStatus status;
    private Cabling cabling = Cabling.NONE;
    private volatile NetworkMap map;
    /** Where the job at work is followed, empty when none is. */
    private volatile String job = "";

    public WiringService(ServerConnection connection, CommandService commands, Privilege privilege, NetworkService network) {
        this.connection = connection;
        this.commands = commands;
        this.privilege = privilege;
        this.network = network;
        this.docker = new DockerService(connection, commands, privilege);
    }

    private boolean rooted() {
        return privilege.available() && !privilege.needsPassword();
    }

    /** @param known the map of the network when somebody has just read it, null to read it now */
    public Wiring read(NetworkMap known) {
        return OnlyReading.of(() -> readNow(known));
    }

    /** To look at only: a reading of the network that has just ended, or is under way, is not made twice. */
    public Wiring look() {
        return OnlyReading.of(() -> readNow(network.recent(JUST)));
    }

    private Wiring readNow(NetworkMap known) {
        NetworkMap map = known == null ? network.read() : known;
        this.map = map;
        if (status == null || !status.usable()) {
            status = docker.detect();
        }
        boolean there = status.usable();
        cabling = Cabling.NONE;
        if (there) {
            cabling = WiringCommands.parse(sent(WiringCommands.READ).answered().output());
            List<String> addresses = new ArrayList<>();
            map.identity().links().forEach(link -> link.addresses().forEach(address -> addresses.add(address.address())));
            book.around(new Around(cabling.root(), map.firewall(), cabling.guarded(), Map.of(), "", 0, 0, addresses, null, List.of()));
            book.take(docker.look(book.key()), Instant.now());
        }
        int door = network.cameInBy();
        return WiringBook.of(map, book.yard(), cabling, network.cameFrom(), door > 0 ? door : connection.target().port(),
                status.availability());
    }

    /** The map of the network the last reading was made from, null before the first. */
    public NetworkMap map() {
        return map;
    }

    private CommandEntry sent(String command) {
        String told = AdminPath.with(command);
        Privilege.Command sent = rooted() ? privilege.asRoot(told) : new Privilege.Command(told, null);
        CommandEntry raw = connection.read(sent.command(), sent.input(), READING);
        CommandEntry entry = new CommandEntry(raw.executedAt(), command, rooted(), raw.exitCode(), raw.output(), raw.error(), raw.duration());
        commands.add(entry, Origin.NETWORK);
        return entry;
    }

    /** What is left to read before a drawing can be planned, then the plan. */
    public Plan plan(Wiring was, Wiring now) {
        return OnlyReading.of(() -> {
            Map<String, Stack> stacks = new HashMap<>();
            Map<String, List<Jobs.Text>> files = new HashMap<>();
            Map<String, Recipe> recipes = new HashMap<>();
            for (String name : Plan.stacks(was, now)) {
                Stack stack = docker.stack(name, null);
                stacks.put(name, stack);
                List<Jobs.Text> texts = new ArrayList<>();
                for (String path : stack.files()) {
                    String text = stack.canApply() ? docker.text(path) : null;
                    if (text != null) {
                        texts.add(new Jobs.Text(path, text));
                    }
                }
                if (texts.size() == stack.files().size()) {
                    files.put(name, texts);
                }
            }
            for (Node node : Plan.byHand(was, now)) {
                if (!node.bodies().isEmpty()) {
                    Recipe recipe = docker.recipe(node.bodies().get(0).id(), "");
                    if (recipe != null) {
                        recipes.put(node.name(), recipe);
                    }
                }
            }
            return Plan.of(was, now, new Plan.Kit(book.yard(), stacks, files, recipes, cabling.relay()));
        });
    }

    /**
     * Has the server do it, and tells what it says until it ends. When it asks whether one can still come in, a new line is opened to
     * answer; when none opens, the server puts everything back by itself.
     *
     * @return how it ended, null when nobody knows: the line did not come back
     */
    public End apply(Plan plan, Consumer<Told> onTold) {
        String[] folder = {""};
        End[] end = {null};
        AtomicBoolean asked = new AtomicBoolean();
        Consumer<String> onLine = line -> {
            Told told = WiringJob.told(line);
            if (told == null) {
                return;
            }
            if (told.kind() == Kind.AT) {
                folder[0] = told.words();
                job = told.words();
            } else if (told.kind() == Kind.END) {
                end[0] = told.end();
            } else if (told.kind() == Kind.HOLD && asked.compareAndSet(false, true)) {
                Thread proof = new Thread(() -> prove(folder[0], told.number()), "kubo-new-line");
                proof.setDaemon(true);
                proof.start();
            }
            onTold.accept(told);
        };
        String plain = plan.plain();
        CommandEntry entry = follow(Jobs.START, plan.script().getBytes(StandardCharsets.UTF_8), plain, onLine);
        long until = System.currentTimeMillis() + PATIENCE;
        while (end[0] == null && !folder[0].isEmpty() && System.currentTimeMillis() < until) {
            try {
                Thread.sleep(2000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
            entry = follow(Jobs.again(folder[0]), null, plain, onLine);
            if (entry.exitCode() == 3) {
                break;
            }
        }
        job = "";
        if (end[0] != null && !folder[0].isEmpty()) {
            quietly(Jobs.over(folder[0]));
        }
        network.forget();
        return end[0];
    }

    /** Has the server put everything back now, while it waits to be told that one can still come in. */
    public void back() {
        String its = job;
        if (!its.isEmpty()) {
            quietly(": > '" + its + "/undo'");
        }
    }

    private void prove(String folder, int seconds) {
        long until = System.currentTimeMillis() + Math.max(1, seconds - 5) * 1000L;
        while (System.currentTimeMillis() < until) {
            if (connection.opensAgain()) {
                quietly(": > '" + folder + "/kept'");
                return;
            }
            try {
                Thread.sleep(1500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private void quietly(String command) {
        Privilege.Command sent = privilege.asRoot(command);
        connection.exec(sent.command(), sent.input(), READING);
    }

    private CommandEntry follow(String command, byte[] script, String plain, Consumer<String> onLine) {
        String told = AdminPath.with(command);
        Privilege.Command sent = script == null ? privilege.asRoot(told) : privilege.asRootReadingInput(told);
        byte[] input = sent.input();
        if (script != null) {
            byte[] first = input == null ? new byte[0] : input;
            input = java.util.Arrays.copyOf(first, first.length + script.length);
            System.arraycopy(script, 0, input, first.length, script.length);
        }
        CommandEntry raw = connection.execWatching(sent.command(), input, onLine, WORKING);
        CommandEntry entry = new CommandEntry(raw.executedAt(), plain, true, raw.exitCode(), raw.output(), raw.error(), raw.duration());
        commands.add(entry, Origin.NETWORK);
        return entry;
    }
}
