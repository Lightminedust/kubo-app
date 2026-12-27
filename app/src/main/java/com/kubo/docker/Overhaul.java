package com.kubo.docker;

import com.kubo.model.docker.Box;
import com.kubo.model.docker.ComposeFile;
import com.kubo.model.docker.ComposeFile.Need;
import com.kubo.model.docker.ComposeFile.Service;
import com.kubo.model.docker.Stack;
import com.kubo.model.docker.Yard;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * What a stack goes through for its containers to be what its files say, once they were changed.
 *
 * <p>Only the services that are not told the same any more are touched, and one that was stopped stays so.
 */
public final class Overhaul {

    /** What becomes of a service. */
    public enum Fate {
        /** It is away while it is made again. */
        AWAY,
        /** It is made again and stays stopped. */
        STOPPED,
        NEW, GONE,
        /** It has no container yet: only the file changes. */
        LATER,
        /** Nothing happens to it. */
        SAME
    }

    private final Yard yard;
    private final String name;
    /** Null for a container started by hand. */
    private final Stack stack;
    /** How that one was made, null for a stack. */
    private final Recipe recipe;
    private final Draft draft;
    private final List<Box> own;
    private final List<Shift> shifts;
    private final List<String> changed = new ArrayList<>();
    private final List<String> asleep = new ArrayList<>();
    private final List<String> added;
    private final List<String> dropped;
    private final List<String> ending;

    public Overhaul(Yard yard, Stack stack, Draft draft) {
        // One started by hand out of the stack is nobody's service.
        this(yard, stack, draft, false);
    }

    /** @param start whether what is new is started even when nothing of the stack runs, as when all of it is new */
    public Overhaul(Yard yard, Stack stack, Draft draft, boolean start) {
        this(yard, stack.name(), stack, null, draft, yard.of(stack.name()).stream().filter(one -> !one.facts().place().job()).toList(), start);
    }

    /**
     * The same for a container started by hand: what it is was written like a file of one service, called as it is, and changed there.
     *
     * @param recipe how it was made
     */
    public static Overhaul alone(Yard yard, Box box, Recipe recipe, Draft draft) {
        return new Overhaul(yard, box.called(), null, recipe, draft, List.of(box), false);
    }

    private Overhaul(Yard yard, String name, Stack stack, Recipe recipe, Draft draft, List<Box> own, boolean start) {
        this.yard = yard;
        this.name = name;
        this.stack = stack;
        this.recipe = recipe;
        this.draft = draft;
        this.own = own;
        shifts = Shift.of(draft);
        ending = draft.file().services().stream().map(Service::name).filter(this::ends).toList();
        boolean up = own.stream().anyMatch(one -> one.runs() || one.broken());
        for (String service : draft.changed()) {
            List<Box> its = boxes(service);
            if (its.stream().anyMatch(one -> one.runs() || one.broken()) || up && !its.isEmpty() && ending.contains(service)) {
                changed.add(service);
            } else if (!its.isEmpty()) {
                asleep.add(service);
            }
        }
        added = up || start ? draft.added() : List.of();
        dropped = draft.dropped();
    }

    private List<Box> boxes(String service) {
        return own.stream().filter(one -> called(one).equals(service)).toList();
    }

    private String called(Box box) {
        return stack == null ? name : box.container().service();
    }

    /** Whether one is there to do something and end: another one waits for its end, or that is what it did. */
    private boolean ends(String service) {
        return draft.file().services().stream().map(one -> one.need(service)).filter(Objects::nonNull).map(Need::how)
                .anyMatch("service_completed_successfully"::equals)
                || boxes(service).stream().anyMatch(one -> !one.runs() && !one.broken() && !one.facts().life().comesBack()
                && one.facts().life().exitCode() == 0
                && one.facts().life().finished() != null);
    }

    /** What it is called: the stack, or the container started by hand. */
    public String name() {
        return name;
    }

    /** One container started by hand, that no file describes. */
    public boolean alone() {
        return stack == null;
    }

    /** Whether Docker can change all of it on the container that runs. */
    public boolean light() {
        return stack == null && shifts.stream().allMatch(one -> one.kind() == Shift.Kind.MEMORY || one.kind() == Shift.Kind.CORES
                || one.kind() == Shift.Kind.COMES);
    }

    public Draft draft() {
        return draft;
    }

    /** All that is no longer the same. */
    public List<Shift> shifts() {
        return shifts;
    }

    public Fate fate(String service) {
        return changed.contains(service) ? Fate.AWAY : asleep.contains(service) ? Fate.STOPPED : added.contains(service) ? Fate.NEW
                : dropped.contains(service) ? Fate.GONE : draft.added().contains(service) || draft.changed().contains(service) ? Fate.LATER
                : Fate.SAME;
    }

    /** The services that are started once it is done. */
    public List<String> up() {
        List<String> all = new ArrayList<>(changed);
        all.addAll(added);
        return all;
    }

    /** Nothing runs of what changes: the files are written, and that is all. */
    public boolean quiet() {
        return changed.isEmpty() && asleep.isEmpty() && added.isEmpty() && gone().isEmpty();
    }

    /** Those that are away while it is done. */
    public List<Box> cut() {
        List<Box> all = new ArrayList<>();
        changed.forEach(one -> all.addAll(boxes(one).stream().filter(box -> box.runs() || box.broken()).toList()));
        all.addAll(gone().stream().filter(box -> box.runs() || box.broken()).toList());
        return all;
    }

    /** Those of the stack that run on as if nothing was. */
    public List<Box> kept() {
        List<Box> cut = cut();
        List<String> behind = behind();
        return own.stream().filter(one -> one.runs() && !cut.contains(one) && !behind.contains(called(one))).toList();
    }

    /** The containers of the services the file no longer has. */
    public List<Box> gone() {
        return dropped.stream().flatMap(one -> boxes(one).stream()).toList();
    }

    /** The services that lose the network they share when it is made again. */
    private List<String> behind() {
        List<Box> cut = changed.stream().flatMap(one -> boxes(one).stream()).toList();
        return own.stream().filter(one -> !changed.contains(called(one)) && !dropped.contains(called(one))
                && one.runs() && cut.stream().anyMatch(its -> Remake.uses(one, its))).map(this::called).distinct().toList();
    }

    /** The images it needs that no folder makes, by service: one that is not on the server is downloaded before anything stops. */
    public List<String> images() {
        Set<String> all = new LinkedHashSet<>();
        for (String name : both()) {
            Service its = draft.file().service(name);
            Service old = draft.then().service(name);
            if (its.build().isEmpty() && !its.image().isEmpty() && (old == null || !old.image().equals(its.image()))) {
                all.add(its.image());
            }
        }
        return List.copyOf(all);
    }

    private List<String> both() {
        List<String> all = new ArrayList<>(changed);
        all.addAll(asleep);
        all.addAll(added);
        return all;
    }

    /** The services whose image a folder makes, when that is what changed. */
    public List<String> built() {
        return both().stream().filter(one -> {
            Service its = draft.file().service(one);
            Service old = draft.then().service(one);
            return !its.build().isEmpty() && (old == null || !old.build().equals(its.build()) || !old.image().equals(its.image()));
        }).toList();
    }

    /** What the databases that change their version keep, copied while nothing writes in it. */
    public List<Jobs.Copy> copies() {
        List<Jobs.Copy> all = new ArrayList<>();
        Set<String> taken = new HashSet<>();
        for (Shift shift : shifts) {
            if (shift.kind() != Shift.Kind.IMAGE || !changed.contains(shift.service())) {
                continue;
            }
            for (Box box : boxes(shift.service())) {
                if (box.database()) {
                    String to = Box.tag(shift.after());
                    Map<String, String> labels = Jobs.labels(box.name(), to);
                    Remake.copies(yard, box, to).stream().filter(one -> taken.add(one.from()))
                            .forEach(one -> all.add(new Jobs.Copy(one.from(), one.to(), labels)));
                }
            }
        }
        return all;
    }

    /** What stays on the server although the file no longer has it: nobody asked for it to be deleted. */
    public List<String> left() {
        return shifts.stream().filter(one -> one.kind() == Shift.Kind.STORE && one.after().isEmpty()).map(Shift::what).toList();
    }

    private Jobs.Whole hand() {
        List<Box> gone = gone();
        List<String> nets = shifts.stream().filter(one -> one.kind() == Shift.Kind.NET && !one.before().isEmpty() && !one.after().isEmpty())
                .map(Shift::what).toList();
        ComposeFile file = draft.file();
        List<String> unused = draft.then().networks().stream().filter(one -> !one.outside()).map(ComposeFile.Net::name)
                .filter(one -> file.networks().stream().noneMatch(its -> its.name().equals(one)) && file.on(one).isEmpty()).toList();
        List<Box> cut = cut();
        return new Jobs.Whole(stack, changed, asleep, added, dropped.stream().filter(one -> boxes(one).stream().anyMatch(cut::contains)).toList(),
                cut.stream().map(Box::id).toList(), gone.stream().map(Box::id).toList(), behind(), images(), built(), ending, nets, unused);
    }

    /**
     * @param copied whether what the databases keep is copied first
     * @param back   whether what was there comes back when the new one does not hold
     */
    public Jobs.Change change(boolean copied, boolean back) {
        List<Jobs.Copy> copies = copied ? copies() : List.of();
        if (stack == null) {
            return Remake.byHand(own.get(0), recipe.copy(), Remake.wishes(draft.then().service(name), draft.file().service(name)), copies, back);
        }
        String was = copies.isEmpty() ? "" : shifts.stream().filter(one -> one.kind() == Shift.Kind.IMAGE).map(Shift::before).findFirst().orElse("");
        return new Jobs.Change(hand(), was, "", "", draft.written(), copies, List.of(), Map.of(), back, !changed.isEmpty() || !added.isEmpty(),
                false);
    }
}
