package com.kubo.ui.databases.sql;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.Db.Engine;
import com.kubo.databases.sql.SqlTalk.Setting;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import com.kubo.ui.drawn.PartRows;
import com.kubo.ui.look.Worn;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/** The settings of the server that matter most, by what they are about, and any other by its name. */
final class ServerSide extends PartRows<ServerSide.Part> {

    enum Part { MEMORY, PLACES, WRITING, WATCHING, OTHERS }

    interface Hands {
        void set(Setting its, String value);

        /** Where it is told what it is started with. */
        void home();
    }

    private static final Map<Part, List<String>> POSTGRES = Map.of(Part.MEMORY, List.of("shared_buffers", "work_mem", "maintenance_work_mem",
            "effective_cache_size"), Part.PLACES, List.of("max_connections", "statement_timeout", "idle_in_transaction_session_timeout",
            "lock_timeout"),
            Part.WRITING, List.of("synchronous_commit", "max_wal_size", "checkpoint_timeout", "wal_level", "autovacuum"), Part.WATCHING, List.of(
                    "log_min_duration_statement", "log_connections", "log_lock_waits", "track_io_timing"));
    private static final Map<Part, List<String>> MYSQL = Map.of(Part.MEMORY, List.of("innodb_buffer_pool_size", "tmp_table_size", "sort_buffer_size",
            "join_buffer_size"), Part.PLACES, List.of("max_connections", "wait_timeout", "max_allowed_packet", "innodb_lock_wait_timeout"),
            Part.WRITING, List.of("innodb_flush_log_at_trx_commit", "sync_binlog", "log_bin", "binlog_expire_logs_seconds"), Part.WATCHING, List.of(
                    "slow_query_log", "long_query_time", "log_queries_not_using_indexes", "performance_schema"));
    private static final Pattern SIZE = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*([kKmMgGtT])(?:i?[bBoO])?");

    private Engine engine = Engine.POSTGRES;
    private Map<String, Setting> all = Map.of();
    private String looked = "";
    private Hands hands;
    private final Map<String, String> typed = new LinkedHashMap<>();

    void setHands(Hands hands) {
        this.hands = hands;
    }

    /** @param settings null while they are read */
    void show(Engine engine, List<Setting> settings) {
        this.engine = engine;
        Map<String, Setting> its = new LinkedHashMap<>();
        if (settings != null) {
            settings.forEach(one -> its.put(one.name(), one));
        }
        boolean first = all.isEmpty() && !its.isEmpty();
        all = its;
        typed.clear();
        if (first || empty()) {
            show(List.of(Part.values()), Part.MEMORY);
        }
        refresh();
    }

    private List<Setting> of(Part part) {
        if (part == Part.OTHERS) {
            String its = looked.toLowerCase(Locale.ROOT).strip().replace(' ', '_');
            return its.length() < 2 ? List.of() : all.values().stream().filter(one -> one.name().contains(its)).limit(14).toList();
        }
        return (engine == Engine.POSTGRES ? POSTGRES : MYSQL).get(part).stream().map(all::get).filter(java.util.Objects::nonNull).toList();
    }

    @Override
    protected Told told(Part part) {
        List<Setting> its = of(part);
        String said = its.isEmpty() ? "" : shown(its.get(0));
        boolean waits = its.stream().anyMatch(Setting::waiting);
        return switch (part) {
            case MEMORY -> new Told(t("memory"), said, waits ? WARN : "", !its.isEmpty());
            case PLACES -> new Told(t("connections"), said, waits ? WARN : "", !its.isEmpty());
            case WRITING -> new Told(t("what is written"), "", waits ? WARN : "", !its.isEmpty());
            case WATCHING -> new Told(t("journals"), "", waits ? WARN : "", !its.isEmpty());
            case OTHERS -> new Told(t("all of them"), all.isEmpty() ? "" : String.valueOf(all.size()), "", !all.isEmpty());
        };
    }

    @Override
    protected List<Node> inside(Part part) {
        VBox rows = new VBox(10);
        if (part == Part.OTHERS) {
            rows.getChildren().add(field("setting-find", looked, t("a name, such as {0}", engine == Engine.POSTGRES ? "vacuum" : "timeout"), 0,
                    now -> {
                looked = now;
                once(() -> true);
            }));
        }
        of(part).forEach(one -> rows.getChildren().add(row(one)));
        return List.of(rows);
    }

    private Node row(Setting its) {
        Label name = quiet(its.name());
        name.setMinWidth(0);
        name.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(name, Priority.ALWAYS);
        if (its.own()) {
            Worn.style(name, "-fx-text-fill: #f0f0f5;");
        }
        Node value;
        if (its.started()) {
            // What it is started with counts more than anything it is told from here.
            Label now = quiet(shown(its));
            now.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
            return new VBox(4, line(name, now), line(quiet(t("what it is started with")), Sheet.link(t("change it there"), hands::home)));
        }
        if (its.type().equals("bool")) {
            boolean on = its.value().equalsIgnoreCase("on");
            value = chip(on ? t("on") : t("off"), on ? MapSigns.GREEN : FineSigns.DEAD, 46, () ->
                    hands.set(its, engine == Engine.POSTGRES ? on ? "off" : "on" : on ? "OFF" : "ON"));
        } else if (!its.choices().isEmpty()) {
            value = new Pick(its.choices(), its.value(), "", chosen -> {
                if (!chosen.equals(its.value())) {
                    hands.set(its, chosen);
                }
            });
        } else {
            javafx.scene.control.TextField field = field("setting-" + its.name(), typed.getOrDefault(its.name(), shown(its)), "", 104, now ->
                    typed.put(its.name(), now));
            field.setAlignment(javafx.geometry.Pos.CENTER_RIGHT);
            field.setOnAction(event -> send(its, field.getText()));
            value = field;
        }
        List<Node> all = new ArrayList<>(List.of(line(name, value)));
        if (its.waiting()) {
            Label waits = quiet(t("counts once it starts again"));
            waits.getStyleClass().add(WARN);
            all.add(waits);
        } else if (typed.containsKey(its.name()) && !typed.get(its.name()).strip().equals(shown(its))) {
            all.add(line(gap(), Sheet.link(its.restart() ? t("set it, for its next start") : t("set it"), () -> send(its, typed.get(its.name())))));
        }
        return new VBox(4, all.toArray(Node[]::new));
    }

    private void send(Setting its, String said) {
        String value = said.strip();
        if (!value.isEmpty() && !value.equals(shown(its))) {
            hands.set(its, engine == Engine.POSTGRES ? value.replaceAll("(\\d)\\s+(?=[a-zA-Z])", "$1") : bytes(value));
        }
    }

    /** What it is set to, in the units people use. */
    static String shown(Setting its) {
        if (!its.value().matches("\\d+")) {
            return its.value();
        }
        double figure = Double.parseDouble(its.value());
        double unit = switch (its.unit()) {
            case "8kB" -> 8192;
            case "kB" -> 1024;
            case "MB" -> 1 << 20;
            case "B" -> 1;
            default -> its.unit().isEmpty() && its.name().matches(".*(_size|_packet|_limit|_capacity)$") && figure >= 1024 ? 1 : 0;
        };
        if (unit > 0) {
            double bytes = figure * unit;
            for (String[] one : new String[][]{{"GB", "30"}, {"MB", "20"}, {"kB", "10"}}) {
                double size = Math.pow(2, Integer.parseInt(one[1]));
                if (bytes >= size && bytes % size == 0) {
                    return Math.round(bytes / size) + one[0];
                }
            }
            return its.value() + its.unit();
        }
        if (figure > 0 && List.of("ms", "s", "min").contains(its.unit())) {
            double ms = figure * (its.unit().equals("ms") ? 1 : its.unit().equals("s") ? 1000 : 60_000);
            return ms >= 60_000 && ms % 60_000 == 0 ? Math.round(ms / 60_000) + "min" : ms >= 1000 && ms % 1000 == 0 ? Math.round(ms / 1000) + "s"
                    : Math.round(ms) + "ms";
        }
        return its.value();
    }

    /** 256MB, for a server that only counts in bytes. */
    static String bytes(String said) {
        Matcher size = SIZE.matcher(said);
        return !size.matches() ? said : String.valueOf(Math.round(Double.parseDouble(size.group(1)) * Math.pow(1024, "kmgt".indexOf(size.group(2)
                .toLowerCase(Locale.ROOT)) + 1)));
    }

    @Override
    protected Node last() {
        return null;
    }

    @Override
    protected void rest() {
        // A setting is sent when it is asked for.
    }
}
