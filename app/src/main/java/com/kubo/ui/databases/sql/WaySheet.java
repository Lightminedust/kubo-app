package com.kubo.ui.databases.sql;

import static com.kubo.i18n.Words.t;

import com.kubo.ui.KuboCard;
import com.kubo.ui.Sheet;
import java.util.concurrent.atomic.AtomicBoolean;
import javafx.scene.control.Button;

/** Something long on its way to a file or from one: how far it is, and the word that stops it. */
public final class WaySheet extends Sheet {

    private final AtomicBoolean cancelled;

    public WaySheet(String title, String file, Runnable close) {
        this(new AtomicBoolean(), title, file, close);
    }

    private final Button leave;

    private WaySheet(AtomicBoolean cancelled, String title, String file, Runnable close) {
        super(title, () -> {
            cancelled.set(true);
            close.run();
        });
        this.cancelled = cancelled;
        add(KuboCard.mono(file));
        leave = secondary(t("cancel"), () -> {
            cancelled.set(true);
            close.run();
        });
        say(Tone.WORKING, t("reading"));
    }

    public boolean cancelled() {
        return cancelled.get();
    }

    public void now(String words) {
        say(Tone.WORKING, words);
    }

    public void done(String words) {
        leave.setText(t("close"));
        say(Tone.DONE, words);
    }

    public void failed(String why) {
        leave.setText(t("close"));
        say(Tone.PROBLEM, why);
    }
}
