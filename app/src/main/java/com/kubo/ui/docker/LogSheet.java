package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.Remake;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.Moment;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.docker.YardStrip.Sign;
import com.kubo.ui.docker.YardStrip.Stop;
import com.kubo.ui.docker.YardStrip.Tie;
import java.util.List;

/** A log that fills the disk: emptied now, or kept small for good. */
final class LogSheet extends MakeSheet {

    private static final long MOST = 30L << 20;

    private final long size;
    private final Segments<Boolean> how;

    LogSheet(YardDesk desk, Box box) {
        super(desk, box, t("empty the log of {0}", box.called()), com.kubo.i18n.Words.context("log", "empty"));
        size = desk.yard().around().logs().getOrDefault(box.id(), -1L);
        boolean root = desk.docker() == null || !box.facts().log().path().isEmpty();
        boolean endless = box.facts().log().endless();
        how = new Segments<>(List.of(new Cell<>(false, t("empty it, nothing stops"), "", root ? null : t("needs root")),
                new Cell<>(true, t("{0} at most from now on", BoxWords.whole(MOST)), t("made again: the old one goes too"),
                endless ? null : t("it is limited already"))),
                endless && !root, value -> planned());
        section(t("how"), how);
        begin();
    }

    @Override
    protected List<Remake.Wish> wishes() {
        return how.chosen() ? List.of(new Remake.Log("10m", "3")) : List.of();
    }

    @Override
    protected boolean light() {
        return !how.chosen();
    }

    @Override
    protected void send() {
        primaryButton().setDisable(true);
        say(Tone.WORKING, t("sending"));
        desk.send(this, t("empty the log of {0}", box.called()), () -> desk.docker().emptyLog(box.facts().log().path()), told(null), done(null),
                why -> {
            if (why != null) {
                say(Tone.PROBLEM, why);
                primaryButton().setDisable(false);
            }
        });
    }

    @Override
    protected void draw() {
        strip.show(List.of(Stop.box(BoxWords.colour(box), box.called(), "", BoxWords.share(desk.yard(), box)),
                Stop.of(Sign.FILE, MapSigns.AMBER, t("log"), size >= 0 ? BoxWords.size(size) : "").over(t("now")),
                Stop.of(Sign.FILE, MapSigns.GREEN, t("log"), how.chosen() ? t("{0} at most", BoxWords.whole(MOST)) : BoxWords.whole(0))
                .over(t("then"))),
                List.of(Tie.of(MapSigns.AMBER), Tie.of(FineSigns.VIOLET)));
    }

    @Override
    protected Moment done(YardJobs.Outcome outcome) {
        return desk.moment(Moment.What.CHANGED, box, how.chosen() ? t("log limited") : t("log emptied"), 0);
    }

    @Override
    protected String told(YardJobs.Outcome outcome) {
        return box.called() + "  ·  " + (how.chosen() ? t("log limited") : t("log emptied"))
                + (size > 0 ? "  ·  " + t("{0} freed", BoxWords.size(size)) : "");
    }
}
