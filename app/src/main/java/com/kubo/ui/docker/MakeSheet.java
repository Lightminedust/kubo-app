package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.conf.LineDiff;
import com.kubo.docker.Jobs;
import com.kubo.docker.Remake;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.Moment;
import com.kubo.ui.Sheet;
import java.util.Collection;
import java.util.List;
import javafx.scene.control.Button;
import javafx.scene.layout.VBox;

/**
 * A window whose answer has a container made again: what that changes in its file, the job step by step, and how it ended. The one before
 * comes back by itself when the new one does not hold.
 */
abstract class MakeSheet extends Sheet {

    /** Of a file that changes a lot, only the first lines are shown. */
    private static final int MOST = 8;

    protected final YardDesk desk;
    protected final Box box;
    protected final Maker maker;
    protected final YardStrip strip = new YardStrip();
    private final VBox lines = new VBox(4);
    /** Named after the file, once that is known. */
    private VBox linesRow;
    private final VBox written = new VBox();
    private Button edit;
    private boolean working;
    private boolean begun;

    MakeSheet(YardDesk desk, Box box, String title, String go) {
        super(title, desk::hide);
        this.desk = desk;
        this.box = box;
        maker = desk.maker(box);
        if (!box.stack().isEmpty()) {
            setSubtitle(box.stack());
        }
        pin(strip);
        primary(go, this::go);
        primaryButton().setDisable(true);
    }

    /** What is wished of it now; empty while nothing would change. */
    protected abstract List<Remake.Wish> wishes();

    /** The picture of it. */
    protected abstract void draw();

    /** What is told, and written down, once it went well. */
    protected abstract Moment done(YardJobs.Outcome outcome);

    /** What it says in the line at the bottom of the screen once it went well. */
    protected abstract String told(YardJobs.Outcome outcome);

    /** Those that change with it, by their names in the file. */
    protected Collection<String> services() {
        return List.of(box.container().service());
    }

    protected List<Jobs.Copy> copies() {
        return List.of();
    }

    protected boolean back() {
        return true;
    }

    /** What the one before is called, once it is back. */
    protected String before() {
        return "";
    }

    /** Why it cannot be done as it is asked, empty when it can. */
    protected String refusal() {
        return "";
    }

    /** Said at the bottom while nothing else is. */
    protected String note() {
        return "";
    }

    /** Which piece of the picture a step goes along, negative for none. */
    protected int tie(Jobs.Told told) {
        return -1;
    }

    /** Whether something is asked that can be done without making it again, and does it. */
    protected boolean light() {
        return false;
    }

    /** Once every row is there. */
    protected final void begin() {
        add(written);
        show(written, false);
        begun = true;
        edit = secondary(t("edit the file"), () -> desk.edit(maker.file()));
        show(edit, false);
        planned();
        if (!maker.ready()) {
            say(Tone.WORKING, t("reading"));
            maker.prepare(desk.yard(), desk.known(box.stack()), () -> {
                say(Tone.NOTE, note());
                planned();
            });
        }
    }

    /** Something was answered: what it comes to is worked out again. */
    protected final void planned() {
        if (!begun || working) {
            return;
        }
        draw();
        if (!maker.ready()) {
            return;
        }
        List<Remake.Wish> wishes = wishes();
        Maker.Planned plan = maker.plan(desk.yard(), services(), wishes, copies(), back());
        lines.getChildren().clear();
        if (linesRow == null && !plan.lines().isEmpty()) {
            linesRow = row(plan.file().substring(plan.file().lastIndexOf('/') + 1), lines);
            written.getChildren().add(linesRow);
        }
        for (LineDiff.Line line : plan.lines().subList(0, Math.min(MOST, plan.lines().size()))) {
            boolean in = line.change() == LineDiff.Change.IN;
            lines.getChildren().add(tone(words((in ? "+ " : "- ") + line.text().strip()), in ? "good" : "bad"));
        }
        show(written, !plan.lines().isEmpty());
        String own = refusal();
        String why = wishes.isEmpty() && maker.trouble().isEmpty() || light() ? own : own.isEmpty() ? plan.why() : own;
        say(why.isEmpty() ? Tone.NOTE : Tone.PROBLEM, why.isEmpty() ? note() : why);
        show(edit, own.isEmpty() && !why.isEmpty() && !maker.file().isEmpty());
        primaryButton().setDisable(!why.isEmpty() || !light() && (wishes.isEmpty() || plan.change() == null));
    }

    /** What is sent when it does not have to be made again; only called when {@link #light} says so. */
    protected void send() {
    }

    private void go() {
        if (desk.taken(this)) {
            return;
        }
        if (light()) {
            send();
            return;
        }
        Maker.Planned plan = maker.plan(desk.yard(), services(), wishes(), copies(), back());
        if (plan.change() == null) {
            planned();
            return;
        }
        desk.withRoot(() -> {
            working = true;
            body().setDisable(true);
            say(Tone.WORKING, t("sending"));
            desk.make(box, plan.change(), told -> {
                String doing = JobWords.doing(told, box.stack());
                if (doing != null) {
                    say(Tone.WORKING, doing);
                    int tie = tie(told);
                    if (tie >= 0) {
                        strip.at(tie);
                    }
                }
            }, this::over);
        }, () -> say(Tone.PROBLEM, t("needs root")));
    }

    private void over(YardJobs.Outcome outcome) {
        working = false;
        strip.at(-1);
        if (outcome.good()) {
            Moment what = done(outcome);
            if (what != null) {
                desk.note(what);
            }
            desk.hide(this);
            desk.say(true, told(outcome));
            return;
        }
        if (outcome.end() == Jobs.End.BACK) {
            desk.note(desk.moment(Moment.What.WENT_BACK, box, before(), 0));
        }
        body().setDisable(false);
        String why = JobWords.ended(outcome, before());
        say(Tone.PROBLEM, why);
        desk.say(false, t("{0}: {1}", box.called(), why));
    }
}
