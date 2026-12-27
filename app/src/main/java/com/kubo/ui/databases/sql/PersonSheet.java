package com.kubo.ui.databases.sql;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.Db.Engine;
import com.kubo.databases.sql.SqlPeople.Right;
import com.kubo.docker.ReadyMade;
import com.kubo.i18n.Words;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import com.kubo.ui.docker.YardStrip;
import com.kubo.ui.docker.YardStrip.Sign;
import com.kubo.ui.docker.YardStrip.Stop;
import com.kubo.ui.docker.YardStrip.Tie;
import java.util.List;
import java.util.Set;
import javafx.application.Platform;
import javafx.scene.Node;

/** Somebody more who gets in, with what they may do in the database that is open. */
public final class PersonSheet extends Sheet {

    public interface Hands {
        /** @param all whether everything is theirs, in every database */
        void make(String name, String from, String password, Right right, boolean all);
    }

    private final YardStrip strip = new YardStrip();
    private final Field name = Field.text(null, "nell", "");
    private final Field password = Field.text(null, "", ReadyMade.secret());
    private final Field from = Field.text(null, "%", "%");
    private final Segments<Right> right;
    private final Check all;
    private final Node within;
    private final String base;

    public PersonSheet(Engine engine, String base, Set<String> there, Runnable close, Hands hands) {
        super(t("a person"), close);
        this.base = base;
        pin(strip);
        section(t("name"), name);
        section(t("password"), password);
        Sheet.show(section(t("may come from"), from), engine == Engine.MYSQL);
        right = new Segments<>(List.of(Right.values()).stream().map(one -> new Cell<>(one, PeopleMap.said(one), "")).toList(), Right.READ, one ->
                draw());
        within = section(t("in {0}", base), right);
        all = new Check(t("everything, everywhere"), "", false, on -> draw());
        add(all);
        primary(Words.context("sql", "let in"), () -> {
            String its = name.text().strip();
            if (its.isEmpty() || there.contains(its) || password.text().isEmpty()) {
                (password.text().isEmpty() && !its.isEmpty() && !there.contains(its) ? password : name)
                        .say(there.contains(its) ? t("{0} is there already", its) : t("to fill in"),
                        false);
                return;
            }
            primaryButton().setDisable(true);
            say(Tone.WORKING, t("sending"));
            hands.make(its, from.text().strip(), password.text(), right.chosen(), all.on());
        });
        name.input().textProperty().addListener((observable, before, now) -> {
            name.say("", true);
            draw();
        });
        draw();
        Platform.runLater(() -> name.input().requestFocus());
    }

    private void draw() {
        Sheet.show(within, !base.isEmpty() && !all.on());
        Right its = all.on() ? Right.ALL : right.chosen();
        String who = name.text().isBlank() ? "?" : name.text().strip();
        strip.show(List.of(Stop.of(Sign.PERSON, MapSigns.AMBER, who, ""),
                Stop.of(Sign.DISC, PeopleMap.ink(its), all.on() || base.isEmpty() ? t("every database") : base,
                PeopleMap.said(its))), List.of(Tie.of(PeopleMap.ink(its))));
    }

    public void failed(String why) {
        primaryButton().setDisable(false);
        say(Tone.PROBLEM, why);
    }
}
