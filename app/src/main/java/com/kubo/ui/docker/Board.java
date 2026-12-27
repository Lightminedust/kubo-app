package com.kubo.ui.docker;

import com.kubo.docker.ComposeCheck;
import com.kubo.docker.ComposeCheck.Flaw;
import com.kubo.docker.Draft;
import com.kubo.docker.EngineFile;
import com.kubo.docker.FileLinks;
import com.kubo.docker.Known;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.BoxFacts;
import com.kubo.model.docker.ComposeFile;
import com.kubo.model.docker.ComposeFile.Log;
import com.kubo.model.docker.ComposeFile.Service;
import com.kubo.model.docker.Yard;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A stack as its files tell it now, with what the server knows of it: what is drawn, and what the settings are read from.
 *
 * @param name    of the stack
 * @param boxes   those that run or did, by the name of their service
 * @param dropped the services that were in the files before and are no longer
 * @param newer   the version there is, by service, for those that have a newer one
 */
record Board(String name, Draft draft, ComposeFile file, List<FileLinks.Link> links, List<Flaw> flaws, Map<String, Box> boxes, Yard yard,
             Set<String> added, Set<String> changed, List<String> dropped, Map<String, String> newer, boolean alone) {

    /** What can be put right of a container that no file describes. */
    private static final Set<ComposeCheck.Kind> ALONE = Set.of(ComposeCheck.Kind.NO_VERSION, ComposeCheck.Kind.NO_LOG_LIMIT,
            ComposeCheck.Kind.STAYS_OFF,
            ComposeCheck.Kind.DATA_LOST, ComposeCheck.Kind.DATA_MOVED, ComposeCheck.Kind.BASE_OPEN, ComposeCheck.Kind.PORT_TWICE,
            ComposeCheck.Kind.PORT_WRONG);

    static Board of(String name, Draft draft, Yard yard, Map<String, String> newer) {
        Map<String, Box> boxes = new LinkedHashMap<>();
        yard.of(name).forEach(box -> boxes.putIfAbsent(box.container().service(), box));
        ComposeFile file = draft.file();
        Set<String> changed = Set.copyOf(draft.changed());
        return new Board(name, draft, file, FileLinks.of(file), ComposeCheck.of(draft, boxes.keySet(), one -> log(one, draft, boxes, changed)), boxes,
                yard, Set.copyOf(draft.added()), changed, draft.dropped(), newer, false);
    }

    /** One container started by hand, told like a file of one service. */
    static Board alone(Box box, Draft draft, Yard yard, Map<String, String> newer) {
        ComposeFile file = draft.file();
        String name = box.called();
        Map<String, Box> boxes = Map.of(name, box);
        Set<String> changed = Set.copyOf(draft.changed());
        List<Flaw> flaws = ComposeCheck.of(draft, Set.of(name), one -> log(one, draft, boxes, changed)).stream()
                .filter(one -> ALONE.contains(one.kind())).toList();
        return new Board(name, draft, file, List.of(), flaws, boxes, yard, Set.of(), changed, List.of(), newer, true);
    }

    /** What becomes of what it writes; null when nothing stops it from growing. */
    Log log(Service its) {
        return log(its, draft, boxes, changed);
    }

    /** What its file says. When it says nothing: one that runs and is not made again keeps the log it was made with, whatever Docker does since. */
    private static Log log(Service its, Draft draft, Map<String, Box> boxes, Set<String> changed) {
        Box box = its.log() != null || changed.contains(its.name()) ? null : boxes.get(its.name());
        if (box == null || box.facts().log().driver().isEmpty()) {
            return EngineFile.given(its.log(), draft.usual());
        }
        BoxFacts.Log now = box.facts().log();
        return new Log(now.driver(), now.most(), now.files());
    }

    /** What its log will be once it is made again, null when that is what it is now. */
    Log next(Service its) {
        Log usual = EngineFile.given(its.log(), draft.usual());
        return usual == null || BenchTold.log(usual).equals(BenchTold.log(log(its))) ? null : usual;
    }

    Box box(String service) {
        return boxes.get(service);
    }

    List<Flaw> flaws(String service) {
        return flaws.stream().filter(one -> one.of(service)).toList();
    }

    /** What is wrong with it before anything else. What two of them have to do with is said of the first. */
    Flaw first(String service) {
        return flaws.stream().filter(one -> !one.services().isEmpty() && one.services().get(0).equals(service)).findFirst().orElse(null);
    }

    /** Those it calls, and those it only waits for. */
    List<FileLinks.Link> from(String service) {
        return links.stream().filter(one -> one.from().equals(service)).toList();
    }

    List<FileLinks.Link> to(String service) {
        return links.stream().filter(one -> one.to().equals(service)).toList();
    }

    /** The networks somebody named, and the usual one when somebody is on it. */
    List<ComposeFile.Net> networks() {
        List<ComposeFile.Net> all = new ArrayList<>(file.networks().stream().filter(one -> !one.name().equals("default")).toList());
        file.networks().stream().filter(one -> one.name().equals("default") && !file.on("default").isEmpty()).forEach(all::add);
        return all;
    }

    /** The ports of the server that are taken: by the files, and by what runs. */
    List<Integer> taken() {
        List<Integer> all = new ArrayList<>();
        file.services().forEach(one -> one.ports().forEach(port -> all.add(port.port())));
        yard.boxes().stream().filter(one -> alone ? !one.called().equals(name) : !one.stack().equals(name))
                .forEach(box -> box.doors().forEach(door -> all.add(door.hostPort())));
        return all;
    }

    /** Whether it takes its value from a variable that has none. */
    boolean missing(ComposeFile.Var variable) {
        return variable.value() == null && !draft.shut() || draft.missing().stream().anyMatch(use -> variable.from().contains(use.name()));
    }

    /** Whether it holds the data of others. */
    static boolean base(Service service) {
        Known known = Known.of(service.image());
        return known != null && known.base();
    }
}
