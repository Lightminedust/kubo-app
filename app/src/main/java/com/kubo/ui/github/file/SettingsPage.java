package com.kubo.ui.github.file;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.Hints.Ask;
import com.kubo.docker.Hints.Said;
import com.kubo.github.file.GitKind;
import com.kubo.github.file.GitSettings;
import com.kubo.github.file.GitSettings.Entry;
import com.kubo.github.file.GitSettings.Follows;
import com.kubo.github.file.GitSettings.Remote;
import com.kubo.github.file.LineHints;
import com.kubo.github.file.SettingsCheck;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import com.kubo.ui.drawn.PartRows;
import com.kubo.ui.files.YamlLook;
import com.kubo.ui.github.file.LineMap.Board;
import com.kubo.ui.github.file.LineMap.Fact;
import com.kubo.ui.github.file.LineMap.Line;
import com.kubo.ui.github.file.LineMap.Tag;
import com.kubo.ui.github.file.LineMap.Tone;
import com.kubo.ui.github.file.SettingsSide.Part;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javafx.scene.paint.Color;

/** The settings of git, of one repository or of an account: where it is kept elsewhere, what each branch follows, who signs. */
public final class SettingsPage extends LinePage implements SettingsSide.Work {

    private static final Color INK = Color.web("#ececf1");

    private final GitKind kind;
    private final SettingsSide side = new SettingsSide(this);
    private GitSettings its;

    public SettingsPage(Editor editor, GitKind kind, String path, String text) {
        super(editor, path, text);
        this.kind = kind;
        open(map);
        side.show("", null);
    }

    @Override
    protected String read(String text) {
        its = GitSettings.of(text);
        wrong = SettingsCheck.of(its);
        if (chosen.startsWith("remote ") && its.remotes().stream().noneMatch(one -> chosen.equals("remote " + one.name()))
                || chosen.startsWith("module ") && !its.modules().containsKey(chosen.substring(7))) {
            chosen = "";
        }
        return its.wrong() > 0 ? LineWords.said(wrong.get(0)) : null;
    }

    @Override
    protected void draw() {
        super.draw();
        side.now(chosen);
    }

    @Override
    protected void aside() {
        side.show(chosen, null);
    }

    @Override
    protected String title() {
        return chosen.substring(chosen.indexOf(' ') + 1);
    }

    @Override
    protected PartRows<?> side() {
        return side;
    }

    @Override
    protected Board board() {
        List<Line> lines = new ArrayList<>();
        Map<String, Remote> modules = its.modules();
        for (Remote one : its.remotes()) {
            lines.add(place("remote " + one.name(), one.name(), one, its.branches().stream().filter(all -> all.remote().equals(one.name()))
                    .toList()));
        }
        modules.forEach((folder, one) -> {
            String branch = its.value("submodule", one.name(), "branch");
            lines.add(place("module " + folder, folder, one, branch.isEmpty() ? List.of() : List.of(new Follows(branch, "", "", 0))));
        });
        for (Follows one : its.branches()) {
            if (its.remotes().stream().noneMatch(remote -> remote.name().equals(one.remote()))) {
                lines.add(new Line("branch " + one.branch(), one.branch(), t("a branch"), Tone.LEADS, List.of(new Tag(one.remote().isEmpty() ? "?"
                        : one.remote(), Glyph.Kind.GLOBE, FineSigns.FAULT)), "", worst("branch", one.branch()), () -> side.show("", Part.BRANCHES),
                        null, null));
            }
        }
        Map<String, List<Entry>> others = new LinkedHashMap<>();
        its.all().stream().filter(one -> !Set.of("remote", "branch", "submodule", "user").contains(one.section())).forEach(one ->
                others.computeIfAbsent(one.section(), any -> new ArrayList<>()).add(one));
        others.forEach((section, all) -> lines.add(new Line(section, section, LineWords.section(section), Tone.LEADS, all.stream().map(one ->
                new Tag((one.sub().isEmpty() ? "" : one.sub() + " ") + one.key() + " " + one.value(), Glyph.Kind.WRENCH, MapSigns.HOUSE))
                .toList(), "",
                worst(section, ""), () -> side.show("", side.part(section)), null, null)));
        String name = its.value("user", "", "name");
        String mail = its.value("user", "", "email");
        String host = its.remotes().stream().map(Remote::host).filter(one -> !one.isEmpty()).findFirst()
                .orElse(modules.values().stream().map(Remote::host).filter(one -> !one.isEmpty()).findFirst().orElse("github"));
        boolean out = !its.remotes().isEmpty() || !modules.isEmpty();
        List<Fact> facts = kind == GitKind.MODULES ? List.of() : List.of(new Fact(t("commits by"),
                name.isEmpty() && mail.isEmpty() ? t("not said here")
                : (name + " " + mail).strip(), name.isEmpty() && mail.isEmpty() ? MapSigns.MUTED : INK, () -> side.show("", Part.WHO)),
                new Fact(t("pulls"), LineWords.pulls(its), INK, () -> side.show("", Part.PULL)));
        int many = kind == GitKind.MODULES ? modules.size() : its.all().size();
        return new Board(name(), kind == GitKind.MODULES ? many == 1 ? t("1 repository inside") : t("{0} repositories inside", many) : many == 1
                ? t("1 setting") : t("{0} settings", many), out, host.isEmpty() ? "github" : host,
                kind == GitKind.MODULES ? "" : its.remotes().isEmpty()
                ? repository() ? t("kept nowhere else") : "" : its.remotes().get(0).path(), facts, grave(), wrong.size(), first(),
                () -> side.show("", Part.FLAWS),
                this::text, lines, List.of(), kind == GitKind.MODULES ? "" : t("another place"), kind == GitKind.MODULES || !repository() ? null
                : () -> side.show("", Part.PLACES));
    }

    private Line place(String key, String name, Remote one, List<Follows> branches) {
        List<Tag> tags = new ArrayList<>();
        tags.add(new Tag(one.host().isEmpty() ? t("a folder") : one.host(), one.host().isEmpty() ? Glyph.Kind.FOLDER : Glyph.Kind.GLOBE,
                MapSigns.MAGENTA));
        if (!one.host().isEmpty()) {
            tags.add(one.key() ? new Tag(t("with a key"), Glyph.Kind.KEY, MapSigns.GREEN) : one.told() ? new Tag(t("password in the address"),
                    Glyph.Kind.LOCK, FineSigns.FAULT) : one.url().startsWith("https") ? new Tag("https", Glyph.Kind.LOCK, MapSigns.CYAN)
                    : new Tag(t("not encrypted"), Glyph.Kind.LOCK, FineSigns.FAULT));
        }
        branches.forEach(all -> tags.add(new Tag(all.there().isEmpty() || all.there().equals(all.branch()) ? all.branch() : all.branch() + " → "
                + all.there(), Glyph.Kind.BRANCH, MapSigns.AMBER)));
        return new Line(key, name, one.path(), Tone.LEADS, tags, "", worst(key.startsWith("remote") ? "remote" : "submodule", one.name()), () ->
                look(key.equals(chosen) ? "" : key), null, null);
    }

    private int worst(String section, String sub) {
        return wrong.stream().filter(flaw -> its.all().stream().anyMatch(one -> one.line() == flaw.line() && one.section().equals(section)
                && (sub.isEmpty() || one.sub().equals(sub)))).mapToInt(flaw -> flaw.grave() ? 2 : 1).max().orElse(0);
    }

    // What the settings ask

    @Override
    public GitSettings its() {
        return its;
    }

    /** Whether it is of one repository, and not of an account. */
    @Override
    public boolean repository() {
        return kind == GitKind.SETTINGS && (path.contains("/.git/") || path.endsWith(".git/config"));
    }

    @Override
    public boolean modules() {
        return kind == GitKind.MODULES;
    }

    @Override
    public List<com.kubo.github.file.Flaw> flaws() {
        return wrong;
    }

    @Override
    public void open(String key) {
        look(key);
    }

    // While it is written by hand

    @Override
    public YamlLook look() {
        return YamlLook.SETTINGS;
    }

    @Override
    public Ask ask(String text, int caret) {
        return LineHints.settings(text, caret);
    }

    @Override
    public Said said(String text, int caret) {
        return LineHints.said(text, caret);
    }

    /** For the pictures. */
    public void look(String key, String part) {
        look(key);
        if (!part.isEmpty()) {
            side.show(key, Part.valueOf(part));
        }
    }
}
