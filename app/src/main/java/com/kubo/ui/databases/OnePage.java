package com.kubo.ui.databases;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.Held;
import com.kubo.ui.Sheet;
import com.kubo.ui.Tile;
import com.kubo.ui.Waiting;
import com.kubo.ui.drawn.Pair;
import java.util.List;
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
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/** One database on the screen: a drawing, what there is to know beside it, its tabs, and what was just done with the way to take it back. */
public abstract class OnePage extends StackPane {

    /** One of its pages. */
    public record Tab(String words, boolean on, Runnable act) {
    }

    protected final PageHands hands;
    protected Held held;
    protected final Tile largeTile;
    protected final Tile sideTile;
    protected final Pair pair;
    private final StackPane large = new StackPane();
    private final StackPane beside = new StackPane();
    /** Over the large one while something is asked, and over the one beside it. */
    private final Waiting before;
    private final Waiting next;
    private final HBox tabs = new HBox();
    private final Label done = new Label();
    private final Button takeBack = Sheet.link(t("undo"), this::undo);
    private final HBox strip = new HBox(12, done, takeBack);
    private final ExecutorService worker;
    private Runnable last;
    protected volatile boolean closed;

    protected OnePage(Held held, PageHands hands, String thread, String accent) {
        this.held = held;
        this.hands = hands;
        worker = Executors.newSingleThreadExecutor(task -> {
            Thread its = new Thread(task, thread);
            its.setDaemon(true);
            return its;
        });
        before = new Waiting(hands::covered);
        next = new Waiting(hands::covered);
        largeTile = new Tile(held.store().full(), new StackPane(large, before)).accent(accent).before(Tile.back(this::back)).corner(tabs);
        done.getStyleClass().add("bench-line-said");
        done.setMinWidth(0);
        done.setWrapText(true);
        HBox.setHgrow(done, Priority.ALWAYS);
        done.setMaxWidth(Double.MAX_VALUE);
        strip.setAlignment(Pos.CENTER_LEFT);
        strip.getStyleClass().add("bench-foot");
        Sheet.show(strip, false);
        VBox.setVgrow(beside, Priority.ALWAYS);
        beside.setMinHeight(0);
        VBox both = new VBox(beside, strip);
        both.setMinHeight(0);
        sideTile = new Tile(t("right now"), new StackPane(both, next)).accent("tile-green");
        pair = new Pair(largeTile, sideTile);
        large.setMinSize(0, 0);
        tabs.setAlignment(Pos.CENTER_RIGHT);
        getChildren().setAll(pair);
        setMinSize(0, 0);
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

    /** One step back; from its first page, to the map of all the databases. */
    protected abstract void back();

    /** What stands above the screen while it is there. */
    public abstract List<Node> actions();

    /** It is on the screen. */
    public abstract void start();

    /** Something else is. */
    public abstract void rest();

    /** The programs that call it were read again, elsewhere. */
    public abstract void callers(Held read);

    /** Whether this says that nobody is let in without a password. */
    protected abstract boolean locked(RuntimeException failure);

    public Held held() {
        return held;
    }

    public void shutdown() {
        closed = true;
        rest();
        worker.shutdownNow();
    }

    // Asking

    protected final <T> void ask(String words, Supplier<T> act, Consumer<T> then) {
        ask(words, act, then, why -> hands.notice(why, true));
    }

    /** Everything it is asked goes one after the other, off the screen; what it was asked from waits with it. */
    protected final <T> void ask(String words, Supplier<T> act, Consumer<T> then, Consumer<String> failed) {
        if (!closed) {
            Runnable aside = next.over(words, held.store().called(), null);
            next.hush();
            ask(words, before.over(words, held.store().called(), null), aside, act, then, failed);
        }
    }

    /** For what is only shown beside: the rest is there to be used. */
    protected final <T> void askBeside(String words, Supplier<T> act, Consumer<T> then) {
        if (!closed) {
            ask(words, next.over(words, "", null), () -> { }, act, then, why -> hands.notice(why, true));
        }
    }

    /** For what goes on by itself, or has a place of its own to say that it does: nothing waits for it. */
    protected final <T> void lightly(String words, Supplier<T> act, Consumer<T> then, Consumer<String> failed) {
        if (!closed) {
            ask(words, () -> { }, () -> { }, act, then, failed);
        }
    }

    private <T> void ask(String words, Runnable one, Runnable other, Supplier<T> act, Consumer<T> then, Consumer<String> failed) {
        Runnable over = () -> {
            hands.end();
            one.run();
            other.run();
        };
        hands.begin(words);
        send(worker, act, answer -> {
            over.run();
            then.accept(answer);
        }, trouble -> {
            over.run();
            if (locked(trouble)) {
                failed.accept(t("it wants a password"));
                hands.locked(held, () -> ask(words, act, then, failed));
            } else {
                failed.accept(why(trouble));
            }
        }, over);
    }

    /** The same without a word on the screen, for what is read again by itself. */
    protected final <T> void quietly(Supplier<T> act, Consumer<T> then, Runnable failed) {
        if (!closed) {
            send(worker, act, then, trouble -> failed.run(), failed);
        }
    }

    protected static String why(RuntimeException trouble) {
        return trouble.getMessage() == null ? t("no answer") : trouble.getMessage();
    }

    private <T> void send(ExecutorService on, Supplier<T> act, Consumer<T> then, Consumer<RuntimeException> failed, Runnable over) {
        try {
            on.execute(() -> {
                T its = null;
                RuntimeException wrong = null;
                try {
                    its = act.get();
                } catch (RuntimeException failure) {
                    wrong = failure;
                }
                T answer = its;
                RuntimeException trouble = wrong;
                Platform.runLater(() -> {
                    if (closed) {
                        over.run();
                    } else if (trouble != null) {
                        failed.accept(trouble);
                    } else {
                        then.accept(answer);
                    }
                });
            });
        } catch (RejectedExecutionException gone) {
            over.run();
        }
    }

    // What was just done

    /** @param undo what takes it back, null when nothing does */
    protected final void say(String words, Runnable undo) {
        last = undo;
        done.setText(words);
        Sheet.show(takeBack, undo != null);
        Sheet.show(strip, !words.isEmpty());
    }

    private void undo() {
        Runnable its = last;
        if (its != null) {
            say("", null);
            its.run();
        }
    }

    // What is shown

    protected final void tabs(List<Tab> all) {
        tabs.getChildren().clear();
        for (Tab one : all) {
            Button tab = new Button(one.words());
            tab.getStyleClass().setAll("button", one.on() ? "bench-tab-on" : "bench-tab");
            tab.setMnemonicParsing(false);
            tab.setMinWidth(USE_PREF_SIZE);
            tab.setFocusTraversable(false);
            tab.setOnAction(event -> one.act().run());
            tabs.getChildren().add(tab);
        }
    }

    /** @param other what is beside it, null when it takes all the width */
    protected final void stand(Node one, Node other, String name) {
        if (sideTile.isVisible() != (other != null)) {
            sideTile.setVisible(other != null);
            pair.requestLayout();
        }
        if (large.getChildren().size() != 1 || large.getChildren().get(0) != one) {
            large.getChildren().setAll(one);
        }
        if (other != null) {
            sideTile.setTitle(name);
            if (beside.getChildren().size() != 1 || beside.getChildren().get(0) != other) {
                beside.getChildren().setAll(other);
            }
        }
    }
}
