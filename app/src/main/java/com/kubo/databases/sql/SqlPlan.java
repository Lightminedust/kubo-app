package com.kubo.databases.sql;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kubo.databases.Db.Engine;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * How a database goes about a question: what it reads first, and what it does with it.
 *
 * @param took  in milliseconds, -1 when it was not run
 * @param first what gives the answer; what it is made from hangs under it
 */
public record SqlPlan(Step first, double took) {

    /**
     * One step.
     *
     * @param table what it reads, empty when it reads what comes from others
     * @param index by which index, empty for none
     * @param whole whether it goes through a whole table
     * @param rows  how many rows come out of it: measured when it was run, else as it is thought
     * @param guess how many it was thought to give, -1 when that is all there is
     * @param cost  its own share of all the work, from 0 to 1
     * @param took  its own milliseconds, -1 when it was not run
     * @param on    what it keeps or joins by
     */
    public record Step(String does, String table, String index, boolean whole, double rows, double guess, double cost, double took, String on,
                       List<Step> from) {
        public Step {
            from = List.copyOf(from);
        }

        private Step share(double all) {
            return new Step(does, table, index, whole, rows, guess, all <= 0 ? 0 : cost / all, took, on,
                    from.stream().map(one -> one.share(all)).toList());
        }

        private Step named(Map<String, String> names) {
            return new Step(does, names.getOrDefault(table, table), index, whole, rows, guess, cost, took, on,
                    from.stream().map(one -> one.named(names)).toList());
        }

        private double total() {
            return cost + from.stream().mapToDouble(Step::total).sum();
        }
    }

    /** MySQL calls a table by the name the query gives it. @param names the real one of each */
    public SqlPlan named(Map<String, String> names) {
        return new SqlPlan(first.named(names), took);
    }

    private static final ObjectMapper JSON = new ObjectMapper();

    static SqlPlan of(Engine engine, String text) {
        try {
            JsonNode root = JSON.readTree(text);
            Step first;
            double took = -1;
            if (engine == Engine.POSTGRES) {
                JsonNode one = root.isArray() ? root.path(0) : root;
                took = one.has("Execution Time") ? one.path("Execution Time").asDouble() : -1;
                first = postgres(one.path("Plan"));
            } else {
                first = mysql("", root.path("query_block"));
            }
            return new SqlPlan(first.share(first.total()), took);
        } catch (IOException notJson) {
            throw new IllegalStateException(text.strip().lines().findFirst().orElse(""), notJson);
        }
    }

    private static Step postgres(JsonNode node) {
        List<Step> from = new ArrayList<>();
        node.path("Plans").forEach(one -> from.add(postgres(one)));
        boolean ran = node.has("Actual Rows");
        double loops = Math.max(1, node.path("Actual Loops").asDouble(1));
        double below = 0;
        for (JsonNode one : node.path("Plans")) {
            below += ran ? one.path("Actual Total Time").asDouble() * Math.max(1, one.path("Actual Loops").asDouble(1))
                    : one.path("Total Cost").asDouble();
        }
        double took = ran ? Math.max(0, node.path("Actual Total Time").asDouble() * loops - below) : -1;
        double own = ran ? took : Math.max(0, node.path("Total Cost").asDouble() - below);
        String does = node.path("Node Type").asText();
        String on = "";
        for (String key : List.of("Index Cond", "Hash Cond", "Merge Cond", "Recheck Cond", "Join Filter", "Filter", "Sort Key", "Group Key")) {
            JsonNode its = node.path(key);
            if (!its.isMissingNode()) {
                List<String> all = new ArrayList<>();
                its.forEach(one -> all.add(one.asText()));
                on = its.isArray() ? String.join(", ", all) : its.asText();
                break;
            }
        }
        return new Step(does, node.path("Relation Name").asText(""), node.path("Index Name").asText(""), does.equals("Seq Scan"),
                ran ? node.path("Actual Rows").asDouble() * loops : node.path("Plan Rows").asDouble(),
                ran ? node.path("Plan Rows").asDouble() * loops : -1, own, took, on, from);
    }

    /** MySQL and MariaDB name what they do by the key it hangs under. */
    private static Step mysql(String does, JsonNode node) {
        List<Step> from = new ArrayList<>();
        JsonNode table = node.path("table");
        node.fields().forEachRemaining(one -> {
            if (one.getKey().equals("nested_loop") || one.getKey().equals("query_specifications")) {
                one.getValue().forEach(its -> from.add(mysql(one.getKey(), its)));
            } else if (one.getValue().isObject() && !one.getKey().equals("cost_info") && !one.getKey().equals("table")) {
                from.add(mysql(one.getKey(), one.getValue()));
            }
        });
        if (table.isMissingNode()) {
            if (from.size() == 1 && does.isEmpty()) {
                return from.get(0);
            }
            String said = from.stream().anyMatch(one -> !one.table().isEmpty()) && from.size() > 1 ? "nested loop"
                    : does.replace('_', ' ').replace(" operation", "");
            return new Step(said.isEmpty() ? "result" : said, "", "", false, node.path("cost_info").path("rows").asDouble(-1), -1, 0, -1, "", from);
        }
        JsonNode cost = table.path("cost_info");
        double own = cost.path("read_cost").asDouble(0) + cost.path("eval_cost").asDouble(0);
        String way = table.path("access_type").asText("");
        double rows = table.path("rows_produced_per_join").asDouble(table.path("rows").asDouble(table.path("rows_examined_per_scan").asDouble(-1)));
        Step its = new Step(way.equals("ALL") ? "full scan" : way.isEmpty() ? "scan" : way, table.path("table_name").asText(""),
                table.path("key").asText(""),
                way.equals("ALL"), rows, -1, own > 0 ? own : table.path("rows").asDouble(1), -1, table.path("attached_condition").asText(""), from);
        return does.isEmpty() || does.equals("nested_loop") ? its : new Step(does.replace('_', ' ').replace(" operation", ""), "", "", false, rows,
                -1, 0, -1, "",
                List.of(its));
    }
}
