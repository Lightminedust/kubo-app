package com.kubo.ui.github.file;

import com.kubo.github.file.Flaw;
import com.kubo.ui.drawn.DrawnPage;
import com.kubo.ui.files.Insight;
import com.kubo.ui.github.file.LineMap.Board;
import java.util.List;
import java.util.Set;

/** What the pages of the files of git with one thing on each line have in common: the drawing, one line that is looked at, and what is wrong. */
abstract class LinePage extends DrawnPage implements Insight {

    protected final LineMap map = new LineMap();
    protected List<Flaw> wrong = List.of();
    /** The line that is looked at, by what the drawing knows it by; empty for the whole of the file. */
    protected String chosen = "";

    LinePage(Editor editor, String path, String text) {
        super(editor, path, text);
    }

    protected abstract Board board();

    /** What is shown beside the drawing now that another line is looked at, or none. */
    protected abstract void aside();

    protected final void look(String key) {
        rest();
        chosen = key;
        head();
        map.show(board(), chosen);
        aside();
    }

    @Override
    protected void draw() {
        head();
        map.show(board(), chosen);
    }

    private void head() {
        title(chosen.isEmpty() ? name() : name() + " / " + title());
    }

    /** What the line that is looked at is called. */
    protected String title() {
        return chosen;
    }

    @Override
    protected boolean away() {
        return !chosen.isEmpty() || side().moved();
    }

    @Override
    protected void retreat() {
        if (!chosen.isEmpty()) {
            look("");
        } else {
            side().usually();
        }
    }

    public final boolean change(String key, Flaw.Cure act) {
        return rewrite(key, act::of);
    }

    public void cure(Flaw flaw) {
        rest();
        if (flaw.cure() != null) {
            change("", flaw.cure());
        } else {
            editor.text(flaw.line());
        }
    }

    protected final int grave() {
        return (int) wrong.stream().filter(Flaw::grave).count();
    }

    protected final String first() {
        return wrong.size() == 1 ? LineWords.said(wrong.get(0)) : "";
    }

    protected final void text() {
        rest();
        editor.text(0);
    }

    // For the text

    @Override
    public final Insight insight() {
        return this;
    }

    @Override
    public final List<Fault> faults() {
        return wrong.stream().map(one -> {
            String cure = LineWords.cure(one);
            return new Fault(one.line(), one.grave(), LineWords.said(one), cure == null ? "" : cure, () -> cure(one));
        }).toList();
    }

    @Override
    public final Set<Integer> changed() {
        return lines();
    }
}
