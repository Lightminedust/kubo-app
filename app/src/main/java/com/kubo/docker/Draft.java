package com.kubo.docker;

import com.kubo.conf.LineDiff;
import com.kubo.docker.ComposeEdit.Refused;
import com.kubo.docker.ComposeEdit.Why;
import com.kubo.model.docker.ComposeFile;
import com.kubo.model.docker.ComposeFile.Give;
import com.kubo.model.docker.ComposeFile.Port;
import com.kubo.model.docker.ComposeFile.Var;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The files of a stack while somebody changes them: each change is written in them at once and can be taken back. Nothing reaches the
 * server before it is asked for.
 */
public final class Draft {

    /** Something that changes in the files. */
    public interface Act {
        void on(Pens pens) throws Refused;
    }

    /** @param key what the change is about: changed again, it takes the place of the one before */
    private record State(String key, List<String> texts, String env) {
    }

    private final List<String> paths;
    private final String envPath;
    /** The .env is there and this account may not read it: nothing is known of what it holds, and nothing is written in it. */
    private final boolean shut;
    private State was;
    private State now;
    private final Deque<State> before = new ArrayDeque<>();
    private ComposeFile then;
    private ComposeFile.Log usual;
    private ComposeFile file;

    /**
     * @param files the files of the stack, the later ones completing the first
     * @param env   its .env, whose content is null when there is none
     */
    public Draft(List<Jobs.Text> files, Jobs.Text env) {
        this(files, env, false);
    }

    /** @param shut whether there is a .env that this account may not read */
    public Draft(List<Jobs.Text> files, Jobs.Text env, boolean shut) {
        this.shut = shut;
        paths = files.stream().map(Jobs.Text::path).toList();
        envPath = env.path();
        was = new State("", files.stream().map(Jobs.Text::content).toList(), env.content());
        now = was;
        understand();
        then = file;
    }

    /** @param log what Docker does with a log nobody says anything of, null when it keeps all of it */
    public Draft usual(ComposeFile.Log log) {
        usual = log;
        return this;
    }

    public ComposeFile.Log usual() {
        return usual;
    }

    private void understand() {
        file = ComposeRead.of(now.texts(), values());
    }

    // What there is

    /** What the files say now. */
    public ComposeFile file() {
        return file;
    }

    /** What they said before anything was changed. */
    public ComposeFile then() {
        return then;
    }

    public List<String> paths() {
        return paths;
    }

    public String text(int file) {
        return now.texts().get(file);
    }

    /** The .env, or null when there is none. */
    public String env() {
        return now.env();
    }

    /** What it held before anything was changed. */
    public String envThen() {
        return was.env();
    }

    public String envPath() {
        return envPath;
    }

    public Map<String, String> values() {
        return EnvText.of(now.env()).values();
    }

    /** Whether there is a .env that this account may not read. */
    public boolean shut() {
        return shut;
    }

    /** What the files ask for and nothing gives. What a .env that cannot be read may hold is not among them. */
    public List<ComposeFile.Use> missing() {
        return shut ? List.of() : file.uses().stream().filter(ComposeFile.Use::missing).toList();
    }

    public boolean touched() {
        return !now.texts().equals(was.texts()) || !Objects.equals(now.env(), was.env());
    }

    /** What was read of the server: the changes are made in these, and in no others. The .env has no content when there was none. */
    public List<Jobs.Text> read() {
        List<Jobs.Text> all = new ArrayList<>();
        for (int i = 0; i < paths.size(); i++) {
            all.add(new Jobs.Text(paths.get(i), was.texts().get(i)));
        }
        all.add(new Jobs.Text(envPath, was.env()));
        return all;
    }

    /** The files that are no longer the same. */
    public List<Jobs.Text> written() {
        List<Jobs.Text> all = new ArrayList<>();
        for (int i = 0; i < paths.size(); i++) {
            if (!now.texts().get(i).equals(was.texts().get(i))) {
                all.add(new Jobs.Text(paths.get(i), now.texts().get(i)));
            }
        }
        if (!Objects.equals(now.env(), was.env())) {
            all.add(new Jobs.Text(envPath, now.env() == null ? "" : now.env()));
        }
        return all;
    }

    /** What changes in each of them, line by line. */
    public Map<String, List<LineDiff.Line>> lines() {
        Map<String, List<LineDiff.Line>> all = new LinkedHashMap<>();
        for (Jobs.Text one : written()) {
            int at = paths.indexOf(one.path());
            String old = at < 0 ? was.env() == null ? "" : was.env() : was.texts().get(at);
            all.put(one.path(), LineDiff.of(old, one.content()).stream().filter(line -> line.change() != LineDiff.Change.SAME).toList());
        }
        return all;
    }

    // Who changes

    /** The services that are there before and after, and are not told the same any more: they are made again. */
    public List<String> changed() {
        Map<String, Object> old = ComposeRead.shapes(was.texts(), EnvText.of(was.env()).values());
        Map<String, Object> its = ComposeRead.shapes(now.texts(), values());
        return its.keySet().stream().filter(old::containsKey).filter(one -> !its.get(one).equals(old.get(one))).toList();
    }

    public List<String> added() {
        return file.services().stream().map(ComposeFile.Service::name).filter(one -> then.service(one) == null).toList();
    }

    public List<String> dropped() {
        return then.services().stream().map(ComposeFile.Service::name).filter(one -> file.service(one) == null).toList();
    }

    // Changing

    /**
     * Writes a change in the files.
     *
     * @param key what it is about, such as {@code web port 80}: typed letter by letter it is one change, not twenty; empty for one of its own
     */
    public void change(String key, Act act) throws Refused {
        boolean again = !key.isEmpty() && key.equals(now.key()) && !before.isEmpty();
        State base = again ? before.peek() : now;
        Pens pens = new Pens(base.texts(), base.env(), shut ? envPath : "");
        act.on(pens);
        State next = new State(key, pens.texts(), pens.envText());
        if (next.texts().equals(base.texts()) && Objects.equals(next.env(), base.env())) {
            if (again) {
                now = before.pop();
                understand();
            }
            return;
        }
        if (!again) {
            before.push(now);
        }
        now = next;
        understand();
    }

    /** Another text in place of one of the files, typed by hand. */
    public void text(int which, String text) {
        List<String> all = new ArrayList<>(now.texts());
        all.set(which, text);
        if (all.equals(now.texts())) {
            return;
        }
        if (!now.key().equals("text " + which)) {
            before.push(now);
        }
        now = new State("text " + which, List.copyOf(all), now.env());
        understand();
    }

    /** Another text in place of the .env, typed by hand. */
    public void env(String text) {
        if (shut || text.equals(now.env() == null ? "" : now.env())) {
            return;
        }
        if (!now.key().equals("text .env")) {
            before.push(now);
        }
        now = new State("text .env", now.texts(), text);
        understand();
    }

    /** The next change is another one, even about the same thing. */
    public void rest() {
        now = new State("", now.texts(), now.env());
    }

    public boolean canUndo() {
        return !before.isEmpty();
    }

    public void undo() {
        if (!before.isEmpty()) {
            now = before.pop();
            understand();
        }
    }

    /** Back to what the files said at first. */
    public void forget() {
        before.clear();
        now = was;
        understand();
    }

    /** What is written now is what is on the server. */
    public void kept() {
        was = new State("", now.texts(), now.env());
        now = was;
        then = file;
        before.clear();
    }

    /** One of them was written as it is now, whatever became of the others. */
    public void kept(String path) {
        List<String> texts = new ArrayList<>(was.texts());
        int at = paths.indexOf(path);
        if (at >= 0) {
            texts.set(at, now.texts().get(at));
        }
        was = new State("", List.copyOf(texts), path.equals(envPath) ? now.env() : was.env());
        then = ComposeRead.of(was.texts(), EnvText.of(was.env()).values());
    }

    /** What writes in the files: each thing goes where it is said already, and what comes from a variable goes to the .env. */
    public static final class Pens {
        private final List<ComposePen> files = new ArrayList<>();
        private EnvText env;
        /** The path of a .env nobody may read, else empty. */
        private final String shut;

        Pens(List<String> texts, String env, String shut) throws Refused {
            this.shut = shut;
            for (String text : texts) {
                files.add(ComposePen.of(text));
            }
            this.env = env == null ? null : EnvText.of(env);
        }

        private List<String> texts() {
            return files.stream().map(ComposePen::text).toList();
        }

        private String envText() {
            return env == null ? null : env.text();
        }

        /** The last file that says one of these of a service, which has the last word; else the first that has the service. */
        public ComposePen of(String service, String... keys) throws Refused {
            for (int i = files.size() - 1; i >= 0; i--) {
                for (String key : keys) {
                    if (files.get(i).has(service, key)) {
                        return files.get(i);
                    }
                }
            }
            return files.stream().filter(one -> one.has(service)).findFirst().orElseThrow(() -> new Refused(Why.NO_SERVICE, service));
        }

        /** The file a line of a service was read in. */
        public ComposePen at(ComposeFile.Where where) {
            return files.get(Math.min(where.file(), files.size() - 1));
        }

        public ComposePen first() {
            return files.get(0);
        }

        /** The last file that has a network or a volume, else the first. */
        public ComposePen having(String kind, String name) {
            for (int i = files.size() - 1; i > 0; i--) {
                if (files.get(i).yaml().has(kind, name)) {
                    return files.get(i);
                }
            }
            return files.get(0);
        }

        public EnvText env() throws Refused {
            if (!shut.isEmpty()) {
                throw new Refused(Why.CLOSED, shut);
            }
            env = env == null ? EnvText.of("") : env;
            return env;
        }

        private Map<String, String> values() {
            return env == null ? Map.of() : env.values();
        }

        // What may come from a variable

        /** What a text takes from a variable is changed where the variable has its value. */
        private void through(Refused refused, String wanted) throws Refused {
            if (refused.why() != Why.VARIABLE) {
                throw refused;
            }
            String raw = refused.getMessage();
            for (String name : Filled.uses(raw).keySet()) {
                Map<String, String> all = new LinkedHashMap<>(values());
                all.put(name, "\u0001");
                String[] part = Filled.of(raw, all, (one, other) -> { }).split("\u0001", -1);
                if (part.length == 2 && wanted.length() > part[0].length() + part[1].length() && wanted.startsWith(part[0])
                        && wanted.endsWith(part[1])) {
                    env().set(name, wanted.substring(part[0].length(), wanted.length() - part[1].length()));
                    return;
                }
            }
            throw refused;
        }

        /** @param key a key of the service that has one value */
        public void set(String service, String key, String value) throws Refused {
            try {
                of(service, key).set(service, key, ComposePen.literal(value));
            } catch (Refused refused) {
                through(refused, value);
            }
        }

        public void port(String service, Port was, Port now) throws Refused {
            try {
                (was == null ? of(service, "ports") : at(was.where())).port(service, was, now);
            } catch (Refused refused) {
                if (now == null) {
                    throw refused;
                }
                through(refused, ComposePen.said(now));
            }
        }

        public void give(String service, Give was, Give now) throws Refused {
            try {
                (was == null ? of(service, "volumes") : at(was.where())).give(service, was, now);
            } catch (Refused refused) {
                if (now == null) {
                    throw refused;
                }
                through(refused, ComposePen.said(now));
            }
        }

        /** @param value what is typed, null to take the variable out */
        public void variable(String service, Var was, String name, String value) throws Refused {
            ComposePen file = was == null ? of(service, "environment") : at(was.where());
            if (was != null && !was.name().equals(name)) {
                file.variable(service, was.name(), null);
            }
            try {
                file.variable(service, name, value == null ? null : ComposePen.literal(value));
            } catch (Refused refused) {
                through(refused, refused.getMessage().startsWith(name + "=") ? name + "=" + value : value);
            }
        }

        /** Puts what a variable holds in the .env, and only its name in the file. */
        public void hide(String service, Var variable, String name) throws Refused {
            env().set(name, variable.value() == null ? "" : variable.value());
            at(variable.where()).variable(service, variable.name(), "${" + name + "}");
        }
    }
}
