package com.kubo.ui.github.file;

import com.kubo.github.file.Workflow;
import com.kubo.github.file.Workflow.Job;
import com.kubo.github.file.Workflow.Start;
import com.kubo.github.file.Workflow.Step;
import com.kubo.ui.ClickMap;
import com.kubo.ui.FineSigns;
import com.kubo.ui.drawn.Crate;
import com.kubo.ui.github.file.FlowHands.View;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Where each thing of a workflow stands: what starts it on the left, then its jobs, those that wait for others on their right. */
final class FlowPlan {

    static final double LEFT = 60;
    static final double STARTS = 158;
    static final double GAP = 38;
    static final double HEAD = 48;
    static final double ROW = 18;
    /** One more line under what it runs on. */
    static final double WHEN = 16;
    static final double PLACE = 22;
    private static final double LEAST = 166;
    private static final double MOST = 380;
    private static final double BETWEEN = 24;

    /** @param said what it is called, on one line or two */
    record Row(Step step, double y, double tall, List<String> said) {
    }

    /** @param more how many steps it has that are not drawn */
    record Box(Job job, int turn, double x, double y, double wide, double tall, List<Row> rows, int more) {
        double hook() {
            return y + 21;
        }
    }

    /** What a job gets of its height: how many of its steps are drawn, and how wide they may be. */
    private record Room(int most, double wide, String chosen, View view) {
    }

    record Chip(Start start, List<String> said, double y, double tall) {
        double middle() {
            return y + tall / 2;
        }
    }

    /** One job waits for another. */
    record Lead(Box from, Box to, double[] points) {
    }

    final List<Chip> chips = new ArrayList<>();
    final List<Box> boxes = new ArrayList<>();
    final List<Lead> leads = new ArrayList<>();
    /** Where those that start it come together. */
    double bus;
    double wide;
    double tall;
    /** The place of one more job. */
    double moreX;
    double moreY;
    double moreWide;

    private FlowPlan() {
    }

    /** @param chosen the job that is looked at: all its steps are drawn */
    static FlowPlan of(View view, double w, double h, double top, String chosen) {
        FlowPlan its = new FlowPlan();
        Workflow flow = view.flow();
        double at = top + 10;
        for (Start one : flow.starts()) {
            List<String> said = new ArrayList<>();
            for (String line : FlowWords.held(one)) {
                said.addAll(ClickMap.wrapped(line, FineSigns.SMALLEST, STARTS - 38, 2, " /,"));
            }
            said = said.size() > 5 ? new ArrayList<>(said.subList(0, 5)) : said;
            double tall = 26 + said.size() * 15 + (said.isEmpty() ? 0 : 3);
            its.chips.add(new Chip(one, said, at, tall));
            at += tall + 10;
        }
        its.bus = LEFT + STARTS + GAP / 2;
        Map<String, Integer> turns = flow.turns();
        int columns = 1 + turns.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        double from = LEFT + STARTS + GAP;
        double room = w - 8 - from;
        double each = Math.max(LEAST, Math.min(MOST, (room - (columns - 1) * GAP) / columns));
        double limit = Math.max(h - top - 30, 360) * 1.15;
        int most = Integer.MAX_VALUE;
        for (int tried : new int[]{Integer.MAX_VALUE, 8, 5, 3, 0}) {
            most = tried;
            double longest = 0;
            for (int column = 0; column < columns; column++) {
                int its1 = column;
                Room few = new Room(most, each, chosen, view);
                double sum = flow.jobs().stream().filter(one -> turns.get(one.key()) == its1).mapToDouble(one -> tall(one, few) + between(few)).sum();
                longest = Math.max(longest, sum);
            }
            if (longest <= limit || flow.jobs().size() == 1) {
                break;
            }
        }
        Room given = new Room(most, each, chosen, view);
        Map<String, Box> known = new HashMap<>();
        double end = at;
        for (int column = 0; column < columns; column++) {
            int turn = column;
            List<Job> here = new ArrayList<>(flow.jobs().stream().filter(one -> turns.get(one.key()) == turn).toList());
            // Each stands about as high as the ones it waits for.
            here.sort(Comparator.comparingDouble(one -> one.needs().stream().filter(known::containsKey).mapToDouble(name -> known.get(name).y())
                    .average().orElse(0)));
            double y = top + 10;
            for (Job one : here) {
                Box box = its.box(one, turn, from + column * (each + GAP), y, given);
                known.put(one.key(), box);
                its.boxes.add(box);
                y += box.tall() + between(given);
            }
            if (column == columns - 1) {
                its.moreX = from + column * (each + GAP);
                its.moreY = y;
                its.moreWide = each;
                y += 34;
            }
            end = Math.max(end, y);
        }
        its.wide = from + columns * each + (columns - 1) * GAP + 8;
        its.tall = end + 16;
        its.lead(flow, known, top);
        return its;
    }

    private static double between(Room room) {
        return room.most() == 0 ? 15 : BETWEEN;
    }

    private static double tall(Job job, Room room) {
        List<Row> rows = rows(job, room, 0);
        double steps = rows.stream().mapToDouble(Row::tall).sum();
        boolean more = !rows.isEmpty() && rows.size() < job.steps().size();
        return HEAD + lines(job) * WHEN + steps + (more ? ROW : 0) + (job.environment().isEmpty() ? 0 : PLACE) + (rows.isEmpty() ? 0 : 7);
    }

    private static List<Row> rows(Job job, Room room, double from) {
        List<Step> shown = job.steps();
        if (!job.key().equals(room.chosen()) && shown.size() > room.most()) {
            // Those with something wrong are drawn before the others.
            shown = shown.stream().sorted(Comparator.comparing((Step one) -> room.view().of(job, one).isEmpty())).limit(room.most())
                    .sorted(Comparator.comparingInt(Step::index)).toList();
        }
        List<Row> rows = new ArrayList<>();
        double at = from;
        for (Step one : shown) {
            double wide = room.wide() - 23 - Crate.DOOR - 9 - (one.used().isEmpty() ? 0 : 18) - (room.view().of(job, one).isEmpty() ? 0 : 15);
            List<String> said = ClickMap.wrapped(FlowWords.step(one), FineSigns.SAID, wide, 2, " /-");
            double tall = said.size() > 1 ? ROW + 14 : ROW;
            rows.add(new Row(one, at, tall, said));
            at += tall;
        }
        return rows;
    }

    /** Those it has between what it runs on and its steps: the containers beside it, and when it is done at all. */
    private static int lines(Job job) {
        return (job.services().isEmpty() ? 0 : 1) + (FlowWords.when(job.when()).isEmpty() ? 0 : 1);
    }

    private Box box(Job job, int turn, double x, double y, Room room) {
        List<Row> rows = rows(job, room, y + HEAD + lines(job) * WHEN);
        return new Box(job, turn, x, y, room.wide(), tall(job, room), rows, job.steps().size() - rows.size());
    }

    private void lead(Workflow flow, Map<String, Box> known, double top) {
        int over = 0;
        for (Box to : boxes) {
            for (String name : to.job().needs()) {
                Box from = known.get(name);
                // One that is waited for by another of them already says nothing more.
                boolean told = to.job().needs().stream().anyMatch(one -> !one.equals(name) && flow.waits(one, name));
                if (from == null || told || from.turn() >= to.turn()) {
                    continue;
                }
                double x1 = from.x() + from.wide();
                double x2 = to.x() - 5;
                double turn = to.x() - GAP / 2;
                double y1 = from.hook();
                double y2 = to.hook();
                if (to.turn() - from.turn() == 1) {
                    leads.add(new Lead(from, to, y1 == y2 ? new double[]{x1, y1, x2, y2} : new double[]{x1, y1, turn, y1, turn, y2, x2, y2}));
                } else {
                    // It goes over what stands between them.
                    double lane = top - 2 - 5 * (over++ % 3);
                    double out = x1 + GAP / 2 - 7;
                    leads.add(new Lead(from, to, new double[]{x1, y1 + 8, out, y1 + 8, out, lane, turn - 7, lane, turn - 7, y2, x2, y2}));
                }
            }
        }
    }
}
