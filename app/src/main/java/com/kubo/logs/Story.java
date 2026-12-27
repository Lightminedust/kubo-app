package com.kubo.logs;

import com.kubo.logs.Deed.Sort;
import com.kubo.logs.SessionHistory.Command;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A session told as what happened in it: a line for each thing done, the readings between two of them folded in one, and the
 * moments the server did not answer.
 */
public final class Story {

    /** One line of it. */
    public sealed interface Row permits Head, Did, Reads, Silent {
        /** When it began. */
        Instant at();
    }

    /**
     * Where a session begins, or a screen when they are told apart.
     *
     * @param path   the session's, or null for a screen
     * @param name   who was connected, or the screen
     * @param figure how many things were done, or how many times it asked
     */
    public record Head(Path path, String name, Instant at, Instant end, int figure, int other) implements Row {
    }

    /** Something done, once or several times in a row. */
    public record Did(Deed deed, List<Command> runs) implements Row {
        public Did {
            runs = List.copyOf(runs);
        }

        public Command first() {
            return runs.getFirst();
        }

        public Command last() {
            return runs.getLast();
        }

        @Override
        public Instant at() {
            return last().at();
        }

        public int failures() {
            return (int) runs.stream().filter(run -> !run.success()).count();
        }

        public boolean asRoot() {
            return runs.stream().anyMatch(Command::asRoot);
        }

        public boolean typed() {
            return runs.stream().anyMatch(Command::byHand);
        }

        public long averageMs() {
            return Math.round(runs.stream().mapToLong(Command::durationMs).average().orElse(0));
        }
    }

    /** What was read between two things done. */
    public record Reads(List<Command> runs) implements Row {
        public Reads {
            runs = List.copyOf(runs);
        }

        @Override
        public Instant at() {
            return runs.getLast().at();
        }

        /** The same readings together, the most asked first. */
        public List<Did> kinds() {
            Map<String, List<Command>> by = new LinkedHashMap<>();
            for (Command run : runs) {
                by.computeIfAbsent(Deeds.of(run.command()).object() + "\n" + run.origin(), any -> new ArrayList<>()).add(run);
            }
            return by.values().stream().map(some -> new Did(Deeds.of(some.getFirst().command()), some))
                    .sorted(Comparator.comparingInt((Did one) -> one.runs().size()).reversed()).toList();
        }
    }

    /** The server was asked and did not answer. */
    public record Silent(List<Command> runs) implements Row {
        public Silent {
            runs = List.copyOf(runs);
        }

        @Override
        public Instant at() {
            return runs.getFirst().at();
        }

        public Duration length() {
            Command last = runs.getLast();
            return Duration.between(at(), last.at().plusMillis(last.durationMs()));
        }
    }

    /** The same thing asked again after this long is told again. */
    private static final Duration APART = Duration.ofMinutes(10);

    private Story() {
    }

    /** True for what has a line of its own: what may have changed the server, and whatever somebody typed. */
    public static boolean tells(Command command) {
        return command.byHand() || Deeds.of(command.command()).acts();
    }

    /** True for something done that did not work. A reading that ends badly has only found nothing. */
    public static boolean failed(Command command) {
        return !command.success() && (command.ran() || Deeds.of(command.command()).acts()) && tells(command);
    }

    /** @param commands in the order they ran. Gives back the lines in the same order. */
    public static List<Row> of(List<Command> commands) {
        List<Row> rows = new ArrayList<>();
        List<Command> reads = new ArrayList<>();
        List<Command> silent = new ArrayList<>();
        // The thing done just before, as long as only readings came since.
        int before = -1;
        for (Command command : commands) {
            boolean tells = tells(command);
            if (!command.ran() && !tells) {
                flush(rows, reads);
                silent.add(command);
                continue;
            }
            if (!silent.isEmpty()) {
                rows.add(new Silent(silent));
                silent.clear();
            }
            if (!tells) {
                reads.add(command);
                continue;
            }
            Did last = before >= 0 ? (Did) rows.get(before) : null;
            if (last != null && last.last().command().equals(command.command()) && last.last().origin().equals(command.origin())
                    && last.last().success() == command.success() && Duration.between(last.last().at(), command.at()).compareTo(APART) < 0) {
                List<Command> runs = new ArrayList<>(last.runs());
                runs.add(command);
                rows.set(before, new Did(last.deed(), runs));
                continue;
            }
            flush(rows, reads);
            rows.add(new Did(Deeds.of(command.command()), List.of(command)));
            before = rows.size() - 1;
        }
        if (!silent.isEmpty()) {
            rows.add(new Silent(silent));
        }
        flush(rows, reads);
        return rows;
    }

    private static void flush(List<Row> rows, List<Command> reads) {
        if (!reads.isEmpty()) {
            rows.add(new Reads(reads));
            reads.clear();
        }
    }

    /** Each command once with how often it ran, by the screen that sent it: the one that asks most first, and in it the same. */
    public static List<Row> once(List<Command> commands) {
        List<Row> rows = new ArrayList<>();
        String screen = null;
        List<CommandGroup> groups = CommandGroup.of(commands);
        for (CommandGroup group : groups) {
            if (!group.origin().equals(screen)) {
                screen = group.origin();
                String its = screen;
                List<CommandGroup> all = groups.stream().filter(one -> one.origin().equals(its)).toList();
                rows.add(new Head(null, screen, group.first(), group.last(), all.stream().mapToInt(CommandGroup::count).sum(), all.size()));
            }
            rows.add(new Did(Deeds.of(group.command()), group.runs()));
        }
        return rows;
    }

    /** One thing that was touched, with every time it was. */
    public record Thing(String object, Sort sort, List<Command> runs) {
        public int failures() {
            return (int) runs.stream().filter(Story::failed).count();
        }
    }

    /** What was touched, the most often first. */
    public static List<Thing> things(List<Command> acts) {
        Map<String, List<Command>> by = new LinkedHashMap<>();
        Map<String, Sort> sorts = new LinkedHashMap<>();
        for (Command command : acts) {
            Deed deed = Deeds.of(command.command());
            if (deed.acts() && !deed.object().isEmpty() && deed.sort() != Sort.RUN) {
                by.computeIfAbsent(deed.object(), any -> new ArrayList<>()).add(command);
                sorts.putIfAbsent(deed.object(), deed.sort());
            }
        }
        return by.entrySet().stream().map(one -> new Thing(one.getKey(), sorts.get(one.getKey()), one.getValue()))
                .sorted(Comparator.comparingInt((Thing thing) -> thing.runs().size()).reversed()).toList();
    }
}
