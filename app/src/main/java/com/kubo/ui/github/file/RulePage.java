package com.kubo.ui.github.file;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.Hints.Ask;
import com.kubo.docker.Hints.Said;
import com.kubo.github.file.Flaw;
import com.kubo.github.file.Flaw.What;
import com.kubo.github.file.GitKind;
import com.kubo.github.file.LineHints;
import com.kubo.github.file.RepoSeen;
import com.kubo.github.file.RuleCheck;
import com.kubo.github.file.RuleSet;
import com.kubo.github.file.Rules;
import com.kubo.github.file.Rules.Item;
import com.kubo.github.file.Rules.Rule;
import com.kubo.github.file.Rules.State;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import com.kubo.ui.drawn.PartRows;
import com.kubo.ui.files.YamlLook;
import com.kubo.ui.github.file.LineMap.Board;
import com.kubo.ui.github.file.LineMap.Fact;
import com.kubo.ui.github.file.LineMap.Line;
import com.kubo.ui.github.file.LineMap.Start;
import com.kubo.ui.github.file.LineMap.Tag;
import com.kubo.ui.github.file.LineMap.Tone;
import com.kubo.ui.github.file.RuleSide.Part;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import javafx.scene.paint.Color;

/** What git does not see, how it treats some files, and who is asked for them: each pattern with the files it is about now. */
public final class RulePage extends LinePage implements RuleSide.Work {

    private final GitKind kind;
    private final String root;
    private final RuleSide side;
    private RepoSeen seen = RepoSeen.NONE;
    private Rules rules;
    private Map<Rule, List<Item>> about = Map.of();

    public RulePage(Editor editor, GitKind kind, String path, String text) {
        super(editor, path, text);
        this.kind = kind;
        this.root = GitKind.root(path);
        this.side = new RuleSide(this);
        open(map);
        side.show(null, null);
        ask();
    }

    private void ask() {
        editor.look(RepoSeen.look(root), said -> {
            seen = RepoSeen.parse(said);
            again();
            if (chosen.isEmpty() && !wrong.isEmpty()) {
                side.show(null, Part.FLAWS);
            }
        });
    }

    @Override
    protected String read(String text) {
        rules = Rules.of(kind, text);
        wrong = RuleCheck.of(rules, seen.files());
        about = rules.about(kind == GitKind.IGNORE ? seen.files() : seen.files().stream().filter(one -> one.state() == State.FOLLOWED).toList());
        if (!chosen.isEmpty() && rule() == null) {
            chosen = "";
        }
        return null;
    }

    @Override
    protected void draw() {
        super.draw();
        Rule now = rule();
        if (now == null != (side.rule() == null)) {
            side.show(now, null);
        } else {
            side.now(now);
        }
    }

    @Override
    protected void aside() {
        side.show(rule(), null);
    }

    private Rule rule() {
        return chosen.isEmpty() ? null : rules.at(Integer.parseInt(chosen));
    }

    @Override
    protected String title() {
        return rule().written();
    }

    @Override
    protected PartRows<?> side() {
        return side;
    }

    // What is drawn

    @Override
    protected Board board() {
        List<Line> lines = new ArrayList<>();
        Set<String> leaks = new HashSet<>();
        for (Flaw one : wrong) {
            if (one.what() == What.NOT_HELD && lines.size() < 6) {
                leaks.add(one.key());
                lines.add(new Line("!" + one.key(), one.key(), one.said().isEmpty() ? t("in no commit yet") : t("followed by git"), Tone.LEAKS,
                        List.of(),
                        t("nothing holds it back"), 2, null, t("hold it back"), () -> cure(one)));
            }
        }
        rules.all().forEach(one -> lines.add(line(one)));
        long goes = count(State.FOLLOWED);
        boolean out = seen.there() && goes > 0;
        String said = !seen.there() ? t("no repository here") : goes == 1 ? t("1 file followed") : t("{0} files followed", goes);
        List<Start> starts = kind == GitKind.IGNORE && rules.all().isEmpty()
                ? RuleSet.of(seen.names(), rules).stream().map(one -> new Start(one.name(),
                String.join("  ", one.lines()), one.signs().stream().anyMatch(seen.names()::contains), () -> add(one))).toList() : List.of();
        int many = rules.all().size();
        return new Board(name(), many == 0 ? t("empty") : many == 1 ? t("1 line") : t("{0} lines", many), out, "github", said, facts(), grave(),
                wrong.size(), first(), () -> side.show(null, Part.FLAWS, this::whole), this::text, lines, starts, t("a line"),
                () -> side.show(null, Part.ADD, this::whole));
    }

    /** The whole of the file is looked at again. */
    private void whole() {
        if (!chosen.isEmpty()) {
            chosen = "";
            super.draw();
        }
    }

    private long count(State state) {
        return seen.files().stream().filter(one -> one.state() == state).count();
    }

    private List<Fact> facts() {
        if (kind == GitKind.IGNORE) {
            List<Item> held = seen.files().stream().filter(one -> one.state() != State.FOLLOWED && rules.holds(one)).toList();
            List<Item> fresh = seen.files().stream().filter(one -> one.state() == State.NEW && !rules.holds(one)).toList();
            return List.of(new Fact(t("stays here"), !seen.there() ? t("not read") : held.isEmpty() ? t("nothing") : LineWords.many(held),
                    held.isEmpty() ? MapSigns.MUTED : Color.web("#ececf1"), null),
                    new Fact(t("not yet in"), !seen.there() ? t("not read") : fresh.isEmpty() ? t("nothing") : LineWords.many(fresh),
                            fresh.isEmpty() ? MapSigns.MUTED : MapSigns.CYAN, () -> side.show(null, Part.FRESH, this::whole)));
        }
        long told = about.values().stream().mapToLong(List::size).sum();
        long left = count(State.FOLLOWED) - told;
        if (kind == GitKind.OWNERS) {
            Set<String> who = rules.all().stream().flatMap(one -> one.said().stream()).collect(Collectors.toCollection(java.util.LinkedHashSet::new));
            return List.of(new Fact(t("asked"), who.isEmpty() ? t("nobody") : String.join(", ", who), who.isEmpty() ? MapSigns.MUTED
                    : Color.web("#ececf1"), null), new Fact(t("without"), !seen.there() ? t("not read") : left == 0 ? t("no file")
                    : t("{0} files nobody is asked for", left), left == 0 ? MapSigns.MUTED : MapSigns.AMBER, null));
        }
        return List.of(new Fact(t("treated"), !seen.there() ? t("not read") : t("{0} files", told), Color.web("#ececf1"), null),
                new Fact(t("as usual"), !seen.there() ? t("not read") : t("{0} files", left), MapSigns.MUTED, null));
    }

    private Line line(Rule one) {
        List<Item> its = about.getOrDefault(one, List.of());
        int worst = wrong.stream().filter(flaw -> flaw.line() == one.line()).mapToInt(flaw -> flaw.grave() ? 2 : 1).max().orElse(0);
        String key = String.valueOf(one.line());
        List<Tag> tags = new ArrayList<>();
        String more = "";
        Tone tone;
        String said = LineWords.about(one);
        if (kind == GitKind.IGNORE) {
            tone = its.isEmpty() ? Tone.IDLE : one.not() ? Tone.LETS : Tone.HOLDS;
            // What it holds back first, what git follows in spite of it after.
            its.stream().sorted(java.util.Comparator.comparing((Item file) -> file.state() == State.FOLLOWED)).limit(14).forEach(file ->
                    tags.add(new Tag(file.path(), file.folder() ? Glyph.Kind.FOLDER : Glyph.Kind.FILE,
                            !one.not() && file.state() == State.FOLLOWED ? FineSigns.FAULT : tone(tone))));
            more = its.isEmpty() ? seen.there() ? t("nothing here now") : "" : its.size() > 14 ? "+" + (its.size() - 14) : "";
            said = one.not() ? said.isEmpty() ? t("brought back") : t("brought back") + ", " + said : said;
        } else if (kind == GitKind.OWNERS) {
            tone = one.said().isEmpty() ? Tone.IDLE : Tone.LEADS;
            one.said().forEach(who -> tags.add(new Tag(who, who.contains("/") ? Glyph.Kind.PEOPLE : who.startsWith("@") ? Glyph.Kind.USER
                    : Glyph.Kind.MAIL, MapSigns.CYAN)));
            more = one.said().isEmpty() ? t("nobody is asked") : seen.there() ? LineWords.many(its) : "";
        } else {
            tone = Tone.LEADS;
            String how = LineWords.ways(one);
            for (String way : how.split(", ")) {
                if (!way.isEmpty()) {
                    tags.add(new Tag(way, one.said().contains("filter=lfs") ? Glyph.Kind.PACKAGE : one.said().contains("binary") ? Glyph.Kind.BOX
                            : Glyph.Kind.LOG, MapSigns.CYAN));
                }
            }
            more = seen.there() ? LineWords.many(its) : "";
        }
        return new Line(key, one.written(), said, tone, tags, more, worst, () -> look(key.equals(chosen) ? "" : key), null, null);
    }

    private static Color tone(Tone tone) {
        return tone == Tone.LETS ? MapSigns.GREEN : MapSigns.AMBER;
    }

    // What the settings ask

    @Override
    public GitKind kind() {
        return kind;
    }

    @Override
    public Rules rules() {
        return rules;
    }

    @Override
    public RepoSeen seen() {
        return seen;
    }

    @Override
    public List<Item> of(Rule rule) {
        return about.getOrDefault(rule, List.of());
    }

    @Override
    public List<Flaw> flaws(Rule rule) {
        return rule == null ? wrong : wrong.stream().filter(one -> one.line() == rule.line()).toList();
    }

    @Override
    public void add(RuleSet set) {
        rest();
        change("", text -> Rules.add(text, kind, set.name(), set.lines()));
    }

    @Override
    public void open(int line) {
        look(line == 0 ? "" : String.valueOf(line));
    }

    @Override
    public void cure(Flaw flaw) {
        if (flaw.what() != What.FOLLOWED) {
            super.cure(flaw);
            return;
        }
        rest();
        Rule its = rules.at(flaw.line());
        List<String> files = its == null ? List.of() : of(its).stream().filter(one -> one.state() == State.FOLLOWED).map(Item::path).toList();
        if (files.isEmpty()) {
            return;
        }
        editor.show(new ForgetCard(files, done -> editor.act(RepoSeen.forget(root, files), trouble -> {
            done.accept(trouble);
            if (trouble == null) {
                editor.hide();
                good(t("git goes on without them from the next commit"));
                ask();
            }
        }), editor::hide));
    }

    // While it is written by hand

    @Override
    public YamlLook look() {
        return YamlLook.RULES;
    }

    @Override
    public Ask ask(String text, int caret) {
        return LineHints.rules(Rules.of(kind, text), seen.files(), text, caret);
    }

    @Override
    public Said said(String text, int caret) {
        int line = 1 + (int) text.substring(0, caret).chars().filter(c -> c == '\n').count();
        Rule its = Rules.of(kind, text).at(line);
        if (its == null) {
            return null;
        }
        String about = LineWords.about(its);
        String how = kind == GitKind.ATTRIBUTES ? LineWords.ways(its) : "";
        return about.isEmpty() && how.isEmpty() ? null : new Said(its.written(), how.isEmpty() ? about : about.isEmpty() ? how : about + ": " + how);
    }

    /** For the pictures: a line, 0 for the whole, with a part open. */
    public void look(int line, String part) {
        open(line);
        if (!part.isEmpty()) {
            side.show(rule(), Part.valueOf(part));
        }
    }
}
