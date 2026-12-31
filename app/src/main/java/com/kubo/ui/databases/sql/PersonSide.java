package com.kubo.ui.databases.sql;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.Db;
import com.kubo.databases.sql.SqlPeople;
import com.kubo.databases.sql.SqlPeople.Right;
import com.kubo.databases.sql.SqlTalk.Person;
import com.kubo.docker.ReadyMade;
import com.kubo.i18n.Words;
import com.kubo.ui.FineSigns;
import com.kubo.ui.drawn.PartRows;
import com.kubo.ui.look.Worn;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/** One person the server lets in: what they may do in each database, their password, and what takes them away. */
public final class PersonSide extends PartRows<PersonSide.Part> {

    enum Part { RIGHTS, PASSWORD, DELETE }

    public interface Hands {
        void give(Person its, String base, Right right);

        void password(Person its, String password);

        void delete(Person its);

        void clip(String words);
    }

    private SqlRoom room;
    private Person its;
    private String fresh = "";
    private Hands hands;

    public void setHands(Hands hands) {
        this.hands = hands;
    }

    public void show(SqlRoom room, Person person) {
        boolean other = !PeopleMap.same(its, person);
        this.room = room;
        its = person;
        if (other) {
            fresh = "";
            show(List.of(Part.values()), Part.RIGHTS);
        }
        refresh();
    }

    private List<Db.Database> bases() {
        return room.bases().stream().filter(one -> !one.system()).toList();
    }

    @Override
    protected Told told(Part part) {
        return switch (part) {
            case RIGHTS -> new Told(Words.context("sql", "may"), its.all() ? t("everything, everywhere") : said(), "", true);
            case PASSWORD -> new Told(t("password"), "", "", its.enters());
            case DELETE -> new Told(t("delete"), "", "", true);
        };
    }

    private String said() {
        Map<Right, Integer> all = new LinkedHashMap<>();
        bases().forEach(one -> all.merge(SqlPeople.of(its, one.name()), 1, Integer::sum));
        all.remove(Right.NOTHING);
        return all.isEmpty() ? t("nothing") : String.join(", ", all.entrySet().stream()
                .map(one -> PeopleMap.said(one.getKey()) + " " + one.getValue()).toList());
    }

    @Override
    protected List<Node> inside(Part part) {
        List<Node> all = new ArrayList<>();
        switch (part) {
            case RIGHTS -> {
                if (its.all()) {
                    return List.of();
                }
                for (Db.Database one : bases()) {
                    Right now = SqlPeople.of(its, one.name());
                    Label name = quiet(one.name());
                    name.setMinWidth(0);
                    HBox.setHgrow(name, Priority.ALWAYS);
                    name.setMaxWidth(Double.MAX_VALUE);
                    if (its.rights().getOrDefault(one.name(), "").equals("owner")) {
                        all.add(line(name, chip(t("its owner"), FineSigns.VIOLET, 0, () -> { })));
                        continue;
                    }
                    Pick pick = new Pick(Arrays.stream(Right.values()).map(PeopleMap::said).toList(), PeopleMap.said(now), "", chosen -> {
                        for (Right right : Right.values()) {
                            if (PeopleMap.said(right).equals(chosen) && right != now) {
                                hands.give(its, one.name(), right);
                            }
                        }
                    });
                    Worn.style(pick, "-fx-text-fill: " + com.kubo.ui.KuboCard.hex(PeopleMap.ink(now)) + ";");
                    all.add(line(name, pick));
                }
            }
            case PASSWORD -> {
                if (fresh.isEmpty()) {
                    fresh = ReadyMade.secret();
                }
                all.add(line(field("person-password", fresh, "", 0, now -> fresh = now), word(t("copy"), () -> hands.clip(fresh))));
                all.add(line(gap(), com.kubo.ui.Sheet.link(t("change it"), () -> {
                    if (!fresh.isBlank()) {
                        hands.password(its, fresh);
                    }
                })));
            }
            case DELETE -> all.add(line(gap(), com.kubo.ui.Sheet.link(t("delete {0}", its.name()), () -> hands.delete(its))));
        }
        return List.of(new VBox(8, all.toArray(Node[]::new)));
    }

    @Override
    protected Node last() {
        return null;
    }

    @Override
    protected void rest() {
        // Nothing is sent before it is clicked.
    }
}
