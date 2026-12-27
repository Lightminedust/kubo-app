package com.kubo.databases.make;

import com.kubo.databases.make.Asked.Reach;
import com.kubo.databases.make.Flavour.Extra;
import com.kubo.docker.ComposeEdit.Refused;
import com.kubo.docker.Draft;
import com.kubo.docker.EnvText;
import com.kubo.docker.Jobs;
import com.kubo.docker.ReadyMade;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.ComposeFile;
import com.kubo.model.docker.ComposeFile.Check;
import com.kubo.model.docker.ComposeFile.Give;
import com.kubo.model.docker.ComposeFile.Port;
import com.kubo.model.docker.ComposeFile.Service;
import com.kubo.model.docker.ComposeFile.Where;
import com.kubo.model.docker.Stack;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * A database that is not there yet: what is asked of it, and the files that make it. What is asked is written in them, what they say is
 * read again, and what somebody typed in them stays there whatever is asked next.
 */
public final class NewStore {

    /**
     * Where its files are: a folder of its own, or the one of a project that is there.
     *
     * @param env   its .env, whose content is null when there is none
     * @param shut  whether there is a .env this account may not read
     */
    public record Home(Stack stack, List<Jobs.Text> files, Jobs.Text env, boolean shut) {
        public Home {
            files = List.copyOf(files);
        }

        /** A project of its own, that nothing is written of yet. */
        public static Home fresh(String project, String folder, Stack.Tool tool) {
            String file = folder + "/compose.yaml";
            return new Home(new Stack(project, folder, List.of(file), List.of(), Stack.Access.HERE, tool, List.of(), "", List.of()),
                    List.of(new Jobs.Text(file, "")), new Jobs.Text(folder + "/.env", null), false);
        }

        public boolean own() {
            return files.stream().allMatch(one -> one.content().isEmpty());
        }

        Draft draft() {
            return new Draft(files, env, shut);
        }
    }

    private final Home home;
    private Asked asked;
    /** What the files are out of what is asked alone, and what they are with what was typed. */
    private Draft made;
    private Draft draft;
    /** What was typed says it no longer, or says it in a way that cannot be read: nothing can be asked until it is put right. */
    private boolean lost;

    public NewStore(Home home, Asked asked) throws Refused {
        this.home = home;
        this.asked = asked;
        made = written(asked);
        draft = made;
    }

    public Home home() {
        return home;
    }

    public Asked asked() {
        return asked;
    }

    public Draft draft() {
        return draft;
    }

    /** Whether something is in the files that was typed there. */
    public boolean typed() {
        return !texts(made).equals(texts(draft)) || !Objects.equals(made.env(), draft.env());
    }

    /** Whether the files no longer say which database it is. */
    public boolean lost() {
        return lost;
    }

    public Service service() {
        return draft.file().service(asked.service());
    }

    private static List<String> texts(Draft of) {
        List<String> all = new ArrayList<>();
        for (int i = 0; i < of.paths().size(); i++) {
            all.add(of.text(i));
        }
        return all;
    }

    // What is asked

    /** Asks something else: it is written in the files, beside what was typed in them. */
    public void ask(Asked now) throws Refused {
        if (now.equals(asked) || lost) {
            return;
        }
        Draft next = written(now);
        Draft both = written(now);
        for (int i = 0; i < next.paths().size(); i++) {
            both.text(i, Threeway.of(made.text(i), next.text(i), draft.text(i)));
        }
        both.env(Threeway.of(Objects.requireNonNullElse(made.env(), ""), Objects.requireNonNullElse(next.env(), ""),
                Objects.requireNonNullElse(draft.env(), "")));
        asked = now;
        made = next;
        draft = both;
    }

    /** Typed in one of the files: what it says of the database is asked from now on. @param file negative for the .env */
    public void type(int file, String text) {
        if (file < 0) {
            draft.env(text);
        } else {
            draft.text(file, text);
        }
        Asked now = read();
        lost = now == null;
        if (lost) {
            return;
        }
        try {
            made = written(now);
            asked = now;
        } catch (Refused refused) {
            lost = true;
        }
    }

    // Writing

    private Draft written(Asked its) throws Refused {
        Draft all = home.draft();
        ComposeFile before = all.file();
        ReadyMade ready = ready(its);
        Map<Integer, Integer> open = its.reach() == Reach.PROJECT ? Map.of() : Map.of(its.flavour().port(), its.port());
        Iterator<String> secrets = (its.root().isEmpty() ? List.of(its.password()) : List.of(its.password(), its.root())).iterator();
        all.change("", pens -> {
            ready.add(pens, before, new ReadyMade.Wish(its.service(), its.tag(), open, its.reach() == Reach.EVERYBODY, its.users()), secrets::next);
            if (its.memory() > 0) {
                pens.first().limit(its.service(), its.memory(), 0);
            }
        });
        if (!its.folder().isEmpty()) {
            Give was = all.file().service(its.service()).gives().get(0);
            all.change("", pens -> {
                pens.first().give(its.service(), was, new Give(its.folder(), was.at(), false, "bind", Where.NOWHERE));
                pens.first().dropVolume(was.source());
            });
        }
        return all;
    }

    /** What most people run, with the names that are asked. */
    private static ReadyMade ready(Asked its) {
        Flavour flavour = its.flavour();
        ReadyMade usual = flavour.ready();
        Map<String, String> values = new LinkedHashMap<>(usual.values());
        if (flavour.named()) {
            values.put(flavour.user, its.user());
            values.put(flavour.base, its.base());
        }
        if (flavour == Flavour.MARIADB) {
            values.remove("MARIADB_RANDOM_ROOT_PASSWORD");
            values.put("MARIADB_ROOT_PASSWORD", "*");
        }
        StringBuilder command = new StringBuilder();
        boolean redis = flavour.kind() == com.kubo.databases.Store.Kind.REDIS;
        if (redis) {
            command.append(flavour == Flavour.REDIS ? "redis-server" : "valkey-server").append(" --requirepass #").append(flavour.password);
        } else if (flavour == Flavour.POSTGRES && !its.knobs().isEmpty()) {
            command.append("postgres");
        }
        for (Knob knob : Knob.of(flavour)) {
            String value = its.knobs().getOrDefault(knob, redis && knob == Knob.KEPT ? "yes" : null);
            if (value != null) {
                command.append(command.isEmpty() ? "" : " ").append(knob.written(flavour, value));
            }
        }
        // While it makes its files PostgreSQL answers on its socket, then goes away once more: by its port it only answers when it is there to stay.
        Check check = flavour == Flavour.POSTGRES ? new Check("pg_isready -h 127.0.0.1 -U $POSTGRES_USER -d $POSTGRES_DB", usual.check().every(),
                usual.check().retries(),
                usual.check().start()) : usual.check();
        Map<String, String> gives = new LinkedHashMap<>();
        usual.gives().keySet().forEach(name -> gives.put(name, address(its, "@", flavour.port(), "#" + flavour.password)));
        return new ReadyMade(usual.id(), usual.name(), usual.use(), its.extra() == Extra.NONE ? usual.image() : its.extra().image(), its.tag(),
                usual.doors(),
                usual.keeps(), values, command.toString(), check, gives, "");
    }

    /** How a program reaches it. @param password as it is to be written, which may be the name of a variable */
    private static String address(Asked its, String host, int port, String password) {
        Flavour flavour = its.flavour();
        String who = flavour.named() ? url(its.user()) : "";
        return flavour.scheme + "://" + who + ":" + password + "@" + host + ":" + port + (flavour.named() ? "/" + url(its.base()) : "")
                + (flavour == Flavour.MONGO ? "?authSource=admin" : "");
    }

    /** The same with its password in it. @param host the name of the service, or the server */
    public String address(String host, int port) {
        return address(asked, host, port, url(asked.password()));
    }

    private static String url(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8).replace("+", "%20");
    }

    // Reading

    /** What the files say of it; null when it is not in them any more, or when they cannot be read. */
    private Asked read() {
        ComposeFile file = draft.file();
        if (file.broken() != null) {
            return null;
        }
        Service its = file.service(asked.service());
        if (its == null) {
            // Its name is the one thing that was changed when only one is new.
            List<String> added = draft.added();
            its = added.size() == 1 ? file.service(added.get(0)) : null;
        }
        Flavour flavour = its == null ? null : Flavour.of(its.image());
        if (flavour == null) {
            return null;
        }
        Service told = its;
        Asked now = flavour == asked.flavour() ? asked : new Asked(flavour, Extra.NONE, "", its.name(), asked.base(), asked.user(), asked.password(),
                asked.root(),
                asked.reach(), asked.port(), 0, "", Map.of(), asked.users());
        now = now.service(its.name()).version(Extra.of(its.image()), Box.tag(its.image())).memory(its.memory());
        if (flavour.named()) {
            now = now.base(value(its, flavour.base, now.base())).user(value(its, flavour.user, now.user()));
        }
        now = now.password(value(its, flavour.password, now.password()));
        Port port = its.ports().stream().filter(one -> one.inside() == flavour.port()).findFirst().orElse(null);
        now = now.reach(port == null ? Reach.PROJECT : port.here() ? Reach.SERVER : Reach.EVERYBODY, port == null ? now.port() : port.port());
        Give give = its.gives().stream().filter(one -> flavour.ready().keeps(Box.tag(told.image())).contains(one.at())).findFirst().orElse(null);
        now = now.folder(give == null || give.named() ? "" : give.source());
        for (Knob knob : Knob.values()) {
            now = now.knob(knob, null);
        }
        for (Knob knob : Knob.of(flavour)) {
            String value = knob.read(flavour, its.command());
            if (value != null && !(knob == Knob.KEPT && value.equals("yes"))) {
                now = now.knob(knob, value);
            }
        }
        return now.users(now.users().stream().filter(one -> file.service(one) != null).toList());
    }

    private static String value(Service its, String variable, String before) {
        return its.variable(variable) == null || its.variable(variable).value() == null ? before : its.variable(variable).value();
    }

    /** The values of its .env, hidden or not. */
    public Map<String, String> secrets() {
        return EnvText.of(draft.env()).values();
    }

    /** The volume it keeps its data in as Docker calls it, empty for a folder. */
    public String volume() {
        Service its = service();
        Give give = its == null || its.gives().isEmpty() ? null : its.gives().get(0);
        return give == null || !give.named() ? "" : home.stack().name() + "_" + give.source();
    }
}
