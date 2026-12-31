package com.kubo.docker;

import com.kubo.model.docker.Box;
import com.kubo.model.docker.ComposeFile;
import com.kubo.model.docker.ComposeFile.Service;
import com.kubo.model.docker.Mount;
import com.kubo.model.docker.Stack;
import com.kubo.model.docker.Yard;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * How a container is made again with something changed: what is written in its Compose file when it has one, what Docker is told
 * otherwise. Docker changes almost nothing of a container that is there.
 */
public final class Remake {

    /** One thing that changes. */
    public sealed interface Wish permits Version, Open, Reach, Close, Give, Take, Name, Limit, Comes, Log, Mute, Variables {
    }

    /** Another version of its image. */
    public record Version(String image) implements Wish {
    }

    /**
     * A port of the server that leads into it.
     *
     * @param address who may come in: empty for everybody, 127.0.0.1 for this server only
     */
    public record Open(String address, int port, int inside, String protocol) implements Wish {
    }

    /** A port that is open already, for others than now. */
    public record Reach(String address, int port, int inside, String protocol) implements Wish {
    }

    public record Close(int port, String protocol) implements Wish {
    }

    /** @param source a folder of the server, or the name of a volume */
    public record Give(String source, String at, boolean readOnly) implements Wish {
    }

    /** What it is given at this place is taken back. */
    public record Take(String at) implements Wish {
    }

    /** What it keeps in a volume nobody named goes into one that has a name. */
    public record Name(String from, String at, String name) implements Wish {
    }

    /** @param memory in bytes; 0 is no limit, for both */
    public record Limit(long memory, double cores) implements Wish {
    }

    /** @param policy what Docker does when it ends: no, always, unless-stopped, on-failure */
    public record Comes(String policy) implements Wish {
    }

    /** @param most how big one file of its log may grow, empty for no limit */
    public record Log(String most, String files) implements Wish {
    }

    /** Nothing it writes is kept. */
    public record Mute() implements Wish {
    }

    /** All its variables, those its image brings left out. */
    public record Variables(Map<String, String> all) implements Wish {
        public Variables {
            all = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(all));
        }
    }

    private Remake() {
    }

    /** What is wished of a container started by hand, once what it is was written like a service and changed there. */
    public static List<Wish> wishes(Service was, Service now) {
        List<Wish> all = new ArrayList<>();
        Set<Shift.Kind> kinds = new HashSet<>();
        Shift.between(was, now).forEach(one -> kinds.add(one.kind()));
        if (kinds.contains(Shift.Kind.IMAGE)) {
            all.add(new Version(now.image()));
        }
        was.ports().stream().filter(one -> one.port() > 0 && now.ports().stream().noneMatch(its -> same(one, its)))
                .forEach(one -> all.add(new Close(one.port(), one.protocol())));
        now.ports().stream().filter(one -> one.port() > 0 && was.ports().stream().noneMatch(its -> same(one, its)))
                .forEach(one -> all.add(new Open(one.address(), one.port(), one.inside(), one.protocol())));
        was.gives().stream().filter(one -> now.at(one.at()) == null).forEach(one -> all.add(new Take(one.at())));
        for (ComposeFile.Give one : now.gives()) {
            ComposeFile.Give old = was.at(one.at());
            if (!one.source().isEmpty() && (old == null || !old.source().equals(one.source()) || old.readOnly() != one.readOnly())) {
                all.add(new Give(one.source(), one.at(), one.readOnly()));
            }
        }
        if (kinds.contains(Shift.Kind.VARIABLE)) {
            Map<String, String> variables = new LinkedHashMap<>();
            now.variables().forEach(one -> variables.put(one.name(), one.value() == null ? "" : one.value()));
            all.add(new Variables(variables));
        }
        if (kinds.contains(Shift.Kind.MEMORY) || kinds.contains(Shift.Kind.CORES)) {
            all.add(new Limit(now.memory(), now.cores()));
        }
        if (kinds.contains(Shift.Kind.COMES)) {
            all.add(new Comes(now.policy()));
        }
        if (kinds.contains(Shift.Kind.LOG)) {
            all.add(now.log() != null && now.log().off() ? new Mute() : new Log(now.log() == null ? "" : now.log().most(), now.log() == null
                    || now.log().files().isEmpty() ? "1" : now.log().files()));
        }
        return all;
    }

    private static boolean same(ComposeFile.Port one, ComposeFile.Port two) {
        return one.port() == two.port() && one.inside() == two.inside() && one.address().equals(two.address())
                && one.protocol().equals(two.protocol());
    }

    // In the files of its stack

    /**
     * The files of a stack with these wishes written in them.
     *
     * @param files    as they are, the later ones completing the first
     * @param services those that change, all in the same way
     * @return only those that are no longer the same
     */
    public static List<Jobs.Text> written(List<Jobs.Text> files, Collection<String> services, List<Wish> wishes) throws ComposeEdit.Refused {
        Map<String, ComposeEdit> edits = new LinkedHashMap<>();
        files.forEach(file -> edits.put(file.path(), ComposeEdit.of(file.content())));
        List<ComposeEdit> all = List.copyOf(edits.values());
        for (String service : services) {
            for (Wish wish : wishes) {
                write(all, service, wish);
            }
        }
        List<Jobs.Text> changed = new ArrayList<>();
        for (Jobs.Text file : files) {
            String now = edits.get(file.path()).text();
            if (!now.equals(file.content())) {
                changed.add(new Jobs.Text(file.path(), now));
            }
        }
        return changed;
    }

    private static void write(List<ComposeEdit> files, String service, Wish wish) throws ComposeEdit.Refused {
        switch (wish) {
            case Version its -> last(files, service, "image").set(service, "image", its.image());
            case Open its -> last(files, service, "ports").add(service, "ports",
                    (its.address().isEmpty() ? "" : its.address() + ":") + its.port() + ":"
                    + its.inside() + (its.protocol().equals("tcp") ? "" : "/" + its.protocol()));
            case Reach its -> where(files, service, file -> file.reach(service, its.port(), its.protocol(), its.address()));
            case Close its -> where(files, service, file -> file.close(service, its.port(), its.protocol()));
            case Give its -> give(files, service, its.source(), its.at(), its.readOnly());
            case Name its -> give(files, service, its.name(), its.at(), false);
            case Limit its -> last(files, service, "deploy", "mem_limit", "cpus").limit(service, its.memory() == 0 ? "" : Recipe.bytes(its.memory()),
                    its.cores() == 0 ? "" : Recipe.figure(its.cores()));
            case Comes its -> last(files, service, "restart").set(service, "restart", its.policy());
            case Log its -> last(files, service, "logging").log(service, its.most(), its.files());
            case Take its -> throw new ComposeEdit.Refused(ComposeEdit.Why.SHAPE, its.at());
            case Mute its -> throw new ComposeEdit.Refused(ComposeEdit.Why.SHAPE, "logging");
            case Variables its -> throw new ComposeEdit.Refused(ComposeEdit.Why.SHAPE, "environment");
        }
    }

    private static void give(List<ComposeEdit> files, String service, String source, String at, boolean readOnly) throws ComposeEdit.Refused {
        for (ComposeEdit file : files) {
            if (file.has(service) && file.gives(service, at)) {
                // What is there now is not written the way it is understood here: two things at one place is refused by Compose.
                throw new ComposeEdit.Refused(ComposeEdit.Why.SHAPE, at);
            }
        }
        ComposeEdit its = last(files, service, "volumes");
        its.add(service, "volumes", source + ":" + at + (readOnly ? ":ro" : ""));
        if (!source.startsWith("/") && !source.startsWith(".") && !source.startsWith("~")) {
            its.volume(source);
        }
    }

    /** The last file that says one of these of a service, which has the last word; else the first that has the service. */
    private static ComposeEdit last(List<ComposeEdit> files, String service, String... keys) throws ComposeEdit.Refused {
        for (int i = files.size() - 1; i >= 0; i--) {
            for (String key : keys) {
                if (files.get(i).has(service) && files.get(i).has(service, key)) {
                    return files.get(i);
                }
            }
        }
        for (ComposeEdit file : files) {
            if (file.has(service)) {
                return file;
            }
        }
        throw new ComposeEdit.Refused(ComposeEdit.Why.NO_SERVICE, service);
    }

    private interface Edit {
        void of(ComposeEdit file) throws ComposeEdit.Refused;
    }

    /** In the file that has it: a list is made of what all the files say. */
    private static void where(List<ComposeEdit> files, String service, Edit edit) throws ComposeEdit.Refused {
        ComposeEdit.Refused why = null;
        for (int i = files.size() - 1; i >= 0; i--) {
            if (!files.get(i).has(service)) {
                continue;
            }
            try {
                edit.of(files.get(i));
                return;
            } catch (ComposeEdit.Refused refused) {
                if (why == null || why.why() == ComposeEdit.Why.ABSENT) {
                    why = refused;
                }
            }
        }
        throw why == null ? new ComposeEdit.Refused(ComposeEdit.Why.NO_SERVICE, service) : why;
    }

    /** Made again by Compose. */
    public static Jobs.Change byFile(Yard yard, Stack stack, Box box, Collection<String> services, List<Jobs.Text> written, List<Wish> wishes,
                                     List<Jobs.Copy> copies, boolean back) {
        List<Box> own = yard.of(stack.name());
        List<Box> changed = own.stream().filter(one -> services.contains(one.container().service())).toList();
        List<String> behind = own.stream().filter(one -> !services.contains(one.container().service())
                && changed.stream().anyMatch(its -> uses(one, its))).map(one -> one.container().service()).distinct().toList();
        List<Jobs.Copy> moves = new ArrayList<>();
        for (Wish wish : wishes) {
            if (wish instanceof Name its) {
                moves.add(new Jobs.Copy(its.from(), stack.name() + "_" + its.name()));
            }
        }
        return change(new Jobs.ByFile(stack, List.copyOf(services), changed.stream().map(Box::id).toList(), behind, false), box, written, wishes,
                copies, moves, back);
    }

    /** Made again by Compose from its file as it is, whether that file changed or not. */
    public static Jobs.Change anew(Yard yard, Stack stack, Box box, boolean back) {
        Jobs.Change change = byFile(yard, stack, box, List.of(box.container().service()), List.of(), List.of(), List.of(), back);
        Jobs.ByFile its = (Jobs.ByFile) change.hand();
        return change(new Jobs.ByFile(its.stack(), its.services(), its.ids(), its.behind(), true), box, List.of(), List.of(), List.of(), List.of(),
                back);
    }

    // As Docker was told

    /** Made again the way it was made the first time, but for what is wished. */
    public static Jobs.Change byHand(Box box, Recipe recipe, List<Wish> wishes, List<Jobs.Copy> copies, boolean back) {
        List<Jobs.Copy> moves = new ArrayList<>();
        String image = box.facts().image();
        for (Wish wish : wishes) {
            switch (wish) {
                case Version its -> image = its.image();
                case Open its -> recipe.open(its.address(), its.port(), its.inside(), its.protocol());
                case Reach its -> recipe.close(its.port(), its.protocol()).open(its.address(), its.port(), its.inside(), its.protocol());
                case Close its -> recipe.close(its.port(), its.protocol());
                case Give its -> recipe.give(its.source(), its.at(), its.readOnly());
                case Name its -> {
                    recipe.give(its.name(), its.at(), false);
                    moves.add(new Jobs.Copy(its.from(), its.name()));
                }
                case Limit its -> recipe.limit(its.memory(), its.cores());
                case Comes its -> recipe.policy(its.policy());
                case Log its -> recipe.log(its.most(), its.files());
                case Take its -> recipe.take(its.at());
                case Mute its -> recipe.mute();
                case Variables its -> recipe.variables(its.all());
            }
        }
        return change(new Jobs.ByHand(recipe.id(), recipe.name(), recipe.create(image), recipe.others()), box, List.of(), wishes, copies, moves,
                back);
    }

    private static Jobs.Change change(Jobs.Hand hand, Box box, List<Jobs.Text> files, List<Wish> wishes, List<Jobs.Copy> copies,
            List<Jobs.Copy> moves,
                                      boolean back) {
        String fetch = "";
        for (Wish wish : wishes) {
            fetch = wish instanceof Version its ? its.image() : fetch;
        }
        boolean ended = !box.runs() && !box.broken();
        boolean job = box.facts().place().job() || !box.facts().life().comesBack() && !box.runs() && box.facts().life().exitCode() == 0;
        return new Jobs.Change(hand, box.facts().image(), box.facts().imageId(), fetch, files, copies, moves,
                Jobs.labels(box.name(), fetch.isEmpty() ? "" : Box.tag(fetch)), back, !ended, job);
    }

    // What stands in the way

    /** Those that use the network of this one, and lose it when it is made again. */
    public static List<Box> sharing(Yard yard, Box box) {
        return yard.boxes().stream().filter(one -> uses(one, box)).toList();
    }

    /** Those that were made on this network and are on others: Docker deletes it all the same, and starts them no more from then on. */
    public static List<Box> madeOn(Yard yard, String id, String network) {
        return yard.boxes().stream().filter(box -> !box.facts().plugs().isEmpty()).filter(box -> {
            String mode = box.facts().rights().mode();
            return mode.equals(network) || mode.length() > 11 && id.startsWith(mode);
        }).toList();
    }

    static boolean uses(Box one, Box its) {
        String mode = one.facts().rights().mode();
        return mode.equals("container:" + its.id()) || mode.equals("container:" + its.name());
    }

    // Copies

    /**
     * What is copied before a container is given another version: its volumes, and for a database the folders it keeps its data in too.
     *
     * @param before what comes after the name of each copy: a version, a day
     */
    public static List<Jobs.Copy> copies(Yard yard, Box box, String before) {
        Set<String> taken = new HashSet<>(yard.disk().volumes().stream().map(one -> one.name()).toList());
        List<Jobs.Copy> all = new ArrayList<>();
        for (Mount mount : box.data()) {
            if (!mount.readWrite() || mount.isBind() && !(box.database() && Jobs.own(mount.source())) || !mount.isBind()
                    && mount.volume().isEmpty()) {
                continue;
            }
            String from = mount.isBind() ? mount.source() : mount.volume();
            if (all.stream().noneMatch(one -> one.from().equals(from))) {
                all.add(new Jobs.Copy(from, copyName(from, box, before, taken)));
            }
        }
        return all;
    }

    /** What a copy is called: after the volume, or after the container when nobody named that; never as one that is there. */
    public static String copyName(String from, Box box, String before, Set<String> taken) {
        String name = Jobs.copyName(from.matches("[0-9a-f]{64}") ? box.name() + "-data" : from, before);
        String free = name;
        for (int i = 2; taken.contains(free); i++) {
            free = name + "-" + i;
        }
        taken.add(free);
        return free;
    }
}
