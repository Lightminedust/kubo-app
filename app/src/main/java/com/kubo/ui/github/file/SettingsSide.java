package com.kubo.ui.github.file;

import static com.kubo.i18n.Words.t;

import com.kubo.github.file.Flaw;
import com.kubo.github.file.GitSettings;
import com.kubo.github.file.GitSettings.Entry;
import com.kubo.github.file.GitSettings.Follows;
import com.kubo.github.file.GitSettings.Remote;
import com.kubo.ui.Sheet;
import com.kubo.ui.Sheet.Cell;
import com.kubo.ui.Sheet.Segments;
import com.kubo.ui.drawn.PartRows;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import javafx.scene.Node;
import javafx.scene.control.Label;

/** What git is set to, in a repository or for an account. */
final class SettingsSide extends PartRows<SettingsSide.Part> {

    enum Part { FLAWS, WHO, PLACES, BRANCHES, PULL, PUSH, KEEPS, FIRST, OTHERS, ADDRESS, BRANCH, OUT }

    interface Work {
        GitSettings its();

        boolean repository();

        boolean modules();

        List<Flaw> flaws();

        boolean change(String key, Flaw.Cure act);

        void cure(Flaw flaw);

        /** @param key the line that is looked at, empty for the whole of the file */
        void open(String key);

        void rest();
    }

    private static final String ADDRESS = "\\S+@\\S+:\\S+|(https?|ssh|git|file)://\\S+|/\\S+|\\.\\.?/\\S+";
    private static final Set<String> TOLD = Set.of("remote", "branch", "submodule", "user");

    private final Work work;
    private String key = "";

    SettingsSide(Work work) {
        this.work = work;
    }

    void show(String key, Part part) {
        boolean same = !empty() && key.equals(this.key);
        this.key = key;
        show(same ? null : !key.isEmpty() ? List.of(Part.FLAWS, Part.ADDRESS, Part.BRANCH, Part.OUT) : List.of(Part.FLAWS, Part.WHO, Part.PLACES,
                Part.BRANCHES, Part.PULL, Part.PUSH, Part.KEEPS, Part.FIRST, Part.OTHERS), part != null || same ? part : usual());
    }

    void now(String key) {
        if (key.equals(this.key)) {
            refresh();
        } else {
            show(key, null);
        }
    }

    /** Where a section is set. */
    Part part(String section) {
        return switch (section) {
            case "pull", "rebase", "merge" -> Part.PULL;
            case "push" -> Part.PUSH;
            case "credential" -> Part.KEEPS;
            case "init" -> Part.FIRST;
            default -> Part.OTHERS;
        };
    }

    @Override
    protected Part usual() {
        return told(Part.FLAWS).shown() ? Part.FLAWS : !key.isEmpty() ? Part.ADDRESS : work.modules() || work.repository() ? Part.PLACES : Part.WHO;
    }

    private String name() {
        return key.substring(key.indexOf(' ') + 1);
    }

    /** The place that is looked at. */
    private Remote remote() {
        return key.startsWith("module ") ? work.its().modules().get(name()) : work.its().remotes().stream().filter(one -> one.name().equals(name()))
                .findFirst().orElse(new Remote(name(), "", 0));
    }

    private String section() {
        return key.startsWith("module ") ? "submodule" : "remote";
    }

    private List<Flaw> flaws() {
        return key.isEmpty() ? work.flaws() : work.flaws().stream().filter(one -> one.key().equals(remote().name())).toList();
    }

    private List<Entry> others() {
        return work.its().all().stream().filter(one -> !TOLD.contains(one.section()) && part(one.section()) == Part.OTHERS).toList();
    }

    private String value(String section, String word) {
        return work.its().value(section, "", word);
    }

    @Override
    protected Told told(Part part) {
        GitSettings its = work.its();
        boolean account = !work.modules();
        return switch (part) {
            case FLAWS -> {
                List<Flaw> all = flaws();
                yield new Told(t("to fix"), String.valueOf(all.size()),
                        all.stream().anyMatch(Flaw::grave) ? BAD : WARN, !all.isEmpty());
            }
            case WHO -> new Told(t("commits by"), value("user", "name").isEmpty() && value("user", "email").isEmpty() ? t("not said here")
                    : (value("user", "name") + " " + value("user", "email")).strip(), "", account);
            case PLACES -> new Told(work.modules() ? t("inside") : t("kept at"), work.modules() ? String.join(", ", its.modules().keySet())
                    : its.remotes().isEmpty() ? t("nowhere else") : String.join(", ", its.remotes().stream().map(Remote::name).toList()), "",
                    work.modules() || work.repository() || !its.remotes().isEmpty());
            case BRANCHES -> new Told(t("branches"), String.join(", ", its.branches().stream().map(Follows::branch).toList()), "",
                    !its.branches().isEmpty());
            case PULL -> new Told(t("pulls"), LineWords.pulls(its), "", account);
            case PUSH -> new Told(t("pushes"), value("push", "autoSetupRemote").equals("true") ? t("a new branch too")
                    : t("branches known there"), "",
                    account);
            case KEEPS -> new Told(t("passwords"), LineWords.keeps(value("credential", "helper")), "", account);
            case FIRST -> new Told(t("begins on"), value("init", "defaultBranch").isEmpty() ? t("what git says")
                    : value("init", "defaultBranch"), "", account && !work.repository());
            case OTHERS -> new Told(t("others"), String.valueOf(others().size()), "", !others().isEmpty());
            case ADDRESS -> new Told(t("address"), remote().path());
            case BRANCH -> new Told(t("branch"), its.value("submodule", remote().name(), "branch").isEmpty() ? t("the one it was put in with")
                    : its.value("submodule", remote().name(), "branch"), "", key.startsWith("module "));
            case OUT -> new Told(t("called"), remote().name());
        };
    }

    @Override
    protected void rest() {
        work.rest();
    }

    @Override
    protected Node last() {
        return null;
    }

    private void once(Flaw.Cure act) {
        once(() -> work.change("", act));
    }

    private static Flaw.Cure set(String section, String sub, String word, String value) {
        return text -> GitSettings.set(text, section, sub, word, value);
    }

    private Node typed(String name, String section, String sub, String word, String prompt) {
        String id = section + "." + sub + "." + word;
        return line(title(name), field(id, work.its().value(section, sub, word), prompt, 0, value -> work.change(id, set(section, sub, word,
                value.strip()))));
    }

    @Override
    protected List<Node> inside(Part part) {
        return switch (part) {
            case FLAWS -> flaws().stream().map(flaw -> {
                String cure = LineWords.cure(flaw);
                return fault(LineWords.said(flaw), flaw.grave(), cure == null ? t("see") : cure, () -> work.cure(flaw));
            }).toList();
            case WHO -> List.of(typed(t("name"), "user", "", "name", "Alex"), typed(t("address"), "user", "", "email", "alex@example.com"));
            case PLACES -> places();
            case BRANCHES -> work.its().branches().stream().map(one -> line(quiet(one.branch()), gap(), quiet(one.remote() + " / " + one.there()),
                    cross(() -> once(text -> GitSettings.drop(text, "branch", one.branch()))))).map(Node.class::cast).toList();
            case PULL -> {
                String now = value("pull", "rebase").matches("true|merges") ? "rebase" : value("pull", "ff").equals("only") ? "only"
                        : value("pull", "rebase").equals("false") ? "merge" : "";
                yield List.of(quiet(t("when both sides moved")), new Segments<>(List.of(new Cell<>("", t("git asks")), new Cell<>("merge",
                        t("joined by a commit")), new Cell<>("rebase", t("yours after theirs")), new Cell<>("only", t("refused"))), now, 2, value ->
                        once(text -> {
                            String next = GitSettings.set(text, "pull", "", "rebase", value.equals("merge") ? "false" : value.equals("rebase")
                                    ? "true" : "");
                            return GitSettings.set(next, "pull", "", "ff", value.equals("only") ? "only" : "");
                        })));
            }
            case PUSH -> List.of(quiet(t("a branch github does not know")), new Segments<>(List.of(new Cell<>("", t("refused")), new Cell<>("true",
                    t("made there"))), value("push", "autoSetupRemote").equals("true") ? "true" : "", value -> once(set("push", "", "autoSetupRemote",
                    value))));
            case KEEPS -> {
                String now = value("credential", "helper");
                yield List.of(new Segments<>(List.of(new Cell<>("", t("asked each time")), new Cell<>("cache", t("an hour in memory")),
                        new Cell<>("store",
                        t("in a file"))), now.startsWith("cache") ? "cache" : now.startsWith("store") ? "store" : now, value ->
                        once(set("credential", "",
                        "helper", value.equals("cache") ? "cache --timeout=3600" : value))));
            }
            case FIRST -> List.of(typed(t("first branch"), "init", "", "defaultBranch", "main"));
            case OTHERS -> others().stream().<Node>map(one -> {
                Label its = quiet(one.section() + (one.sub().isEmpty() ? "" : "." + one.sub()) + "." + one.key());
                String id = one.section() + "." + one.sub() + "." + one.key();
                return line(its, field(id, one.value(), "", 0, value -> {
                    if (!value.isBlank()) {
                        work.change(id, set(one.section(), one.sub(), one.key(), value.strip()));
                    }
                }), cross(() -> once(set(one.section(), one.sub(), one.key(), ""))));
            }).toList();
            case ADDRESS -> address();
            case BRANCH -> List.of(typed(t("branch"), "submodule", remote().name(), "branch", "main"));
            case OUT -> List.of(Sheet.link(t("take it out"), () -> {
                rest();
                String section = section();
                String name = remote().name();
                if (work.change("", text -> GitSettings.drop(text, section, name))) {
                    work.open("");
                }
            }));
        };
    }

    private List<Node> places() {
        List<Node> nodes = new ArrayList<>();
        if (work.modules()) {
            work.its().modules().forEach((folder, one) -> nodes.add(line(word(folder, () -> work.open("module " + folder)), gap(),
                    quiet(one.path()))));
            return nodes;
        }
        for (Remote one : work.its().remotes()) {
            nodes.add(line(word(one.name(), () -> work.open("remote " + one.name())), gap(), quiet(one.path())));
        }
        String name = work.its().remotes().isEmpty() ? "origin" : work.its().remotes().stream().noneMatch(one -> one.name().equals("upstream"))
                ? "upstream" : "backup";
        if (work.its().remotes().stream().noneMatch(one -> one.name().equals(name))) {
            nodes.add(quiet(name));
            nodes.add(created("git@github.com:acme/shop.git", "place.new", ADDRESS, t("add it"), its -> once(text -> GitSettings.set(
                    GitSettings.set(text, "remote", name, "url", its), "remote", name, "fetch", "+refs/heads/*:refs/remotes/" + name + "/*"))));
        }
        return nodes;
    }

    private List<Node> address() {
        Remote now = remote();
        List<Node> nodes = new ArrayList<>();
        String section = section();
        nodes.add(line(field("url", now.url(), "git@github.com:acme/shop.git", 0, value -> {
            if (value.strip().matches(ADDRESS)) {
                work.change("url", set(section, now.name(), "url", value.strip()));
            }
        })));
        if (!now.host().isEmpty() && now.path().matches("[\\w.-]+/[\\w./-]+")) {
            nodes.add(new Segments<>(List.of(new Cell<>(true, t("with a key")), new Cell<>(false, "https")), now.key(), value ->
                    once(set(section, now.name(), "url", now.by(value)))));
        }
        return nodes;
    }
}
