package com.kubo.ui.github.file;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.Hints.Ask;
import com.kubo.docker.Hints.Said;
import com.kubo.github.file.ActionsBook;
import com.kubo.github.file.ActionsHints;
import com.kubo.github.file.Dependabot;
import com.kubo.github.file.Dependabot.Watch;
import com.kubo.github.file.DependabotCheck;
import com.kubo.github.file.Flaw;
import com.kubo.github.file.GitKind;
import com.kubo.github.file.RepoSeen;
import com.kubo.github.file.Rules.Item;
import com.kubo.github.file.Workflow;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import com.kubo.ui.drawn.PartRows;
import com.kubo.ui.files.YamlLook;
import com.kubo.ui.github.file.DependSide.Part;
import com.kubo.ui.github.file.LineMap.Board;
import com.kubo.ui.github.file.LineMap.Fact;
import com.kubo.ui.github.file.LineMap.Line;
import com.kubo.ui.github.file.LineMap.Tag;
import com.kubo.ui.github.file.LineMap.Tone;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** What Dependabot looks after in a repository, and what is there that nobody looks after. */
public final class DependPage extends LinePage implements DependSide.Work {

    private static final int OFFERED = 12;

    private final String root;
    private final DependSide side = new DependSide(this);
    private RepoSeen seen = RepoSeen.NONE;
    private Dependabot its;
    private List<Watch> missing = List.of();

    public DependPage(Editor editor, String path, String text) {
        super(editor, path, text);
        this.root = GitKind.root(path);
        open(map);
        side.show(null, null);
        editor.look(RepoSeen.look(root), said -> {
            seen = RepoSeen.parse(said);
            again();
        });
    }

    @Override
    protected String read(String text) {
        its = Dependabot.of(text);
        wrong = DependabotCheck.of(text, its);
        missing = its.broken() != null ? List.of() : its.missing(seen.files().stream().filter(one -> !one.folder()).map(Item::path).toList());
        if (!chosen.isEmpty() && Integer.parseInt(chosen) >= its.all().size()) {
            chosen = "";
        }
        return its.broken() == null ? null : LineWords.said(wrong.get(0));
    }

    private Watch watch() {
        return chosen.isEmpty() ? null : its.all().get(Integer.parseInt(chosen));
    }

    @Override
    protected void draw() {
        super.draw();
        Watch now = watch();
        if (now == null != (side.watch() == null)) {
            side.show(now, null);
        } else {
            side.now(now);
        }
    }

    @Override
    protected void aside() {
        side.show(watch(), null);
    }

    @Override
    protected String title() {
        return watch().kind();
    }

    @Override
    protected PartRows<?> side() {
        return side;
    }

    @Override
    protected Board board() {
        List<Line> lines = new ArrayList<>();
        for (Watch one : its.all()) {
            String key = String.valueOf(one.index());
            boolean said = !one.every().isEmpty();
            List<Tag> tags = new ArrayList<>();
            one.folders().forEach(folder -> tags.add(new Tag(folder, Glyph.Kind.FOLDER, MapSigns.AMBER)));
            tags.add(new Tag(LineWords.often(one.every()) + (one.day().isEmpty() ? "" : " " + LineWords.day(one.day())) + (one.time().isEmpty() ? ""
                    : " " + one.time()), Glyph.Kind.CLOCK, said ? MapSigns.CYAN : FineSigns.FAULT));
            if (one.grouped()) {
                tags.add(new Tag(t("all at once"), Glyph.Kind.BOX, MapSigns.CYAN));
            }
            int worst = flaws(one).stream().mapToInt(flaw -> flaw.grave() ? 2 : 1).max().orElse(0);
            boolean off = one.most().equals("0");
            lines.add(new Line(key, one.kind().isEmpty() ? "?" : one.kind(), LineWords.packages(one.kind()), off ? Tone.IDLE : Tone.LEADS, tags,
                    off ? t("only what is dangerous") : one.most().isEmpty() ? "" : t("{0} proposals at most", one.most()), worst, () ->
                    look(key.equals(chosen) ? "" : key), null, null));
        }
        missing.stream().limit(OFFERED).forEach(one -> lines.add(new Line("+" + one.kind() + one.folder(), one.kind(), LineWords.packages(one.kind()),
                Tone.IDLE, List.of(new Tag(one.folder(), Glyph.Kind.FOLDER, MapSigns.MUTED)), t("nobody looks after it"), 0, null, t("look after it"),
                () -> add(one.kind(), one.folder()))));
        int many = its.all().size();
        String origin = seen.page().replaceFirst("^https://github.com/", "");
        return new Board(name(), many == 0 ? t("empty") : many == 1 ? t("1 kind of packages") : t("{0} kinds of packages", many), many > 0,
                "dependabot",
                origin, List.of(new Fact(t("left out"), !seen.there() ? t("not read") : missing.isEmpty() ? t("nothing")
                : String.valueOf(missing.size()),
                missing.isEmpty() ? MapSigns.MUTED : MapSigns.AMBER, null)), grave(), wrong.size(), first(), () -> side.show(null, Part.FLAWS),
                this::text,
                lines, List.of(), t("packages"), () -> side.show(null, Part.ADD));
    }

    // What the settings ask

    @Override
    public List<Flaw> flaws(Watch one) {
        return one == null ? wrong : wrong.stream().filter(flaw -> flaw.line() >= one.line() && (one.index() + 1 == its.all().size()
                || flaw.line() < its.all().get(one.index() + 1).line())).toList();
    }

    @Override
    public boolean add(String kind, String folder) {
        rest();
        return change("", text -> Dependabot.add(text, kind, folder));
    }

    @Override
    public void open(int index) {
        look(index < 0 ? "" : String.valueOf(index));
    }

    // While it is written by hand

    @Override
    public YamlLook look() {
        return YamlLook.WORKFLOW;
    }

    @Override
    public Ask ask(String text, int caret) {
        Set<String> folders = new TreeSet<>();
        folders.add("/");
        seen.files().forEach(one -> {
            for (int at = one.path().indexOf('/'); at > 0; at = one.path().indexOf('/', at + 1)) {
                folders.add("/" + one.path().substring(0, at));
            }
        });
        return ActionsHints.dependabot(text, caret, folders);
    }

    @Override
    public Said said(String text, int caret) {
        return ActionsHints.said(ActionsBook.dependabot(), Workflow.of(""), text, caret);
    }

    /** For the pictures. */
    public void look(int index, String part) {
        open(index);
        if (!part.isEmpty()) {
            side.show(watch(), Part.valueOf(part));
        }
    }
}
