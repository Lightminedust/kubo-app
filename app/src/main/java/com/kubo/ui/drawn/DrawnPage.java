package com.kubo.ui.drawn;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.ComposeEdit.Refused;
import com.kubo.model.files.FileText;
import com.kubo.ui.ClickMap;
import com.kubo.ui.files.FilePage;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Set;
import javafx.scene.Node;

/** One file drawn as what it describes in the editor of files, changed on the drawing or in its text. */
public abstract class DrawnPage extends WorkFrame implements FilePage {

    /** What a change makes of the text. */
    public interface Rewrite {
        String of(String text) throws Refused;
    }

    protected final Editor editor;
    protected final String path;
    private final TextDraft draft;
    /** Another file that is changed with this one, null when there is none. */
    private TextDraft other;
    private String otherPath = "";
    private FileText otherWas;
    /** Which of the two each change was made in, the last one first. */
    private final Deque<TextDraft> order = new ArrayDeque<>();
    /** Why the text cannot be read as it is now, null when it can: the drawing stays the last one that could be. */
    private String broken;

    protected DrawnPage(Editor editor, String path, String text) {
        this.editor = editor;
        this.path = path;
        this.draft = new TextDraft(text);
    }

    /** Reads the text again. @return why it cannot be read, null when it can */
    protected abstract String read(String text);

    /** What was read is drawn. */
    protected abstract void draw();

    protected abstract PartRows<?> side();

    /** The first reading, once all it needs is there. */
    protected final void open(ClickMap drawing) {
        drawing.setOnBlank(this::back);
        fill(List.of(drawing), side(), this::undo, editor::save);
        take();
        draw();
        foot();
    }

    /** The text as it is now. */
    protected final String written() {
        return draft.text();
    }

    /** A file that goes with this one. @param was how it was read, null for one that is not there */
    protected final void other(String path, FileText was) {
        otherPath = path;
        otherWas = was;
        other = new TextDraft(was == null ? "" : was.text());
    }

    /** The other file as it is now, null when it is not known. */
    protected final String other() {
        return other == null ? null : other.text();
    }

    /** The lines that are not those of the file on the server. */
    protected final Set<Integer> lines() {
        return draft.lines();
    }

    protected final String name() {
        return path.substring(path.lastIndexOf('/') + 1);
    }

    private void take() {
        broken = read(draft.text());
        side().setDisable(broken != null);
    }

    /** Something it is read with is not as it was. */
    protected final void again() {
        take();
        draw();
        side().refresh();
        foot();
        editor.changed();
    }

    // What is changed

    /** @param key what is changed: the same one again takes the place of the change before, as while something is typed */
    protected final boolean rewrite(String key, Rewrite how) {
        return rewrite(draft, key, how);
    }

    protected final boolean rewriteOther(String key, Rewrite how) {
        return other != null && rewrite(other, key, how);
    }

    private boolean rewrite(TextDraft its, String key, Rewrite how) {
        if (!editor.writable()) {
            tell(t("read only"));
            return false;
        }
        try {
            String next = how.of(its.text());
            if (!order.isEmpty() && order.peek() != its) {
                order.peek().rest();
            }
            int before = its.steps();
            its.change(key, next);
            if (its.steps() > before) {
                order.push(its);
            }
            tell(null);
        } catch (Refused refused) {
            tell(said(refused));
            return false;
        }
        changed();
        return true;
    }

    private void changed() {
        take();
        editor.write(draft.text());
        editor.changed();
        draw();
        side().refresh();
        foot();
    }

    public final void rest() {
        draft.rest();
        if (other != null) {
            other.rest();
        }
    }

    private void undo() {
        (order.isEmpty() ? draft : order.pop()).undo();
        tell(null);
        changed();
    }

    private void foot() {
        if (broken != null) {
            tell(broken);
        }
        boolean more = other != null && other.touched();
        int changes = broken != null ? 0 : draft.changes() + (more ? other.changes() : 0);
        foot(changes, draft.touched() || more, !order.isEmpty(), broken != null, verb());
    }

    /** The word of the button that writes it. */
    protected String verb() {
        return t("save");
    }

    /** The text as it is on the server. */
    protected final String before() {
        return draft.saved();
    }

    /** Why a change was refused, in words. */
    public static String said(Refused refused) {
        return switch (refused.why()) {
            case VARIABLE -> t("its value comes from {0}", refused.getMessage());
            case SHAPE -> t("written in a way only the text can change");
            case NO_SERVICE, ABSENT -> t("it is no longer in the file");
            case CLOSED -> t("{0} is closed to this account", refused.getMessage());
        };
    }

    // For the editor

    @Override
    public final Node node() {
        return this;
    }

    @Override
    public final void text(String text) {
        if (draft.text().equals(text)) {
            return;
        }
        int before = draft.steps();
        draft.typed(text);
        if (draft.steps() > before) {
            order.push(draft);
        }
        tell(null);
        take();
        if (broken == null) {
            draw();
            side().refresh();
        }
        foot();
    }

    @Override
    public List<Beside> beside() {
        return other == null || !other.touched() ? List.of() : List.of(new Beside(otherPath, other.text(), otherWas, false));
    }

    @Override
    public void written(FileText now) {
        if (other != null && now.path().equals(otherPath)) {
            otherWas = now;
            other.kept();
        }
    }

    @Override
    public void saved() {
        draft.kept();
        tell(null);
        foot();
    }

    @Override
    public final void refused(String why) {
        tell(why);
    }
}
