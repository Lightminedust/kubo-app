package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.Jobs;
import com.kubo.docker.Remake;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.DockerDisk;
import com.kubo.model.docker.Moment;
import com.kubo.model.docker.Mount;
import com.kubo.ui.MapSigns;
import com.kubo.ui.docker.YardStrip.Sign;
import com.kubo.ui.docker.YardStrip.Stop;
import com.kubo.ui.docker.YardStrip.Tie;
import java.util.List;

/** Data in a volume nobody named go into one that has a name: the next container finds them again. */
final class NameSheet extends MakeSheet {

    private final Mount mount;
    private final Field name;

    NameSheet(YardDesk desk, Box box, Mount mount) {
        super(desk, box, t("name the data of {0}", box.called()), t("give it a name"));
        this.mount = mount;
        name = Field.text(null, "", (box.called() + "-data").toLowerCase(java.util.Locale.ROOT));
        section(t("name"), name);
        name.input().textProperty().addListener((observable, before, now) -> planned());
        begin();
    }

    private String called() {
        return name.text().strip();
    }

    @Override
    protected List<Remake.Wish> wishes() {
        return called().isEmpty() || !refusal().isEmpty() ? List.of() : List.of(new Remake.Name(mount.volume(), mount.destination(), called()));
    }

    @Override
    protected String refusal() {
        if (called().isEmpty()) {
            return "";
        }
        if (!called().matches("[A-Za-z0-9][A-Za-z0-9_.-]+")) {
            return t("letters, digits, . _ and - only");
        }
        String whole = box.stack().isEmpty() ? called() : box.stack() + "_" + called();
        return desk.yard().disk().volumes().stream().map(DockerDisk.Volume::name).anyMatch(whole::equals) ? t("{0} is there already", whole) : "";
    }

    @Override
    protected String note() {
        return t("stopped while its data are copied");
    }

    @Override
    protected void draw() {
        long size = desk.yard().size(mount.volume());
        strip.show(List.of(Stop.box(BoxWords.colour(box), box.called(), mount.destination(), BoxWords.share(desk.yard(), box)),
                Stop.of(Sign.DISC, MapSigns.AMBER, t("nameless data"), size > 0 ? BoxWords.size(size) : ""),
                Stop.of(Sign.DISC, MapSigns.GREEN, called().isEmpty() ? "?" : called(), "")),
                List.of(Tie.of(MapSigns.AMBER), Tie.dashed(MapSigns.GREEN)));
    }

    @Override
    protected int tie(Jobs.Told told) {
        return told.step() == Jobs.Step.COPY || told.step() == Jobs.Step.FILL ? 1 : -1;
    }

    @Override
    protected Moment done(YardJobs.Outcome outcome) {
        return desk.moment(Moment.What.CHANGED, box, t("data named {0}", called()), 0);
    }

    @Override
    protected String told(YardJobs.Outcome outcome) {
        String cut = JobWords.cut(outcome.away());
        return box.called() + "  ·  " + t("data named {0}", called()) + (cut.isEmpty() ? "" : "  ·  " + cut);
    }
}
