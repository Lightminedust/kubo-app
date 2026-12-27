package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.docker.Book;
import com.kubo.docker.ComposeHints;
import com.kubo.docker.EngineCheck;
import com.kubo.docker.EngineCheck.Flaw;
import com.kubo.docker.EngineCommands;
import com.kubo.docker.EngineCommands.Now;
import com.kubo.docker.EngineFile;
import com.kubo.docker.Hints;
import com.kubo.docker.Hints.Ask;
import com.kubo.docker.Hints.Said;
import com.kubo.ui.ActionPreview;
import com.kubo.ui.ActionPreview.Scene;
import com.kubo.ui.ActionPreview.Verb;
import com.kubo.ui.Glyph;
import com.kubo.ui.drawn.DrawnPage;
import com.kubo.ui.drawn.PartRows;
import com.kubo.ui.files.Insight;
import com.kubo.ui.files.YamlLook;
import java.util.List;
import java.util.Set;
import java.util.function.UnaryOperator;

/** The settings of Docker itself in the editor of files. Saving them has Docker take them, or puts them back when it does not start. */
public final class EnginePage extends DrawnPage implements EngineSide.Work, Insight {

    private final EngineMap map = new EngineMap();
    private final EngineSide side = new EngineSide(this);
    private Now now = Now.NONE;
    private View view;
    private List<Flaw> wrong = List.of();
    /** Whether the last ones were taken without any container being stopped. */
    private boolean gentle;

    public EnginePage(Editor editor, String path, String text) {
        super(editor, path, text);
        map.setHands(this);
        open(map);
        side.show(null);
        ask();
    }

    private void ask() {
        editor.look(EngineCommands.look(), said -> {
            now = EngineCommands.parse(said);
            again();
        });
    }

    /** The one Docker reads: others with that name are only written. */
    private boolean real() {
        return path.equals(EngineFile.PATH);
    }

    @Override
    protected String read(String text) {
        EngineFile next = EngineFile.of(text);
        wrong = EngineCheck.of(next);
        if (next.broken() == null || view == null) {
            view = new View(next, name(), wrong, now);
        }
        return next.broken() == null ? null : EngineWords.said(wrong.get(0));
    }

    @Override
    protected void draw() {
        map.show(view);
        title(name());
        side.show(null);
    }

    @Override
    protected PartRows<?> side() {
        return side;
    }

    @Override
    protected String verb() {
        return real() ? t("apply") : super.verb();
    }

    @Override
    protected boolean away() {
        return side.moved();
    }

    @Override
    protected void retreat() {
        side.usually();
    }

    // What is looked at and changed

    @Override
    public View view() {
        return view;
    }

    @Override
    public void open(Part part) {
        rest();
        side.show(part);
    }

    @Override
    public void text() {
        rest();
        editor.text(0);
    }

    @Override
    public boolean change(String key, UnaryOperator<String> act) {
        return rewrite(key, act::apply);
    }

    @Override
    public void cure(Flaw flaw) {
        rest();
        if (flaw.cure() != null) {
            change("", flaw.cure());
        } else {
            editor.text(flaw.line());
        }
    }

    // How it is saved

    @Override
    public boolean asks(Runnable go) {
        EngineFile next = EngineFile.of(written());
        // What runs may not have been read yet, or docker did not answer: that is not the same as nothing running.
        boolean known = now.answers();
        gentle = known && !now.swarm() && next.gentle(EngineFile.of(before()));
        if (!real() || gentle || next.broken() != null || known && now.runs().isEmpty()) {
            return false;
        }
        int many = now.runs().size();
        Scene scene = Scene.of(Verb.RESTART, "docker", Glyph.Kind.BOX);
        editor.show(new YardAsk(t("restart docker?"), t("apply"), false, done -> {
            editor.hide();
            go.run();
        }, editor::hide).drawn(ActionPreview.picture(known ? scene.units(many, count -> count == 1 ? t("1 container")
                : t("{0} containers", count)) : scene)));
        return true;
    }

    @Override
    public Writer writer() {
        return real() ? (browser, text, before, crlf, version) -> {
            CommandEntry its = browser.engine(before, text, crlf, version);
            return its.exitCode() == EngineCommands.PUT_BACK ? its.failing(t("docker does not start with it, all is as before: {0}",
                    its.error().strip()))
                    : its.exitCode() == EngineCommands.DOWN ? its.failing(t("docker does not start any more: {0}", its.error().strip())) : its;
        } : null;
    }

    @Override
    public void saved() {
        super.saved();
        if (real()) {
            good(gentle ? t("docker runs with it, no container was stopped") : t("docker runs with it"));
            ask();
        }
    }

    // While it is written by hand

    @Override
    public Insight insight() {
        return this;
    }

    @Override
    public YamlLook look() {
        return YamlLook.JSON;
    }

    @Override
    public Ask ask(String text, int caret) {
        return ComposeHints.daemon(text, caret);
    }

    @Override
    public Said said(String text, int caret) {
        return Hints.said(Book.daemon(), text, caret);
    }

    @Override
    public List<Fault> faults() {
        return wrong.stream().map(one -> {
            String cure = EngineWords.cure(one);
            return new Fault(one.line(), one.grave(), EngineWords.said(one), cure == null ? "" : cure, () -> cure(one));
        }).toList();
    }

    @Override
    public Set<Integer> changed() {
        return lines();
    }

    /** For the pictures. */
    public void look(String part) {
        open(Part.valueOf(part));
    }
}
