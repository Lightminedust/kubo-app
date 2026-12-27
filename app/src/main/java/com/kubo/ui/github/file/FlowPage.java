package com.kubo.ui.github.file;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.Hints.Ask;
import com.kubo.docker.Hints.Said;
import com.kubo.github.file.ActionTags;
import com.kubo.github.file.ActionsBook;
import com.kubo.github.file.ActionsHints;
import com.kubo.github.file.Flaw;
import com.kubo.github.file.GitKind;
import com.kubo.github.file.RepoSeen;
import com.kubo.github.file.Workflow;
import com.kubo.github.file.Workflow.Job;
import com.kubo.github.file.Workflow.Step;
import com.kubo.github.file.WorkflowCheck;
import com.kubo.github.file.WorkflowMade;
import com.kubo.platform.Host;
import com.kubo.ui.drawn.DrawnPage;
import com.kubo.ui.drawn.PartRows;
import com.kubo.ui.drawn.Versions;
import com.kubo.ui.files.Insight;
import com.kubo.ui.files.YamlLook;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/** A workflow of GitHub in the editor of files: drawn as what it does, and changed on the drawing or in its text. */
public final class FlowPage extends DrawnPage implements FlowSide.Work, Insight {

    private final FlowMap map = new FlowMap();
    private final FlowSide side = new FlowSide(this);
    private final Map<String, List<String>> versions = new HashMap<>();
    private RepoSeen seen = RepoSeen.NONE;
    private View view;
    private List<Flaw> wrong = List.of();
    private Job job;
    private Step step;

    public FlowPage(Editor editor, String path, String text) {
        super(editor, path, text);
        map.setHands(this);
        open(map);
        side.show(null, null, null);
        editor.look(RepoSeen.look(GitKind.root(path)), said -> {
            seen = RepoSeen.parse(said);
            again();
        });
    }

    @Override
    protected String read(String text) {
        Workflow next = Workflow.of(text);
        wrong = WorkflowCheck.of(text, next);
        if (next.broken() == null || view == null) {
            view = new View(next, name(), wrong, seen);
            job = job == null ? null : next.job(job.key());
            step = step == null ? null : next.step(job, step.index());
        }
        return next.broken() == null ? null : FlowWords.said(wrong.get(0));
    }

    @Override
    protected void draw() {
        map.show(view, job, step);
        head();
        boolean same = (job == null) == (side.job() == null) && (step == null) == (side.step() == null);
        if (same) {
            side.now(job, step);
        } else {
            side.show(job, step, null);
        }
    }

    private void head() {
        title(job == null ? name() : name() + " / " + job.title() + (step == null ? "" : " / " + FlowWords.step(step)));
    }

    @Override
    protected PartRows<?> side() {
        return side;
    }

    @Override
    protected boolean away() {
        return job != null || side.moved();
    }

    @Override
    protected void retreat() {
        if (step != null) {
            open(job, null, null);
        } else if (job != null) {
            open(null, null, null);
        } else {
            side.usually();
        }
    }

    // What is looked at and changed

    @Override
    public View view() {
        return view;
    }

    @Override
    public void open(Job job, Step step, Part part) {
        rest();
        this.job = job;
        this.step = step;
        head();
        map.show(view, job, step);
        side.show(job, step, part);
    }

    @Override
    public void text() {
        rest();
        editor.text(step != null ? step.line() : job != null ? job.line() : 0);
    }

    @Override
    public boolean change(String key, Flaw.Cure act) {
        return rewrite(key, act::of);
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

    @Override
    public void make(WorkflowMade made) {
        rest();
        if (view.flow().empty() && rewrite("", text -> made.text())) {
            open(null, null, null);
        }
    }

    @Override
    public void tags(String action, Consumer<List<String>> got, Consumer<String> missed) {
        Versions.ask(() -> ActionTags.of(action), got, any -> missed.accept(t("github does not answer")));
    }

    @Override
    public String secrets() {
        return seen.page().isEmpty() ? "" : seen.page() + "/settings/secrets/actions";
    }

    @Override
    public void browse(String page) {
        try {
            Host.openLink(page);
        } catch (IOException | IllegalArgumentException e) {
            tell(page);
        }
    }

    // While it is written by hand

    @Override
    public Insight insight() {
        return this;
    }

    @Override
    public YamlLook look() {
        return YamlLook.WORKFLOW;
    }

    @Override
    public Ask ask(String text, int caret) {
        return ActionsHints.workflow(text, caret, view.flow(), versions::get);
    }

    @Override
    public Said said(String text, int caret) {
        return ActionsHints.said(ActionsBook.workflow(), text, caret);
    }

    @Override
    public void versions(String action, Runnable told) {
        Versions.ask(() -> ActionTags.of(action), found -> {
            versions.put(action, found);
            told.run();
        }, missed -> {
            versions.put(action, List.of());
            told.run();
        });
    }

    @Override
    public List<Fault> faults() {
        return wrong.stream().map(one -> {
            String cure = FlowWords.cure(one);
            return new Fault(one.line(), one.grave(), FlowWords.said(one), cure == null ? "" : cure, () -> cure(one));
        }).toList();
    }

    @Override
    public Set<Integer> changed() {
        return lines();
    }

    /** For the pictures: a job, a step of it, and the part that is open; the whole of it without a name. */
    public void look(String job, int step, String part) {
        Job its = view.flow().job(job);
        open(its, view.flow().step(its, step), part.isEmpty() ? null : Part.valueOf(part));
    }
}
