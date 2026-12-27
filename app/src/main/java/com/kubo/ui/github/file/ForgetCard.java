package com.kubo.ui.github.file;

import static com.kubo.i18n.Words.t;

import com.kubo.ui.Parts;
import com.kubo.ui.Sheet;
import java.util.List;
import java.util.function.Consumer;
import javafx.scene.control.Button;

/** Git goes on without some files: what becomes of them here and on GitHub, before it is done. */
final class ForgetCard extends Sheet {

    private static final int SHOWN = 8;

    /** @param onGo receives what to call once it is done, with null or with what went wrong */
    ForgetCard(List<String> files, Consumer<Consumer<String>> onGo, Runnable onClose) {
        super(files.size() == 1 ? t("stop following 1 file?") : t("stop following {0} files?", files.size()), onClose);
        add(row(t("files"), lines(files.stream().limit(SHOWN).map(Sheet::words).toList())));
        if (files.size() > SHOWN) {
            add(row("", quiet("+" + (files.size() - SHOWN))));
        }
        add(row(t("on this server"), words(t("they stay where they are"))));
        add(row("github", words(t("gone with the next commit, still in those before"))));
        Button go = primary(t("stop following"), () -> { });
        go.setOnAction(event -> {
            go.setDisable(true);
            say(Tone.WORKING, t("asking git"));
            onGo.accept(trouble -> {
                if (trouble != null) {
                    say(Tone.PROBLEM, Parts.lower(trouble));
                    go.setDisable(false);
                } else {
                    say(Tone.DONE, t("done"));
                }
            });
        });
    }
}
