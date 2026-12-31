package com.kubo.ui.wiring;

import static com.kubo.i18n.Words.t;

import com.kubo.model.network.NetworkMap;
import com.kubo.model.wiring.Wiring;
import com.kubo.ui.Sheet;
import com.kubo.ui.Waiting;
import com.kubo.ui.drawn.Versions;
import com.kubo.wiring.Draft;
import com.kubo.wiring.Plan;
import com.kubo.wiring.Shift;
import com.kubo.wiring.WiringJob.End;
import com.kubo.wiring.WiringService;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/**
 * Where the networks of a server are drawn again. What is drawn stays here until it is done or thrown away; the server is only touched
 * once its new map was looked at, and the name of the account typed.
 */
public final class WiringScreen extends StackPane {

    public interface Hands {
        /** Whether Kubo is root there now. */
        boolean rooted();

        /** Why it never will be, empty when it can. */
        String never();

        /** Asks for the password of root. */
        void root();

        /** The map of the network was read again for it. */
        void read(NetworkMap map);

        void back();
    }

    private final WiringService service;
    private final String account;
    private final Hands hands;
    private final StackPane front = new StackPane();
    private final Waiting waiting = new Waiting();
    private final ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "kubo-wiring");
        thread.setDaemon(true);
        return thread;
    });
    private WiringWork work;
    private WiringReview review;
    /** What one came for, looked at as soon as there is something to look at. */
    private String net = "";
    private String container = "";

    /** @param account who came in, whose name is typed before anything is done */
    public WiringScreen(WiringService service, String account, Hands hands) {
        this.service = service;
        this.account = account;
        this.hands = hands;
        setMinSize(0, 0);
        front.getStyleClass().add("tiles");
        getChildren().setAll(front, waiting);
        addEventHandler(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() != KeyCode.ESCAPE || waiting.on()) {
                return;
            }
            event.consume();
            if (event.getTarget() instanceof TextInputControl) {
                // What is typed in is left first.
                requestFocus();
            } else if (review != null) {
                review.back();
            } else if (work == null || !work.back()) {
                hands.back();
            }
        });
    }

    /** What the server is at is seen to its end: it puts everything back when nobody tells it that one can still come in. */
    public void close() {
        worker.shutdown();
    }

    /** Whether something is drawn that is not done, or is being done. */
    public boolean busy() {
        return review != null || work != null && work.draft().touched();
    }

    /**
     * Shows it: what was drawn before one went elsewhere is still there.
     *
     * @param known     the map of the network when it has just been read, null to read it
     * @param net       the network one came for, empty for none
     * @param container the same for a container
     */
    public void open(NetworkMap known, String net, String container) {
        requestFocus();
        this.net = net;
        this.container = container;
        if (!busy() && !waiting.on()) {
            read(known);
        } else if (review == null && work != null) {
            look();
        }
    }

    private void look() {
        WiringPick pick = !net.isEmpty() ? new WiringPick.OfNet(net) : container.isEmpty() ? null : work.draft().now().nodes().stream()
                .filter(node -> node.bodies().stream().anyMatch(body -> body.name().equals(container))).findFirst()
                .map(node -> WiringPick.OfNode.of(node.name())).orElse(null);
        net = "";
        container = "";
        if (pick != null) {
            work.pick(pick);
        }
    }

    /** Another account than before reads the server: what is drawn is put on what it sees. */
    public void rooted() {
        if (review != null && review.running() || waiting.on()) {
            return;
        }
        if (!busy()) {
            read(null);
            return;
        }
        Draft draft = work.draft();
        boolean shown = review != null;
        ask(t("reading"), t("networks"), () -> again(draft.was(), draft.now()), next -> {
            if (next == null) {
                review = null;
                front.getChildren().setAll(work);
                work.tell(t("what was drawn is about something that is no longer there"));
                return;
            }
            begin(next);
            if (shown) {
                preview();
            }
        });
    }

    // Reading

    private void read(NetworkMap known) {
        ask(t("reading"), t("networks"), () -> new Draft(known == null ? service.look() : service.read(known)), this::begin);
    }

    /** The same changes on what the server is now; null when one of them is about something that went. */
    private Draft again(Wiring was, Wiring now) {
        List<Shift> shifts = Shift.between(was, now);
        Wiring fresh = service.read(null);
        Wiring all = Shift.again(fresh, shifts);
        return all == null ? null : new Draft(fresh, all);
    }

    private void begin(Draft draft) {
        review = null;
        work = new WiringWork(draft, any -> preview(), hands::back, hands::root);
        front.getChildren().setAll(work);
        if (service.map() != null) {
            hands.read(service.map());
        }
        look();
    }

    /** Asks the server something out of sight, over a loader. */
    private <T> void ask(String word, String what, Supplier<T> asking, Consumer<T> got) {
        Runnable end = waiting.over(word, what, null);
        try {
            worker.execute(() -> {
                try {
                    T found = asking.get();
                    Platform.runLater(() -> {
                        end.run();
                        got.accept(found);
                    });
                } catch (RuntimeException trouble) {
                    Platform.runLater(() -> {
                        end.run();
                        missed(Versions.why(trouble));
                    });
                }
            });
        } catch (RejectedExecutionException closed) {
            end.run();
        }
    }

    /** The server did not answer: said where one was, with a way to ask again. */
    private void missed(String why) {
        if (review != null) {
            review.note(why, "bad");
        } else if (work != null) {
            work.tell(why);
        } else {
            Label said = Sheet.tone(Sheet.words(why), "bad");
            VBox both = new VBox(14, said, Sheet.link(t("read again"), () -> read(null)), Sheet.link(t("back"), hands::back));
            both.setAlignment(Pos.CENTER);
            front.getChildren().setAll(both);
        }
    }

    // The new map

    private void preview() {
        Draft draft = work.draft();
        ask(t("working it out"), t("steps"), () -> service.plan(draft.was(), draft.now()), plan -> show(draft, plan));
    }

    private void show(Draft draft, Plan plan) {
        review = new WiringReview(draft.was(), draft.now(), plan, account, hands.rooted(), new WiringReview.Hands() {
            @Override
            public String never() {
                return hands.never();
            }

            @Override
            public void back() {
                review = null;
                front.getChildren().setAll(work);
            }

            @Override
            public void root() {
                hands.root();
            }

            @Override
            public void apply() {
                WiringScreen.this.apply(draft, plan);
            }

            @Override
            public void stop() {
                Thread asked = new Thread(service::back, "kubo-wiring-back");
                asked.setDaemon(true);
                asked.start();
            }

            @Override
            public void on() {
                read(null);
            }

            @Override
            public void undo() {
                ask(t("reading"), t("networks"), () -> again(draft.now(), draft.was()), next -> {
                    if (next == null) {
                        review.note(t("what was drawn is about something that is no longer there"), "bad");
                        return;
                    }
                    begin(next);
                    preview();
                });
            }
        });
        front.getChildren().setAll(review);
    }

    // On the server

    /** What it is made of, once the server was read again: null for the other two when what was drawn no longer holds. */
    private record Ready(Draft draft, Plan plan) {
    }

    private void apply(Draft draft, Plan plan) {
        WiringReview its = review;
        its.running(true);
        worker.execute(() -> {
            try {
                Draft fresh = again(draft.was(), draft.now());
                Ready ready = new Ready(fresh, fresh == null ? null : service.plan(fresh.was(), fresh.now()));
                if (ready.plan() == null || !ready.plan().steps().equals(plan.steps()) || ready.plan().script().isEmpty()) {
                    Platform.runLater(() -> moved(its, ready));
                    return;
                }
                End end = service.apply(ready.plan(), told -> Platform.runLater(() -> its.told(told)));
                Platform.runLater(() -> its.over(end));
            } catch (RuntimeException trouble) {
                Platform.runLater(() -> {
                    its.running(false);
                    its.root(hands.rooted());
                    its.note(Versions.why(trouble), "bad");
                });
            }
        });
    }

    /** The server is not what it was when this was drawn: it is looked at again before anything is done. */
    private void moved(WiringReview its, Ready ready) {
        if (ready.plan() == null) {
            its.running(false);
            its.root(hands.rooted());
            its.note(t("what was drawn is about something that is no longer there"), "bad");
            return;
        }
        begin(ready.draft());
        show(ready.draft(), ready.plan());
        review.note(t("the server changed meanwhile: look at it again"), "warn");
    }
}
