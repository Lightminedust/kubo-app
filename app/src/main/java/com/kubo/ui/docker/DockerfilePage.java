package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.Dockerfile;
import com.kubo.docker.Dockerfile.Step;
import com.kubo.docker.DockerfileCheck;
import com.kubo.docker.DockerfileCheck.Flaw;
import com.kubo.docker.DockerfileCheck.Kind;
import com.kubo.docker.DockerfileEdit;
import com.kubo.docker.DockerfileHints;
import com.kubo.docker.DockerfileMade;
import com.kubo.docker.Hints.Ask;
import com.kubo.docker.Hints.Said;
import com.kubo.ui.drawn.DrawnPage;
import com.kubo.ui.drawn.PartRows;
import com.kubo.ui.drawn.Versions;
import com.kubo.ui.files.Insight;
import com.kubo.ui.files.YamlLook;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * A Dockerfile in the editor of files: the image it makes drawn layer by layer, and beside the drawing all that can be changed, what
 * the image leaves out of its folder included.
 */
public final class DockerfilePage extends DrawnPage implements LayerSide.Work, Insight {

    private static final String IGNORE = ".dockerignore";

    private final LayerMap map = new LayerMap();
    private final LayerSide side = new LayerSide(this);
    private final Map<String, List<String>> versions = new HashMap<>();
    /** The names in its folder, none as long as they are not known. */
    private List<String> there = List.of();
    private View view;
    private List<String> raws = List.of();
    /** What is wrong with the text as it is now, which may be more than the drawing tells. */
    private List<Flaw> wrong = List.of();
    /** The line that is looked at, null for the whole file. */
    private Step step;

    public DockerfilePage(Editor editor, String path, String text) {
        super(editor, path, text);
        map.setHands(this);
        open(map);
        side.show(null, null);
        editor.names(this::beside);
    }

    private void beside(List<String> names) {
        there = List.copyOf(names);
        // One that has the name of the file is taken before the one of the folder.
        String own = names.contains(name() + IGNORE) ? name() + IGNORE : IGNORE;
        String its = path.substring(0, path.lastIndexOf('/') + 1) + own;
        if (!names.contains(own)) {
            if (!names.isEmpty()) {
                other(its, null);
            }
            looked();
            return;
        }
        editor.read(its, got -> {
            if (!got.failed()) {
                other(its, got);
            }
            looked();
        });
    }

    /** What its folder holds is known: what is wrong may be the first thing to say. */
    private void looked() {
        again();
        if (step == null && !view.flaws().isEmpty()) {
            side.show(null, Part.FLAWS);
        }
    }

    @Override
    protected String read(String text) {
        Dockerfile next = Dockerfile.of(text);
        String ignore = other() == null ? "" : other();
        wrong = DockerfileCheck.of(next, there, ignore);
        String broken = next.broken() == Dockerfile.Why.NO_BASE ? t("it must start from an image") : null;
        if (broken == null || view == null) {
            DockerfileEdit pen = new DockerfileEdit(text);
            raws = next.steps().stream().map(pen::raw).toList();
            view = new View(next, name(), there, ignore, wrong, next.again());
            step = step != null && step.index() < next.steps().size() && next.steps().get(step.index()).word().equals(step.word())
                    ? next.steps().get(step.index()) : null;
        }
        return broken;
    }

    @Override
    protected void draw() {
        boolean lost = side.of() != null && step == null;
        map.show(view, this::raw, step);
        head();
        if (lost || side.stale()) {
            side.show(step, null);
        } else {
            side.now(step);
        }
    }

    private void head() {
        title(step == null ? name() : name() + " / " + step.word() + " " + LayerWords.line(step, raw(step))[0]);
    }

    @Override
    protected boolean away() {
        return step != null || side.moved();
    }

    @Override
    protected void retreat() {
        if (step != null) {
            open(null, null);
        } else {
            side.usually();
        }
    }

    @Override
    protected PartRows<?> side() {
        return side;
    }

    // What is looked at

    @Override
    public View view() {
        return view;
    }

    @Override
    public String raw(Step step) {
        return step.index() < raws.size() ? raws.get(step.index()) : step.said();
    }

    @Override
    public void open(Step step, Part part) {
        rest();
        this.step = step;
        head();
        map.show(view, this::raw, step);
        side.show(step, part);
    }

    @Override
    public void text() {
        rest();
        editor.text(step == null ? 0 : step.line());
    }

    // What is changed

    @Override
    public boolean change(String key, Act act) {
        return rewrite(key, text -> {
            DockerfileEdit pen = new DockerfileEdit(text);
            act.on(pen);
            return pen.text();
        });
    }

    @Override
    public boolean leaves() {
        return other() != null;
    }

    @Override
    public void leave(String line, boolean out) {
        rest();
        rewriteOther("", text -> DockerfileEdit.left(text, line, out));
    }

    @Override
    public void move(Step step, int way) {
        rest();
        int to = step.index() + way;
        if (rewrite("", text -> {
            DockerfileEdit pen = new DockerfileEdit(text);
            pen.move(step, way);
            return pen.text();
        })) {
            open(view.file().steps().get(to), null);
        }
    }

    @Override
    public void drop(Step step) {
        rest();
        if (change("", pen -> pen.drop(step))) {
            open(null, null);
        }
    }

    @Override
    public void make(DockerfileMade made) {
        rest();
        if (written().isBlank() && rewrite("", text -> made.text())) {
            open(null, view.flaws().isEmpty() ? null : Part.FLAWS);
        }
    }

    @Override
    public void start(String image) {
        rest();
        if (written().isBlank() && rewrite("", text -> "FROM " + image + "\n")) {
            open(null, Part.ADD);
        }
    }

    @Override
    public void cure(Flaw flaw) {
        rest();
        if (flaw.kind() == Kind.LEAKS || flaw.kind() == Kind.HEAVY) {
            if (leaves()) {
                leave(flaw.what(), true);
            } else {
                tell(t("{0} is closed to this account", IGNORE));
            }
        } else if (flaw.cure() != null) {
            change("", flaw.cure()::on);
        } else if (flaw.kind() == Kind.NO_VERSION) {
            open(flaw.step(), Part.IMAGE);
        } else {
            editor.text(flaw.step().line());
        }
    }

    @Override
    public void tags(String image, Consumer<List<String>> got, Consumer<String> missed) {
        Versions.some(image, got, missed);
    }

    // While it is written by hand

    @Override
    public Insight insight() {
        return this;
    }

    @Override
    public YamlLook look() {
        return YamlLook.DOCKERFILE;
    }

    @Override
    public Ask ask(String text, int caret) {
        return DockerfileHints.of(text, caret, Dockerfile.of(text), there, versions::get);
    }

    @Override
    public Said said(String text, int caret) {
        return DockerfileHints.said(text, caret);
    }

    @Override
    public List<Fault> faults() {
        return wrong.stream().map(one -> {
            String cure = LayerWords.cure(one);
            return new Fault(one.step().line(), one.grave(), LayerWords.said(one), cure == null ? "" : cure, () -> cure(one));
        }).toList();
    }

    @Override
    public Set<Integer> changed() {
        return lines();
    }

    @Override
    public void versions(String image, Runnable told) {
        Versions.all(image, found -> {
            versions.put(image, found);
            told.run();
        }, missed -> {
            versions.put(image, List.of());
            told.run();
        });
    }

    /** For the pictures: one of its lines, counted from 1, or the whole of it, with a part open. */
    public void look(int line, String part) {
        open(line == 0 ? null : view.file().steps().stream().filter(one -> one.line() <= line && line <= one.end()).findFirst().orElse(null),
                part.isEmpty() ? null : Part.valueOf(part));
    }
}
