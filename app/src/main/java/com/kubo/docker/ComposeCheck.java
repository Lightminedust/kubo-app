package com.kubo.docker;

import com.kubo.model.docker.Box;
import com.kubo.model.docker.ComposeFile;
import com.kubo.model.docker.ComposeFile.Check;
import com.kubo.model.docker.ComposeFile.Give;
import com.kubo.model.docker.ComposeFile.Log;
import com.kubo.model.docker.ComposeFile.Need;
import com.kubo.model.docker.ComposeFile.Port;
import com.kubo.model.docker.ComposeFile.Service;
import com.kubo.model.docker.ComposeFile.Var;
import com.kubo.model.docker.ComposeFile.Where;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/** What is wrong or risky in the files of a stack, each with what puts it right. It says nothing of what only the server knows. */
public final class ComposeCheck {

    public enum Kind {
        /** The file cannot be read, or holds a key nobody knows. */
        BROKEN, UNKNOWN_KEY,
        /** Neither an image nor a folder to make it from. */
        NO_IMAGE,
        PORT_TWICE, PORT_WRONG,
        /** What is named is nowhere in the file. */
        NO_SERVICE, NO_NETWORK, NO_VOLUME,
        /** It waits for one to be well that nobody asks. */
        NO_CHECK,
        /** A variable without a value. */
        NO_VALUE,
        /** It names another one that no network of its own leads to. */
        APART,
        /** The data of others, open to everybody. */
        BASE_OPEN,
        /** What it keeps goes when it is made again. */
        DATA_LOST,
        /** The place this version keeps its data in is another one. */
        DATA_MOVED,
        /** A secret anybody guesses, and one that is written in the file. */
        WEAK, SECRET,
        EVERY_RIGHT, COMMANDS_DOCKER,
        /** Which version it is changes on its own. */
        NO_VERSION,
        /** It does not come back with the server. */
        STAYS_OFF,
        NO_LOG_LIMIT,
        /** A line compose no longer reads. */
        OLD_KEY
    }

    /**
     * @param grave    it does not start, or somebody may do harm
     * @param services who is in it; empty for the whole file
     * @param what     a port, a variable, a key
     * @param other    what it should be, or who else is in it
     * @param cure     puts it right, null when somebody has to choose
     */
    public record Flaw(Kind kind, boolean grave, List<String> services, String what, String other, Where where, Draft.Act cure) {
        public Flaw {
            services = List.copyOf(services);
        }

        public boolean of(String service) {
            return services.contains(service);
        }
    }

    private final ComposeFile file;
    private final List<ComposeFile.Use> missing;
    private final Set<String> running;
    private final List<Flaw> all = new ArrayList<>();

    private ComposeCheck(Draft draft, Set<String> running) {
        file = draft.file();
        missing = draft.missing();
        this.running = running;
    }

    /** The same for those nothing more is known of than what their files say. */
    public static List<Flaw> of(Draft draft, Set<String> running) {
        return of(draft, running, one -> EngineFile.given(one.log(), draft.usual()));
    }

    /**
     * @param running the services that run already: their data is where it is, and their password is what it was
     * @param logs    what becomes of what one of them writes, null for no limit
     */
    public static List<Flaw> of(Draft draft, Set<String> running, Function<ComposeFile.Service, Log> logs) {
        ComposeCheck check = new ComposeCheck(draft, running);
        if (draft.file().broken() != null) {
            ComposeFile.Broken wrong = draft.file().broken();
            return List.of(new Flaw(Kind.BROKEN, true, List.of(), wrong.why(), "", new Where(0, wrong.line(), wrong.line()), null));
        }
        for (int i = 0; i < draft.paths().size(); i++) {
            check.keys(draft.text(i), i);
        }
        check.whole();
        draft.file().services().forEach(check::service);
        check.grouped(Kind.STAYS_OFF, one -> one.policy().equals("no") && !check.ends(one), (pens, one) ->
                pens.set(one.name(), "restart", "unless-stopped"));
        check.grouped(Kind.NO_LOG_LIMIT, one -> endless(logs.apply(one)), (pens, one) ->
                pens.of(one.name(), "logging").log(one.name(), new Log("json-file", "10m", "3")));
        List<Flaw> told = new ArrayList<>(check.all);
        told.sort(Comparator.comparingInt((Flaw one) -> one.grave() ? 0 : 1).thenComparing(Flaw::kind));
        return List.copyOf(told);
    }

    private static boolean endless(Log log) {
        return log == null || (log.driver().isEmpty() || log.driver().equals("json-file")) && log.most().isEmpty();
    }

    private void add(Kind kind, boolean grave, String service, String what, String other, Where where, Draft.Act cure) {
        all.add(new Flaw(kind, grave, service.isEmpty() ? List.of() : List.of(service), what, other, where, cure));
    }

    private interface Wanted {
        boolean of(Service one);
    }

    private interface Cure {
        void of(Draft.Pens pens, Service one) throws ComposeEdit.Refused;
    }

    /** What several of them have in common is one thing to put right. */
    private void grouped(Kind kind, Wanted wanted, Cure cure) {
        List<Service> its = file.services().stream().filter(wanted::of).toList();
        if (!its.isEmpty()) {
            all.add(new Flaw(kind, false, its.stream().map(Service::name).toList(), "", "", its.get(0).where(), pens -> {
                for (Service one : its) {
                    cure.of(pens, one);
                }
            }));
        }
    }

    /** One that others wait for until it is done: it is there to end. */
    private boolean ends(Service its) {
        return file.services().stream().map(one -> one.need(its.name()))
                .anyMatch(need -> need != null && need.how().equals("service_completed_successfully"));
    }

    // The keys

    private void keys(String text, int which) {
        Book book = ComposeBook.book();
        for (YamlPlace.Key key : YamlPlace.keys(text)) {
            Where where = new Where(which, key.line(), key.line());
            if (key.path().equals(List.of("version"))) {
                add(Kind.OLD_KEY, false, "", "version", "", where, pens -> pens.at(where).yaml().drop(0, "version"));
            } else if (book.wrong(key.path())) {
                String near = book.nearest(key.path());
                String name = key.path().get(key.path().size() - 1);
                String service = key.path().size() > 2 && key.path().get(0).equals("services") ? key.path().get(1) : "";
                add(Kind.UNKNOWN_KEY, true, service, name, near, where, near.isEmpty() ? null : pens ->
                        pens.at(where).yaml().rename(key.line(), name, near));
            }
        }
    }

    // The whole file

    private void whole() {
        Map<String, Service> taken = new LinkedHashMap<>();
        for (Service one : file.services()) {
            for (Port port : one.ports()) {
                if (port.port() == 0) {
                    continue;
                }
                String key = port.port() + "/" + port.protocol();
                Service before = taken.putIfAbsent(key, one);
                if (before != null && clash(before, port)) {
                    int free = free(port.port());
                    all.add(new Flaw(Kind.PORT_TWICE, true, List.of(before.name(), one.name()).stream().distinct().toList(),
                            String.valueOf(port.port()),
                            String.valueOf(free), port.where(), pens -> pens.port(one.name(), port,
                            new Port(port.address(), free, port.inside(), port.protocol(),
                            "", Where.NOWHERE))));
                }
            }
        }
        missing.forEach(one -> all.add(new Flaw(Kind.NO_VALUE, true, one.services(), one.name(), "", one.where(), null)));
        for (FileLinks.Link link : FileLinks.of(file)) {
            if (link.network().isEmpty() && link.calls()) {
                String theirs = file.service(link.to()).networks().stream().findFirst().orElse("");
                all.add(new Flaw(Kind.APART, true, List.of(link.from(), link.to()), link.by(), theirs, file.service(link.from()).where(),
                        theirs.isEmpty() ? null
                        : pens -> pens.of(link.from(), "networks").plug(link.from(), theirs, true)));
            }
        }
    }

    private boolean clash(Service before, Port port) {
        return before.ports().stream().anyMatch(one -> one != port && one.port() == port.port() && one.protocol().equals(port.protocol())
                && (one.address().equals(port.address()) || one.address().isEmpty() || port.address().isEmpty()));
    }

    /** The next one nobody in the file takes. */
    private int free(int port) {
        int free = port + 1;
        while (taken(free)) {
            free++;
        }
        return free;
    }

    private boolean taken(int port) {
        return file.services().stream().flatMap(one -> one.ports().stream()).anyMatch(one -> one.port() == port);
    }

    // One service

    private void service(Service one) {
        String name = one.name();
        Known known = Known.of(one.image());
        if (one.image().isEmpty() && one.build().isEmpty()) {
            add(Kind.NO_IMAGE, true, name, "", "", one.where(), null);
        }
        for (Port port : one.ports()) {
            if (port.inside() < 1 || port.inside() > 65535 || port.port() > 65535) {
                add(Kind.PORT_WRONG, true, name, port.raw(), "", port.where(), null);
            } else if (known != null && known.base() && port.address().isEmpty() && port.port() > 0 && port.inside() != 15672) {
                add(Kind.BASE_OPEN, true, name, String.valueOf(port.port()), "", port.where(), pens ->
                        pens.port(name, port, new Port("127.0.0.1", port.port(),
                        port.inside(), port.protocol(), "", Where.NOWHERE)));
            }
        }
        around(one);
        data(one, known);
        secrets(one);
        if (one.privileged()) {
            add(Kind.EVERY_RIGHT, false, name, "", "", one.where(), pens -> pens.of(name, "privileged").drop(name, "privileged"));
        }
        if (one.gives().stream().anyMatch(give -> give.source().endsWith("docker.sock"))) {
            add(Kind.COMMANDS_DOCKER, false, name, "", "", one.where(), null);
        }
        if (one.build().isEmpty() && !one.image().isEmpty() && !one.image().contains("@") && Box.tag(one.image()).matches("|latest")) {
            add(Kind.NO_VERSION, false, name, one.image(), "", one.where(), null);
        }
    }

    private void around(Service one) {
        String name = one.name();
        for (Need need : one.needs()) {
            Service other = file.service(need.service());
            if (other == null) {
                add(Kind.NO_SERVICE, true, name, need.service(), "", one.where(), pens ->
                        pens.of(name, "depends_on").needs(name, need.service(), null));
            } else if (need.how().equals("service_healthy") && other.check() == null && !other.image().isEmpty()) {
                Known known = Known.of(other.image());
                boolean itself = known == null || known.check().isEmpty();
                // An image may bring its own, which the file does not say.
                if (!itself) {
                    add(Kind.NO_CHECK, false, other.name(), name, known.check(), other.where(), pens ->
                            pens.of(other.name(), "healthcheck").check(other.name(),
                            new Check(checked(other, known), "10s", 5, "")));
                }
            }
        }
        for (String network : one.networks()) {
            if (file.networks().stream().noneMatch(its -> its.name().equals(network))) {
                add(Kind.NO_NETWORK, true, name, network, "", one.where(), pens -> pens.having("networks", network).network(network, false, false));
            }
        }
        for (Give give : one.gives()) {
            if (give.named() && file.volumes().stream().noneMatch(its -> its.name().equals(give.source()))) {
                add(Kind.NO_VOLUME, true, name, give.source(), "", give.where(), pens -> pens.having("volumes", give.source()).volume(give.source()));
            }
        }
    }

    /** The command that asks it, with the account it is given rather than one that may not be there. */
    static String checked(Service one, Known known) {
        Var user = one.variable("POSTGRES_USER");
        return known.check().replace("${POSTGRES_USER:-postgres}", user == null || user.value() == null || user.value().isEmpty() ? "postgres"
                : user.value());
    }

    private void data(Service one, Known known) {
        String name = one.name();
        if (known == null || !known.base() || known.at().isEmpty() || !one.build().isEmpty()) {
            return;
        }
        String old = "/var/lib/postgresql/data";
        Give before = one.at(old);
        if (known.at().equals("/var/lib/postgresql") && before != null) {
            add(Kind.DATA_MOVED, true, name, old, known.at(), before.where(), running.contains(name) ? null
                    : pens -> pens.give(name, before, new Give(before.source(), known.at(), before.readOnly(), before.kind(), Where.NOWHERE)));
            return;
        }
        if (one.gives().stream().anyMatch(give -> !give.kind().equals("tmpfs")
                && (known.at().equals(give.at()) || known.at().startsWith(give.at() + "/")
                || give.at().startsWith(known.at() + "/")))) {
            return;
        }
        // Without its own place, what it holds is in a volume nobody named: it is not found again by the one that follows.
        if (known.program().equals("redis") || known.program().equals("valkey") || known.program().equals("rabbitmq")) {
            return;
        }
        add(Kind.DATA_LOST, true, name, known.at(), name + "-data", one.where(), running.contains(name) ? null
                : pens -> pens.give(name, null, new Give(name + "-data", known.at(), false, "volume", Where.NOWHERE)));
    }

    private void secrets(Service one) {
        for (Var variable : one.variables()) {
            if (variable.value() == null || !Known.secret(variable.name(), variable.value())) {
                continue;
            }
            if (Known.weak(variable.value())) {
                add(Kind.WEAK, true, one.name(), variable.name(), "", variable.where(), null);
            } else if (variable.written()) {
                String name = shared(one, variable);
                add(Kind.SECRET, false, one.name(), variable.name(), name, variable.where(), pens -> pens.hide(one.name(), variable, name));
            }
        }
    }

    /** What a secret is called in the .env: its own name, or with the name of its service when another one is called so. */
    private String shared(Service one, Var variable) {
        boolean another = file.services().stream().filter(other -> other != one).map(other -> other.variable(variable.name()))
                .anyMatch(other -> other != null && !java.util.Objects.equals(other.value(), variable.value()))
                || file.uses().stream().anyMatch(use -> use.name().equals(variable.name()) && !variable.value().equals(use.value()));
        return another ? one.name().toUpperCase(java.util.Locale.ROOT).replaceAll("[^A-Z0-9]", "_") + "_" + variable.name() : variable.name();
    }
}
