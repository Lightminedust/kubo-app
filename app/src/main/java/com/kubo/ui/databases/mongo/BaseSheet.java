package com.kubo.ui.databases.mongo;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.Held;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import com.kubo.ui.databases.DataSigns;
import com.kubo.docker.ReadyMade;
import com.kubo.ui.docker.YardStrip;
import com.kubo.ui.docker.YardStrip.Sign;
import com.kubo.ui.docker.YardStrip.Stop;
import com.kubo.ui.docker.YardStrip.Tie;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import javafx.application.Platform;
import javafx.scene.Node;

/** One more database: a MongoDB keeps none that is empty, so it comes with its first collection, and with somebody of its own when that is wanted. */
final class BaseSheet extends Sheet {

    interface Hands {
        void make(String base, String box, String user, String password);
    }

    private final Held held;
    private final YardStrip strip = new YardStrip();
    private final Field name = Field.text(null, "shop", "");
    private final Field box = Field.text(null, "orders", "");
    private final Field user = Field.text(null, "shop", "");
    private final Field password = Field.text(null, "", ReadyMade.secret());
    private final Check own;
    private final Node who;
    private final Node by;
    private boolean typed;

    BaseSheet(Held held, Set<String> there, Runnable close, Hands hands) {
        super(t("new database"), close);
        this.held = held;
        pin(strip);
        section(t("name"), name);
        section(t("its first collection"), box);
        own = new Check(t("with its own user"), "", false, on -> draw());
        add(own);
        who = section(t("user"), user);
        by = section(t("password"), password);
        primary(t("create"), () -> {
            String base = name.text().strip();
            if (!base.matches("[^/\\\\. \"$*<>:|?]{1,63}") || there.contains(base)) {
                name.say(base.isEmpty() ? t("it needs a name") : there.contains(base) ? t("{0} is there already", base) : t("not a name it takes"),
                        false);
                return;
            }
            Field missing = box.text().isBlank() ? box : own.on() && user.text().isBlank() ? user : own.on() && password.text().isEmpty() ? password
                    : null;
            if (missing != null) {
                missing.say(t("to fill in"), false);
                return;
            }
            primaryButton().setDisable(true);
            say(Tone.WORKING, t("sending"));
            hands.make(base, box.text().strip(), own.on() ? user.text().strip() : "", own.on() ? password.text() : "");
        });
        for (Field one : List.of(name, box, user)) {
            one.input().textProperty().addListener((observable, before, now) -> {
                one.say("", true);
                if (one == name && !typed) {
                    user.input().setText(now.strip());
                }
                draw();
            });
        }
        user.input().setOnKeyTyped(event -> typed = true);
        draw();
        Platform.runLater(() -> name.input().requestFocus());
    }

    private void draw() {
        Sheet.show(who, own.on());
        Sheet.show(by, own.on());
        List<Stop> stops = new ArrayList<>();
        List<Tie> ties = new ArrayList<>();
        if (own.on()) {
            stops.add(Stop.of(Sign.PERSON, MapSigns.AMBER, user.text().isBlank() ? "?" : user.text().strip(), ""));
            ties.add(Tie.of(MapSigns.AMBER));
        }
        stops.add(Stop.of(Sign.FILE, box.text().isBlank() ? FineSigns.DEAD : MapSigns.GREEN, box.text().isBlank() ? "?" : box.text().strip(), ""));
        ties.add(Tie.of(MapSigns.GREEN));
        stops.add(Stop.of(Sign.DISC, name.text().isBlank() ? FineSigns.DEAD : MapSigns.GREEN, name.text().isBlank() ? "?" : name.text().strip(),
                t("new")));
        ties.add(Tie.of(MapSigns.CYAN));
        stops.add(Stop.of(Sign.DISC, DataSigns.colour(held.store().kind()), held.store().called(), held.store().kind().word()));
        strip.show(stops, ties);
    }

    void failed(String why) {
        primaryButton().setDisable(false);
        say(Tone.PROBLEM, why);
    }
}
