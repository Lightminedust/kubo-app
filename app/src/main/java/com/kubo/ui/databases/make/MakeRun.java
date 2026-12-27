package com.kubo.ui.databases.make;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.make.Asked;
import com.kubo.databases.make.Asked.Reach;
import com.kubo.databases.make.NewStore;
import com.kubo.docker.Jobs.Step;
import com.kubo.model.docker.Box;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import com.kubo.ui.databases.DataSigns;
import com.kubo.ui.docker.YardStrip;
import com.kubo.ui.docker.YardStrip.Sign;
import com.kubo.ui.docker.YardStrip.Stop;
import com.kubo.ui.docker.YardStrip.Tie;
import java.util.ArrayList;
import java.util.List;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/** What the server is at while the database is made, how it ended, and by which address it is reached. */
final class MakeRun extends VBox {

    private final YardStrip strip = new YardStrip();
    private final Label words = new Label();
    private final HBox acts = new HBox(18);
    private final VBox ways = new VBox();
    private int last;

    MakeRun() {
        super(6);
        words.getStyleClass().add("bench-line-said");
        words.setWrapText(true);
        words.setMinWidth(0);
        acts.setAlignment(Pos.CENTER_LEFT);
        acts.setPadding(new javafx.geometry.Insets(4, 4, 8, 4));
        ways.setPadding(new javafx.geometry.Insets(6, 4, 8, 4));
        VBox all = new VBox(6, strip, words, acts, ways);
        ScrollPane scroll = new ScrollPane(all);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("bench-scroll");
        VBox.setVgrow(scroll, Priority.ALWAYS);
        getChildren().setAll(scroll);
        setMinHeight(0);
    }

    /** @param start what is put in it once it is there, empty for nothing */
    void begin(NewStore store, String start) {
        Asked its = store.asked();
        var colour = DataSigns.colour(its.flavour().kind());
        String file = store.home().stack().file();
        List<Stop> stops = new ArrayList<>();
        stops.add(new Stop(Sign.LAYERS, FineSigns.VIOLET, Box.program(store.service().image()), its.tag(), "", 1, false));
        stops.add(Stop.of(Sign.FILE, MapSigns.CYAN, file.substring(file.lastIndexOf('/') + 1), store.home().stack().name()));
        stops.add(Stop.box(colour, its.service(), its.memory() > 0 ? MakeMap.whole(its.memory()) : "", 0.5));
        stops.add(Stop.of(its.folder().isEmpty() ? Sign.DISC : Sign.FOLDER, colour,
                its.folder().isEmpty() ? store.volume().substring(store.home().stack().name().length() + 1)
                : its.folder(), ""));
        if (!start.isEmpty()) {
            stops.add(Stop.of(Sign.FILE, MapSigns.GREEN, start, ""));
        }
        last = stops.size() - 2;
        strip.show(stops, stops.stream().skip(1).map(one -> Tie.of(one.colour())).toList());
        strip.at(0);
        ways.getChildren().clear();
        acts.getChildren().clear();
        say(t("checking the file"), "");
    }

    void at(Step step, String words) {
        strip.at(step == Step.FETCH || step == Step.CHECK ? 0 : step == Step.WAIT ? 2 : 1);
        say(words, "");
    }

    /** What it begins with is on its way. */
    void filling(String words) {
        strip.at(last);
        say(words, "");
    }

    void say(String said, String tone) {
        words.setText(said);
        Sheet.tone(words, tone);
    }

    void acts(Node... all) {
        acts.getChildren().setAll(all);
    }

    static Button strong(String words, Runnable act) {
        Button its = new Button(words);
        its.getStyleClass().addAll("kprimary", "bench-apply");
        its.setMnemonicParsing(false);
        its.setMinWidth(USE_PREF_SIZE);
        its.setOnAction(event -> act.run());
        return its;
    }

    void over(String said, String tone) {
        strip.at(-1);
        say(said, tone);
    }

    /** By which address it is reached, from each place that may. @param host what the server is called from outside */
    void ways(NewStore store, String host) {
        Asked its = store.asked();
        ways.getChildren().clear();
        way(store.home().own() ? t("inside its project") : t("in the project {0}", store.home().stack().name()),
                store.address(its.service(), its.flavour().port()), its.password());
        if (its.reach() != Reach.PROJECT) {
            way(t("from this server"), store.address("127.0.0.1", its.port()), its.password());
        }
        if (its.reach() == Reach.EVERYBODY) {
            way(t("from outside"), store.address(host, its.port()), its.password());
        }
        if (!its.root().isEmpty()) {
            way("root", its.root(), its.root());
        }
    }

    private void way(String who, String address, String secret) {
        Label name = Sheet.quiet(who);
        name.setMinWidth(150);
        name.setPrefWidth(150);
        Label its = Sheet.name(address.replace(secret, "\u2022\u2022\u2022\u2022\u2022\u2022"));
        its.setTextOverrun(javafx.scene.control.OverrunStyle.CENTER_ELLIPSIS);
        HBox.setHgrow(its, Priority.ALWAYS);
        its.setMaxWidth(Double.MAX_VALUE);
        Button copy = Sheet.link(t("copy"), () -> { });
        copy.setOnAction(event -> {
            MakeForm.copy(address);
            copy.setText(t("copied"));
        });
        HBox line = new HBox(12, name, its, copy);
        line.setAlignment(Pos.CENTER_LEFT);
        line.setMinHeight(32);
        line.getStyleClass().add("bench-row");
        ways.getChildren().add(line);
    }
}
