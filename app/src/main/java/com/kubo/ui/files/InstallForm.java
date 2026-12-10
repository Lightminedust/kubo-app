package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.files.ServerTools;
import com.kubo.model.files.FileTool;
import com.kubo.model.tools.PackageManager;
import com.kubo.ui.Glyph;
import com.kubo.ui.InstallReadout;
import com.kubo.ui.KuboCard;
import javafx.application.Platform;
import javafx.scene.control.Button;

import java.util.Optional;

/**
 * A program the server lacks for what was just asked, offered on that click and installed on the next one, never
 * before: its package for the server's own manager, as root, the manager's lines shown as they come. Once it is in,
 * what was asked is done again.
 */
final class InstallForm {

    private InstallForm() {
    }

    /**
     * @param program the program missing, as the server names it: "xz", "zip"
     * @param back    the step before, or null when there is none
     * @param then    what was asked, done again once it is installed
     */
    static void show(ActionCard card, FilesView view, String program, Runnable back, Runnable then) {
        card.form(Glyph.Kind.WRENCH, KuboCard.AMBER, t("install {0}", program), "", ActionCard.WIDTH + 90);
        card.setMark(t("install"));
        card.remember(() -> show(card, view, program, back, then));
        Button previous = back == null ? null : card.secondary(t("back"), back);
        Button install = card.primary(t("install {0}", program), () -> { });
        install.setDisable(true);
        card.say(KuboCard.Tone.WORKING, t("reading the server…"));
        view.withTools(tools -> {
            card.say(KuboCard.Tone.NOTE, "");
            fill(card, view, program, tools, previous, install, then);
        });
    }

    private static void fill(ActionCard card, FilesView view, String program, ServerTools tools, Button back,
                             Button install, Runnable then) {
        Optional<FileTool> tool = FileTool.of(program);
        PackageManager manager = tools.manager();
        String packageName = tool.map(found -> found.packageFor(manager)).orElse("");
        if (tools.isUnknown()) {
            card.add(KuboCard.locked(t("no answer"), t("the server did not say which programs it has")));
            return;
        }
        if (tools.has(program)) {
            // Installed meanwhile, by someone else or a click before.
            card.add(KuboCard.line(t("{0} is there", program)));
            install.setText(t("go on"));
            install.setDisable(false);
            install.setOnAction(event -> {
                view.closeCard();
                then.run();
            });
            return;
        }
        if (!manager.known()) {
            card.add(KuboCard.locked(t("no package manager"), t("none of apt, dnf, yum, pacman, zypper, apk")));
            return;
        }
        if (packageName.isEmpty()) {
            card.add(KuboCard.locked(t("no package known"), program));
            return;
        }
        card.setSubtitle(packageName + "  ·  " + manager.binary() + "  ·  " + manager.family());
        install.setText(t("install {0}", packageName));
        if (!view.elevated()) {
            // The button stays: root comes on at the top right, and the card is shown again with it.
            card.add(KuboCard.locked(t("needs root"), t("root, top right")));
            return;
        }
        InstallReadout readout = new InstallReadout(packageName, manager.binary());
        readout.setVisible(false);
        readout.setManaged(false);
        card.add(readout);
        install.setDisable(false);
        install.setOnAction(event -> {
            readout.setVisible(true);
            readout.setManaged(true);
            readout.start();
            install.setDisable(true);
            if (back != null) {
                back.setDisable(true);
            }
            card.say(KuboCard.Tone.WORKING, t("installing {0}", packageName));
            view.run(() -> view.browser().install(packageName, manager,
                    line -> Platform.runLater(() -> readout.accept(line))), (CommandEntry result) -> {
                readout.finish(result.success());
                view.forgetTools();
                if (result.success()) {
                    card.say(KuboCard.Tone.DONE, t("{0} installed", packageName));
                    install.setText(t("go on"));
                    install.setDisable(false);
                    install.setOnAction(next -> {
                        view.closeCard();
                        then.run();
                    });
                } else {
                    card.say(KuboCard.Tone.PROBLEM, ActionCard.lower(com.kubo.files.FileCommands.problem(result)
                            .lines().findFirst().orElse("")));
                    install.setDisable(false);
                    if (back != null) {
                        back.setDisable(false);
                    }
                }
            });
        });
    }
}
