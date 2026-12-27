package com.kubo.ui.databases;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.Elsewhere.Place;
import com.kubo.databases.Elsewhere;
import com.kubo.databases.Store.Kind;
import com.kubo.databases.line.Road;
import com.kubo.i18n.Words;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import com.kubo.ui.docker.YardStrip.Sign;
import com.kubo.ui.docker.YardStrip.Stop;
import com.kubo.ui.docker.YardStrip.Tie;
import com.kubo.ui.docker.YardStrip;
import java.util.ArrayList;
import java.util.List;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.TextField;

/** A database that is not on this server: its address as a program is given it, and from where it is reached. */
final class AwaySheet extends Sheet {

    interface Hands {
        /** Tries it, then keeps it. @param sealed its password stays on this computer, sealed */
        void add(Place place, boolean sealed);
    }

    private final YardStrip strip = new YardStrip();
    private final Field address;
    private final Segments<Kind> kind;
    private final Field user = Field.text(null, t("only when it has users"), "");
    private final Field password = Field.password(null, t("none"));
    private final Segments<Boolean> here;
    private final Node from;
    private final Check encrypted;
    /** Shown once its certificate turned out to prove nothing. */
    private final Check trusted;
    private final Check sealed = new Check(t("keep its password on this computer"), t("sealed"), false, null);
    private final String server;
    private final Place known;

    /** @param known what is known of it already, or null */
    AwaySheet(String server, Place known, Runnable close, Hands hands) {
        super(t("a database elsewhere"), close);
        this.server = server;
        this.known = known;
        if (known != null) {
            password.input().setText(known.password());
            user.input().setText(known.user());
        }
        pin(strip);
        address = Field.text(null, "redis://user:password@cache.example.net:6379", known == null ? "" : known.typed());
        section(t("address"), address);
        kind = new Segments<>(List.of(new Cell<>(Kind.REDIS, "redis"), new Cell<>(Kind.POSTGRES, "postgres"), new Cell<>(Kind.MYSQL, "mysql"),
                new Cell<>(Kind.MONGO, "mongodb")), known == null ? Kind.REDIS : known.kind(), value -> draw());
        section(t("what it is"), kind);
        section(t("user"), user);
        section(t("password"), password);
        here = new Segments<>(List.of(new Cell<>(false, t("from the server")), new Cell<>(true, t("from this computer"))),
                known != null && known.here(), value -> draw());
        from = section(t("reached"), here);
        encrypted = new Check(t("encrypted"), "tls", known != null && known.encrypted(), on -> draw());
        add(encrypted);
        trusted = new Check(t("take its certificate all the same"), "", known != null && known.trusting(), on -> { });
        add(trusted);
        Sheet.show(trusted, known != null && known.trusting());
        add(sealed);
        primary(Words.context("redis", "open it"), () -> {
            Place place = place();
            if (place == null) {
                address.say(t("an address, or a name and its port"), false);
                return;
            }
            primaryButton().setDisable(true);
            say(Tone.WORKING, t("asking"));
            hands.add(place, sealed.on());
        });
        address.input().textProperty().addListener((observable, before, now) -> {
            address.say("", true);
            Place typed = Elsewhere.of(now, kind.chosen());
            if (typed != null && now.contains("://")) {
                kind.choose(typed.kind());
                encrypted.put(encrypted.on() || typed.encrypted());
                if (now.length() > before.length() + 3 && now.matches("[^/]*://[^/?]*@.*")) {
                    // One that is pasted whole: its password is not left for everybody to read.
                    user.input().setText(typed.user());
                    password.input().setText(typed.password());
                    Platform.runLater(() -> {
                        address.input().setText(now.replaceFirst("://[^/?]*@", "://"));
                        if (typed.password().isEmpty()) {
                            password.input().requestFocus();
                        }
                    });
                }
            }
            draw();
        });
        if (address.input() instanceof TextField input) {
            input.setOnAction(event -> primaryButton().fire());
        }
        draw();
        Platform.runLater(() -> address.input().requestFocus());
    }

    private Place place() {
        Place its = Elsewhere.of(address.text(), kind.chosen());
        if (its == null) {
            return null;
        }
        String typed = password.text().isEmpty() ? its.password() : password.text();
        boolean same = known != null && known.host().equals(its.host());
        String who = user.text().isBlank() ? its.user() : user.text().strip();
        return new Place(address.text().contains("://") ? its.kind() : kind.chosen(), its.host(), its.port(), its.encrypted() || encrypted.on(),
                trusted.on(), who, typed, same && its.base().isEmpty() ? known.base() : its.base(),
                here(), "", same && address.text().strip().equals(known.typed()) ? known.more() : its.more());
    }

    /** These are spoken to by Kubo itself: the others are asked with a program of the server. */
    private boolean here() {
        return here.chosen() && !kind.chosen().sql();
    }

    private void draw() {
        Place its = place();
        Sheet.show(from, !kind.chosen().sql());
        boolean tls = its != null && its.encrypted();
        List<Stop> stops = new ArrayList<>();
        List<Tie> ties = new ArrayList<>();
        stops.add(here() ? Stop.of(Sign.COMPUTER, MapSigns.CYAN, t("this computer"), "") : Stop.of(Sign.SERVER, MapSigns.CYAN, server, ""));
        ties.add(tls ? Tie.of(MapSigns.GREEN) : Tie.dashed(MapSigns.AMBER));
        stops.add(Stop.of(Sign.GLOBE, tls ? MapSigns.GREEN : MapSigns.AMBER, tls ? t("encrypted") : t("in clear"), ""));
        ties.add(tls ? Tie.of(MapSigns.GREEN) : Tie.dashed(MapSigns.AMBER));
        stops.add(Stop.of(Sign.DISC, its == null ? FineSigns.DEAD : DataSigns.colour(its.kind()), its == null ? "?" : its.host(),
                its == null || its.more().named() ? "" : String.valueOf(its.port())));
        strip.show(stops, ties);
    }

    void refused(String why) {
        primaryButton().setDisable(false);
        Place its = place();
        if (its != null && its.encrypted() && Road.unvouchedFor(why)) {
            Sheet.show(trusted, true);
        }
        say(Tone.PROBLEM, why);
    }
}
