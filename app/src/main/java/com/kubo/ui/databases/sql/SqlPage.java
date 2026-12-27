package com.kubo.ui.databases.sql;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.Calls.Caller;
import com.kubo.databases.Db;
import com.kubo.databases.DbService;
import com.kubo.databases.Flaw;
import com.kubo.databases.Held;
import com.kubo.databases.sql.Scheme;
import com.kubo.databases.sql.Scheme.Column;
import com.kubo.databases.sql.Scheme.Link;
import com.kubo.databases.sql.Scheme.Made;
import com.kubo.databases.sql.Scheme.Table;
import com.kubo.databases.sql.SqlAnswer;
import com.kubo.databases.sql.SqlFlaw;
import com.kubo.databases.sql.SqlHints;
import com.kubo.databases.sql.SqlPaper;
import com.kubo.databases.sql.SqlPeople;
import com.kubo.databases.sql.SqlPeople.Right;
import com.kubo.databases.sql.SqlPour;
import com.kubo.databases.sql.SqlShape;
import com.kubo.databases.sql.SqlShape.Wish;
import com.kubo.databases.sql.SqlTalk;
import com.kubo.databases.sql.SqlTalk.Look;
import com.kubo.databases.sql.SqlTalk.Person;
import com.kubo.databases.sql.SqlTalk.Setting;
import com.kubo.databases.sql.SqlTalk.Undo;
import com.kubo.databases.sql.SqlText;
import com.kubo.i18n.Words;
import com.kubo.ui.Missed;
import com.kubo.ui.ScreenFrame;
import com.kubo.ui.databases.OnePage;
import com.kubo.ui.databases.PageHands;
import com.kubo.ui.databases.redis.SureSheet;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.TextField;
import javafx.stage.FileChooser;

/**
 * One PostgreSQL or one MySQL: its databases and their tables with what leads from one to another, then a table and its rows, each in
 * the place of the other. The same frame shows the queries somebody writes, what it does now, and its settings.
 */
public final class SqlPage extends OnePage implements Desk {

    private enum View { TABLES, EDITOR, LIVE, SETTINGS }

    /** Where somebody was before they followed a link. */
    private record Step(Table table, Look look) {
    }

    private static final javafx.util.Duration BEAT = javafx.util.Duration.seconds(5);
    /** A value may have been cut from there on. */
    private static final int CUT = 240;
    /** How many rows a question by hand brings to the screen. */
    private static final int SHOWN = 500;

    private final SqlTalk talk;
    /** What needs more than SQL: the statistics that are loaded as it starts, a whole copy. Null when it is elsewhere. */
    private final DbService service;
    private final SchemeMap map = new SchemeMap();
    private final SqlNow now = new SqlNow();
    private final GridPane rowsPane = new GridPane();
    private final TableSide tableSide = new TableSide(this);
    private final SqlPane pane;
    private final AskedSide askedSide = new AskedSide();
    private final LiveSql live = new LiveSql();
    private final PeopleMap people = new PeopleMap();
    private final PersonSide personSide = new PersonSide();
    private final ServerSide serverSide = new ServerSide();
    private List<Person> persons;
    private Person person;
    private List<Setting> settings;
    /** What was brought last by hand, and by which question. */
    private SqlText.Statement answered;
    private SqlAnswer answer;
    private final Timeline patience = new Timeline(new KeyFrame(javafx.util.Duration.minutes(5), event -> settle(false)));
    private final RowSide rowSide = new RowSide(this);
    private final TextField find = new TextField();
    private final Timeline beat = new Timeline(new KeyFrame(BEAT, event -> beat()));

    private SqlRoom room;
    private View view = View.TABLES;
    private boolean asked;
    private boolean beating;
    private Table table;
    private Look look = Look.ALL;
    private String where = "";
    private final List<List<String>> rows = new ArrayList<>();
    private final List<List<String>> tells = new ArrayList<>();
    private boolean more;
    private boolean bringing;
    private Long many;
    private int picked = -1;
    private String column = "";
    private List<String> whole;
    private final Deque<Step> way = new ArrayDeque<>();
    private volatile int turn;

    public SqlPage(Held held, SqlTalk talk, DbService service, PageHands hands) {
        super(held, hands, "kubo-sql", "tile-cyan");
        this.talk = talk;
        this.service = service;
        room = SqlRoom.of(held);
        pane = new SqlPane(talk.engine(), () -> room.scheme());
        find.getStyleClass().addAll("kfield", "yard-find");
        find.setPromptText(t("find a table"));
        find.setPrefWidth(210);
        find.setOnAction(event -> find(find.getText().strip()));
        beat.setCycleCount(Timeline.INDEFINITE);
        wire();
        wireOthers();
        draw();
    }

    private void wire() {
        map.setHands(new SchemeMap.Hands() {
            @Override
            public void caller(Caller caller) {
                hands.caller(caller);
            }

            @Override
            public void port() {
                hands.port(held.store());
            }

            @Override
            public void base(String name) {
                SqlPage.this.base(name);
            }

            @Override
            public void create() {
                SqlPage.this.createBase();
            }

            @Override
            public void table(Table table) {
                way.clear();
                open(table, Look.ALL);
            }

            @Override
            public void draft() {
                SqlPage.this.draft();
            }
        });
        now.setHands(new SqlNow.Hands() {
            @Override
            public void cure(Flaw flaw) {
                hands.cure(flaw);
            }

            @Override
            public void cure(SqlFlaw flaw) {
                SqlPage.this.cure(flaw);
            }

            @Override
            public void save() {
                SqlPage.this.save();
            }

            @Override
            public void bring() {
                bringAny();
            }

            @Override
            public void rename() {
                renameBase();
            }

            @Override
            public void drop() {
                dropBase();
            }

            @Override
            public void live() {
                view(View.LIVE);
            }
        });
        rowsPane.setHands(new GridPane.Hands() {
            @Override
            public void look(String text) {
                look = new Look(text, look.sort(), look.down());
                rows(true);
            }

            @Override
            public void sort(String column, boolean down) {
                boolean same = look.sort().equals(column);
                // A third click gives the order back.
                look = same && look.down() ? new Look(look.text(), "", false) : new Look(look.text(), column, same);
                rows(true);
            }

            @Override
            public void pick(int row, int column) {
                SqlPage.this.pick(row, column);
            }

            @Override
            public void typed(int row, int column, String value) {
                picked = row;
                Map<String, String> its = new LinkedHashMap<>();
                its.put(table.columns().get(column).name(), value);
                SqlPage.this.save(its);
            }

            @Override
            public void open(int row, int column) {
                SqlPage.this.pick(row, column);
            }

            @Override
            public void follow(Link link, String value) {
                SqlPage.this.follow(link, value);
            }

            @Override
            public void more() {
                SqlPage.this.more();
            }

            @Override
            public void add() {
                fresh(Map.of());
            }
        }, this::clip);
    }

    private void wireOthers() {
        pane.setHands(new SqlPane.Hands() {
            @Override
            public void run(List<SqlText.Statement> statements) {
                SqlPage.this.run(statements);
            }

            @Override
            public void plan(SqlText.Statement statement, boolean measured) {
                SqlPage.this.plan(statement, measured);
            }

            @Override
            public void stop() {
                Thread its = new Thread(talk::stop, "kubo-sql-stop");
                its.setDaemon(true);
                its.start();
            }

            @Override
            public void settle(boolean keep) {
                SqlPage.this.settle(keep);
            }

            @Override
            public void write(SqlPaper.Kind kind) {
                writeAnswer(kind);
            }
        }, this::clip, (of, columns) -> shape(t("index made on {0}", String.join(", ", columns)),
                List.of(SqlShape.index(engine(), of, columns, false))));
        askedSide.setHands(new AskedSide.Hands() {
            @Override
            public void ask(String query) {
                pane.put(query);
                SqlPage.this.run(SqlText.statements(engine(), query));
            }

            @Override
            public void put(String query) {
                pane.put(query);
            }

            @Override
            public void name(String name) {
                pane.name(name);
            }
        });
        live.setHands(new LiveSql.Hands() {
            @Override
            public void cancel(Db.Session its) {
                sent(t("{0}: its query was stopped", SqlWords.who(its)), () -> talk.cancel(its.id()));
            }

            @Override
            public void end(Db.Session its) {
                endSession(its);
            }

            @Override
            public void editor(String query) {
                SqlPage.this.editor(query);
            }

            @Override
            public void measure() {
                SqlPage.this.measure();
            }
        });
        people.setHands(new PeopleMap.Hands() {
            @Override
            public void person(Person its) {
                person = its;
                draw();
            }

            @Override
            public void base(String name) {
                if (!name.equals(room.base())) {
                    SqlPage.this.base(name);
                    server();
                }
            }

            @Override
            public void add() {
                letIn();
            }
        });
        personSide.setHands(new PersonSide.Hands() {
            @Override
            public void give(Person its, String base, Right right) {
                List<String> schemas = base.equals(room.base()) ? room.scheme().tables().stream().map(Table::schema).distinct().toList() : List.of();
                rights(t("{0} in {1}: {2}", its.name(), base, PeopleMap.said(right)), () -> {
                    List<String> in = engine() == Db.Engine.POSTGRES && schemas.isEmpty()
                            ? talk.scheme(base).tables().stream().map(Table::schema).distinct().toList()
                            : schemas;
                    all(base, SqlPeople.give(engine(), base, in.isEmpty() && engine() == Db.Engine.POSTGRES ? List.of("public") : in, its, right));
                });
            }

            @Override
            public void password(Person its, String password) {
                rights(t("the password of {0} was changed", its.name()), () -> talk.act(null, SqlPeople.password(engine(), its, password), false));
            }

            @Override
            public void delete(Person its) {
                hands.show(new SureSheet(t("delete {0}", its.name()), its.name(), String.join(", ", its.rights().keySet()), t("gone"), t("delete it"),
                        its.name(),
                        hands::hide, sheet -> ask(t("sending"), () -> {
                            all(room.base(), SqlPeople.drop(engine(), its));
                            return true;
                        }, done -> {
                            hands.hide();
                            person = null;
                            say(t("{0} deleted", its.name()), null);
                            server();
                        }, sheet::failed)));
            }

            @Override
            public void clip(String words) {
                SqlPage.this.clip(words);
            }
        });
        serverSide.setHands(new ServerSide.Hands() {
            @Override
            public void set(SqlTalk.Setting its, String value) {
                ask(t("sending"), () -> talk.set(its, value), later -> {
                    say(later ? t("{0} is set, for its next start", its.name()) : t("{0} is set", its.name()), () ->
                            ask(t("sending"), () -> talk.set(its, its.value()),
                            done -> server()));
                    server();
                });
            }

            @Override
            public void home() {
                hands.home(held.store());
            }
        });
    }

    /** Statements about somebody or a shape, together where the engine can. */
    private void all(String base, List<String> statements) {
        if (engine() == Db.Engine.POSTGRES) {
            talk.all(base.isEmpty() ? null : base, statements);
        } else {
            statements.forEach(one -> talk.act(null, one, false));
        }
    }

    /** Something short, then who is connected is read again. */
    private void sent(String words, Runnable act) {
        ask(t("sending"), () -> {
            act.run();
            return talk.overview();
        }, overview -> {
            say(words, null);
            room = new SqlRoom(held, room.base(), overview.databases(), room.scheme(), overview, room.weights(), room.flaws());
            weighed();
            draw();
        });
    }

    private void rights(String words, Runnable act) {
        ask(t("sending"), () -> {
            act.run();
            return true;
        }, done -> {
            say(words, null);
            server();
        });
    }

    // Around it

    @Override
    public List<Node> actions() {
        return List.of(find, ScreenFrame.action(t("read again"), this::read), ScreenFrame.separator(), ScreenFrame.action(t("new database"),
                this::createBase), ScreenFrame.action(t("import"), this::bringAny), ScreenFrame.action(t("save a copy"), this::save));
    }

    @Override
    public void start() {
        if (!asked) {
            asked = true;
            read();
        }
        beat.play();
    }

    @Override
    public void rest() {
        beat.stop();
    }

    @Override
    public void shutdown() {
        super.shutdown();
        Thread end = new Thread(talk::close, "kubo-sql-end");
        end.setDaemon(true);
        end.start();
    }

    @Override
    public void callers(Held read) {
        held = held.store(read.store()).callers(read.callers()).disk(read.disk());
        room = new SqlRoom(held, room.base(), room.bases(), room.scheme(), room.overview(), room.weights(), room.flaws());
        if (view == View.TABLES && table == null) {
            draw();
        }
    }

    @Override
    protected boolean locked(RuntimeException failure) {
        return failure instanceof SqlTalk.Locked;
    }

    // Reading

    /** What the server says of itself, then the tables of one of its databases, then what they weigh. */
    private void read() {
        int its = ++turn;
        asked(t("reading"), talk::overview, overview -> {
            if (turn != its) {
                return;
            }
            String base = !room.base().isEmpty() && overview.databases().stream().anyMatch(one -> one.name().equals(room.base())) ? room.base()
                    : overview.databases().stream().max(Comparator.comparing((Db.Database one) -> !one.system()).thenComparing(Db.Database::bytes))
                    .map(Db.Database::name).orElse("");
            boolean same = base.equals(room.base());
            room = new SqlRoom(held, base, overview.databases(), same ? room.scheme() : Scheme.EMPTY, overview, same ? room.weights() : null,
                    List.of());
            weighed();
            draw();
            tables(its);
        }, why -> {
            hands.notice(why, true);
            Missed.in(largeTile, this::read);
        });
    }

    private void tables(int its) {
        String base = room.base();
        if (base.isEmpty()) {
            return;
        }
        asked(t("reading the tables"), () -> talk.scheme(base), scheme -> {
            if (turn != its) {
                return;
            }
            room = new SqlRoom(held, base, room.bases(), scheme, room.overview(), room.weights(), room.flaws());
            weighed();
            hands.notice("", false);
            if (table != null) {
                Table now0 = scheme.table(table.schema(), table.name());
                if (now0 == null) {
                    shut();
                } else {
                    table = now0;
                    rows(false);
                }
            }
            pane.known();
            draw();
            weigh(its);
        }, why -> hands.notice(why, true));
    }

    /** What is read again after a statement of the editor leaves the editor free. */
    private <T> void asked(String words, java.util.function.Supplier<T> act, java.util.function.Consumer<T> then,
            java.util.function.Consumer<String> failed) {
        if (view == View.EDITOR) {
            lightly(words, act, then, failed);
        } else {
            ask(words, act, then, failed);
        }
    }

    private void weigh(int its) {
        String base = room.base();
        lightly(t("weighing"), () -> talk.weights(base), weights -> {
            if (turn == its) {
                room = new SqlRoom(held, base, room.bases(), room.scheme(), room.overview(), weights, room.flaws());
                weighed();
                draw();
            }
        }, why -> { });
    }

    /** What is wrong, out of what was read so far. */
    private void weighed() {
        List<SqlFlaw> flaws = new ArrayList<>();
        if (room.overview() != null) {
            flaws.addAll(SqlFlaw.of(room.overview()));
        }
        if (room.weights() != null) {
            flaws.addAll(SqlFlaw.of(room.scheme(), room.weights(), Instant.now().getEpochSecond()));
        }
        flaws.sort(Comparator.comparing(SqlFlaw::grave).reversed().thenComparing(SqlFlaw::what));
        room = new SqlRoom(held, room.base(), room.bases(), room.scheme(), room.overview(), room.weights(), List.copyOf(flaws));
    }

    /** Who is connected and what they ask, now and then, while somebody looks at it. */
    private void beat() {
        if (beating || closed || room.overview() == null || !hands.watched() || view == View.EDITOR || view == View.SETTINGS || view == View.TABLES
                && table != null) {
            return;
        }
        beating = true;
        quietly(talk::overview, overview -> {
            beating = false;
            room = new SqlRoom(held, room.base(), overview.databases(), room.scheme(), overview, room.weights(), room.flaws());
            weighed();
            if (view == View.LIVE || view == View.TABLES && table == null) {
                draw();
            }
        }, () -> beating = false);
    }

    // What is shown

    private void draw() {
        String its = held.store().full();
        if (!room.base().isEmpty() && view == View.TABLES) {
            its += "  \u203a  " + room.base();
            if (table != null) {
                List<Step> steps = new ArrayList<>(way);
                java.util.Collections.reverse(steps);
                for (Step step : steps.subList(Math.max(0, steps.size() - 2), steps.size())) {
                    its += "  \u203a  " + step.table().called();
                }
                its += "  \u203a  " + table.called();
            }
        }
        largeTile.setTitle(its);
        tabs(List.of(new Tab(Words.context("sql", "tables"), view == View.TABLES, () -> view(View.TABLES)),
                new Tab(t("editor"), view == View.EDITOR, () -> view(View.EDITOR)),
                new Tab(Words.context("redis", "live"), view == View.LIVE, () -> view(View.LIVE)),
                new Tab(t("settings"), view == View.SETTINGS, () -> view(View.SETTINGS))));
        if (view == View.EDITOR) {
            askedSide.show(engine(), room.scheme());
            stand(pane, askedSide, t("to ask"));
        } else if (view == View.LIVE) {
            List<Flaw> doors = hands.flaws(held);
            live.show(room);
            now.show(room, doors, true);
            stand(live, now, t("right now"));
        } else if (view == View.SETTINGS) {
            people.show(room, persons, person);
            if (person != null) {
                personSide.show(room, person);
                stand(people, personSide, person.name());
            } else {
                serverSide.show(engine(), settings);
                stand(people, serverSide, t("the server"));
            }
        } else if (table != null) {
            boolean row = rowSide.isFresh() || picked >= 0;
            stand(rowsPane, row ? rowSide : tableSide, rowSide.isFresh() ? t("a new row") : row ? t("this row") : t("this table"));
        } else {
            List<Flaw> doors = hands.flaws(held);
            map.show(room, doors);
            now.show(room, doors, false);
            stand(map, now, t("right now"));
        }
    }

    private void view(View wanted) {
        view = wanted;
        draw();
        if (wanted == View.SETTINGS && persons == null) {
            server();
        }
    }

    /** Who it lets in, then what it is set to. */
    private void server() {
        String base = room.base();
        ask(t("reading"), () -> talk.people(base), its -> {
            persons = its;
            person = person == null ? null : its.stream().filter(one -> PeopleMap.same(one, person)).findFirst().orElse(null);
            draw();
            ask(t("reading"), talk::settings, read -> {
                settings = read;
                draw();
            });
        });
    }

    private void letIn() {
        if (persons == null) {
            return;
        }
        PersonSheet[] sheet = new PersonSheet[1];
        String base = room.base();
        List<String> schemas = room.scheme().tables().stream().map(Table::schema).distinct().toList();
        sheet[0] = new PersonSheet(engine(), base, persons.stream().map(Person::name).collect(Collectors.toSet()), hands::hide,
                (name, from, password, right, all) ->
                ask(t("sending"), () -> {
                    Person its = new Person(name, from.equals("%") ? "" : from, true, all, false, "", Map.of());
                    List<String> statements = new ArrayList<>(SqlPeople.create(engine(), name, its.from(), password, all));
                    if (!all && !base.isEmpty()) {
                        statements.addAll(SqlPeople.give(engine(), base, schemas.isEmpty() ? List.of("public") : schemas, its, right));
                    }
                    all(base, statements);
                    return its;
                }, made -> {
                    hands.hide();
                    say(t("{0} may come in", name), null);
                    person = made;
                    server();
                }, why -> sheet[0].failed(why)));
        hands.show(sheet[0]);
    }

    // By hand

    private record Done(SqlText.Statement statement, SqlTalk.Ran ran) {
    }

    /** What nothing takes back is asked for twice. */
    private void run(List<SqlText.Statement> statements) {
        List<SqlText.Statement> gone = statements.stream().filter(one ->
                one.act() == SqlText.Act.DROP && (engine() == Db.Engine.MYSQL || one.alone())).toList();
        if (gone.isEmpty()) {
            send(statements);
            return;
        }
        String its = SqlText.masked(engine(), gone.get(0).text());
        hands.show(new SureSheet(t("nothing takes this back"), its.length() > 60 ? its.substring(0, 60) + "\u2026" : its, "", t("gone"), t("run it"),
                "", hands::hide, sheet -> {
            hands.hide();
            send(statements);
        }));
    }

    private void send(List<SqlText.Statement> statements) {
        String base = room.base();
        pane.busy(true);
        say("", null);
        lightly(t("asking"), () -> {
            List<Done> all = new ArrayList<>();
            for (SqlText.Statement one : statements) {
                all.add(new Done(one, talk.run(base, one, SHOWN)));
                if (all.get(all.size() - 1).ran().answer().refused()) {
                    break;
                }
            }
            return all;
        }, all -> {
            pane.busy(false);
            long touched = 0;
            boolean shaped = false;
            for (Done one : all) {
                SqlAnswer its = one.ran().answer();
                askedSide.asked(new AskedSide.Asked(one.statement().text(), its.refused() ? its.wrong() : told(one), its.refused()));
                touched += Math.max(0, one.ran().held() ? its.touched() : 0);
                shaped |= !its.refused() && (one.statement().act() == SqlText.Act.DEFINE || one.statement().act() == SqlText.Act.DROP);
            }
            held(touched, shaped);
            Done last = all.get(all.size() - 1);
            if (last.ran().answer().refused()) {
                pane.refused(last.statement(), last.ran().answer());
            } else {
                Done shown = all.stream().filter(one -> !one.ran().answer().names().isEmpty()).reduce((first, second) -> second).orElse(last);
                answered = shown.statement();
                answer = shown.ran().answer();
                pane.show(answer, all.size() > 1 && shown == last ? t("{0} done", all.size()) + "  \u00b7  " + told(shown) : told(shown));
            }
            if (shaped && !talk.holds()) {
                read();
            }
        }, why -> {
            pane.busy(false);
            pane.words(why, true);
            held(0, false);
        });
    }

    private static String told(Done one) {
        SqlAnswer its = one.ran().answer();
        String took = PlanMap.ms(its.took().toNanos() / 1e6);
        String said = !its.names().isEmpty() ? its.more() ? t("the first {0} rows", its.rows().size()) : BringSheet.many(its.rows().size())
                : one.statement().act() == SqlText.Act.WRITE ? its.touched() == 1 ? t("1 row changed")
                : t("{0} rows changed", Math.max(0, its.touched())) : t("done");
        return said + "  \u00b7  " + took;
    }

    private long untold;

    /** What is not kept yet is said as long as it is so; it is taken back by itself after a while, as others may wait for it. */
    private void held(long touched, boolean shaped) {
        if (!talk.holds()) {
            untold = 0;
            patience.stop();
            pane.holds("");
            return;
        }
        untold += touched;
        pane.holds(untold == 0 || shaped ? t("changed, and nobody else sees it yet") : untold == 1 ? t("1 row changed, nobody else sees it yet")
                : t("{0} rows changed, nobody else sees them yet", untold));
        patience.playFromStart();
    }

    private void settle(boolean keep) {
        if (!talk.holds()) {
            return;
        }
        ask(t("sending"), () -> {
            talk.settle(keep);
            return true;
        }, done -> {
            held(0, false);
            pane.words(keep ? t("kept") : t("taken back"), false);
            read();
        });
    }

    private void plan(SqlText.Statement statement, boolean measured) {
        String base = room.base();
        pane.busy(true);
        lightly(t("asking"), () -> talk.plan(base, statement, measured), its -> {
            pane.busy(false);
            pane.plan(statement, engine() == Db.Engine.MYSQL ? its.named(SqlHints.tables(engine(), room.scheme(), statement.text())) : its);
        }, why -> {
            pane.busy(false);
            pane.words(why, true);
        });
    }

    /** All the last question brings, not only what is on the screen. */
    private void writeAnswer(SqlPaper.Kind kind) {
        if (answer == null) {
            return;
        }
        String end = kind.name().toLowerCase(Locale.ROOT);
        File file = chosen(room.base() + "." + end, kind.name() + ":*." + end);
        if (file != null) {
            writeAnswer(kind, file);
        }
    }

    void writeAnswer(SqlPaper.Kind kind, File file) {
        SqlAnswer its = answer;
        String query = answered.text();
        String base = room.base();
        ask(t("reading"), () -> whole(file.toPath(), out -> its.more() ? SqlPaper.write(talk, base, query, its.names(), kind, out)
                : SqlPaper.write(engine(), its, kind,
                out)), rows -> say(t("{0} in {1}", BringSheet.many(rows), file.getName()), null));
    }

    // Who is connected

    private void endSession(Db.Session its) {
        String who = SqlWords.who(its);
        hands.show(new SureSheet(t("end the connection of {0}", who), who, its.state(),
                its.stuck() || its.active() ? t("what it was doing is taken back") : t("gone"),
                t("end it"), "", hands::hide, sheet -> ask(t("sending"), () -> {
                    talk.end(its.id());
                    return talk.overview();
                }, overview -> {
                    hands.hide();
                    say(t("{0} was sent away", who), null);
                    room = new SqlRoom(held, room.base(), overview.databases(), room.scheme(), overview, room.weights(), room.flaws());
                    weighed();
                    draw();
                }, sheet::failed)));
    }

    private void measure() {
        Db.Overview known = room.overview();
        Runnable go = () -> ask(t("sending"), () -> {
            if (service != null) {
                service.measureQueries(held.store().instance(), known, step -> Platform.runLater(() -> hands.notice(step, false)));
            } else {
                talk.act(null, "create extension if not exists pg_stat_statements", false);
            }
            return true;
        }, done -> {
            hands.hide();
            say(t("its queries are measured from now on"), null);
            talk.again();
            read();
        });
        if (known.statistics() != Db.Statistics.RESTART) {
            go.run();
        } else if (service == null || engine() == Db.Engine.MYSQL && held.store().docker()) {
            hands.notice(t("a setting written in a container is lost when it is made again"), true);
        } else {
            hands.show(new SureSheet(t("measure its queries"), held.store().full(), t("it runs"), t("it starts again"), t("start it again"), "",
                    hands::hide, sheet -> go.run()));
        }
    }

    @Override
    protected void back() {
        if (view == View.SETTINGS && person != null) {
            person = null;
            draw();
            return;
        }
        if (view != View.TABLES) {
            view(View.TABLES);
            return;
        }
        if (table != null && (rowSide.isFresh() || picked >= 0)) {
            unpick();
            return;
        }
        if (table != null && !way.isEmpty()) {
            Step before = way.pop();
            open(before.table(), before.look());
            return;
        }
        if (table != null) {
            shut();
            draw();
            return;
        }
        hands.leave();
    }

    private void unpick() {
        picked = -1;
        column = "";
        whole = null;
        rowSide.leave();
        rowsPane.grid().leave();
        tableSide.show(false);
        draw();
    }

    private void shut() {
        table = null;
        way.clear();
        rows.clear();
        tells.clear();
        picked = -1;
        whole = null;
        rowSide.leave();
        say("", null);
    }

    // Its databases

    private void base(String name) {
        if (name.equals(room.base())) {
            return;
        }
        shut();
        int its = ++turn;
        room = new SqlRoom(held, name, room.bases(), Scheme.EMPTY, room.overview(), null, List.of());
        weighed();
        draw();
        tables(its);
    }

    private void find(String typed) {
        String its = typed.toLowerCase(Locale.ROOT);
        List<Table> found = room.scheme().tables().stream().filter(one -> one.called().toLowerCase(Locale.ROOT).contains(its))
                .sorted(Comparator.comparing((Table one) -> !one.name().equalsIgnoreCase(its)).thenComparing(one -> one.name().length())).toList();
        if (its.isEmpty() || found.isEmpty()) {
            if (!its.isEmpty()) {
                hands.notice(t("no table is called that"), true);
            }
            return;
        }
        find.clear();
        view = View.TABLES;
        way.clear();
        open(found.get(0), Look.ALL);
    }

    private void createBase() {
        BaseSheet[] sheet = new BaseSheet[1];
        sheet[0] = new BaseSheet(held, room.bases().stream().map(Db.Database::name).collect(Collectors.toSet()), hands::hide,
                (base, user, password) ->
                ask(t("sending"), () -> {
                    SqlShape.base(engine(), base, user, password).forEach(one -> talk.act(null, one, false));
                    return true;
                }, made -> {
                    hands.hide();
                    say(t("{0} made", base), null);
                    shut();
                    room = new SqlRoom(held, base, room.bases(), Scheme.EMPTY, room.overview(), null, List.of());
                    view = View.TABLES;
                    read();
                }, why -> sheet[0].failed(why)));
        hands.show(sheet[0]);
    }

    private void renameBase() {
        String from = room.base();
        com.kubo.ui.Sheet sheet = new com.kubo.ui.Sheet(t("rename {0}", from), hands::hide);
        com.kubo.ui.KuboCard.Field name = com.kubo.ui.KuboCard.Field.text(null, from, from);
        sheet.section(t("name"), name);
        sheet.primary(t("rename"), () -> {
            String to = name.text().strip();
            if (to.isEmpty() || to.equals(from)) {
                hands.hide();
                return;
            }
            sheet.primaryButton().setDisable(true);
            ask(t("sending"), () -> {
                talk.about(from, "alter database " + SqlText.name(engine(), from) + " rename to " + SqlText.name(engine(), to));
                return true;
            }, done -> {
                hands.hide();
                room = new SqlRoom(held, to, room.bases(), Scheme.EMPTY, room.overview(), null, List.of());
                read();
            }, why -> {
                sheet.primaryButton().setDisable(false);
                sheet.say(com.kubo.ui.KuboCard.Tone.PROBLEM, why);
            });
        });
        hands.show(sheet);
    }

    private void dropBase() {
        String base = room.base();
        hands.show(new SureSheet(t("delete {0}", base), base, com.kubo.ui.Figures.bytes(room.scheme().bytes()), t("gone"), t("delete it"), base,
                hands::hide,
                sheet -> ask(t("sending"), () -> {
                    talk.about(base, "drop database " + SqlText.name(engine(), base));
                    return true;
                }, done -> {
                    hands.hide();
                    shut();
                    room = new SqlRoom(held, "", room.bases(), Scheme.EMPTY, room.overview(), null, List.of());
                    say(t("{0} deleted", base), null);
                    read();
                }, sheet::failed)));
    }

    // Its tables

    private void open(Table its, Look wanted) {
        boolean other = table == null || !table.called().equals(its.called());
        table = its;
        look = wanted;
        view = View.TABLES;
        rowSide.leave();
        picked = -1;
        whole = null;
        column = "";
        if (other) {
            rows.clear();
            tells.clear();
            many = null;
            more = false;
            say("", null);
        }
        tableSide.show(true);
        rowsPane.show(table, rows, look.text(), look.sort(), look.down(), false, null, true);
        draw();
        rows(true);
    }

    /** Reads the rows from the first one. @param fresh nothing of what was picked counts any more */
    private void rows(boolean fresh) {
        int its = ++turn;
        Table of = table;
        Look wanted = look;
        String base = room.base();
        bringing = true;
        if (fresh) {
            picked = -1;
            whole = null;
            rowSide.leave();
        }
        ask(t("reading"), () -> talk.page(base, of, wanted, 0), page -> {
            if (turn != its || table != of) {
                return;
            }
            bringing = false;
            rows.clear();
            tells.clear();
            rows.addAll(page.rows());
            tells.addAll(page.tells());
            more = page.more();
            where = page.where();
            many = more ? null : (long) rows.size();
            shown(fresh);
            draw();
            if (more) {
                lightly(t("counting them"), () -> talk.count(base, of, page.where()), count -> {
                    if (turn == its) {
                        many = count;
                        shown(false);
                    }
                }, why -> { });
            }
        }, why -> {
            bringing = false;
            if (turn == its) {
                rowsPane.wrong(why);
            }
        });
    }

    private void shown(boolean fresh) {
        rowsPane.show(table, List.copyOf(rows), look.text(), look.sort(), look.down(), more, many, fresh);
    }

    private void more() {
        if (bringing || !more) {
            return;
        }
        bringing = true;
        int its = turn;
        Table of = table;
        Look wanted = look;
        int from = rows.size();
        lightly(t("reading"), () -> talk.page(room.base(), of, wanted, from), page -> {
            bringing = false;
            if (turn != its || table != of) {
                return;
            }
            rows.addAll(page.rows());
            tells.addAll(page.tells());
            more = page.more();
            shown(false);
        }, why -> {
            bringing = false;
            more = false;
            hands.notice(why, true);
        });
    }

    private void pick(int row, int at) {
        if (row < 0) {
            unpick();
            return;
        }
        boolean same = picked == row && whole != null && !rowSide.isFresh();
        picked = row;
        column = table.columns().get(at).name();
        if (same) {
            rowSide.show();
            draw();
            return;
        }
        List<String> its = rows.get(row);
        boolean cut = its.stream().anyMatch(one -> one != null && one.length() >= CUT) || table.columns().stream().anyMatch(Column::bytes);
        List<String> tell = tells.get(row);
        if (!cut || tell.isEmpty()) {
            whole = its;
            rowSide.show();
            draw();
            return;
        }
        Table of = table;
        String base = room.base();
        askBeside(t("reading"), () -> talk.row(base, of, tell), read -> {
            if (table == of && picked == row) {
                whole = read == null ? its : read;
                rowSide.show();
                draw();
            }
        });
    }

    private void fresh(Map<String, String> from) {
        picked = -1;
        whole = null;
        rowSide.fresh(from);
        draw();
    }

    // For the panel beside

    @Override
    public Db.Engine engine() {
        return talk.engine();
    }

    @Override
    public SqlRoom room() {
        return room;
    }

    @Override
    public Table table() {
        return table;
    }

    @Override
    public Db.Table weight() {
        return room.weight(table);
    }

    @Override
    public List<String> row() {
        return whole;
    }

    @Override
    public String column() {
        return column;
    }

    @Override
    public void save(Map<String, String> values) {
        if (picked < 0 || tells.get(picked).isEmpty()) {
            hands.notice(t("nothing tells this row from another"), true);
            return;
        }
        Table of = table;
        String base = room.base();
        int at = picked;
        List<String> tell = tells.get(at);
        List<String> after = new ArrayList<>(tell);
        for (int i = 0; i < of.key().size(); i++) {
            if (values.containsKey(of.key().get(i))) {
                after.set(i, values.get(of.key().get(i)));
            }
        }
        String said = t("{0} changed", String.join(", ", values.keySet()));
        rowSide.setDisable(true);
        ask(t("sending"), () -> {
            Undo undo = talk.change(base, of, tell, values);
            return new Object[]{undo, of.key().isEmpty() ? null : talk.row(base, of, after)};
        }, both -> {
            rowSide.setDisable(false);
            Undo undo = (Undo) both[0];
            say(said, () -> undo(undo));
            @SuppressWarnings("unchecked") List<String> read = (List<String>) both[1];
            if (table != of) {
                return;
            }
            if (read == null || at >= rows.size()) {
                rows(false);
                return;
            }
            whole = read;
            tells.set(at, after);
            rows.set(at, read.stream().map(one -> one != null && one.length() > CUT ? one.substring(0, CUT) : one).toList());
            shown(false);
            rowSide.show();
        }, why -> {
            rowSide.setDisable(false);
            hands.notice(why, true);
        });
    }

    private void undo(Undo undo) {
        ask(t("sending"), () -> {
            talk.undo(undo);
            return true;
        }, done -> {
            if (table != null) {
                rows(true);
            }
        });
    }

    @Override
    public void add(Map<String, String> values) {
        Table of = table;
        String base = room.base();
        Map<String, String> its = new LinkedHashMap<>(values);
        rowSide.setDisable(true);
        ask(t("sending"), () -> java.util.Optional.ofNullable(talk.add(base, of, its)), undo -> {
            rowSide.setDisable(false);
            say(t("1 row added"), undo.isPresent() ? () -> undo(undo.get()) : null);
            // The new one is seen at once: the last ones come first.
            if (look.text().isEmpty() && of.key().size() == 1) {
                look = new Look("", of.key().get(0), true);
            }
            rows(true);
        }, why -> {
            rowSide.setDisable(false);
            hands.notice(why, true);
        });
    }

    @Override
    public void copy() {
        Map<String, String> its = new LinkedHashMap<>();
        for (int i = 0; i < table.columns().size(); i++) {
            Column one = table.columns().get(i);
            if (one.made() == Made.NO && whole.get(i) != null && !(table.key().size() == 1 && table.key().contains(one.name()))) {
                its.put(one.name(), whole.get(i));
            }
        }
        fresh(its);
    }

    @Override
    public void remove() {
        Table of = table;
        String base = room.base();
        List<String> tell = tells.get(picked);
        if (tell.isEmpty()) {
            hands.notice(t("nothing tells this row from another"), true);
            return;
        }
        // What leads to it may go with it: that is said before, as nothing brings those back.
        List<String> gone = of.key().size() != 1 ? List.of() : room.scheme().into(of).stream()
                .filter(one -> one.getValue().onDelete().equals("cascade"))
                .map(one -> one.getKey().called()).distinct().toList();
        Runnable go = () -> ask(t("sending"), () -> talk.remove(base, of, tell), undo -> {
            hands.hide();
            say(t("1 row deleted"), () -> undo(undo));
            rows(true);
        });
        if (gone.isEmpty()) {
            go.run();
        } else {
            hands.show(new SureSheet(t("delete the row"), of.called(), t("1 row"), t("gone, with what leads to it in {0}", String.join(", ", gone)),
                    t("delete it"), "", hands::hide, sheet -> go.run()));
        }
    }

    @Override
    public void follow(Link link, String value) {
        Table to = room.scheme().to(link);
        if (to == null) {
            return;
        }
        way.push(new Step(table, look));
        open(to, new Look(SqlText.name(engine(), link.to().get(0)) + " = " + SqlText.value(engine(), value), "", false));
    }

    @Override
    public void those(Table other, Link link) {
        int at = table.columns().indexOf(table.column(link.to().get(0)));
        String value = whole == null || at < 0 ? null : whole.get(at);
        if (value != null) {
            way.push(new Step(table, look));
            open(other, new Look(SqlText.name(engine(), link.from().get(0)) + " = " + SqlText.value(engine(), value), "", false));
        }
    }

    // Shapes

    /** Statements that are done one after the other, all or none where the engine can. */
    @Override
    public void shape(String words, List<String> statements) {
        shape(words, statements, why -> hands.notice(why, true));
    }

    private void shape(String words, List<String> statements, java.util.function.Consumer<String> failed) {
        String base = room.base();
        ask(t("sending"), () -> {
            if (engine() == Db.Engine.POSTGRES) {
                talk.all(base, statements);
            } else {
                statements.forEach(one -> talk.act(base, one, false));
            }
            return true;
        }, done -> {
            hands.hide();
            say(words, null);
            read();
        }, failed);
    }

    @Override
    public void column(Wish was) {
        Table of = table;
        ColumnSheet[] sheet = new ColumnSheet[1];
        sheet[0] = new ColumnSheet(engine(), room.scheme(), of, was, hands::hide, made -> shape(was == null ? t("1 column added")
                : t("{0} changed", was.name()), made, why -> sheet[0].failed(why)), () -> dropColumn(was.name()));
        hands.show(sheet[0]);
    }

    @Override
    public void dropColumn(String name) {
        Table of = table;
        sure(t("delete {0}", of.name() + "." + name), name, SchemeMap.rows(of), name, t("{0} deleted", name), List.of(SqlShape.drop(engine(), of,
                of.column(name))));
    }

    private void sure(String title, String name, String was, String guard, String said, List<String> statements) {
        hands.show(new SureSheet(title, name, was, t("gone"), t("delete it"), guard, hands::hide, sheet -> shape(said, statements, sheet::failed)));
    }

    @Override
    public void index(List<String> columns, boolean unique) {
        shape(t("index made on {0}", String.join(", ", columns)), List.of(SqlShape.index(engine(), table, columns, unique)));
    }

    @Override
    public void dropIndex(Db.Index index) {
        String base = room.base();
        ask(t("sending"), () -> {
            talk.dropIndex(base, index);
            return true;
        }, done -> {
            say(t("{0} deleted", index.name()), () -> index(index));
            read();
        });
    }

    /** One that was taken away is made again. */
    private void index(Db.Index index) {
        Table of = room.scheme().table(index.schema(), index.table());
        shape(t("{0} made", index.name()), List.of("create " + (index.unique() ? "unique " : "") + "index " + SqlText.name(engine(), index.name())
                + " on "
                + (of.schema().isEmpty() ? "" : SqlText.name(engine(), of.schema()) + ".") + SqlText.name(engine(), of.name()) + " ("
                + SqlText.names(engine(), List.of(index.columns().split("\\s*,\\s*"))) + ")"));
    }

    @Override
    public void rename(String name) {
        Table of = table;
        String statement = SqlShape.rename(engine(), of, name);
        String base = room.base();
        ask(t("sending"), () -> talk.act(base, statement, false), done -> {
            shut();
            say(t("{0} is called {1} now", of.name(), name), null);
            read();
        });
    }

    @Override
    public void clean() {
        clean(table);
    }

    private void clean(Table of) {
        String base = room.base();
        ask(t("tidying up"), () -> {
            talk.clean(base, of);
            return true;
        }, done -> {
            say(t("{0} gave back what it held for nothing", of.called()), null);
            read();
        });
    }

    @Override
    public void empty() {
        Table of = table;
        List<String> others = room.scheme().into(of).stream().map(one -> one.getKey().called()).filter(one -> !one.equals(of.called())).distinct()
                .toList();
        hands.show(new SureSheet(t("empty {0}", of.called()), of.called(), SchemeMap.rows(of), others.isEmpty() ? t("0 rows")
                : t("0 rows, and those of {0}", String.join(", ", others)), t("delete everything"), of.name(), hands::hide, sheet ->
                shape(t("{0} emptied", of.called()), List.of(SqlShape.empty(engine(), of, !others.isEmpty())), sheet::failed)));
    }

    @Override
    public void drop() {
        Table of = table;
        hands.show(new SureSheet(t("delete {0}", of.called()), of.called(), SchemeMap.rows(of), t("gone"), t("delete it"), of.name(), hands::hide,
                sheet ->
                ask(t("sending"), () -> talk.act(room.base(), SqlShape.drop(engine(), of), false), done -> {
                    hands.hide();
                    shut();
                    say(t("{0} deleted", of.called()), null);
                    read();
                }, sheet::failed)));
    }

    private void draft() {
        draft("", TableSheet.usual(), null);
    }

    /** @param from the file its rows come from, null for none */
    private void draft(String called, List<Wish> wishes, SqlPaper.Rows from) {
        TableSheet[] sheet = new TableSheet[1];
        sheet[0] = new TableSheet(engine(), room.scheme(), called, wishes, from == null ? "" : from.file().getFileName().toString(), hands::hide,
                new TableSheet.Hands() {
            @Override
            public void make(String name, List<Wish> columns, List<String> statements) {
                if (from != null) {
                    making(sheet[0], name, columns, statements, from);
                    return;
                }
                shape(t("{0} made", name), statements, why -> sheet[0].failed(why));
            }

            @Override
            public void editor(List<String> statements) {
                hands.hide();
                SqlPage.this.editor(String.join(";\n\n", statements) + ";\n");
            }
        });
        hands.show(sheet[0]);
    }

    private void making(TableSheet sheet, String name, List<Wish> wishes, List<String> statements, SqlPaper.Rows from) {
        String base = room.base();
        Table made = new Table(engine() == Db.Engine.POSTGRES ? "public" : "", name, Scheme.Kind.TABLE, 0, 0, "",
                wishes.stream().map(one -> new Column(one.name(),
                one.type(), one.required(), "", Made.NO, "", List.of())).toList(), List.of(),
                wishes.stream().filter(Wish::key).map(Wish::name).toList());
        List<Column> into = sheet.kept().stream().map(one -> one == null ? null : made.column(one)).toList();
        ask(t("sending"), () -> SqlPaper.bring(talk, base, made, from, into, SqlPaper.Twice.STOP, statements,
                rows -> Platform.runLater(() -> sheet.say(com.kubo.ui.KuboCard.Tone.WORKING, BringSheet.many(rows))), () -> closed), rows -> {
            hands.hide();
            say(t("{0} made with {1}", name, BringSheet.many(rows)), null);
            read();
        }, sheet::failed);
    }

    // Files of this computer

    private File chosen(String name, String... kinds) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(name == null ? t("import") : t("save on this computer"));
        for (String kind : kinds) {
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(kind.split(":")[0], kind.split(":")[1].split(",")));
        }
        if (name != null) {
            chooser.setInitialFileName(name.replaceAll("[^A-Za-z0-9._-]+", "-"));
            return chooser.showSaveDialog(getScene().getWindow());
        }
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(t("all files"), "*.*"));
        return chooser.showOpenDialog(getScene().getWindow());
    }

    @Override
    public void write(SqlPaper.Kind kind, boolean shown) {
        String end = kind.name().toLowerCase(Locale.ROOT);
        File file = chosen(table.name() + "." + end, kind.name() + ":*." + end);
        if (file != null) {
            write(kind, shown, file);
        }
    }

    void write(SqlPaper.Kind kind, boolean shown, File file) {
        Table of = table;
        String base = room.base();
        String its = shown ? where : "";
        WaySheet way0 = new WaySheet(t("export {0}", of.called()), file.getAbsolutePath(), hands::hide);
        hands.show(way0);
        long[] told = {0};
        ask(t("reading"), () -> whole(file.toPath(), out -> SqlPaper.write(talk, base, of, its, kind, out, rows -> {
            if (System.currentTimeMillis() - told[0] > 200) {
                told[0] = System.currentTimeMillis();
                Platform.runLater(() -> way0.now(BringSheet.many(rows)));
            }
        }, way0::cancelled)), rows -> way0.done(BringSheet.many(rows) + "  \u00b7  " + com.kubo.ui.Figures.bytes(file.length())), way0::failed);
    }

    private interface Filled {
        long fill(OutputStream out) throws IOException;
    }

    /** A file that is not whole is not left behind. */
    private static long whole(Path file, Filled how) {
        Path part = file.resolveSibling(file.getFileName() + ".part");
        try {
            long many;
            try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(part), 1 << 16)) {
                many = how.fill(out);
            }
            Files.move(part, file, StandardCopyOption.REPLACE_EXISTING);
            return many;
        } catch (IOException | RuntimeException broken) {
            try {
                Files.deleteIfExists(part);
            } catch (IOException left) {
                broken.addSuppressed(left);
            }
            throw broken instanceof RuntimeException its ? its : new IllegalStateException(broken.getMessage(), broken);
        }
    }

    @Override
    public void bring() {
        File file = chosen(null, "CSV, JSON:*.csv,*.tsv,*.json,*.jsonl,*.gz");
        if (file != null) {
            bring(file);
        }
    }

    void bring(File file) {
        Table of = table;
        String base = room.base();
        ask(t("reading"), () -> looked(file), found -> {
            BringSheet[] sheet = new BringSheet[1];
            sheet[0] = new BringSheet(of, found, hands::hide, (into, twice) ->
                    ask(t("sending"), () -> SqlPaper.bring(talk, base, of, found, into, twice,
                    List.of(), rows -> Platform.runLater(() -> sheet[0].gone(rows)), () -> closed), rows -> {
                hands.hide();
                say(t("{0} from {1}", BringSheet.many(rows), file.getName()), null);
                rows(true);
            }, why -> sheet[0].failed(why)));
            hands.show(sheet[0]);
        });
    }

    private SqlPaper.Rows looked(File file) {
        try {
            return SqlPaper.look(engine(), file.toPath());
        } catch (IOException unread) {
            throw new IllegalStateException(unread.getMessage(), unread);
        }
    }

    /** A copy of a database, or rows that make a new table. */
    private void bringAny() {
        File file = chosen(null, t("a copy, or rows") + ":*.sql,*.dump,*.gz,*.csv,*.tsv,*.json,*.jsonl");
        if (file != null) {
            bringAny(file);
        }
    }

    void bringAny(File file) {
        String name = file.getName().toLowerCase(Locale.ROOT);
        if (name.matches(".*\\.(csv|tsv|json|jsonl)(\\.gz)?")) {
            ask(t("reading"), () -> looked(file), found -> {
                String plain = SqlPaper.plain(file.getName().replaceAll("\\..*$", ""));
                String free = plain;
                for (int i = 2; room.scheme().table(free) != null; i++) {
                    free = plain + "_" + i;
                }
                draft(free, SqlPaper.wishes(found), found);
            });
            return;
        }
        pour(file);
    }

    void pour(File file) {
        ask(t("reading"), () -> {
            try {
                return SqlPour.look(engine(), file.toPath());
            } catch (IOException unread) {
                throw new IllegalStateException(unread.getMessage(), unread);
            }
        }, copy -> {
            PourSheet[] sheet = new PourSheet[1];
            sheet[0] = new PourSheet(copy, room.base(), SqlPour.there(copy, room.scheme()),
                    room.bases().stream().map(Db.Database::name).collect(Collectors.toSet()),
                    hands::hide, (base, fresh) -> pour(copy, base, fresh, sheet[0]));
            hands.show(sheet[0]);
        });
    }

    private void pour(SqlPour.Copy copy, String base, boolean fresh, PourSheet sheet) {
        long[] told = {0};
        ask(t("sending"), () -> {
            if (fresh) {
                talk.act(null, "create database " + SqlText.name(engine(), base), false);
            }
            try {
                return talk.pour(base, copy.file(), sent -> {
                    if (System.currentTimeMillis() - told[0] > 200 || sent >= copy.bytes()) {
                        told[0] = System.currentTimeMillis();
                        Platform.runLater(() -> sheet.now(sent));
                    }
                }, () -> closed || sheet.cancelled());
            } catch (RuntimeException refused) {
                if (fresh) {
                    // One that was made for nothing is not left there.
                    talk.about(base, "drop database " + SqlText.name(engine(), base));
                }
                throw refused;
            }
        }, done -> {
            hands.hide();
            say(t("{0} is in {1}", copy.file().getFileName(), base), null);
            if (!base.equals(room.base())) {
                shut();
                room = new SqlRoom(held, base, room.bases(), Scheme.EMPTY, room.overview(), null, List.of());
            }
            view = View.TABLES;
            read();
        }, sheet::failed);
    }

    private void save() {
        String base = room.base();
        if (base.isEmpty()) {
            return;
        }
        hands.show(new SaveSheet(base, room.scheme().bytes(), room.scheme().tables().size(), hands::hide, shape -> {
            File file = chosen(base + "-" + java.time.LocalDate.now() + ".sql.gz", "SQL:*.sql.gz");
            if (file != null) {
                save(base, shape, file);
            }
        }));
    }

    void save(String base, boolean shape, File file) {
        WaySheet sheet = new WaySheet(t("save a copy of {0}", base), file.getAbsolutePath(), hands::hide);
        hands.show(sheet);
        long[] told = {0};
        ask(t("reading"), () -> whole(file.toPath(), out -> {
            talk.save(base, shape, out, got -> {
                if (System.currentTimeMillis() - told[0] > 200) {
                    told[0] = System.currentTimeMillis();
                    Platform.runLater(() -> sheet.now(com.kubo.ui.Figures.bytes(got)));
                }
            }, () -> closed || sheet.cancelled());
            return 0;
        }), done -> sheet.done(com.kubo.ui.Figures.bytes(file.length())), sheet::failed);
    }

    private void editor(String text) {
        view(View.EDITOR);
        pane.put(text);
    }

    @Override
    public void written() {
        editor(SqlShape.written(engine(), table, weight() == null ? List.of() : weight().indexes()));
    }

    // What is wrong

    private void cure(SqlFlaw flaw) {
        switch (flaw.what()) {
            case BLOCKED, CROWDED -> view(View.LIVE);
            case ASLEEP -> endSession(flaw.session());
            case DIRTY -> clean(flaw.table());
            case BARE -> shape(t("index made on {0}", String.join(", ", flaw.columns())),
                    List.of(SqlShape.index(engine(), flaw.table(), flaw.columns(),
                    false)));
            case IDLE -> dropIndex(flaw.index());
            case WHOLE, KEYLESS -> {
                way.clear();
                open(flaw.table(), Look.ALL);
                tableSide.open(TableSide.Part.INDEXES);
            }
            case UNMEASURED -> measure();
        }
    }

    @Override
    public void clip(String words) {
        Grid.clip(words);
        hands.notice(t("copied"), false);
    }

    // For the tests and the pictures

    SqlPane writing() {
        return pane;
    }

    SchemeMap map() {
        return map;
    }

    GridPane pane() {
        return rowsPane;
    }
}
