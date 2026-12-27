package com.kubo.ui.apps;

import static com.kubo.i18n.Words.t;

import com.kubo.model.apps.AfterRestart;
import com.kubo.model.apps.App;
import com.kubo.model.apps.AppProcess;
import com.kubo.model.apps.AppsReport;
import com.kubo.model.apps.Lives;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.MapSigns;
import javafx.scene.paint.Color;

import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** How many processes a cluster runs, chosen on the cores of the machine. */
final class ScaleCard extends KuboCard {

    private final CoresMap map;
    private final AppsReport report;
    private final App app;
    private final Color reach;
    private final int now;
    private int wanted;

    /**
     * @param reach the colour of the port it answers on
     * @param apply told how many, and what to call with null once done or with what went wrong
     */
    ScaleCard(AppsReport report, App app, Color reach, BiConsumer<Integer, Consumer<String>> apply, Runnable onClose) {
        super(Glyph.Kind.PULSE, CYAN, app.name(), "", onClose);
        setMark(t("processes"));
        this.report = report;
        this.app = app;
        this.reach = reach;
        this.now = app.processes().size();
        this.map = new CoresMap(report);
        setPrefWidth(700);
        pin(map);
        showBody(false);
        secondary(t("cancel"), onClose);
        primary(t("apply"), () -> {
            say(Tone.WORKING, t("sending"));
            map.setMouseTransparent(true);
            apply.accept(wanted, trouble -> {
                map.setMouseTransparent(false);
                if (trouble != null) {
                    say(Tone.PROBLEM, trouble);
                }
            });
        });
        want(now);
    }

    /** Draws it with this many. */
    void want(int count) {
        wanted = count;
        long each = app.online() == 0 ? 0 : app.processes().stream().filter(AppProcess::online).mapToLong(AppProcess::memory)
                .sum() / app.online();
        int port = app.ports().isEmpty() ? 0 : app.ports().get(0).port();
        map.show(new CoresMap.Crew(app.name(), app.processes(), wanted, port, reach, each, false), after(), "", this::want);
        primaryButton().setDisable(wanted == now);
    }

    private CoresMap.After after() {
        AfterRestart then = AfterRestart.of(app, report, Lives.NONE);
        if (report.startsAtBoot() && report.listed()) {
            // Nothing else is waiting to be saved: the list is written down with the new number.
            then = new AfterRestart(AfterRestart.Fate.RUNS, wanted, AfterRestart.Cure.NONE);
        }
        if (then.fate() != AfterRestart.Fate.RUNS) {
            return new CoresMap.After(then.fate(), AppWords.after(app, then), report.stopsAtBoot() ? t("pm2 not at boot")
                    : app.saved() ? "" : t("not saved"), AppWords.ink(app, then));
        }
        return new CoresMap.After(then.fate(), t("comes back with {0}", AppWords.processes(then.processes())), "",
                then.processes() == wanted ? MapSigns.GREEN : MapSigns.AMBER);
    }
}
