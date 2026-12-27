package com.kubo.ui.databases.sql;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.Held;
import com.kubo.docker.ReadyMade;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import com.kubo.ui.databases.DataSigns;
import com.kubo.ui.docker.YardStrip;
import com.kubo.ui.docker.YardStrip.Sign;
import com.kubo.ui.docker.YardStrip.Stop;
import com.kubo.ui.docker.YardStrip.Tie;
import java.util.List;
import java.util.Set;
import javafx.application.Platform;
import javafx.scene.Node;

/** One more database on a server, with somebody of its own who may use that one only. */
final class BaseSheet extends Sheet {

    interface Hands {
        void make(String base, String user, String password);
    }

    private final Held held;
    private final Field name = Field.text(null, "shop", "");
    private final Field user = Field.text(null, "shop", "");
    private final Field password = Field.text(null, "", ReadyMade.secret());
    private final Check own;
    private final Node who;
    private final Node by;
    private final YardStrip strip = new YardStrip();
    private boolean typed;

    BaseSheet(Held held, Set<String> there, Runnable close, Hands hands) {
        super(t("new database"), close);
        this.held = held;
        pin(strip);
        section(t("name"), name);
        own = new Check(t("with its own user"), "", true, on -> draw());
        add(own);
        who = section(t("user"), user);
        by = section(t("password"), password);
        primary(t("create"), () -> {
            String base = name.text().strip();
            if (base.isEmpty() || there.contains(base)) {
                name.say(base.isEmpty() ? t("it needs a name") : t("{0} is there already", base), false);
                return;
            }
            if (own.on() && (user.text().isBlank() || password.text().isEmpty())) {
                (user.text().isBlank() ? user : password).say(t("to fill in"), false);
                return;
            }
            primaryButton().setDisable(true);
            say(Tone.WORKING, t("sending"));
            hands.make(base, own.on() ? user.text().strip() : "", own.on() ? password.text() : "");
        });
        name.input().textProperty().addListener((observable, before, now) -> {
            name.say("", true);
            if (!typed) {
                user.input().setText(now.strip());
                typed = false;
            }
            draw();
        });
        user.input().setOnKeyTyped(event -> typed = true);
        user.input().textProperty().addListener((observable, before, now) -> draw());
        draw();
        Platform.runLater(() -> name.input().requestFocus());
    }

    private void draw() {
        Sheet.show(who, own.on());
        Sheet.show(by, own.on());
        String base = name.text().isBlank() ? "?" : name.text().strip();
        Stop its = Stop.of(Sign.DISC, name.text().isBlank() ? FineSigns.DEAD : MapSigns.GREEN, base, t("new"));
        Stop server = Stop.of(Sign.DISC, DataSigns.colour(held.store().kind()), held.store().called(), held.store().kind().word());
        strip.show(own.on() ? List.of(Stop.of(Sign.PERSON, MapSigns.AMBER, user.text().isBlank() ? "?" : user.text().strip(), ""), its, server)
                : List.of(its, server), own.on() ? List.of(Tie.of(MapSigns.AMBER), Tie.of(MapSigns.CYAN)) : List.of(Tie.of(MapSigns.CYAN)));
    }

    void failed(String why) {
        primaryButton().setDisable(false);
        say(Tone.PROBLEM, why);
    }
}
