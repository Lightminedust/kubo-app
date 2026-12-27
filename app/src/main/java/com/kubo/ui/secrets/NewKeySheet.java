package com.kubo.ui.secrets;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.model.secrets.Secrets;
import com.kubo.secrets.SecretsCommands;
import com.kubo.secrets.SecretsCommands.Place;
import com.kubo.secrets.SecretsService;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import java.util.List;
import java.util.function.Consumer;

/** Makes a key on the server: whose it is, where it goes, what locks it; then the half to give to that place. */
final class NewKeySheet extends Sheet {

    /** What to make. The passphrase is emptied once it was sent. */
    record Asked(String account, String name, String comment, char[] phrase, Place to) {
        void forget() {
            if (phrase != null) {
                java.util.Arrays.fill(phrase, '\0');
            }
        }
    }

    private final Secrets read;
    private final String server;
    private final Runnable close;
    private final Strip strip = new Strip();
    private final Segments<String> account;
    private final Field goes = Field.text(null, "github.com", "");
    private final Field name = Field.text(null, "id_ed25519", "");
    private final Segments<Boolean> locked;
    private final Field phrase = Field.password(null, t("passphrase"));
    private final Field again = Field.password(null, Words.context("passphrase", "the same again"));
    private final VBox typed;
    private Consumer<Asked> make = asked -> { };
    /** The name was put by the card itself: it changes with where the key goes. */
    private String suggested = "";

    NewKeySheet(List<String> accounts, String me, String server, Secrets read, Runnable close) {
        super(t("new key"), close);
        this.read = read;
        this.server = server;
        this.close = close;
        pin(strip);
        account = new Segments<>(accounts.stream().map(who -> new Cell<>(who, who)).toList(), accounts.contains(me) ? me : accounts.get(0), who ->
                update());
        if (accounts.size() > 1) {
            section(t("for the account"), account);
        }
        section(t("opens"), goes);
        section(t("file name"), name);
        locked = new Segments<>(List.of(new Cell<>(false, t("nothing"), t("scripts use it alone")),
                new Cell<>(true, t("a passphrase"), t("asked every time"))),
                false, on -> update());
        HBox twice = new HBox(24, phrase, again);
        HBox.setHgrow(phrase, Priority.ALWAYS);
        HBox.setHgrow(again, Priority.ALWAYS);
        typed = new VBox(twice);
        section(t("locked by"), new VBox(10, locked, typed));
        for (Field field : List.of(goes, name, phrase, again)) {
            field.input().textProperty().addListener((observable, before, now) -> update());
            if (field.input() instanceof TextField input) {
                input.setOnAction(event -> make());
            }
        }
        primary(t("make the key"), this::make);
        update();
        goes.input().requestFocus();
    }

    void setOnMake(Consumer<Asked> make) {
        this.make = make;
    }

    private Place to() {
        return goes.text().isBlank() ? null : Place.read(goes.text());
    }

    private boolean taken(String its) {
        String home = read.homes().getOrDefault(account.chosen(), "");
        return read.secrets().stream().anyMatch(one -> one.path().equals(home + "/.ssh/" + its));
    }

    private void update() {
        Place to = to();
        String wanted = to == null ? "id_ed25519" : to.host().replaceFirst("\\.(com|org|net|io|dev)$", "").replaceAll("[^A-Za-z0-9]+", "_")
                + "_ed25519";
        for (int i = 2; taken(wanted); i++) {
            wanted = wanted.replaceFirst("_ed25519(_\\d+)?$", "_ed25519_" + i);
        }
        if ((name.text().isBlank() || name.text().equals(suggested)) && !wanted.equals(suggested) && !name.input().isFocused()) {
            suggested = wanted;
            name.input().setText(wanted);
            return;
        }
        boolean lock = Boolean.TRUE.equals(locked.chosen());
        show(typed, lock);
        goes.say(goes.text().isBlank() || to != null ? "" : t("a name or an address, as in deploy@host:22"), false);
        String its = name.text().strip();
        boolean named = SecretsCommands.named(its);
        name.say(its.isEmpty() || named && !taken(its) ? "" : named ? t("{0} is there already", its) : t("letters, digits, dots and dashes"), false);
        again.say(!lock || again.text().isEmpty() || again.text().equals(phrase.text()) ? "" : t("not the same"), false);
        phrase.say(!lock || phrase.text().isEmpty() || phrase.text().length() >= 5 ? "" : t("5 characters at least"), false);
        strip.show(account.chosen(), its, lock, to == null ? "" : to.host(), false);
        if (primaryButton() != null) {
            primaryButton().setDisable(!ready());
        }
    }

    private boolean ready() {
        boolean lock = Boolean.TRUE.equals(locked.chosen());
        return SecretsCommands.named(name.text().strip()) && !taken(name.text().strip()) && (goes.text().isBlank() || to() != null)
                && (!lock || phrase.text().length() >= 5 && phrase.text().equals(again.text()));
    }

    private void make() {
        if (!ready() || primaryButton().isDisabled()) {
            return;
        }
        primaryButton().setDisable(true);
        say(Tone.WORKING, t("making the key"));
        boolean lock = Boolean.TRUE.equals(locked.chosen());
        String who = account.chosen();
        make.accept(new Asked(who, name.text().strip(), who + "@" + (server.isBlank() ? "server" : server.replaceFirst(":[0-9]+$", "")),
                lock ? phrase.text().toCharArray() : null, to()));
    }

    void refused(String why) {
        primaryButton().setDisable(false);
        say(Tone.PROBLEM, why);
    }

    /** It is there: the half to give, and where. */
    void made(SecretsService.Made made, Asked asked) {
        phrase.input().clear();
        again.input().clear();
        setTitle(asked.name());
        clearBody();
        clearActions();
        say(Tone.NOTE, "");
        strip.show(asked.account(), asked.name(), asked.phrase() != null, asked.to() == null ? "" : asked.to().host(), true);
        pin(strip);
        Label half = words(made.publicHalf());
        half.setWrapText(true);
        half.setMinHeight(Region.USE_PREF_SIZE);
        section(asked.to() == null ? t("to give") : t("for {0}", asked.to().host()), half);
        section(t("file"), words(made.path()));
        if (asked.to() != null) {
            section("ssh", made.routed() ? words(t("{0} uses it for {1}", "ssh", asked.to().host()))
                    : tone(words(t("{0} was in the ssh config already, it was left as it is",
                    asked.to().host())), "warn"));
        }
        primary(t("copy this half"), () -> {
            KeysBoard.copy(made.publicHalf());
            say(Tone.DONE, t("public half copied"));
        });
        if (asked.to() != null && asked.to().host().equals("github.com")) {
            secondary(t("open github"), () -> com.kubo.ui.gemmie.Gemmie.open("https://github.com/settings/ssh/new"));
        }
        secondary(t("close"), close);
    }

    /** Whose it is, the key, and what it opens. */
    private static final class Strip extends Flow {
        private String who = "";
        private String key = "";
        private boolean lock;
        private String place = "";
        private boolean made;

        Strip() {
            super(84, false);
            getStyleClass().remove("kdiagram");
        }

        void show(String who, String key, boolean lock, String place, boolean made) {
            this.who = who;
            this.key = key;
            this.lock = lock;
            this.place = place;
            this.made = made;
            paint();
        }

        @Override
        protected void paint(GraphicsContext gc, double w, double h, double t) {
            double y = 28;
            double left = 46;
            double middle = w / 2;
            double right = w - 60;
            Color ink = made ? MapSigns.GREEN : MapSigns.CYAN;
            FineSigns.cable(gc, Strand.line(left + 20, y, middle - 22, y), MapSigns.faded(ink, 0.8), 1.3);
            if (place.isEmpty()) {
                FineSigns.dashed(gc, Strand.line(middle + 22, y, right - 24, y), MapSigns.faded(QUIET, 0.8), 1);
            } else {
                FineSigns.cable(gc, Strand.line(middle + 22, y, right - 28, y), MapSigns.faded(ink, 0.8), 1.3);
                MapSigns.arrow(gc, right - 22, y, 1, ink);
            }
            sign(gc, Glyph.Kind.USER, left, y, MapSigns.CYAN, who);
            sign(gc, lock ? Glyph.Kind.LOCK : Glyph.Kind.KEY, middle, y, lock ? MapSigns.GREEN : ink, key);
            sign(gc, place.isEmpty() ? Glyph.Kind.PLUS : KeysWords.placeSign(place), right, y, place.isEmpty() ? QUIET : KeysWords.placeInk(place),
                    place);
        }

        private static void sign(GraphicsContext gc, Glyph.Kind kind, double x, double y, Color ink, String words) {
            FineSigns.sign(gc, x - 19, y, 38, 28, kind, ink, true);
            String said = fit(words, FineSigns.LINE, 190);
            double wide = width(said, FineSigns.LINE);
            FineSigns.text(gc, said, Math.max(0, x - wide / 2), y + 32, TEXT, FineSigns.LINE);
        }
    }
}
