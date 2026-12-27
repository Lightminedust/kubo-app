package com.kubo.ui.packages;

import static com.kubo.i18n.Words.t;

import com.kubo.model.packages.AptSource;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Parts;

import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** Puts another key in the place of the one a source is checked with, once that one is over or gone. */
final class KeyCard extends KuboCard {

    private final Field address;

    /**
     * @param ring  the file it goes in
     * @param known where its key is had, empty when that is not known
     * @param renew fetches the key at this address, and is told why when that did not go well
     */
    KeyCard(AptSource source, String ring, String said, String known, BiConsumer<String, Consumer<String>> renew, Runnable close) {
        super(Glyph.Kind.KEY, CYAN, source.host(), said, close);
        setMark(t("key"));
        setPrefWidth(620);
        address = Field.text(t("address of its key"), "https://" + source.host() + "/key.gpg", known);
        address.say(ring, true);
        add(address);
        secondary(t("cancel"), close);
        primary(t("fetch it"), () -> {
            say(Tone.WORKING, t("fetching"));
            renew.accept(address.text().strip(), trouble -> {
                if (trouble != null) {
                    say(Tone.PROBLEM, Parts.lower(trouble));
                }
            });
        });
        address.input().textProperty().addListener((observable, before, now) -> ready());
        ready();
    }

    private void ready() {
        primaryButton().setDisable(!address.text().strip().matches("https?://\\S+"));
    }
}
