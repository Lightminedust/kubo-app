package com.kubo.ui.servers;

import static com.kubo.i18n.Words.t;

import com.kubo.monitor.Serving;
import com.kubo.ui.FactTable;
import javafx.scene.Cursor;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntConsumer;

/**
 * What listens on a server, or on several that do the same: a line per program with its ports, by what they are for.
 * What only the server itself reaches comes after, under a title that says it once. A port leads to what is known of it.
 */
final class Listens {

    /**
     * A port something waits on.
     *
     * @param name  what holds it, empty when nothing says so
     * @param local true when only the server itself reaches it
     * @param where the one address it answers at, empty when there are several or nobody read them
     */
    record Heard(String name, Family family, int port, boolean local, String where) {
    }

    /** A program and those of its ports that are reached the same way. */
    record Line(String name, boolean local, String where, List<Serving.Run> ports) {
    }

    private Listens() {
    }

    /** What these programs wait on. */
    static List<Heard> heard(List<Serving.Program> programs) {
        return programs.stream().flatMap(one -> one.ports().stream().map(port -> new Heard(one.name(), Family.of(one),
                port.number(), port.local(), ""))).toList();
    }

    /** What others reach first, then by what it is for, then by the first port. */
    static List<Line> lines(List<Heard> all) {
        record Way(boolean local, Family family, String name, String where) {
        }
        Map<Way, List<Serving.Port>> together = new LinkedHashMap<>();
        all.stream().sorted(Comparator.comparingInt(Heard::port)).forEach(one -> together.computeIfAbsent(new Way(
                one.local(), one.family(), one.name(), one.where()), way -> new ArrayList<>())
                .add(new Serving.Port(one.port(), one.local())));
        return together.entrySet().stream().sorted(Comparator.comparing((Map.Entry<Way, List<Serving.Port>> one) ->
                        one.getKey().local()).thenComparing(one -> one.getKey().family()))
                .map(one -> new Line(one.getKey().name(), one.getKey().local(), one.getKey().where(),
                        Serving.runs(one.getValue()))).toList();
    }

    /**
     * These lines one under another.
     *
     * @param pick what a port leads to, or null when it is on several servers
     */
    static FactTable table(List<Heard> all, IntConsumer pick) {
        FactTable table = new FactTable();
        boolean local = false;
        for (Line line : lines(all)) {
            if (line.local() && !local) {
                table.title(t("local only"));
                local = true;
            }
            FlowPane ports = ports(line.ports(), pick);
            if (!line.where().isEmpty()) {
                Label where = FactTable.value(line.where());
                FactTable.quiet(List.of(where));
                ports.getChildren().add(where);
            }
            table.add(line.name().isEmpty() ? t("unknown") : Contents.brief(line.name()), ports);
        }
        return table;
    }

    /** Ports side by side, each leading to itself; of several written together, to the first. */
    static FlowPane ports(List<Serving.Run> runs, IntConsumer pick) {
        FlowPane all = new FlowPane(12, 4);
        for (Serving.Run run : runs) {
            Label port = FactTable.value(run.words());
            if (run.local()) {
                FactTable.quiet(List.of(port));
            }
            if (pick != null) {
                port.setCursor(Cursor.HAND);
                port.setOnMouseClicked(event -> pick.accept(run.from()));
            }
            all.getChildren().add(port);
        }
        return all;
    }
}
