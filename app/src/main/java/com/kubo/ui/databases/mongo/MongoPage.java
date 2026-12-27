package com.kubo.ui.databases.mongo;

import static com.kubo.databases.mongo.Bson.doc;
import static com.kubo.i18n.Words.t;

import com.kubo.databases.Calls.Caller;
import com.kubo.databases.Flaw;
import com.kubo.databases.Held;
import com.kubo.databases.mongo.Bson;
import com.kubo.databases.mongo.Bson.Id;
import com.kubo.databases.mongo.Box;
import com.kubo.databases.mongo.Box.Index;
import com.kubo.databases.mongo.BoxFlaw;
import com.kubo.databases.mongo.MongoAsk;
import com.kubo.databases.mongo.MongoFacts;
import com.kubo.databases.mongo.MongoPaper;
import com.kubo.databases.mongo.MongoRule;
import com.kubo.databases.mongo.MongoShell;
import com.kubo.databases.mongo.MongoShell.Call;
import com.kubo.databases.mongo.MongoShell.Told;
import com.kubo.databases.mongo.MongoTalk;
import com.kubo.databases.mongo.MongoTalk.Effort;
import com.kubo.databases.mongo.MongoTalk.Look;
import com.kubo.databases.mongo.MongoTalk.Moved;
import com.kubo.databases.mongo.MongoTalk.Page;
import com.kubo.databases.mongo.MongoTalk.Put;
import com.kubo.databases.mongo.MongoTalk.Refused;
import com.kubo.databases.mongo.MongoTalk.Step;
import com.kubo.databases.mongo.MongoTalk.Work;
import com.kubo.databases.mongo.MongoText;
import com.kubo.databases.mongo.Shape;
import com.kubo.databases.sql.SqlPeople.Right;
import com.kubo.databases.sql.SqlTalk.Person;
import com.kubo.i18n.Words;
import com.kubo.ui.Figures;
import com.kubo.ui.Missed;
import com.kubo.ui.ScreenFrame;
import com.kubo.ui.databases.OnePage;
import com.kubo.ui.databases.PageHands;
import com.kubo.ui.databases.redis.SureSheet;
import com.kubo.ui.databases.sql.Grid;
import com.kubo.ui.databases.sql.PeopleMap;
import com.kubo.ui.databases.sql.PersonSheet;
import com.kubo.ui.databases.sql.PersonSide;
import com.kubo.ui.databases.sql.WaySheet;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.LongConsumer;
import java.util.stream.Collectors;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.TextField;
import javafx.stage.FileChooser;

/**
 * A MongoDB: its databases, their collections and what leads from one to another, the documents that are read and changed where they
 * stand, commands, what it does now, and who gets in.
 */
public final class MongoPage extends OnePage implements MongoDesk {

    private enum View { BOXES, SHELL, LIVE, PEOPLE }

    /** Where one was before a link was followed. */
    private record Way(String box, String text, Map<String, Object> sort) {
    }

    private static final javafx.util.Duration BEAT = javafx.util.Duration.seconds(5);
    private static final int TRIP = 50;
    private static final int SHOWN = 200;
    /** Beyond that many it is not counted to the last one. */
    private static final int LOOKED = 100;

    private final MongoTalk talk;
    private final BoxMap map = new BoxMap();
    private final MongoNow now = new MongoNow();
    private final PapersPane papers = new PapersPane();
    private final BoxSide boxSide = new BoxSide(this);
    private final PaperSide paperSide = new PaperSide(this);
    private final ShellPane shell = new ShellPane(this::room);
    private final ShellSide shellSide = new ShellSide();
    private final MongoLive live = new MongoLive();
    private final PeopleMap people = new PeopleMap();
    private final PersonSide personSide = new PersonSide();
    private final TextField find = new TextField();
    private final Timeline beat = new Timeline(new KeyFrame(BEAT, event -> beat()));

    private MongoRoom room;
    private View view = View.BOXES;
    private boolean asked;
    private boolean beating;
    private volatile int turn;
    /** The same for its collections. */
    private int round;
    private Map<String, Double> pace = Map.of();
    private List<Work> works = List.of();

    private String box = "";
    private String text = "";
    private Map<String, Object> sort = Map.of();
    private Look look = Look.ALL;
    private final List<Map<String, Object>> documents = new ArrayList<>();
    private long next;
    private boolean bringing;
    private Long many;
    private int picked = -1;
    private final Deque<Way> way = new ArrayDeque<>();
    private List<Map<String, Object>> brought = List.of();

    private List<MongoTalk.Person> persons;
    private Person person;

    public MongoPage(Held held, MongoTalk talk, PageHands hands) {
        super(held, hands, "kubo-mongo", "tile-green");
        this.talk = talk;
        room = MongoRoom.of(held);
        find.getStyleClass().addAll("kfield", "yard-find");
        find.setPromptText(t("find a collection"));
        find.setPrefWidth(210);
        find.setOnAction(event -> find(find.getText().strip()));
        beat.setCycleCount(Timeline.INDEFINITE);
        wire();
        wireOthers();
        draw();
    }

    private void wire() {
        map.setHands(new BoxMap.Hands() {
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
                MongoPage.this.base(name);
            }

            @Override
            public void create() {
                createBase();
            }

            @Override
            public void box(Box its) {
                way.clear();
                open(its.name(), "", null);
            }

            @Override
            public void draft() {
                createBox();
            }
        });
        now.setHands(new MongoNow.Hands() {
            @Override
            public void cure(Flaw flaw) {
                hands.cure(flaw);
            }

            @Override
            public void cure(BoxFlaw flaw) {
                MongoPage.this.cure(flaw);
            }

            @Override
            public void save() {
                MongoPage.this.save();
            }

            @Override
            public void bring() {
                bringAny();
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
        papers.setHands(new PapersPane.Hands() {
            @Override
            public void look(String typed) {
                text = typed;
                documents(true);
            }

            @Override
            public void sort(String path, boolean down) {
                MongoPage.this.sort(path, down);
            }

            @Override
            public void pick(int which) {
                MongoPage.this.pick(which);
            }

            @Override
            public void follow(Shape.Link link, Object value) {
                MongoPage.this.follow(link.to(), "_id", value);
            }

            @Override
            public void more() {
                MongoPage.this.more();
            }

            @Override
            public void add() {
                fresh(MongoRule.blank(shape()));
            }

            @Override
            public void index(List<String> fields) {
                MongoPage.this.index(PapersPane.keys(fields), Map.of());
            }
        }, this::clip);
    }

    private void wireOthers() {
        shell.setHands(new ShellPane.Hands() {
            @Override
            public void run(List<Call> calls) {
                MongoPage.this.run(calls);
            }

            @Override
            public void steps(Call call) {
                MongoPage.this.steps(call);
            }

            @Override
            public void stop() {
                Thread its = new Thread(talk::stop, "kubo-mongo-stop");
                its.setDaemon(true);
                its.start();
            }

            @Override
            public void write(MongoPaper.Kind kind) {
                File file = chosen(room.base() + "." + kind.end(), kind.name() + ":*." + kind.end());
                if (file != null) {
                    List<Map<String, Object>> its = brought;
                    ask(t("reading"), () -> whole(file.toPath(), out -> MongoPaper.write(its, kind, out)), done -> say(t("{0} in {1}",
                            MongoWords.documents(done), file.getName()), null));
                }
            }
        });
        shellSide.setHands(new ShellSide.Hands() {
            @Override
            public void ask(String command) {
                shell.put(command);
                MongoPage.this.run(MongoShell.read(command));
            }

            @Override
            public void put(String command) {
                shell.put(command);
            }

            @Override
            public void name(String name) {
                shell.name(name);
            }
        });
        live.setHands(new MongoLive.Hands() {
            @Override
            public void end(Work its) {
                hands.show(new SureSheet(t("end what {0} asks", its.from().isEmpty() ? its.who() : its.from()), its.of(), its.what(), t("gone"),
                        t("end it"), "",
                        hands::hide, sheet -> MongoPage.this.ask(t("sending"), () -> {
                            talk.end(its.id());
                            return true;
                        }, done -> {
                            hands.hide();
                            beat();
                        }, sheet::failed)));
            }

            @Override
            public void put(String command) {
                view(View.SHELL);
                shell.put(command);
            }

            @Override
            public void watch(boolean on) {
                String base = room.base();
                MongoPage.this.ask(t("sending"), () -> {
                    talk.watch(base, on ? 100 : 0);
                    return true;
                }, done -> slow());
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
                MongoPage.this.base(name);
            }

            @Override
            public void add() {
                letIn();
            }
        });
        personSide.setHands(new PersonSide.Hands() {
            @Override
            public void give(Person its, String base, Right right) {
                MongoTalk.Person who = known(its);
                List<MongoTalk.Right> rights = new ArrayList<>(who.rights().stream().filter(one -> !one.base().equals(base) || !one.role().matches(
                        "read|readWrite|dbOwner")).toList());
                if (right != Right.NOTHING) {
                    rights.add(new MongoTalk.Right(role(right), base));
                }
                rights(t("{0} in {1}: {2}", its.name(), base, PeopleMap.said(right)), () -> talk.change(who.base(), who.name(), null, rights));
            }

            @Override
            public void password(Person its, String password) {
                MongoTalk.Person who = known(its);
                rights(t("the password of {0} was changed", its.name()), () -> talk.change(who.base(), who.name(), password.toCharArray(), null));
            }

            @Override
            public void delete(Person its) {
                MongoTalk.Person who = known(its);
                hands.show(new SureSheet(t("delete {0}", its.name()), its.name(), String.join(", ", its.rights().keySet()), t("gone"), t("delete it"),
                        its.name(), hands::hide, sheet -> MongoPage.this.ask(t("sending"), () -> {
                            talk.putOut(who.base(), who.name());
                            return true;
                        }, done -> {
                            hands.hide();
                            person = null;
                            say(t("{0} deleted", its.name()), null);
                            folk();
                        }, sheet::failed)));
            }

            @Override
            public void clip(String words) {
                MongoPage.this.clip(words);
            }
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
    public void callers(Held read) {
        held = held.store(read.store()).callers(read.callers()).disk(read.disk());
        room = room.held(held);
        if (view == View.BOXES && box.isEmpty()) {
            draw();
        }
    }

    @Override
    protected boolean locked(RuntimeException failure) {
        return failure instanceof MongoTalk.Locked;
    }

    // Reading

    private void read() {
        int its = ++turn;
        ask(t("reading"), talk::facts, facts -> {
            if (turn != its) {
                return;
            }
            List<MongoFacts.Base> bases = facts.bases();
            String base = !room.base().isEmpty() && bases.stream().anyMatch(one -> one.name().equals(room.base())) ? room.base() : bases.stream()
                    .max(Comparator.comparing((MongoFacts.Base one) -> !one.system()).thenComparing(MongoFacts.Base::bytes))
                    .map(MongoFacts.Base::name)
                    .orElse("");
            boolean same = base.equals(room.base());
            room = new MongoRoom(held, base, facts, same ? room.boxes() : null, same ? room.shapes() : Map.of(), same ? room.links() : List.of(),
                    List.of());
            weighed();
            hands.notice(talk.away().isEmpty() ? "" : t("{0} takes what is written, and cannot be reached: this one is only read", talk.away()),
                    !talk.away().isEmpty());
            draw();
            boxes();
        }, why -> {
            hands.notice(why, true);
            Missed.in(largeTile, this::read);
        });
    }

    /** What the documents of a database look like, and what leads from one collection to another. */
    private record Seen(Map<String, Shape> shapes, List<Shape.Link> links) {
    }

    private void boxes() {
        String base = room.base();
        if (base.isEmpty()) {
            return;
        }
        // Documents asked for in the meantime do not make these out of date, another database does.
        int its = ++round;
        ask(t("reading the collections"), () -> talk.boxes(base), boxes -> {
            if (round != its || !base.equals(room.base())) {
                return;
            }
            room = new MongoRoom(held, base, room.facts(), boxes, room.shapes(), room.links(), room.flaws());
            weighed();
            if (!box.isEmpty() && room.box(box) == null) {
                shut();
            } else if (!box.isEmpty() && next != 0 && look != null && look.filter().isEmpty() && box().count() >= 0) {
                many = box().count();
                shown(false);
            }
            shell.known();
            draw();
            lightly(t("looking at the documents"), () -> seen(base, boxes), seen -> {
                if (round == its && base.equals(room.base())) {
                    room = new MongoRoom(held, base, room.facts(), room.boxes(), seen.shapes(), seen.links(), room.flaws());
                    weighed();
                    shell.known();
                    if (!box.isEmpty()) {
                        shown(false);
                        boxSide.refresh();
                    }
                    draw();
                }
            }, why -> hands.notice(why, true));
        }, why -> hands.notice(why, true));
    }

    private Seen seen(String base, List<Box> boxes) {
        List<Box> own = boxes.stream().filter(one -> !one.name().startsWith("system.") && one.refused().isEmpty()).toList();
        List<List<Map<String, Object>>> samples = talk.samples(base, own, own.size() > 60 ? 30 : LOOKED);
        Map<String, Shape> shapes = new LinkedHashMap<>();
        for (int i = 0; i < own.size(); i++) {
            shapes.put(own.get(i).name(), Shape.of(samples.get(i)));
        }
        List<Shape.Question> questions = Shape.questions(shapes);
        List<Integer> found = talk.known(base, questions.stream().map(one -> Map.entry(one.to(), one.names())).toList());
        return new Seen(shapes, Shape.links(questions, found));
    }

    private void weighed() {
        room = new MongoRoom(held, room.base(), room.facts(), room.boxes(), room.shapes(), room.links(), BoxFlaw.of(room.facts(), room.all(),
                room.shapes(), Instant.now()));
    }

    /** How much it is asked and by whom, now and then, while somebody looks at it. */
    private void beat() {
        if (beating || closed || room.facts() == null || !hands.watched() || view == View.SHELL || view == View.PEOPLE || view == View.BOXES
                && !box.isEmpty()) {
            return;
        }
        beating = true;
        MongoFacts before = room.facts();
        quietly(() -> {
            MongoFacts facts = talk.facts();
            List<Work> its;
            try {
                its = talk.works();
            } catch (Refused closed0) {
                its = List.of();
            }
            return Map.entry(facts, its);
        }, both -> {
            beating = false;
            MongoFacts facts = both.getKey();
            double seconds = Math.max(0.5, Duration.between(before.at(), facts.at()).toMillis() / 1000.0);
            Map<String, Double> rates = new LinkedHashMap<>();
            if (facts.counts() != null && before.counts() != null) {
                // What Kubo asks to know this is taken off.
                MongoNow.ASKED.forEach(one -> rates.put(one, Math.max(0, facts.count(one) - before.count(one) - (one.equals("command") ? 7
                        : 0)) / seconds));
            }
            pace = rates;
            works = both.getValue().stream().filter(one -> !one.own()).toList();
            room = new MongoRoom(held, room.base(), facts, room.boxes(), room.shapes(), room.links(), room.flaws());
            weighed();
            if (view == View.LIVE || view == View.BOXES && box.isEmpty()) {
                draw();
            }
        }, () -> beating = false);
    }

    private void slow() {
        String base = room.base();
        quietly(() -> java.util.Optional.ofNullable(talk.slow(base)), noted -> live.slow(noted.orElse(null), false), () -> live.slow(null, true));
    }

    // What is shown

    private void draw() {
        String its = held.store().full();
        if (!room.base().isEmpty() && view == View.BOXES) {
            its += "  \u203a  " + room.base();
            if (!box.isEmpty()) {
                List<Way> steps = new ArrayList<>(way);
                java.util.Collections.reverse(steps);
                for (Way step : steps.subList(Math.max(0, steps.size() - 2), steps.size())) {
                    its += "  \u203a  " + step.box();
                }
                its += "  \u203a  " + box;
            }
        }
        largeTile.setTitle(its);
        tabs(List.of(new Tab(t("collections"), view == View.BOXES, () -> view(View.BOXES)),
                new Tab(t("editor"), view == View.SHELL, () -> view(View.SHELL)),
                new Tab(Words.context("redis", "live"), view == View.LIVE, () -> view(View.LIVE)),
                new Tab(t("people"), view == View.PEOPLE, () -> view(View.PEOPLE))));
        List<Flaw> doors = hands.flaws(held);
        switch (view) {
            case SHELL -> {
                shellSide.show(room);
                stand(shell, shellSide, t("to ask"));
            }
            case LIVE -> {
                live.show(room, pace, works);
                now.show(room, doors, pace, works, true);
                stand(live, now, t("right now"));
            }
            case PEOPLE -> {
                people.show(room.people(), persons == null ? null : persons.stream().map(this::person).toList(), person);
                if (person != null) {
                    personSide.show(room.people(), person);
                    stand(people, personSide, person.name());
                } else {
                    now.show(room, doors, pace, works, false);
                    stand(people, now, t("right now"));
                }
            }
            case BOXES -> {
                if (!box.isEmpty()) {
                    boolean one = paperSide.isFresh() || picked >= 0;
                    stand(papers, one ? paperSide : boxSide, paperSide.isFresh() ? t("a new document") : one ? t("this document")
                            : t("this collection"));
                } else {
                    map.show(room, doors);
                    now.show(room, doors, pace, works, false);
                    stand(map, now, t("right now"));
                }
            }
        }
    }

    private void view(View wanted) {
        view = wanted;
        draw();
        if (wanted == View.PEOPLE && persons == null) {
            folk();
        } else if (wanted == View.LIVE) {
            beat();
            slow();
        }
    }

    @Override
    protected void back() {
        if (view == View.PEOPLE && person != null) {
            person = null;
            draw();
        } else if (view != View.BOXES) {
            view(View.BOXES);
        } else if (!box.isEmpty() && (paperSide.isFresh() || picked >= 0)) {
            unpick();
        } else if (!box.isEmpty() && !way.isEmpty()) {
            Way before = way.pop();
            open(before.box(), before.text(), before.sort());
        } else if (!box.isEmpty()) {
            shut();
            draw();
        } else {
            hands.leave();
        }
    }

    private void unpick() {
        picked = -1;
        paperSide.leave();
        papers.picked(-1);
        boxSide.show(false);
        draw();
    }

    private void shut() {
        leaveRest();
        box = "";
        text = "";
        sort = Map.of();
        way.clear();
        documents.clear();
        picked = -1;
        paperSide.leave();
        say("", null);
    }

    /** What was not read to the end is let go of on the server. */
    private void leaveRest() {
        if (next != 0) {
            long its = next;
            String base = room.base();
            String of = box;
            next = 0;
            quietly(() -> {
                talk.leave(base, of, its);
                return true;
            }, done -> { }, () -> { });
        }
    }

    // Its databases

    private void base(String name) {
        if (name.equals(room.base())) {
            return;
        }
        shut();
        int its = ++turn;
        room = new MongoRoom(held, name, room.facts(), null, Map.of(), List.of(), List.of());
        weighed();
        draw();
        boxes();
    }

    private void find(String typed) {
        String its = typed.toLowerCase(Locale.ROOT);
        List<Box> found = room.all().stream().filter(one -> one.name().toLowerCase(Locale.ROOT).contains(its))
                .sorted(Comparator.comparing((Box one) ->
                !one.name().equalsIgnoreCase(its)).thenComparing(one -> one.name().length())).toList();
        if (its.isEmpty() || found.isEmpty()) {
            if (!its.isEmpty()) {
                hands.notice(t("no collection is called that"), true);
            }
            return;
        }
        find.clear();
        view = View.BOXES;
        way.clear();
        open(found.get(0).name(), "", null);
    }

    private Set<String> bases() {
        return room.bases().stream().map(MongoFacts.Base::name).collect(Collectors.toSet());
    }

    /** Another database is open from now on: everything about it is read. */
    private void moved(String base) {
        shut();
        room = new MongoRoom(held, base, room.facts(), null, Map.of(), List.of(), List.of());
        view = View.BOXES;
        read();
    }

    private void createBase() {
        BaseSheet[] sheet = new BaseSheet[1];
        sheet[0] = new BaseSheet(held, bases(), hands::hide, (base, first, user, password) -> ask(t("sending"), () -> {
            talk.create(base, first, Map.of());
            if (!user.isEmpty()) {
                talk.letIn(base, user, password.toCharArray(), List.of(new MongoTalk.Right("readWrite", base)));
            }
            return true;
        }, made -> {
            hands.hide();
            moved(base);
            say(t("{0} made", base), null);
        }, why -> sheet[0].failed(why)));
        hands.show(sheet[0]);
    }

    private void dropBase() {
        String base = room.base();
        hands.show(new SureSheet(t("delete {0}", base), base, Figures.bytes(room.bytes()), t("gone"), t("delete it"), base, hands::hide, sheet ->
                ask(t("sending"), () -> {
                    talk.dropBase(base);
                    return true;
                }, done -> {
                    hands.hide();
                    moved("");
                    say(t("{0} deleted", base), null);
                }, sheet::failed)));
    }

    private void createBox() {
        String base = room.base();
        BoxSheet[] sheet = new BoxSheet[1];
        sheet[0] = new BoxSheet(base, ComeSheet.names(room.all()), hands::hide, (name, options) -> ask(t("sending"), () -> {
            talk.create(base, name, options);
            return true;
        }, made -> {
            hands.hide();
            say(t("{0} made", name), null);
            boxes();
        }, why -> sheet[0].failed(why)));
        hands.show(sheet[0]);
    }

    // Its documents

    /** @param wanted the order, null for the usual one: the latest first where that can be known */
    private void open(String name, String typed, Map<String, Object> wanted) {
        leaveRest();
        boolean other = !name.equals(box);
        box = name;
        view = View.BOXES;
        text = typed;
        Shape.Field id = shape().at("_id");
        sort = wanted != null ? wanted : box().kind() != Box.Kind.VIEW && (id == null || id.kind().equals("objectId")) ? doc("_id", -1) : Map.of();
        picked = -1;
        paperSide.leave();
        if (other) {
            documents.clear();
            many = null;
            say("", null);
        }
        boxSide.show(true);
        shown(true);
        draw();
        documents(true);
    }

    private void documents(boolean fresh) {
        Map<String, Object> filter;
        try {
            filter = MongoAsk.read(text, shape());
        } catch (MongoText.Wrong wrong) {
            papers.wrong(wrong.getMessage());
            return;
        }
        leaveRest();
        int its = ++turn;
        String of = box;
        String base = room.base();
        Look wanted = new Look(filter, sort, Map.of());
        look = wanted;
        bringing = true;
        if (fresh) {
            picked = -1;
            paperSide.leave();
        }
        String said = filter.isEmpty() ? "" : MongoWords.asked(filter, sort.equals(doc("_id", -1)) ? Map.of() : sort);
        // What was typed since may be refused already: an older answer does not take that away.
        String typed = text;
        ask(t("reading"), () -> talk.find(base, of, wanted, TRIP), page -> {
            if (turn != its || !of.equals(box)) {
                return;
            }
            bringing = false;
            documents.clear();
            documents.addAll(page.documents());
            next = page.next();
            many = next == 0 ? (Long) (long) documents.size() : filter.isEmpty() && box().count() >= 0 ? (Long) box().count() : null;
            shown(fresh);
            if (typed.equals(text)) {
                papers.right();
                papers.told(said, null, List.of());
            }
            draw();
            if (many == null) {
                lightly(t("counting them"), () -> talk.count(base, of, filter), count -> {
                    if (turn == its) {
                        many = count;
                        shown(false);
                    }
                }, why -> { });
            }
            if (!filter.isEmpty() || !sort.isEmpty() && !sort.containsKey("_id")) {
                lightly(t("measuring"), () -> java.util.Optional.ofNullable(talk.effort(base, of, wanted, TRIP)), effort -> {
                    if (turn == its) {
                        Effort cost = effort.orElse(null);
                        if (!typed.equals(text)) {
                            return;
                        }
                        papers.told(cost != null && cost.heavy() && said.isEmpty() ? MongoWords.asked(filter, sort) : said, cost,
                                PapersPane.wanted(filter,
                                sort));
                    }
                }, why -> { });
            }
        }, why -> {
            bringing = false;
            if (turn == its) {
                papers.wrong(why);
            }
        });
    }

    private void shown(boolean fresh) {
        String by = sort.isEmpty() ? "" : sort.keySet().iterator().next();
        papers.show(shape(), List.copyOf(documents), room.from(box), text, by, !by.isEmpty() && Bson.figure(sort.get(by)) < 0, next != 0, many,
                box().writable(), fresh);
        if (!fresh && picked >= 0) {
            papers.picked(picked);
        }
    }

    private void more() {
        if (bringing || next == 0) {
            return;
        }
        bringing = true;
        int its = turn;
        String of = box;
        String base = room.base();
        long from = next;
        Look wanted = look;
        int there = documents.size();
        lightly(t("reading"), () -> {
            try {
                return talk.next(base, of, from, TRIP * 2);
            } catch (Refused gone) {
                if (gone.code() != 43) {
                    throw gone;
                }
                // The server forgot where it was: it is asked again up to there.
                Page again = talk.find(base, of, wanted, there + TRIP * 2);
                return new Page(again.documents().subList(Math.min(there, again.documents().size()), again.documents().size()), again.next());
            }
        }, page -> {
            bringing = false;
            if (turn != its || !of.equals(box)) {
                return;
            }
            documents.addAll(page.documents());
            next = page.next();
            shown(false);
        }, why -> {
            bringing = false;
            next = 0;
            hands.notice(why, true);
        });
    }

    private void pick(int which) {
        if (which < 0) {
            unpick();
            return;
        }
        picked = which;
        papers.picked(which);
        paperSide.show(documents.get(which), false);
        draw();
    }

    private void fresh(Map<String, Object> from) {
        picked = -1;
        papers.picked(-1);
        paperSide.show(from, true);
        draw();
    }

    private void follow(String to, String path, Object value) {
        way.push(new Way(box, text, sort));
        open(to, MongoAsk.with("", room.shape(to), path, value), null);
    }

    // For the panels beside

    @Override
    public MongoRoom room() {
        return room;
    }

    @Override
    public Box box() {
        Box its = room.box(box);
        return its != null ? its : new Box(room.base(), box, Box.Kind.BOX, -1, -1, -1, -1, List.of(), Map.of(), "");
    }

    @Override
    public Shape shape() {
        return room.shape(box);
    }

    @Override
    public void ask(String path, Object value) {
        text = MongoAsk.with(text, shape(), path, value);
        documents(true);
    }

    @Override
    public void sort(String path, boolean down) {
        sort = path.isEmpty() ? Map.of() : doc(path, down ? -1 : 1);
        documents(true);
    }

    @Override
    public void open(String other, String path, Object value) {
        follow(other, path, value);
    }

    @Override
    public void save(Map<String, Object> was, Map<String, Object> its) {
        String of = box;
        String base = room.base();
        int at = picked;
        askBeside(t("sending"), () -> {
            try {
                talk.replace(base, of, was, its);
                return its;
            } catch (Moved moved) {
                return moved;
            }
        }, answer -> {
            if (answer instanceof Moved moved) {
                if (moved.now() == null) {
                    hands.notice(moved.getMessage(), true);
                    documents(true);
                } else {
                    // What somebody else wrote is not written over: it is shown, to be changed from there.
                    put(at, was, moved.now());
                    paperSide.show(moved.now(), false);
                    paperSide.say(moved.getMessage());
                }
                return;
            }
            put(at, was, its);
            paperSide.show(its, false);
            say(t("1 document changed"), () -> MongoPage.this.<Boolean>ask(t("sending"), () -> {
                talk.replace(base, of, its, was);
                return true;
            }, done -> documents(false)));
        });
    }

    /** The same document, as it is now, in its place among those that were read. */
    private void put(int at, Map<String, Object> was, Map<String, Object> its) {
        if (at >= 0 && at < documents.size() && documents.get(at).equals(was)) {
            documents.set(at, its);
            shown(false);
        }
    }

    @Override
    public void add(Map<String, Object> document) {
        String of = box;
        String base = room.base();
        Map<String, Object> its = new LinkedHashMap<>();
        its.put("_id", document.containsKey("_id") ? document.get("_id") : MongoText.fresh());
        its.putAll(document);
        askBeside(t("sending"), () -> {
            try {
                talk.insert(base, of, its);
                return "";
            } catch (Refused no) {
                return why(no);
            }
        }, why -> {
            if (!why.isEmpty()) {
                paperSide.say(why);
                return;
            }
            say(t("1 document added"), () -> MongoPage.this.<List<Map<String,
                    Object>>>ask(t("sending"), () -> talk.remove(base, of, List.of(its.get("_id"))), gone ->
                    documents(true)));
            paperSide.leave();
            documents(true);
        });
    }

    @Override
    public void copy(Map<String, Object> from) {
        Map<String, Object> its = new LinkedHashMap<>(from);
        if (from.get("_id") instanceof Id) {
            its.put("_id", MongoText.fresh());
        } else {
            its.remove("_id");
        }
        fresh(its);
    }

    @Override
    public void remove(Map<String, Object> document) {
        String of = box;
        String base = room.base();
        List<Shape.Link> into = room.into(of);
        Runnable go = () -> this.<List<Map<String, Object>>>ask(t("sending"), () -> talk.remove(base, of, List.of(document.get("_id"))), were -> {
            hands.hide();
            say(t("1 document deleted"), were.isEmpty() ? null : () -> this.<Boolean>ask(t("sending"), () -> {
                were.forEach(one -> talk.insert(base, of, one));
                return true;
            }, done -> documents(true)));
            documents(true);
        });
        if (into.isEmpty()) {
            go.run();
            return;
        }
        // Nothing holds in a MongoDB what leads to a document: those that do are counted before.
        ask(t("reading"), () -> {
            List<String> all = new ArrayList<>();
            for (Shape.Link one : into) {
                long its = talk.count(base, one.box(), doc(one.path(), document.get("_id")));
                if (its != 0) {
                    all.add(one.box() + " " + (its < 0 ? "?" : com.kubo.ui.databases.DataWords.many(its)));
                }
            }
            return all;
        }, tied -> {
            if (tied.isEmpty()) {
                go.run();
            } else {
                hands.show(new SureSheet(t("delete the document"), MongoWords.said(document.get("_id")), t("1 document"),
                        t("gone, these still lead to it: {0}",
                        String.join(", ", tied)), t("delete it"), "", hands::hide, sheet -> go.run()));
            }
        });
    }

    // What helps to find them, and what they have to be

    /** Something about the collection, then it is read again. */
    private void shape(String words, Runnable act, Runnable undo) {
        ask(t("sending"), () -> {
            act.run();
            return true;
        }, done -> {
            hands.hide();
            say(words, undo);
            again();
        });
    }

    private void again() {
        boxes();
        if (!box.isEmpty() && !text.isEmpty()) {
            // An index was made or taken away: what the question costs is another thing now.
            Platform.runLater(() -> documents(false));
        }
    }

    @Override
    public void index(Map<String, Object> keys, Map<String, Object> more) {
        String base = room.base();
        String of = box;
        shape(t("index made on {0}", String.join(", ", keys.keySet())), () -> talk.index(base, of, keys, more), null);
    }

    @Override
    public void dropIndex(Index index) {
        dropIndex(box, index);
    }

    private void dropIndex(String of, Index index) {
        String base = room.base();
        Map<String, Object> more = new LinkedHashMap<>();
        more.put("name", index.name());
        if (index.unique()) {
            more.put("unique", true);
        }
        if (index.sparse()) {
            more.put("sparse", true);
        }
        if (index.expires() >= 0) {
            more.put("expireAfterSeconds", index.expires());
        }
        if (!index.only().isEmpty()) {
            more.put("partialFilterExpression", index.only());
        }
        boolean words = index.keys().containsKey("_fts");
        shape(t("{0} deleted", index.name()), () -> talk.dropIndex(base, of, index.name()), words ? null : () ->
                shape(t("{0} made", index.name()), () ->
                talk.index(base, of, index.keys(), more), null));
    }

    @Override
    public void hide(Index index, boolean hidden) {
        hide(box, index.name(), hidden);
    }

    private void hide(String of, String name, boolean hidden) {
        String base = room.base();
        shape(hidden ? t("{0} is put aside, and kept up to date", name) : t("{0} helps again", name), () -> talk.hide(base, of, name, hidden), () ->
                hide(of, name, !hidden));
    }

    @Override
    public void rule(Map<String, Object> rule, boolean strict) {
        String base = room.base();
        String of = box;
        Map<String, Object> was = box().rule();
        boolean before = !Bson.text(box().options().get("validationAction")).equals("warn");
        shape(rule.isEmpty() ? t("anything goes in {0}", of) : t("{0} has its rule", of), () -> talk.rule(base, of, rule, strict), () ->
                shape(t("the rule before"),
                () -> talk.rule(base, of, was, before), null));
    }

    @Override
    public void rename(String name) {
        String base = room.base();
        String of = box;
        ask(t("sending"), () -> {
            talk.rename(base, of, name);
            return true;
        }, done -> {
            shut();
            say(t("{0} is called {1} now", of, name), null);
            boxes();
        });
    }

    @Override
    public void empty() {
        String base = room.base();
        Box its = box();
        hands.show(new SureSheet(t("empty {0}", its.name()), its.name(), MongoWords.documents(its.count()), t("0 documents"), t("delete everything"),
                its.name(), hands::hide, sheet -> ask(t("sending"), () -> {
                    talk.run(base, doc("delete", its.name(), "deletes", List.of(doc("q", doc(), "limit", 0))),
                            "db.getCollection(" + MongoText.quoted(its.name())
                            + ").deleteMany({})");
                    return true;
                }, done -> {
                    hands.hide();
                    say(t("{0} emptied", its.name()), null);
                    boxes();
                    Platform.runLater(() -> documents(true));
                }, sheet::failed)));
    }

    @Override
    public void drop() {
        String base = room.base();
        Box its = box();
        hands.show(new SureSheet(t("delete {0}", its.name()), its.name(), MongoWords.many(its), t("gone"), t("delete it"), its.name(), hands::hide,
                sheet ->
                ask(t("sending"), () -> {
                    talk.drop(base, its.name());
                    return true;
                }, done -> {
                    hands.hide();
                    shut();
                    say(t("{0} deleted", its.name()), null);
                    boxes();
                }, sheet::failed)));
    }

    // By hand

    private record Done(Call call, Told told, String wrong, long millis) {
    }

    private void run(List<Call> calls) {
        List<Call> gone = calls.stream().filter(one -> one.act() == MongoShell.Act.REMOVE).toList();
        if (gone.isEmpty()) {
            send(calls);
            return;
        }
        String its = gone.get(0).text().replaceAll("\\s+", " ");
        hands.show(new SureSheet(t("nothing takes this back"), its.length() > 60 ? its.substring(0, 60) + "\u2026" : its, "", t("gone"),
                t("run it"), "",
                hands::hide, sheet -> {
            hands.hide();
            send(calls);
        }));
    }

    private void send(List<Call> calls) {
        String base = room.base();
        shell.busy(true);
        say("", null);
        lightly(t("asking"), () -> {
            List<Done> all = new ArrayList<>();
            String open = base;
            for (Call one : calls) {
                Instant at = Instant.now();
                try {
                    Told its = MongoShell.run(talk, open, one, SHOWN);
                    open = its.use().isEmpty() ? open : its.use();
                    all.add(new Done(one, its, "", Duration.between(at, Instant.now()).toMillis()));
                } catch (Refused | MongoText.Wrong no) {
                    all.add(new Done(one, null, why(no), 0));
                    break;
                }
            }
            return all;
        }, all -> {
            shell.busy(false);
            boolean shaped = false;
            String use = "";
            for (Done one : all) {
                shellSide.asked(new ShellSide.Asked(one.call().text(), one.told() == null ? one.wrong() : told(one), one.told() == null));
                shaped |= one.told() != null && one.told().shaped();
                use = one.told() != null && !one.told().use().isEmpty() ? one.told().use() : use;
            }
            Done last = all.get(all.size() - 1);
            if (last.told() == null) {
                shell.refused(last.call(), last.wrong());
            } else {
                Done shown = all.stream().filter(one -> one.told().documents() != null).reduce((first, second) -> second).orElse(last);
                brought = shown.told().documents() == null ? List.of() : shown.told().documents();
                if (shown.told().documents() == null) {
                    shell.words(told(last), false);
                } else {
                    shell.show(brought, all.size() > 1 && shown == last ? t("{0} done", all.size()) + "  \u00b7  " + told(shown) : told(shown));
                    if (shown.told().next() != 0) {
                        long rest = shown.told().next();
                        String of = shown.told().box();
                        String in = shown.call().base().isEmpty() ? base : shown.call().base();
                        quietly(() -> {
                            talk.leave(in, of, rest);
                            return true;
                        }, done -> { }, () -> { });
                    }
                }
            }
            if (!use.isEmpty() && !use.equals(room.base())) {
                box = "";
                room = new MongoRoom(held, use, room.facts(), null, Map.of(), List.of(), List.of());
                quietBoxes();
            } else if (shaped) {
                quietBoxes();
            }
        }, why -> {
            shell.busy(false);
            shell.words(why, true);
        });
    }

    /** What is there is read again while the commands stay free. */
    private void quietBoxes() {
        int its = ++round;
        String base = room.base();
        quietly(() -> {
            MongoFacts facts = talk.facts();
            List<Box> boxes = talk.boxes(base);
            return Map.entry(facts, Map.entry(boxes, seen(base, boxes)));
        }, all -> {
            if (round == its && base.equals(room.base())) {
                Seen seen = all.getValue().getValue();
                room = new MongoRoom(held, base, all.getKey(), all.getValue().getKey(), seen.shapes(), seen.links(), List.of());
                weighed();
                shell.known();
                if (!box.isEmpty() && room.box(box) == null) {
                    shut();
                }
                draw();
            }
        }, () -> { });
    }

    private static String told(Done one) {
        Told its = one.told();
        String said = its.documents() == null ? its.words() : its.next() != 0 ? t("the first {0}", MongoWords.documents(its.documents().size()))
                : MongoWords.documents(its.documents().size());
        return said + "  \u00b7  " + (one.millis() < 10_000 ? one.millis() + " ms" : one.millis() / 1000 + " s");
    }

    private void steps(Call call) {
        String base = call.base().isEmpty() ? room.base() : call.base();
        Box its = room.box(call.box());
        // A large one is followed on its first documents.
        int among = its != null && its.count() > 100_000 ? 10_000 : 0;
        List<Map<String, Object>> stages = call.stages();
        shell.busy(true);
        lightly(t("asking"), () -> talk.steps(base, call.box(), stages, among, 20), all -> {
            shell.busy(false);
            Step last = all.get(all.size() - 1);
            shell.steps(call.box(), stages, all, !last.refused().isEmpty()
                    ? t("it stops at {0}", all.size() < 2 ? call.box() : stages.get(all.size() - 2)
                    .keySet().iterator().next()) : among > 0 ? t("followed on the first {0}", MongoWords.documents(among)) : "");
        }, why -> {
            shell.busy(false);
            shell.words(why, true);
        });
    }

    // Who gets in

    /** Somebody as the page that is the same for all of them knows them. */
    private Person person(MongoTalk.Person its) {
        Map<String, String> rights = new LinkedHashMap<>();
        boolean all = false;
        for (MongoTalk.Right one : its.rights()) {
            all |= List.of("root", "__system").contains(one.role());
            String may = switch (one.role()) {
                case "read" -> "read";
                case "readWrite" -> "write";
                case "dbOwner" -> "create";
                default -> "";
            };
            String any = switch (one.role()) {
                case "readAnyDatabase" -> "read";
                case "readWriteAnyDatabase" -> "write";
                default -> "";
            };
            if (!may.isEmpty()) {
                rights.merge(one.base(), may, MongoPage::more);
            }
            if (!any.isEmpty()) {
                bases().forEach(base -> rights.merge(base, any, MongoPage::more));
            }
        }
        return new Person(its.name(), its.base().equals("admin") ? "" : its.base(), true, all, false, "", rights);
    }

    private static String more(String one, String other) {
        List<String> order = List.of("read", "write", "create");
        return order.indexOf(one) > order.indexOf(other) ? one : other;
    }

    private static String role(Right right) {
        return switch (right) {
            case NOTHING -> "";
            case READ -> "read";
            case WRITE -> "readWrite";
            case ALL -> "dbOwner";
        };
    }

    private MongoTalk.Person known(Person its) {
        return persons.stream().filter(one -> PeopleMap.same(person(one), its)).findFirst().orElseThrow();
    }

    private void folk() {
        ask(t("reading"), talk::people, its -> {
            persons = its;
            person = person == null ? null : its.stream().map(this::person).filter(one -> PeopleMap.same(one, person)).findFirst().orElse(null);
            draw();
        }, why -> {
            persons = List.of();
            hands.notice(why, true);
            draw();
        });
    }

    private void rights(String words, Runnable act) {
        ask(t("sending"), () -> {
            act.run();
            return true;
        }, done -> {
            say(words, null);
            folk();
        });
    }

    private void letIn() {
        String base = room.base();
        boolean nobody = room.facts() != null && room.facts().open();
        PersonSheet[] sheet = new PersonSheet[1];
        sheet[0] = new PersonSheet(com.kubo.databases.Db.Engine.POSTGRES, base,
                persons == null ? Set.of() : persons.stream().map(MongoTalk.Person::name)
                .collect(Collectors.toSet()), hands::hide, (name, from, password, right, all) -> ask(t("sending"), () -> {
                    talk.letIn("admin", name, password.toCharArray(), all ? List.of(new MongoTalk.Right("root", "admin")) : right == Right.NOTHING
                            ? List.of()
                            : List.of(new MongoTalk.Right(role(right), base)));
                    return true;
                }, made -> {
                    hands.hide();
                    say(nobody ? t("{0} may come in, it asks for a password once it runs with authorization", name) : t("{0} may come in", name),
                            null);
                    folk();
                }, why -> sheet[0].failed(why)));
        hands.show(sheet[0]);
    }

    // What is wrong

    @Override
    public void cure(BoxFlaw flaw) {
        switch (flaw.kind()) {
            case NAKED -> {
                view(View.PEOPLE);
                letIn();
            }
            case HEADLESS, GONE, LATE, CROWDED -> view(View.LIVE);
            case IDLE -> index(flaw).ifPresent(one -> {
                if (one.hidden()) {
                    dropIndex(flaw.box().name(), one);
                } else {
                    hide(flaw.box().name(), one.name(), true);
                }
            });
            case TWICE -> index(flaw).ifPresent(one -> dropIndex(flaw.box().name(), one));
            case STAYS -> {
                way.clear();
                open(flaw.box().name(), MongoText.line(doc(flaw.about(), doc("$exists", true, "$not", doc("$type", "date")))), null);
                boxSide.open(BoxSide.Part.INDEXES);
            }
            case MIXED -> {
                Shape.Field its = room.shape(flaw.box().name()).at(flaw.about());
                way.clear();
                String odd = its == null ? "null" : BoxFlaw.odd(its);
                open(flaw.box().name(), MongoText.line(doc(flaw.about(), doc("$type", odd.equals("uuid") ? "binData" : odd))), null);
                boxSide.field(flaw.about());
            }
            case HEAVY -> {
                way.clear();
                open(flaw.box().name(), MongoText.line(doc("$expr", doc("$gt", List.of(doc("$bsonSize", "$$ROOT"), 1 << 20)))), null);
            }
        }
    }

    private static java.util.Optional<Index> index(BoxFlaw flaw) {
        return flaw.box().indexes().stream().filter(one -> one.name().equals(flaw.about())).findFirst();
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

    private interface Filled {
        long fill(OutputStream out) throws IOException;
    }

    /** A file that is not whole is not left behind. */
    private static long whole(Path file, Filled how) {
        Path part = file.resolveSibling(file.getFileName() + ".part");
        try {
            long its;
            try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(part), 1 << 16)) {
                its = how.fill(out);
            }
            Files.move(part, file, StandardCopyOption.REPLACE_EXISTING);
            return its;
        } catch (IOException | RuntimeException broken) {
            try {
                Files.deleteIfExists(part);
            } catch (IOException left) {
                broken.addSuppressed(left);
            }
            throw broken instanceof RuntimeException its ? its : new IllegalStateException(broken.getMessage(), broken);
        }
    }

    /** Says how far it is, a few times a second. */
    private static LongConsumer now(LongConsumer told) {
        long[] last = {0};
        return its -> {
            if (System.currentTimeMillis() - last[0] > 200) {
                last[0] = System.currentTimeMillis();
                Platform.runLater(() -> told.accept(its));
            }
        };
    }

    private static BiConsumer<String, Long> now(BiConsumer<String, Long> told) {
        long[] last = {0};
        return (name, its) -> {
            if (System.currentTimeMillis() - last[0] > 200) {
                last[0] = System.currentTimeMillis();
                Platform.runLater(() -> told.accept(name, its));
            }
        };
    }

    @Override
    public void write(MongoPaper.Kind kind, boolean shown) {
        File file = chosen(box + "." + kind.end(), kind.name() + ":*." + kind.end());
        if (file != null) {
            write(kind, shown, file);
        }
    }

    void write(MongoPaper.Kind kind, boolean shown, File file) {
        Box of = box();
        Look wanted = shown ? look : Look.ALL;
        WaySheet sheet = new WaySheet(t("export {0}", of.name()), file.getAbsolutePath(), hands::hide);
        hands.show(sheet);
        ask(t("reading"), () -> whole(file.toPath(), out -> MongoPaper.write(talk, of, wanted, kind, out,
                now(its -> sheet.now(MongoWords.documents(its))),
                sheet::cancelled)), its -> sheet.done(MongoWords.documents(its) + "  \u00b7  " + Figures.bytes(file.length())), sheet::failed);
    }

    @Override
    public void bring() {
        File file = chosen(null, "JSON, CSV, BSON:*.json,*.jsonl,*.ndjson,*.csv,*.tsv,*.bson,*.gz");
        if (file != null) {
            bring(file, box);
        }
    }

    /** @param to where the documents go, empty when that is to be chosen */
    void bring(File file, String to) {
        String base = room.base();
        ask(t("reading"), () -> read(() -> MongoPaper.look(file.toPath())), found -> {
            ComeSheet[] sheet = new ComeSheet[1];
            sheet[0] = new ComeSheet(found, to, ComeSheet.names(room.all()), hands::hide, (into, twice) -> ask(t("sending"), () -> read(() -> {
                try (MongoPaper.Documents all = MongoPaper.documents(file.toPath())) {
                    return talk.insert(base, into, all, twice, now(its -> sheet[0].now(its)), () -> closed || sheet[0].cancelled());
                } catch (java.io.UncheckedIOException broken) {
                    throw broken.getCause();
                }
            }), put -> {
                if (!put.refused().isEmpty()) {
                    sheet[0].failed((put.put() > 0 ? MongoWords.documents(put.put()) + "  \u00b7  " : "") + put.refused());
                    return;
                }
                hands.hide();
                say(came(put, file), null);
                boxes();
                if (into.equals(box)) {
                    Platform.runLater(() -> documents(true));
                }
            }, why -> sheet[0].failed(why)));
            hands.show(sheet[0]);
        });
    }

    private static String came(Put put, File file) {
        return t("{0} from {1}", MongoWords.documents(put.put()), file.getName()) + (put.left() == 0 ? "" : "  \u00b7  " + t("{0} were there already",
                put.left()));
    }

    private interface Read<T> {
        T get() throws IOException;
    }

    private static <T> T read(Read<T> how) {
        try {
            return how.get();
        } catch (IOException unread) {
            throw new IllegalStateException(unread.getMessage(), unread);
        }
    }

    private void bringAny() {
        File file = chosen(null, t("a copy, or documents") + ":*.zip,*.json,*.jsonl,*.ndjson,*.csv,*.tsv,*.bson,*.gz");
        if (file != null) {
            bringAny(file);
        }
    }

    void bringAny(File file) {
        if (file.getName().toLowerCase(Locale.ROOT).endsWith(".zip")) {
            comeBack(file);
        } else if (room.base().isEmpty()) {
            hands.notice(t("no database is open"), true);
        } else {
            bring(file, "");
        }
    }

    private void comeBack(File file) {
        ask(t("reading"), () -> read(() -> MongoPaper.saved(file.toPath())), all -> {
            BackSheet[] sheet = new BackSheet[1];
            sheet[0] = new BackSheet(file.toPath(), all, room.base(), ComeSheet.names(room.all()), bases(), hands::hide, (base, those, twice) -> {
                Set<String> there = base.equals(room.base()) ? ComeSheet.names(room.all()) : Set.of();
                boolean fresh = !bases().contains(base);
                ask(t("sending"), () -> {
                    try {
                        return read(() -> MongoPaper.restore(talk, base, file.toPath(), those, twice, there,
                                now((box0, its) -> sheet[0].now(box0, its)), () ->
                                closed || sheet[0].cancelled()));
                    } catch (RuntimeException broken) {
                        if (fresh) {
                            // One that was made for nothing is not left there.
                            talk.dropBase(base);
                        }
                        throw broken;
                    }
                }, its -> {
                    hands.hide();
                    moved(base);
                    say(t("{0} from {1}", MongoWords.documents(its), file.getName()), null);
                }, why -> sheet[0].failed(why));
            });
            hands.show(sheet[0]);
        });
    }

    private void save() {
        String base = room.base();
        if (base.isEmpty() || room.boxes() == null) {
            return;
        }
        File file = chosen(base + "-" + java.time.LocalDate.now() + ".zip", "ZIP:*.zip");
        if (file != null) {
            save(base, file);
        }
    }

    void save(String base, File file) {
        List<Box> all = room.all();
        WaySheet sheet = new WaySheet(t("save a copy of {0}", base), file.getAbsolutePath(), hands::hide);
        hands.show(sheet);
        ask(t("reading"), () -> whole(file.toPath(), out -> MongoPaper.save(talk, base, all, out, now((name, its) -> sheet.now(name + "  \u00b7  "
                + MongoWords.documents(its))), sheet::cancelled)), its -> sheet.done(MongoWords.documents(its) + "  \u00b7  "
                + Figures.bytes(file.length())),
                sheet::failed);
    }

    @Override
    public void clip(String words) {
        Grid.clip(words);
        hands.notice(t("copied"), false);
    }

    // For the tests and the pictures

    BoxMap map() {
        return map;
    }

    PapersPane papers() {
        return papers;
    }

    PaperSide paper() {
        return paperSide;
    }

    BoxSide side() {
        return boxSide;
    }

    ShellPane shell() {
        return shell;
    }
}
