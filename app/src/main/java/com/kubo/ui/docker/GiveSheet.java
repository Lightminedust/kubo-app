package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.Remake;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.Moment;
import com.kubo.ui.FineSigns;
import com.kubo.ui.docker.YardStrip.Sign;
import com.kubo.ui.docker.YardStrip.Stop;
import com.kubo.ui.docker.YardStrip.Tie;
import java.util.List;

/** One more folder of the server for a container, or a volume of its own. */
final class GiveSheet extends MakeSheet {

    private final Segments<Boolean> kind;
    private final Field source = Field.text(null, "/srv/…", "");
    private final Field at = Field.text(null, "/data", "");
    private final Segments<Boolean> writes;

    GiveSheet(YardDesk desk, Box box) {
        super(desk, box, t("give more to {0}", box.called()), t("give"));
        kind = new Segments<>(List.of(new Cell<>(true, t("a folder of the server")), new Cell<>(false, t("a volume"))), true, folder -> {
            source.input().setPromptText(folder ? "/srv/…" : t("a name"));
            planned();
        });
        section(t("what"), kind);
        section(t("which"), source);
        section(t("seen in it at"), at);
        writes = new Segments<>(List.of(new Cell<>(true, t("read and write")), new Cell<>(false, t("read only"))), true, value -> planned());
        section(t("it may"), writes);
        source.input().textProperty().addListener((observable, before, now) -> planned());
        at.input().textProperty().addListener((observable, before, now) -> planned());
        begin();
    }

    private String from() {
        String its = source.text().strip();
        return its.length() > 1 && its.endsWith("/") ? its.substring(0, its.length() - 1) : its;
    }

    private String into() {
        return at.text().strip();
    }

    @Override
    protected List<Remake.Wish> wishes() {
        return from().isEmpty() || into().isEmpty() || !refusal().isEmpty() ? List.of() : List.of(new Remake.Give(from(), into(), !writes.chosen()));
    }

    @Override
    protected String refusal() {
        if (!from().isEmpty()) {
            if (kind.chosen() && !from().matches("/[^:]*")) {
                return t("a folder starts with /");
            }
            if (!kind.chosen() && !from().matches("[A-Za-z0-9][A-Za-z0-9_.-]+")) {
                return t("letters, digits, . _ and - only");
            }
        }
        if (!into().isEmpty() && !into().matches("/[^:]+")) {
            return t("a place in it starts with /");
        }
        return box.facts().mounts().stream().anyMatch(one -> one.destination().equals(into())) ? t("something is at {0} already", into()) : "";
    }

    @Override
    protected String note() {
        return t("made again, cut while it starts");
    }

    @Override
    protected void draw() {
        String name = from().isEmpty() ? "?" : from().substring(from().lastIndexOf('/') + 1);
        strip.show(List.of(Stop.of(kind.chosen() ? Sign.FOLDER : Sign.DISC, FineSigns.VIOLET, name.isEmpty() ? "/" : name,
                writes.chosen() ? "" : t("read only")),
                Stop.box(BoxWords.colour(box), box.called(), into(), BoxWords.share(desk.yard(), box))), List.of(Tie.of(FineSigns.VIOLET)));
    }

    @Override
    protected Moment done(YardJobs.Outcome outcome) {
        return desk.moment(Moment.What.CHANGED, box, t("given {0}", from()), 0);
    }

    @Override
    protected String told(YardJobs.Outcome outcome) {
        return box.called() + "  ·  " + t("given {0}", from());
    }

    /** Only for the previews. */
    void typeForPreview(String from, String into) {
        source.input().setText(from);
        at.input().setText(into);
    }
}
