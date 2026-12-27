package com.kubo.ui.databases.make;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.Db.Engine;
import com.kubo.databases.Store;
import com.kubo.databases.Store.Kind;
import com.kubo.databases.make.Asked;
import com.kubo.databases.make.MakeService;
import com.kubo.databases.make.Making;
import com.kubo.databases.make.NewStore;
import com.kubo.databases.make.Part;
import com.kubo.databases.sql.Scheme;
import com.kubo.databases.sql.SqlPour;
import com.kubo.databases.sql.SqlTalk;
import com.kubo.databases.sql.SqlText;
import com.kubo.docker.ComposeCheck;
import com.kubo.docker.ComposeCheck.Flaw;
import com.kubo.docker.ComposeEdit.Refused;
import com.kubo.docker.Draft;
import com.kubo.docker.Hints;
import com.kubo.docker.Jobs;
import com.kubo.i18n.Words;
import com.kubo.model.docker.ComposeFile;
import com.kubo.ui.Figures;
import com.kubo.ui.Sheet;
import com.kubo.ui.Tile;
import com.kubo.ui.Waiting;
import com.kubo.ui.databases.sql.SqlInsight;
import com.kubo.ui.docker.ComposeSight;
import com.kubo.ui.docker.JobWords;
import com.kubo.ui.docker.YardJobs;
import com.kubo.ui.drawn.DrawnPage;
import com.kubo.ui.drawn.Pair;
import com.kubo.ui.drawn.Versions;
import com.kubo.ui.files.Insight;
import com.kubo.ui.files.YamlLook;
import com.kubo.ui.files.YamlPane;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

/**
 * A new database: its picture and its files at the left, all it is asked at the right. Each says what the others say, and once it is made
 * the way it goes takes the place of the files.
 */
public final class MakePage extends StackPane {

    /** What it asks of the screen of the databases. */
    public interface Hands {
        /** Back to the map. */
        void leave();

        void begin(String words);

        void end();

        /** Looks for one that was just made, and shows it on the map. @param then gets null when it is not found */
        void find(String project, String service, Consumer<Store> then);

        SqlTalk talk(Store store);

        void open(Store store);

        void files(String folder);
    }

    private enum State { ASKED, MAKING, REFUSED, FILLING, UNFILLED, DONE, UNKNOWN }

    /** A file as long as that is not for an editor. */
    private static final long LONG = 400_000;

    private final Hands hands;
    private final MakeService service;
    private final Making its;
    private final String host;
    private final YardJobs jobs;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "kubo-databases-make");
        thread.setDaemon(true);
        return thread;
    });

    private final MakeMap map = new MakeMap(this::go);
    private final HBox tabs = new HBox();
    private final StackPane place = new StackPane();
    private final MakeRun run = new MakeRun();
    private final MakeForm form;
    private final Label words = new Label();
    private final Button make = MakeRun.strong(t("create"), this::make);
    private final HBox foot = new HBox(12, words, make);
    private final Holder holder = new Holder();
    private final List<YamlPane> papers = new ArrayList<>();
    private final List<Runnable> tellers = new ArrayList<>();
    private YamlPane start;
    private SqlInsight insight;
    private Engine reads;
    /** The one that is shown: a file of Compose by its place, then its .env, then what is done first. */
    private int tab;
    private SqlPour.Copy copy;
    /** Over what is asked while something of it is read. */
    private final Waiting waiting = new Waiting();
    private State state = State.ASKED;
    private Store made;
    private boolean closed;

    /** @param host what the server is called from outside */
    public MakePage(Making its, MakeService service, String host, Hands hands) {
        this.its = its;
        this.service = service;
        this.host = host;
        this.hands = hands;
        jobs = new YardJobs(service.docker());
        form = new MakeForm(its, new Asking());
        tabs.setAlignment(Pos.CENTER_LEFT);
        tabs.setPadding(new javafx.geometry.Insets(6, 0, 6, 0));
        tabs.getStyleClass().add("bench-foot");
        VBox.setVgrow(place, Priority.ALWAYS);
        place.setMinSize(0, 0);
        VBox left = new VBox(map, tabs, place);
        left.setMinSize(0, 0);
        words.getStyleClass().add("bench-line-said");
        words.setWrapText(true);
        words.setMinWidth(0);
        words.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(words, Priority.ALWAYS);
        foot.setAlignment(Pos.CENTER_RIGHT);
        foot.getStyleClass().add("bench-foot");
        foot.setMinHeight(Region.USE_PREF_SIZE);
        VBox.setVgrow(form, Priority.ALWAYS);
        VBox both = new VBox(form, foot);
        both.setMinSize(0, 0);
        StackPane right = new StackPane(both, waiting);
        right.setMinSize(0, 0);
        Tile large = new Tile(t("new database"), left).accent("tile-amber").before(Tile.back(this::back));
        getChildren().setAll(new Pair(large, new Tile(t("what it is"), right).accent("tile-green")));
        setMinSize(0, 0);
        papers();
        draw();
        addEventFilter(MouseEvent.MOUSE_PRESSED, event -> {
            if (event.getButton() == MouseButton.BACK) {
                back();
                event.consume();
            }
        });
        addEventHandler(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                back();
                event.consume();
            }
        });
    }

    /** Whether something of it goes on: it is shown again when somebody comes back. */
    public boolean busy() {
        return state == State.MAKING || state == State.FILLING || state == State.UNFILLED;
    }

    public void shutdown() {
        closed = true;
        jobs.close();
        worker.shutdownNow();
    }

    private void back() {
        if (state == State.REFUSED) {
            again();
        } else {
            hands.leave();
        }
    }

    // Off the screen

    private <T> void ask(String doing, Supplier<T> act, Consumer<T> then, Consumer<String> failed) {
        hands.begin(doing);
        Runnable over = state == State.ASKED ? waiting.over(t("reading"), "", null) : () -> { };
        try {
            worker.execute(() -> {
                T got = null;
                String wrong = null;
                try {
                    got = act.get();
                } catch (RuntimeException trouble) {
                    wrong = trouble.getMessage() == null ? t("no answer") : trouble.getMessage();
                }
                T answer = got;
                String why = wrong;
                Platform.runLater(() -> {
                    hands.end();
                    over.run();
                    if (closed) {
                        return;
                    }
                    if (why == null) {
                        then.accept(answer);
                    } else {
                        failed.accept(why);
                    }
                });
            });
        } catch (RejectedExecutionException gone) {
            hands.end();
            over.run();
        }
    }

    // What is shown

    private boolean sql() {
        return its.asked().flavour().kind().sql();
    }

    private int env() {
        return its.store().draft().paths().size();
    }

    /** One pane for each file: which there are depends on the project. */
    private void papers() {
        papers.clear();
        tellers.clear();
        Draft draft = its.store().draft();
        for (int i = 0; i < draft.paths().size(); i++) {
            int file = i;
            ComposeSight sight = new ComposeSight(holder, i);
            paper(new YamlPane(sight, text -> typed(file, text)), () -> its.store().draft().text(file), text -> typed(file, text));
        }
        paper(new YamlPane(new EnvSight(), text -> typed(-1, text)), () -> its.store().draft().env(), text -> typed(-1, text));
        reads = null;
        start = null;
        sheet();
        tab = 0;
    }

    private void paper(YamlPane pane, Supplier<String> now, Consumer<String> typed) {
        papers.add(pane);
        tellers.add(() -> pane.rest(typed));
        pane.text(now.get() == null ? "" : now.get());
    }

    /** Where the first statements are written, for the one that will read them. */
    private void sheet() {
        Engine now = its.asked().flavour().kind() == Kind.POSTGRES ? Engine.POSTGRES : Engine.MYSQL;
        if (sql() && now != reads) {
            reads = now;
            insight = new SqlInsight(now, () -> Scheme.EMPTY, wrong -> start.go(wrong.line()));
            start = new YamlPane(insight, this::begins);
        }
    }

    private void begins(String text) {
        its.start(text);
        insight.read(text, null);
        start.told();
        form.refresh();
    }

    private void typed(int file, String text) {
        its.type(file, text);
        draw();
    }

    /** What is typed and not told yet is told at once. */
    private void rest() {
        tellers.forEach(Runnable::run);
        if (start != null) {
            start.rest(this::begins);
        }
    }

    private void draw() {
        boolean still = state != State.ASKED;
        map.show(its, its.ground().yard().machine().memory(), still, state == State.DONE || state == State.UNFILLED || state == State.FILLING);
        form.refresh();
        form.setMouseTransparent(still);
        form.setOpacity(still ? 0.45 : 1);
        if (still && getScene() != null && getScene().getFocusOwner() != null) {
            requestFocus();
        }
        holder.look();
        Draft draft = its.store().draft();
        if (!still) {
            for (int i = 0; i < papers.size(); i++) {
                String text = i < draft.paths().size() ? draft.text(i) : draft.env();
                papers.get(i).text(text == null ? "" : text);
            }
            sheet();
            if (sql()) {
                insight.read(its.start(), null);
                start.text(its.start());
            }
        }
        tabs();
        String wrong = its.store().lost() ? t("the file no longer says which database it is") : its.refused() != null
                ? DrawnPage.said(its.refused()) : "";
        words.setText(wrong);
        Sheet.tone(words, "bad");
        make.setDisable(!wrong.isEmpty() || !its.wrong().isEmpty() || sql() && copy != null && copy.other());
        Sheet.show(foot, !still);
    }

    private void tabs() {
        tabs.getChildren().clear();
        boolean still = state != State.ASKED;
        Sheet.show(tabs, !still);
        if (still) {
            place.getChildren().setAll(run);
            return;
        }
        Draft draft = its.store().draft();
        List<String> names = new ArrayList<>(draft.paths().stream().map(one -> one.substring(one.lastIndexOf('/') + 1)).toList());
        names.add(".env");
        if (sql()) {
            names.add("start.sql");
            if (copy != null) {
                names.add(copy.file().getFileName().toString());
            }
        }
        tab = Math.min(tab, names.size() - 1);
        for (int i = 0; i < names.size(); i++) {
            int at = i;
            Button one = new Button(names.get(i));
            one.getStyleClass().setAll("button", i == tab ? "bench-tab-on" : "bench-tab");
            one.setMnemonicParsing(false);
            one.setMinWidth(USE_PREF_SIZE);
            one.setFocusTraversable(false);
            one.setOnAction(event -> {
                rest();
                tab = at;
                tabs();
            });
            tabs.getChildren().add(one);
        }
        Node shown = tab < papers.size() ? papers.get(tab) : tab == papers.size() ? start : new CopyCard(copy, reads, this::drop);
        if (place.getChildren().size() != 1 || place.getChildren().get(0) != shown) {
            place.getChildren().setAll(shown);
        }
    }

    /** From the picture to the row that asks for it. */
    private void go(Part part) {
        form.go(part);
    }

    // What the form asks for

    private final class Asking implements MakeForm.Host {
        @Override
        public void changed() {
            draw();
        }

        @Override
        public void into(String project) {
            rest();
            if (project.isEmpty()) {
                its.into(null);
                papers();
                form.build();
                draw();
                return;
            }
            form.setMouseTransparent(true);
            ask(t("reading {0}", project), () -> service.home(project), home -> {
                its.into(home);
                papers();
                form.build();
                draw();
            }, why -> {
                form.build();
                draw();
                words.setText(why);
            });
        }

        @Override
        public void versions(String image, Consumer<List<String>> got, Consumer<String> missed) {
            Versions.some(image, got, missed);
        }

        @Override
        public void write() {
            tab = env() + 1;
            tabs();
            start.go(1 + (int) its.start().lines().count());
        }

        @Override
        public void choose() {
            FileChooser chooser = new FileChooser();
            chooser.setTitle(t("begins with"));
            chooser.getExtensionFilters().addAll(new FileChooser.ExtensionFilter("SQL", "*.sql", "*.gz", "*.dump", "*.backup"),
                    new FileChooser.ExtensionFilter(t("all files"), "*.*"));
            File file = chooser.showOpenDialog(getScene().getWindow());
            if (file != null) {
                begin(file);
            }
        }

        @Override
        public void drop() {
            MakePage.this.drop();
        }

        @Override
        public String chosen() {
            return copy == null ? "" : copy.file().getFileName().toString();
        }
    }

    private void drop() {
        copy = null;
        tab = Math.min(tab, env() + 1);
        draw();
    }

    /** What is in this file is done in it first: a short one is put in the editor, a long one is sent as it is. */
    void begin(File file) {
        Engine engine = reads;
        ask(t("reading"), () -> {
            try {
                return SqlPour.look(engine, file.toPath());
            } catch (IOException unread) {
                throw new IllegalStateException(unread.getMessage(), unread);
            }
        }, got -> {
            String text = got.bytes() < LONG && !got.archive() && !got.other() && file.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".sql")
                    ? text(file.toPath()) : null;
            if (text != null) {
                copy = null;
                its.start((its.start().isBlank() ? "" : its.start().stripTrailing() + "\n\n") + text);
                tab = env() + 1;
            } else {
                copy = got;
                tab = env() + 2;
            }
            draw();
        }, why -> words.setText(why));
    }

    /** Null for one that is no text. */
    private static String text(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException other) {
            return null;
        }
    }

    /** Its .env: names and values, that nothing is to be told of. */
    private static final class EnvSight implements Insight {
        @Override
        public YamlLook look() {
            return YamlLook.SETTINGS;
        }

        @Override
        public Hints.Ask ask(String text, int caret) {
            return null;
        }

        @Override
        public Hints.Said said(String text, int caret) {
            return null;
        }
    }

    /** What is wrong in the files while they are typed. */
    private final class Holder implements ComposeSight.Holder {
        private ComposeFile known;
        private List<Flaw> wrong = List.of();

        void look() {
            Draft draft = draft();
            wrong = ComposeCheck.of(draft, Set.of());
            if (draft.file().broken() == null) {
                known = draft.file();
            }
        }

        @Override
        public Draft draft() {
            return its.store().draft();
        }

        @Override
        public ComposeFile known() {
            return known == null ? draft().file() : known;
        }

        @Override
        public List<Flaw> wrong() {
            return wrong;
        }

        @Override
        public void cure(Flaw flaw) {
            if (flaw.cure() == null) {
                if (flaw.where().file() >= 0 && flaw.where().file() < papers.size()) {
                    papers.get(flaw.where().file()).go(flaw.where().line());
                }
                return;
            }
            rest();
            try {
                draft().change("", flaw.cure());
            } catch (Refused refused) {
                words.setText(DrawnPage.said(refused));
                return;
            }
            its.type(-1, draft().env() == null ? "" : draft().env());
            for (int i = 0; i < draft().paths().size(); i++) {
                its.type(i, draft().text(i));
            }
            MakePage.this.draw();
        }

        @Override
        public void versions(String image, Consumer<List<String>> got, Consumer<String> missed) {
            Versions.all(image, got, missed);
        }
    }

    // Making it

    private String begins() {
        return !sql() ? "" : copy != null ? copy.file().getFileName().toString() : its.start().isBlank() ? "" : "start.sql";
    }

    private void make() {
        rest();
        draw();
        if (make.isDisabled() || state != State.ASKED) {
            return;
        }
        NewStore store = its.store();
        state = State.MAKING;
        run.begin(store, begins());
        draw();
        ask(t("checking the file"), () -> service.ready(store), change -> jobs.run(Jobs.change(change), Jobs.plain(change), told -> {
            String doing = JobWords.doing(told, store.home().stack().name());
            if (doing != null) {
                run.at(told.step(), doing);
            }
        }, this::ended), this::refused);
    }

    private void refused(String why) {
        state = State.REFUSED;
        run.over(why, "bad");
        run.acts(MakeRun.strong(t("put it right"), this::again));
        draw();
    }

    /** Back to what was asked. */
    private void again() {
        state = State.ASKED;
        draw();
    }

    private void ended(YardJobs.Outcome outcome) {
        NewStore store = its.store();
        Jobs.End end = outcome.end();
        if (end == Jobs.End.OK) {
            state = State.FILLING;
            run.filling(t("looking for it"));
            draw();
            hands.find(store.home().stack().name(), store.asked().service(), this::found);
            return;
        }
        if (end == Jobs.End.FAILED || end == Jobs.End.BACK) {
            // Nothing of it is there any more, so that it can be asked again.
            ask(t("sending"), () -> {
                service.clear(store);
                return true;
            }, done -> refused(JobWords.over(outcome)), why -> refused(JobWords.over(outcome)));
            return;
        }
        state = State.UNKNOWN;
        run.over(JobWords.over(outcome), "bad");
        run.acts(Sheet.link(t("its files"), () -> hands.files(store.home().stack().folder())), Sheet.link(t("back to the map"), hands::leave));
        draw();
        hands.find(store.home().stack().name(), store.asked().service(), found -> { });
    }

    private void found(Store store) {
        if (closed) {
            return;
        }
        made = store;
        if (store == null || begins().isEmpty()) {
            done();
        } else {
            fill();
        }
    }

    /** What it begins with is done in it. When that is refused nothing of it stays, and it can be put right and sent again. */
    private void fill() {
        state = State.FILLING;
        run.filling(t("sending {0}", begins()));
        run.acts();
        draw();
        SqlTalk talk = hands.talk(made);
        Asked asked = its.asked();
        String first = its.start();
        SqlPour.Copy then = copy;
        ask(t("sending"), () -> {
            try {
                if (!first.isBlank()) {
                    pour(talk, asked.base(), first);
                }
                if (then != null) {
                    long[] told = {0};
                    talk.pour(asked.base(), then.file(), sent -> {
                        if (System.currentTimeMillis() - told[0] > 200) {
                            told[0] = System.currentTimeMillis();
                            Platform.runLater(() -> run.filling(sent >= then.bytes() ? t("all of it is there, it is being done")
                                    : t("{0} of {1}", Figures.bytes(sent), Figures.bytes(then.bytes()))));
                        }
                    }, () -> closed);
                }
                return true;
            } catch (RuntimeException refused) {
                empty(talk, asked);
                throw refused;
            }
        }, done -> done(), why -> {
            state = State.UNFILLED;
            run.over(begins() + ": " + why, "bad");
            run.acts(MakeRun.strong(t("send it again"), this::fill), Sheet.link(t("leave it empty"), this::done),
                    Sheet.link(t("its text"), this::rewrite));
            run.ways(its.store(), host);
            draw();
        });
    }

    private static void pour(SqlTalk talk, String base, String text) {
        try {
            Path file = Files.createTempFile("kubo-start", ".sql");
            try {
                Files.writeString(file, text);
                talk.pour(base, file, sent -> { }, () -> false);
            } finally {
                Files.deleteIfExists(file);
            }
        } catch (IOException unwritten) {
            throw new IllegalStateException(unwritten.getMessage(), unwritten);
        }
    }

    /** It was made a moment ago and only what was refused is in it: it is emptied by being made again. */
    private static void empty(SqlTalk talk, Asked asked) {
        boolean postgres = asked.flavour().kind() == Kind.POSTGRES;
        String base = SqlText.name(postgres ? Engine.POSTGRES : Engine.MYSQL, asked.base());
        try {
            talk.about(asked.base(), "drop database " + base);
            talk.act(!postgres ? null : asked.base().equals("postgres") ? "template1" : "postgres", "create database " + base
                    + (postgres ? " owner " + SqlText.name(Engine.POSTGRES, asked.user()) : ""), false);
        } catch (RuntimeException kept) {
            System.getLogger(MakePage.class.getName()).log(System.Logger.Level.WARNING, "What was begun stays in it", kept);
        }
    }

    /** The statements that were refused, to be put right where they are sent from. */
    private void rewrite() {
        HBox bar = new HBox(16, Sheet.link("\u2039 " + t("back"), () -> place.getChildren().setAll(run)));
        bar.setAlignment(Pos.CENTER_LEFT);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        bar.getChildren().addAll(gap, MakeRun.strong(t("send it again"), () -> {
            start.rest(this::begins);
            fill();
        }));
        bar.setPadding(new javafx.geometry.Insets(6, 0, 6, 0));
        VBox.setVgrow(start, Priority.ALWAYS);
        place.getChildren().setAll(new VBox(bar, start));
    }

    /** Only for the pictures: as it is once it is made. */
    void sampled() {
        run.begin(its.store(), "start.sql");
        done();
    }

    private void done() {
        state = State.DONE;
        NewStore store = its.store();
        run.over(made == null ? t("it is made, and does not answer yet")
                : t("ready: {0}", store.asked().flavour().named() ? store.asked().base() : store.asked().service()),
                made == null ? "warn" : "good");
        Button files = Sheet.link(t("its files"), () -> hands.files(store.home().stack().folder()));
        Button leave = Sheet.link(t("back to the map"), hands::leave);
        if (made == null) {
            run.acts(files, leave);
        } else {
            run.acts(MakeRun.strong(Words.context("make", "open it"), () -> hands.open(made)), files, leave);
        }
        run.ways(store, host);
        draw();
    }

    // Only for the tests

    MakeForm form() {
        return form;
    }

    String state() {
        return state.name();
    }
}
