package com.kubo.databases.make;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.Store.Kind;
import com.kubo.databases.make.Asked.Reach;
import com.kubo.databases.make.Flavour.Extra;
import com.kubo.databases.make.NewStore.Home;
import com.kubo.docker.ComposeEdit.Refused;
import com.kubo.docker.ReadyMade;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A database while it is being thought of: what was asked so far, right or not, and the files of the last time it could be written.
 * What nobody chose follows what was: its folder has the name of its project, and so has what is in it.
 */
public final class Making {

    private static final Set<String> SECOND = Set.of(Flavour.MYSQL.id(), Flavour.MARIADB.id());
    private static final Set<String> OF_MYSQL = Set.of("mysql", "sys", "information_schema", "performance_schema");
    private static final Set<String> OF_MONGO = Set.of("admin", "local", "config");

    private final Ground ground;
    private NewStore store;
    /** As it was asked, even when it cannot be written so. */
    private Asked asked;
    private String project;
    private String folder;
    private boolean named;
    private boolean placed;
    private boolean based;
    private Refused refused;
    /** What is to be done in it once it is there. */
    private String start = "";

    public Making(Ground ground, Flavour flavour) {
        this.ground = ground;
        project = ground.name(flavour.id());
        folder = ground.folder(project);
        asked = Asked.of(flavour, flavour.id(), "app", ReadyMade.secret(), root(flavour), ground.free(flavour.port()));
        store = made(Home.fresh(project, folder, ground.tool()), asked);
    }

    private static String root(Flavour flavour) {
        return SECOND.contains(flavour.id()) ? ReadyMade.secret() : "";
    }

    private static NewStore made(Home home, Asked asked) {
        try {
            return new NewStore(home, asked);
        } catch (Refused refused) {
            throw new IllegalStateException(refused.getMessage(), refused);
        }
    }

    public Ground ground() {
        return ground;
    }

    public NewStore store() {
        return store;
    }

    public Asked asked() {
        return asked;
    }

    public boolean own() {
        return store.home().own();
    }

    /** The project it is in, as it was typed. */
    public String project() {
        return project;
    }

    public String folder() {
        return folder;
    }

    public String start() {
        return start;
    }

    public void start(String text) {
        start = text;
    }

    // Asking

    /** Asks something else of it. It is written as soon as nothing keeps it from being so. */
    public void ask(Asked now) {
        if (now.extra() != asked.extra() || now.flavour() != asked.flavour()) {
            turned(asked.extra(), now.extra());
        }
        asked = now;
        write();
    }

    /** What an image brings is still to be turned on in the database: that is the first thing done in it. */
    private void turned(Extra before, Extra now) {
        String was = before == Extra.NONE ? "" : on(before);
        String rest = !was.isEmpty() && start.startsWith(was) ? start.substring(was.length()) : start;
        start = now == Extra.NONE ? rest : on(now) + rest;
    }

    private static String on(Extra extra) {
        return "create extension if not exists " + extra.extension() + ";\n";
    }

    private void write() {
        refused = null;
        if (!unwritable().isEmpty()) {
            return;
        }
        try {
            store.ask(asked);
        } catch (Refused why) {
            refused = why;
        }
    }

    public void flavour(Flavour flavour) {
        if (flavour == asked.flavour()) {
            return;
        }
        Asked was = asked;
        String service = own() ? flavour.id() : free(flavour.id());
        String base = was.base().isEmpty() ? based(project) : was.base();
        String user = was.user().isEmpty() ? based(project) : was.user();
        int port = was.port() == ground.free(was.flavour().port()) ? ground.free(flavour.port()) : was.port();
        Asked now = Asked.of(flavour, service, base, was.password(), was.root().isEmpty() ? root(flavour) : SECOND.contains(flavour.id()) ? was.root()
                : "", port)
                .reach(was.reach(), port).memory(was.memory()).folder(was.folder()).users(was.users());
        ask(flavour.named() ? now.user(user) : now);
        if (own() && !named) {
            project(ground.name(flavour.id()));
            named = false;
        }
    }

    private String free(String name) {
        String its = name;
        for (int i = 2; there(its); i++) {
            its = name + "-" + i;
        }
        return its;
    }

    private boolean there(String service) {
        return store.home().files().stream().anyMatch(one -> com.kubo.docker.ComposeRead.of(one.content(), Map.of()).service(service) != null);
    }

    /** The name of a project of its own. */
    public void project(String name) {
        project = name;
        named = true;
        if (!placed) {
            folder = ground.folder(name);
        }
        if (!based && asked.flavour().named() && !name.isEmpty() && !name.equals(ground.name(asked.flavour().id()))) {
            asked = asked.base(based(name)).user(based(name));
        }
        move();
    }

    /** The folder a project of its own is written in. */
    public void folder(String path) {
        folder = path;
        placed = true;
        move();
    }

    public void base(String name) {
        based = true;
        ask(asked.base(name));
    }

    public void user(String name) {
        based = true;
        ask(asked.user(name));
    }

    /** As a database is called after something that may have other letters. */
    static String based(String name) {
        String its = name.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]+", "_").replaceAll("^_+|_+$", "");
        return its.isEmpty() || !Character.isLetter(its.charAt(0)) ? "app" : its;
    }

    /** Its files go somewhere else: what was typed in them goes along. */
    private void move() {
        if (!named(project) || !path(folder)) {
            write();
            return;
        }
        String text = store.typed() ? store.draft().text(0) : null;
        String env = store.typed() ? store.draft().env() : null;
        NewStore next = made(Home.fresh(project, folder, ground.tool()), store.asked());
        if (text != null) {
            next.type(-1, env == null ? "" : env);
            next.type(0, text);
        }
        store = next;
        write();
    }

    /** In a project that is there, or in one of its own again. @param home null for its own */
    public void into(Home home) {
        String service = asked.flavour().id();
        if (home == null) {
            project = ground.name(service);
            named = false;
            placed = false;
            folder = ground.folder(project);
            asked = asked.service(service).users(List.of());
            store = made(Home.fresh(project, folder, ground.tool()), asked);
            return;
        }
        project = home.stack().name();
        folder = home.stack().folder();
        String name = service;
        for (int i = 2; com.kubo.docker.ComposeRead.of(String.join("\n", home.files().get(0).content()), Map.of()).service(name) != null; i++) {
            name = service + "-" + i;
        }
        asked = asked.service(name).users(List.of()).reach(Reach.PROJECT, asked.port());
        if (!based && asked.flavour().named()) {
            asked = asked.base(based(project)).user(based(project));
        }
        store = made(home, asked);
    }

    /** Typed in one of its files. @param file negative for the .env */
    public void type(int file, String text) {
        store.type(file, text);
        if (!store.lost()) {
            asked = store.asked();
            refused = null;
        }
    }

    // What is wrong

    private static boolean named(String project) {
        return project.matches("[a-z0-9][a-z0-9_-]*");
    }

    private static boolean path(String folder) {
        return folder.matches("/[\\w.@+-]+(/[\\w.@+-]+)*/?") && !(folder + "/").contains("/../");
    }

    private static boolean plain(String name) {
        return name.matches("[A-Za-z_][A-Za-z0-9_-]*");
    }

    /** What cannot even be written, by what it is about. */
    private Map<Part, String> unwritable() {
        Map<Part, String> all = new EnumMap<>(Part.class);
        if (!own() && !asked.service().matches("[a-zA-Z0-9][a-zA-Z0-9._-]*")) {
            all.put(Part.NAME, asked.service().isEmpty() ? t("it needs a name") : t("letters, figures, - and _ only"));
        } else if (!own() && there(asked.service())) {
            all.put(Part.NAME, t("{0} is there already", asked.service()));
        }
        if (asked.flavour().named()) {
            named(all, Part.BASE, asked.base());
            named(all, Part.USER, asked.user());
        }
        if (asked.password().isEmpty()) {
            all.put(Part.PASSWORD, t("it needs a password"));
        } else if (!asked.password().matches("[!-~]+") || asked.password().matches(".*['\"`$\\\\#].*")) {
            all.put(Part.PASSWORD, t("no space, no accent, none of {0}", "' \" ` $ \\ #"));
        }
        if (asked.reach() != Reach.PROJECT && (asked.port() < 1 || asked.port() > 65_535)) {
            all.put(Part.REACH, t("a port, from 1 to 65535"));
        }
        if (!asked.folder().isEmpty() && !path(asked.folder())) {
            all.put(Part.DATA, t("the whole path of a folder"));
        }
        if (asked.tag().isEmpty() || !asked.tag().matches("[\\w][\\w.-]*")) {
            all.put(Part.VERSION, t("which version"));
        }
        asked.knobs().forEach((knob, value) -> {
            if (knob != Knob.FULL && knob != Knob.KEPT && !value.matches("[1-9]\\d{0,6}")) {
                all.put(Part.KNOBS, t("a whole number"));
            }
        });
        return all;
    }

    private static void named(Map<Part, String> all, Part part, String name) {
        if (name.isEmpty()) {
            all.put(part, t("it needs a name"));
        } else if (!plain(name)) {
            all.put(part, t("letters, figures, - and _ only"));
        }
    }

    /** All that keeps it from being made, by what it is about. */
    public Map<Part, String> wrong() {
        Map<Part, String> all = unwritable();
        if (own()) {
            if (!named(project)) {
                all.put(Part.NAME, project.isEmpty() ? t("it needs a name") : t("small letters, figures, - and _ only"));
            } else if (ground.there(project)) {
                all.put(Part.NAME, t("{0} is there already", project));
            }
            if (!path(folder)) {
                all.put(Part.FOLDER, t("the whole path of a folder"));
            }
        }
        Flavour flavour = asked.flavour();
        boolean mysql = flavour.kind() == Kind.MYSQL;
        if (mysql && asked.user().equals("root")) {
            all.putIfAbsent(Part.USER, t("{0} is there already", "root"));
        }
        if (mysql && asked.user().length() > 32) {
            all.putIfAbsent(Part.USER, t("{0} letters at most", 32));
        }
        if (mysql && OF_MYSQL.contains(asked.base()) || flavour == Flavour.MONGO && OF_MONGO.contains(asked.base())) {
            all.putIfAbsent(Part.BASE, t("{0} is there already", asked.base()));
        }
        if (asked.password().length() < 8) {
            all.putIfAbsent(Part.PASSWORD, t("{0} letters at least", 8));
        }
        if (asked.reach() != Reach.PROJECT && ground.taken(asked.port())) {
            String who = ground.who(asked.port());
            all.putIfAbsent(Part.REACH, who.isEmpty() ? t("port {0} is taken", String.valueOf(asked.port())) : t("taken by {0}", who));
        }
        String held = asked.knobs().get(flavour.kind() == Kind.REDIS ? Knob.MOST : Knob.CACHE);
        if (asked.memory() > 0 && held != null && held.matches("\\d{1,7}") && Long.parseLong(held) << 20 >= asked.memory()) {
            all.putIfAbsent(Part.KNOBS, t("as much as all it may take"));
        }
        return all;
    }

    /** Why what is asked could not be written in the files, null when it was. */
    public Refused refused() {
        return refused;
    }

    /** The port it would have when the one that is asked is taken. */
    public int another() {
        return ground.free(asked.port());
    }
}
