package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.ComposeCheck.Flaw;
import com.kubo.docker.ComposeEdit.Refused;
import com.kubo.docker.Draft;
import com.kubo.model.docker.ComposeFile;
import com.kubo.model.docker.ComposeFile.Service;
import com.kubo.model.docker.Yard;
import com.kubo.ui.Sheet;
import com.kubo.ui.drawn.DrawnPage;
import com.kubo.ui.drawn.WorkFrame;
import com.kubo.ui.files.YamlPane;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import javafx.scene.Node;

/**
 * The workshop of a stack: its files drawn, the whole of it or one of its containers large, and beside the drawing all that can be
 * changed. Nothing is written before somebody asks for it: until then the changes are only on the drawing.
 */
final class Bench extends WorkFrame implements BenchWork, ComposeSight.Holder {

    /** What it needs from the screen it is on. */
    interface Host {
        /** What the server says of the stacks now; empty when nothing was asked of it. */
        Yard yard();

        /** The stack as its files tell it. */
        default Board board(String name, Draft draft) {
            return Board.of(name, draft, yard(), newer(draft));
        }

        /** The version there is, by service, for those that have a newer one. */
        Map<String, String> newer(Draft draft);

        /** The cores one of them kept busy, the last readings. */
        double[] busy(String service);

        void tags(String image, Consumer<List<String>> got, Consumer<String> missed);

        /** All the versions of an image, of whatever kind they are. */
        void versions(String image, Consumer<List<String>> got, Consumer<String> missed);

        /** The window that asks what is added. */
        void add(Bench bench);

        /** Where the files are shown as they are written, null for here. */
        default Texts texts() {
            return null;
        }

        /** Opens the settings of Docker itself, null where they cannot be. */
        default Runnable engine() {
            return null;
        }

        /** Whether nothing can be changed, only looked at. */
        default boolean locked() {
            return false;
        }

        /** The files say something else than before. */
        default void changed(Draft draft) {
        }

        /** Whether the workshop is on a screen one goes back to. */
        default boolean around() {
            return false;
        }

        /** The word that leads out of the workshop, null when what is around it has one. */
        default String outside() {
            return null;
        }

        /** What that word does. */
        default void leave() {
            out();
        }

        /** What is done with the changes: the word of the button, and what it does. */
        String verb();

        void apply(Bench bench);

        /** Out of the workshop. */
        void out();
    }

    /** Another place for the text of the files. */
    interface Texts {
        void open(int file, int line);
    }

    private final Host host;
    private final String name;
    private final Draft draft;
    private final BenchMap whole = new BenchMap();
    private final BoxMap one = new BoxMap();
    private final BenchSide side = new BenchSide(this);
    /** The files as they are written, by their place, once somebody looked at them. */
    private final Map<Integer, YamlPane> texts = new HashMap<>();
    /** The file whose text is shown, -1 for the drawing. */
    private int written = -1;
    /** What is wrong with the files as they are now, which may be more than the board tells: it is of the last ones that could be read. */
    private List<Flaw> wrong = List.of();
    private boolean broken;
    private Board board;
    /** The container that is large, null for the whole stack. */
    private String service;

    Bench(Host host, String name, Draft draft) {
        this.host = host;
        this.name = name;
        this.draft = draft;
        take(host.board(name, draft));
        whole.setHands(this);
        one.setHands(this, () -> stack(null, null));
        whole.setOnBlank(() -> {
            if (side.moved()) {
                side.usually();
            }
        });
        fill(List.of(whole, one), side, this::undo, () -> host.apply(this));
        tell(null);
        look(null);
        foot();
    }

    String stack() {
        return name;
    }

    @Override
    public Draft draft() {
        return draft;
    }

    @Override
    public Board board() {
        return board;
    }

    /** What the files say now. Those that cannot be read leave the drawing as it was: it is the last thing known of them. */
    private void take(Board next) {
        broken = next.file().broken() != null;
        wrong = next.flaws();
        if (!broken || board == null) {
            board = next;
        }
        side.setDisable(broken);
    }

    /** What is on the server changed: its state is drawn again, what is being changed stays. */
    void read() {
        take(host.board(name, draft));
        draw();
    }

    /** What Docker does with a log nobody says anything of: known a little later, or told otherwise since. */
    void usual(ComposeFile.Log log) {
        draft.usual(log);
        read();
        side.refresh();
    }

    /** The changes were written: they are what is there now. */
    void kept() {
        draft.kept();
        changed();
    }

    // What is looked at

    private void show(String service, Part part, Object which) {
        this.service = service != null && board.file().service(service) == null ? null : service;
        tile();
        draw();
        side.show(this.service, part, which);
    }

    /** What stands in the large tile: the stack, one of its containers, or one of its files. */
    private void tile() {
        Sheet.show(whole, written < 0 && service == null);
        Sheet.show(one, written < 0 && service != null);
        texts.forEach((file, pane) -> Sheet.show(pane, file == written));
        title(service == null || service.equals(name) ? name : name + " / " + service);
        if (!board.alone() && host.texts() == null) {
            tab(t("drawing"), written < 0, this::drawing);
            for (int i = 0; i < draft.paths().size(); i++) {
                int file = i;
                String path = draft.paths().get(i);
                tab(path.substring(path.lastIndexOf('/') + 1), written == i, () -> text(file, 0));
            }
        }
        if (host.outside() != null) {
            tab(host.outside(), false, host::leave);
        }
    }

    /** Back from a text to what it draws. */
    private void drawing() {
        rested();
        written = -1;
        tile();
        draw();
    }

    /** One of the files as it is written. @param line where it opens, 0 for where the container that is looked at is told */
    private void text(int file, int line) {
        rested();
        int at = line > 0 ? line : lineOf(file);
        if (host.texts() != null) {
            host.texts().open(file, at);
            return;
        }
        written = file;
        YamlPane pane = texts.computeIfAbsent(file, its -> {
            YamlPane made = new YamlPane(new ComposeSight(this, its), text -> typed(its, text));
            made.setOnLine(this::follow);
            stand(made);
            return made;
        });
        pane.text(draft.text(file));
        tile();
        pane.go(Math.max(1, at));
    }

    private int lineOf(int file) {
        Service its = service == null ? null : board.file().service(service);
        return its == null || its.where().file() != file ? 0 : its.where().line();
    }

    /** The settings are those of the container whose lines the caret is in. */
    private void follow(int line) {
        if (broken) {
            return;
        }
        Service its = board.file().services().stream().filter(one -> one.where().file() == written && one.where().line() <= line
                && line <= one.where().end())
                .findFirst().orElse(null);
        if (its != null && !its.name().equals(service)) {
            service = its.name();
            tile();
            side.show(service, null, null);
        }
    }

    /** What was typed in a text becomes what the files say. */
    private void typed(int file, String text) {
        draft.text(file, text);
        tell(null);
        take(host.board(name, draft));
        if (!broken) {
            if (service != null && board.file().service(service) == null) {
                service = null;
                tile();
                side.show(null, null, null);
            } else {
                side.refresh();
            }
        }
        texts.get(file).told();
        foot();
    }

    /** What was typed and not told yet counts before anything else is done. */
    private void rested() {
        if (written >= 0) {
            int file = written;
            texts.get(file).rest(text -> typed(file, text));
        }
        draft.rest();
    }

    private void draw() {
        if (written >= 0) {
            return;
        }
        if (service != null && board.file().service(service) == null) {
            show(null, null, null);
            return;
        }
        if (service == null) {
            whole.show(board, "");
        } else {
            one.show(board, service, host.busy(service));
        }
    }

    /** Opens at one of them, or at the whole stack; one program alone is looked at at once. */
    void look(String its) {
        List<Service> all = board.file().services();
        show(its == null && all.size() == 1 ? all.get(0).name() : its, null, null);
    }

    /** What was changed here cannot be written as it is: somebody has to start over. */
    void stale(String words, Runnable again) {
        tell(words);
        over(again);
    }

    /** One of several is large. */
    private boolean within() {
        return service != null && board.file().services().size() > 1;
    }

    @Override
    protected boolean away() {
        return written >= 0 || within() || side.moved() || host.around();
    }

    /** From a text to what it draws, from one of them to the whole stack, from a line of the settings to the usual one, and from there out. */
    @Override
    protected void retreat() {
        if (written >= 0) {
            drawing();
        } else if (within()) {
            stack(null, null);
        } else if (side.moved()) {
            side.usually();
        } else {
            host.out();
        }
    }

    @Override
    public void open(String service, Part part, Object which) {
        rested();
        if (part != null && !BenchTold.parts(board, true).contains(part)) {
            return;
        }
        if (part == Part.FLAWS && which instanceof Flaw flaw && flaw.cure() == null) {
            see(service, flaw);
        } else {
            show(service, part, which);
        }
    }

    @Override
    public void stack(Part part, Object which) {
        rested();
        show(null, part, which);
    }

    @Override
    public void add() {
        rested();
        host.add(this);
    }

    @Override
    public void text() {
        text(service == null ? 0 : board.file().service(service).where().file(), 0);
    }

    // What is changed

    @Override
    public boolean change(String key, Draft.Act act) {
        if (host.locked()) {
            tell(t("read only"));
            return false;
        }
        try {
            draft.change(key, act);
            tell(null);
        } catch (Refused refused) {
            tell(DrawnPage.said(refused));
            return false;
        }
        changed();
        return true;
    }

    /** One of the files was typed in another place than here. */
    void outside(int file, String text) {
        if (draft.text(file).equals(text)) {
            return;
        }
        draft.text(file, text);
        tell(null);
        take(host.board(name, draft));
        if (!broken) {
            draw();
            side.refresh();
        }
        foot();
    }

    private void changed() {
        take(host.board(name, draft));
        host.changed(draft);
        if (written >= 0) {
            texts.get(written).text(draft.text(written));
        }
        draw();
        side.refresh();
        foot();
    }

    @Override
    public void rest() {
        draft.rest();
    }

    @Override
    public void tags(String image, Consumer<List<String>> got, Consumer<String> missed) {
        host.tags(image, got, missed);
    }

    @Override
    public Runnable engine() {
        return host.engine();
    }

    @Override
    public ComposeFile known() {
        return board.file();
    }

    @Override
    public List<Flaw> wrong() {
        return wrong;
    }

    @Override
    public void versions(String image, Consumer<List<String>> got, Consumer<String> missed) {
        host.versions(image, got, missed);
    }

    @Override
    public void cure(Flaw flaw) {
        String its = flaw.services().isEmpty() ? null : flaw.services().get(0);
        if (flaw.cure() == null) {
            see(its, flaw);
            return;
        }
        rested();
        change("", flaw.cure());
    }

    /** Where somebody has to choose what puts it right. */
    private void see(String its, Flaw flaw) {
        switch (flaw.kind()) {
            case BROKEN -> text(flaw.where().file(), flaw.where().line());
            case NO_VALUE -> stack(Part.ENV, flaw.what());
            case WEAK, SECRET -> show(its, Part.VARIABLES, flaw.what());
            case NO_VERSION, NO_IMAGE, DATA_MOVED -> show(its, Part.IMAGE, null);
            case PORT_WRONG, PORT_TWICE, BASE_OPEN -> show(its, Part.PORTS, null);
            case COMMANDS_DOCKER, DATA_LOST, NO_VOLUME -> show(its, Part.DATA, null);
            case APART, NO_NETWORK -> show(its, Part.NETWORKS, null);
            default -> show(its, Part.OTHER, null);
        }
    }

    private void undo() {
        rested();
        draft.undo();
        tell(null);
        changed();
    }

    private void foot() {
        if (broken) {
            wrong.stream().findFirst().ifPresent(one -> tell(BenchWords.said(one)));
        }
        foot(broken ? 0 : com.kubo.docker.Shift.of(draft).size(), draft.touched(), draft.canUndo(), broken, host.verb());
    }

    void applyForPreview() {
        host.apply(this);
    }

    /** One of the files with the caret on some of its words, and what is proposed there when somebody asks. */
    void textForPreview(int file, String at, boolean proposed) {
        text(file, 1);
        int caret = draft.text(file).indexOf(at) + at.length();
        if (proposed) {
            texts.get(file).proposeAt(caret);
        } else {
            texts.get(file).settle(caret);
        }
    }

    /** The windows of the screen say what they do to it. */
    Node owner() {
        return this;
    }
}
