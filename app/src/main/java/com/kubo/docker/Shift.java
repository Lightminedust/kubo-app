package com.kubo.docker;

import com.kubo.model.docker.ComposeFile;
import com.kubo.model.docker.ComposeFile.Give;
import com.kubo.model.docker.ComposeFile.Need;
import com.kubo.model.docker.ComposeFile.Port;
import com.kubo.model.docker.ComposeFile.Service;
import com.kubo.model.docker.ComposeFile.Var;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * One thing that is no longer the same between two states of a stack's files.
 *
 * @param service whose it is, empty for what is the stack's
 * @param what    which one of them: a port, a place, a name
 * @param before  empty for one that was not there
 * @param after   empty for one that is no longer there
 */
public record Shift(Kind kind, String service, String what, String before, String after) {

    public enum Kind {
        ADDED, DROPPED, IMAGE, PORT, GIVE, VARIABLE, NETWORK, NEED, MEMORY, CORES, COMES, LOG, CHECK, COMMAND, USER, OTHER,
        /** A network, a volume and a variable of the whole stack. */
        NET, STORE, ENV
    }

    /** What changes of a stack, in the order somebody would tell it. */
    public static List<Shift> of(Draft draft) {
        ComposeFile was = draft.then();
        ComposeFile now = draft.file();
        List<Shift> all = new ArrayList<>();
        draft.added().forEach(one -> all.add(new Shift(Kind.ADDED, one, "", "", now.service(one).image())));
        draft.dropped().forEach(one -> all.add(new Shift(Kind.DROPPED, one, "", was.service(one).image(), "")));
        List<String> changed = draft.changed();
        for (Service its : now.services()) {
            Service old = was.service(its.name());
            if (old == null) {
                continue;
            }
            List<Shift> told = between(old, its);
            all.addAll(told);
            if (told.isEmpty() && changed.contains(its.name())) {
                all.add(new Shift(Kind.OTHER, its.name(), "", "", ""));
            }
        }
        lists(all, Kind.NET, "", was.networks().stream().filter(one -> !one.name().equals("default")).toList(),
                now.networks().stream().filter(one -> !one.name().equals("default")).toList(), ComposeFile.Net::name,
                one -> one.closed() ? "internal" : "open");
        lists(all, Kind.STORE, "", was.volumes(), now.volumes(), ComposeFile.Store::name, ComposeFile.Store::name);
        List<EnvText.Entry> old = EnvText.of(draft.envThen()).entries();
        lists(all, Kind.ENV, "", old, EnvText.of(draft.env()).entries(), EnvText.Entry::name, EnvText.Entry::value);
        return all;
    }

    /** What is not the same of one service. */
    public static List<Shift> between(Service was, Service now) {
        List<Shift> all = new ArrayList<>();
        String name = now.name();
        one(all, Kind.IMAGE, name, was.image(), now.image());
        ports(all, name, was.ports(), now.ports());
        lists(all, Kind.GIVE, name, was.gives(), now.gives(), Give::at, one ->
                (one.source().isEmpty() ? "-" : one.source()) + (one.readOnly() ? ":ro" : ""));
        lists(all, Kind.VARIABLE, name, was.variables(), now.variables(), Var::name, one -> one.value() == null ? "" : one.value());
        lists(all, Kind.NETWORK, name, was.networks(), now.networks(), one -> one, one -> one);
        lists(all, Kind.NEED, name, was.needs(), now.needs(), Need::service, one -> one.how().isEmpty() ? "service_started" : one.how());
        one(all, Kind.MEMORY, name, was.memory() == 0 ? "" : String.valueOf(was.memory()), now.memory() == 0 ? "" : String.valueOf(now.memory()));
        one(all, Kind.CORES, name, was.cores() == 0 ? "" : Recipe.figure(was.cores()), now.cores() == 0 ? "" : Recipe.figure(now.cores()));
        one(all, Kind.COMES, name, was.policy(), now.policy());
        one(all, Kind.LOG, name, told(was.log()), told(now.log()));
        one(all, Kind.CHECK, name, was.check() == null ? "" : was.check().test() + " " + was.check().every() + " " + was.check().retries(),
                now.check() == null ? "" : now.check().test() + " " + now.check().every() + " " + now.check().retries());
        one(all, Kind.COMMAND, name, was.command(), now.command());
        one(all, Kind.USER, name, was.user(), now.user());
        return all;
    }

    private static String told(ComposeFile.Log log) {
        return log == null ? "" : (log.driver() + " " + log.most() + (log.files().isEmpty() ? "" : " x" + log.files())).strip();
    }

    private static void one(List<Shift> all, Kind kind, String service, String before, String after) {
        if (!before.equals(after)) {
            all.add(new Shift(kind, service, "", before, after));
        }
    }

    /** A port that moved is one thing, not one that closes and one that opens. */
    private static void ports(List<Shift> all, String service, List<Port> was, List<Port> now) {
        List<Port> gone = new ArrayList<>(was.stream().filter(one -> now.stream().noneMatch(two -> same(one, two))).toList());
        for (Port one : now) {
            if (was.stream().anyMatch(two -> same(one, two))) {
                continue;
            }
            Port from = gone.stream().filter(two -> two.port() == one.port() && two.protocol().equals(one.protocol())).findFirst()
                    .or(() -> gone.stream().filter(two -> two.inside() == one.inside() && two.protocol().equals(one.protocol())).findFirst())
                    .orElse(null);
            gone.remove(from);
            all.add(new Shift(Kind.PORT, service, String.valueOf(one.port()), from == null ? "" : ComposePen.said(from), ComposePen.said(one)));
        }
        gone.forEach(one -> all.add(new Shift(Kind.PORT, service, String.valueOf(one.port()), ComposePen.said(one), "")));
    }

    private static boolean same(Port one, Port two) {
        return one.port() == two.port() && one.inside() == two.inside() && one.address().equals(two.address())
                && one.protocol().equals(two.protocol());
    }

    private static <T> void lists(List<Shift> all, Kind kind, String service, List<T> was, List<T> now, Function<T, String> name, Function<T,
            String> said) {
        for (T one : now) {
            T old = was.stream().filter(two -> name.apply(two).equals(name.apply(one))).findFirst().orElse(null);
            if (old == null || !Objects.equals(said.apply(old), said.apply(one))) {
                all.add(new Shift(kind, service, name.apply(one), old == null ? "" : said.apply(old), said.apply(one)));
            }
        }
        for (T one : was) {
            if (now.stream().noneMatch(two -> name.apply(two).equals(name.apply(one)))) {
                all.add(new Shift(kind, service, name.apply(one), said.apply(one), ""));
            }
        }
    }
}
