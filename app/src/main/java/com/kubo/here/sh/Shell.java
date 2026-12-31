package com.kubo.here.sh;

import com.kubo.here.sh.Node.Redirect;

import java.io.ByteArrayInputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;

/** Runs scripts of sh in Kubo itself, for a computer that has none of what they need. */
public final class Shell {

    /** Where a script goes elsewhere than to its next line. */
    private abstract static class Jump extends RuntimeException {
        Jump(String said) {
            super(said, null, false, false);
        }
    }

    static final class Exit extends Jump {
        final int status;

        Exit(int status) {
            super(null);
            this.status = status & 0xff;
        }
    }

    static final class Back extends Jump {
        final int status;

        Back(int status) {
            super(null);
            this.status = status & 0xff;
        }
    }

    static final class Loop extends Jump {
        final int levels;
        final boolean again;

        Loop(int levels, boolean again) {
            super(null);
            this.levels = levels;
            this.again = again;
        }
    }

    /** A mistake that ends the script. */
    static final class Fault extends Jump {
        Fault(String said) {
            super(said);
        }
    }

    /** A command left to go on by itself. */
    record Job(long number, Future<Integer> end, Run run) {
    }

    /** Where the answer to a script goes on: numbers no program of this computer has. */
    private static final AtomicLong NUMBERS = new AtomicLong(5_000_000);
    private static final Map<Long, Job> JOBS = new ConcurrentHashMap<>();
    /** How long what a script does on its way out may take once it was stopped. */
    private static final int LAST_SECONDS = 10;

    private final World world;
    private final Run run;
    private final Map<String, String> values;
    private final Set<String> exported;
    private final Set<String> fixed;
    private final Map<String, Node> functions;
    private final Map<String, String> traps = new LinkedHashMap<>();
    private final Deque<Map<String, String>> locals = new ArrayDeque<>();
    private final List<Job> jobs = new ArrayList<>();
    private final List<Closeable> opened = new ArrayList<>();
    private final Expansion expansion = new Expansion(this);
    private List<String> args;
    private String name;
    private String folder;
    private Io io;
    /** What was given to be read to the very next command, and to no other. */
    private InputStream given;
    private int status;
    /** Above 0 where a command may fail without ending the script. */
    private int quiet;
    private int depth;
    private long last;
    private final long number;
    int mask = 022;
    boolean stops;
    boolean strict;
    boolean plain;
    boolean keeps;

    public Shell(World world, Run run) {
        this.world = world;
        this.run = run;
        this.values = new HashMap<>(world.environment());
        this.exported = new HashSet<>(values.keySet());
        this.fixed = new HashSet<>();
        this.functions = new HashMap<>();
        this.args = List.of();
        this.name = "sh";
        String home = values.getOrDefault("HOME", "/");
        this.folder = world.disk().there(home) ? home : "/";
        this.number = NUMBERS.incrementAndGet();
        values.put("IFS", " \t\n");
        values.put("PWD", folder);
        values.put("OPTIND", "1");
        exported.add("PWD");
        exported.remove("IFS");
    }

    private Shell(Shell from, Run run) {
        this.world = from.world;
        this.run = run;
        this.values = new HashMap<>(from.values);
        this.exported = new HashSet<>(from.exported);
        this.fixed = new HashSet<>(from.fixed);
        this.functions = new HashMap<>(from.functions);
        this.args = from.args;
        this.name = from.name;
        this.folder = from.folder;
        this.io = from.io;
        this.status = from.status;
        this.quiet = from.quiet;
        this.depth = from.depth;
        this.last = from.last;
        this.number = from.number;
        this.mask = from.mask;
        this.stops = from.stops;
        this.strict = from.strict;
        this.plain = from.plain;
        this.keeps = from.keeps;
    }

    // What the words and the commands ask of it

    World world() {
        return world;
    }

    Run run() {
        return run;
    }

    String folder() {
        return folder;
    }

    void folder(String to) {
        set("OLDPWD", folder);
        folder = to;
        set("PWD", folder);
    }

    String whole(String path) {
        return Disk.whole(folder, path);
    }

    List<String> args() {
        return args;
    }

    void args(List<String> given) {
        args = List.copyOf(given);
    }

    boolean globs() {
        return !plain;
    }

    boolean strict() {
        return strict;
    }

    Map<String, String> traps() {
        return traps;
    }

    List<Job> jobs() {
        return jobs;
    }

    static Job job(long number) {
        return JOBS.get(number);
    }

    int status() {
        return status;
    }

    Io io() {
        return io;
    }

    /** What a variable holds, or null when it is not set. */
    String get(String name) {
        if (name.length() == 1 || Character.isDigit(name.charAt(0))) {
            char c = name.charAt(0);
            switch (c) {
                case '@':
                    return String.join(" ", args);
                case '*':
                    String ifs = values.get("IFS");
                    return String.join(ifs == null ? " " : ifs.isEmpty() ? "" : ifs.substring(0, 1), args);
                case '#':
                    return String.valueOf(args.size());
                case '?':
                    return String.valueOf(status);
                case '$':
                    return String.valueOf(number);
                case '!':
                    return last == 0 ? null : String.valueOf(last);
                case '-':
                    return (stops ? "e" : "") + (plain ? "f" : "") + (strict ? "u" : "") + (keeps ? "C" : "");
                default:
                    if (Character.isDigit(c)) {
                        int at = name.length() > 5 ? 99999 : Integer.parseInt(name);
                        return at == 0 ? this.name : at <= args.size() ? args.get(at - 1) : null;
                    }
            }
        }
        return values.get(name);
    }

    void set(String name, String value) {
        if (fixed.contains(name)) {
            throw new Fault(name + ": is read only");
        }
        values.put(name, value);
    }

    void unset(String name) {
        if (fixed.contains(name)) {
            throw new Fault(name + ": is read only");
        }
        values.remove(name);
        exported.remove(name);
    }

    void export(String name) {
        exported.add(name);
    }

    void fix(String name) {
        fixed.add(name);
    }

    void forget(String function) {
        functions.remove(function);
    }

    boolean isFunction(String name) {
        return functions.containsKey(name);
    }

    /** A variable that takes its value back when the function is over. */
    void local(String name) {
        if (!locals.isEmpty()) {
            Map<String, String> kept = locals.peek();
            if (!kept.containsKey(name)) {
                kept.put(name, values.get(name));
            }
        }
    }

    /** What is told to the commands it calls. */
    Map<String, String> environment() {
        Map<String, String> told = new LinkedHashMap<>();
        for (String one : exported) {
            String value = values.get(one);
            if (value != null) {
                told.put(one, value);
            }
        }
        return told;
    }

    // Scripts

    /** Reads a script and runs it to its end. */
    public int whole(String script, Io streams) {
        io = streams;
        Node all;
        try {
            all = Reader.read(script);
        } catch (Reader.Odd odd) {
            complain(odd.getMessage());
            return 2;
        }
        return whole(all);
    }

    private int whole(Node all) {
        int end;
        try {
            given = all instanceof Node.Simple ? io.in() : null;
            run(all);
            end = status;
        } catch (Exit exit) {
            end = exit.status;
        } catch (Back back) {
            end = back.status;
        } catch (Loop stray) {
            end = 0;
        } catch (Fault | Reader.Odd fault) {
            complain(fault.getMessage());
            end = 2;
        } catch (Run.Stopped stopped) {
            last(143);
            close();
            throw stopped;
        }
        status = end;
        end = leave(end);
        close();
        return end;
    }

    /** What the script asked to be done when it is over. */
    private int leave(int end) {
        String then = traps.remove("EXIT");
        if (then == null || then.isEmpty()) {
            return end;
        }
        quiet = 0;
        try {
            run(Reader.read(then));
        } catch (Exit exit) {
            return exit.status;
        } catch (Back | Loop stray) {
            return end;
        } catch (Fault | Reader.Odd fault) {
            complain(fault.getMessage());
        }
        return end;
    }

    /** The same for a script that was stopped: it still cleans behind it, for a while. */
    private void last(int end) {
        String then = traps.get("EXIT");
        if (then == null || then.isEmpty()) {
            return;
        }
        Run rest = new Run();
        Shell cleaner = new Shell(this, rest);
        cleaner.traps.put("EXIT", then);
        cleaner.io = new Io(InputStream.nullInputStream(), OutputStream.nullOutputStream(), OutputStream.nullOutputStream());
        cleaner.status = end;
        Future<Integer> over = rest.beside(() -> cleaner.leave(end));
        boolean asked = Thread.interrupted();
        try {
            over.get(LAST_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException | TimeoutException | ExecutionException given) {
            rest.stop();
        }
        if (asked) {
            Thread.currentThread().interrupt();
        }
    }

    private void close() {
        io.flush();
        for (Closeable one : opened) {
            shut(one);
        }
        opened.clear();
    }

    private static void shut(Closeable one) {
        try {
            one.close();
        } catch (IOException gone) {
            // Nothing more can be done of it.
        }
    }

    void complain(String why) {
        try {
            io.err().write(Bytes.raw(name + ": " + why + "\n"));
        } catch (IOException nobody) {
            // There is nobody to tell.
        }
    }

    /** What a script prints, for a word of another one. */
    int output(Node body, OutputStream said) {
        Shell inner = new Shell(this, run);
        inner.quiet = 0;
        inner.io = io.with(1, new Io.End(null, said));
        return inner.whole(body);
    }

    Shell within(Run part) {
        Shell inner = new Shell(this, part);
        inner.quiet = 0;
        return inner;
    }

    /** One that knows other variables; bare, it knows no other than these. */
    Shell with(Map<String, String> sets, boolean bare) {
        Shell inner = new Shell(this, run);
        if (bare) {
            inner.values.keySet().removeAll(exported);
            inner.exported.clear();
        }
        sets.forEach((key, value) -> {
            if (value == null) {
                inner.unset(key);
            } else {
                inner.set(key, value);
                inner.exported.add(key);
            }
        });
        return inner;
    }

    /** A sh started by a command: it knows only what is told to commands. */
    Shell fresh(String named, List<String> given, String options) {
        Shell inner = new Shell(world, run);
        inner.values.keySet().retainAll(Set.of("IFS", "OPTIND"));
        inner.exported.clear();
        environment().forEach((key, value) -> {
            inner.values.put(key, value);
            inner.exported.add(key);
        });
        inner.name = named;
        inner.args = List.copyOf(given);
        inner.folder = folder;
        inner.values.put("PWD", folder);
        inner.stops = options.contains("e");
        inner.strict = options.contains("u");
        inner.plain = options.contains("f");
        inner.keeps = options.contains("C");
        inner.mask = mask;
        return inner;
    }

    // Commands

    void run(Node node) {
        run.check();
        switch (node) {
            case Node.Simple simple -> simple(simple);
            case Node.Sequence all -> {
                if (all.items().isEmpty()) {
                    status = 0;
                }
                for (Node one : all.items()) {
                    run(one);
                }
            }
            case Node.Either either -> {
                quiet++;
                try {
                    run(either.first());
                } finally {
                    quiet--;
                }
                if (status == 0 == either.and()) {
                    run(either.then());
                }
            }
            case Node.Pipeline line -> pipeline(line);
            case Node.If choice -> {
                for (Node.Branch branch : choice.branches()) {
                    if (test(branch.test())) {
                        run(branch.body());
                        return;
                    }
                }
                status = 0;
                if (choice.otherwise() != null) {
                    run(choice.otherwise());
                }
            }
            case Node.While loop -> loop(loop);
            case Node.For loop -> loop(loop);
            case Node.Case choice -> choice(choice);
            case Node.Function function -> {
                functions.put(function.name(), function.body());
                status = 0;
            }
            case Node.Bound bound -> {
                Io before = io;
                List<Closeable> files = new ArrayList<>();
                try {
                    Io to = streams(bound.redirects(), files);
                    if (to == null) {
                        status = 2;
                        failed();
                    } else {
                        io = to;
                        run(bound.body());
                    }
                } finally {
                    io.flush();
                    io = before;
                    files.forEach(Shell::shut);
                }
            }
            case Node.Sub sub -> {
                Shell inner = new Shell(this, run);
                status = inner.whole(sub.body());
                failed();
            }
            case Node.Aside aside -> aside(aside);
        }
    }

    private boolean test(Node node) {
        quiet++;
        try {
            run(node);
        } finally {
            quiet--;
        }
        return status == 0;
    }

    /** Ends the script when it asked to stop at the first thing that goes wrong. */
    private void failed() {
        if (status != 0 && stops && quiet == 0) {
            throw new Exit(status);
        }
    }

    private void loop(Node.While loop) {
        int end = 0;
        given = null;
        while (true) {
            try {
                if (test(loop.test()) == loop.until()) {
                    break;
                }
                run(loop.body());
                end = status;
            } catch (Loop jump) {
                end = status;
                if (leaves(jump)) {
                    break;
                }
            }
        }
        status = end;
    }

    private void loop(Node.For loop) {
        List<String> all = loop.in() == null ? args : expansion.fields(loop.in());
        int end = 0;
        given = null;
        for (String one : all) {
            set(loop.name(), one);
            try {
                run(loop.body());
                end = status;
            } catch (Loop jump) {
                end = status;
                if (leaves(jump)) {
                    break;
                }
            }
        }
        status = end;
    }

    private static boolean leaves(Loop jump) {
        if (jump.levels > 1) {
            throw new Loop(jump.levels - 1, jump.again);
        }
        return !jump.again;
    }

    private void choice(Node.Case choice) {
        String text = expansion.text(choice.word());
        status = 0;
        for (Node.Arm arm : choice.arms()) {
            for (Node.Word pattern : arm.patterns()) {
                if (Patterns.matches(expansion.pattern(pattern), text)) {
                    run(arm.body());
                    return;
                }
            }
        }
    }

    private void pipeline(Node.Pipeline line) {
        List<Node> stages = line.stages();
        if (line.not()) {
            quiet++;
        }
        try {
            if (stages.size() == 1) {
                run(stages.get(0));
            } else {
                together(stages);
            }
        } finally {
            if (line.not()) {
                quiet--;
            }
        }
        if (line.not()) {
            status = status == 0 ? 1 : 0;
        } else {
            failed();
        }
    }

    private void together(List<Node> stages) {
        List<Future<Integer>> others = new ArrayList<>();
        InputStream from = null;
        for (int i = 0; i < stages.size() - 1; i++) {
            Conduit to = new Conduit();
            Node stage = stages.get(i);
            InputStream reads = from;
            Shell inner = new Shell(this, run);
            inner.io = (reads == null ? io : io.with(0, new Io.End(reads, null))).with(1, new Io.End(null, to.out()));
            others.add(run.beside(() -> {
                try {
                    return inner.whole(stage);
                } finally {
                    to.out().close();
                    if (reads != null) {
                        reads.close();
                    }
                }
            }));
            from = to.in();
        }
        Shell inner = new Shell(this, run);
        inner.io = io.with(0, new Io.End(from, null));
        try {
            status = inner.whole(stages.get(stages.size() - 1));
        } finally {
            try {
                from.close();
            } catch (IOException never) {
                // It is ours.
            }
        }
        for (Future<Integer> other : others) {
            end(other);
        }
    }

    /** How something done beside ended. */
    private int end(Future<Integer> other) {
        try {
            return other.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            run.check();
            return 130;
        } catch (CancellationException e) {
            return 143;
        } catch (ExecutionException e) {
            if (e.getCause() instanceof Run.Stopped) {
                run.check();
                return 143;
            }
            throw new IllegalStateException(e.getCause());
        }
    }

    private void aside(Node.Aside aside) {
        Run part = run.part();
        Shell inner = new Shell(this, part);
        inner.quiet = 0;
        inner.io = io.with(0, new Io.End(InputStream.nullInputStream(), null));
        long its = NUMBERS.incrementAndGet();
        Job job = new Job(its, part.beside(() -> {
            try {
                return inner.whole(aside.body());
            } finally {
                part.over();
                JOBS.remove(its);
            }
        }), part);
        if (!job.end().isDone()) {
            JOBS.put(its, job);
            if (job.end().isDone()) {
                JOBS.remove(its);
            }
        }
        jobs.add(job);
        last = its;
        status = 0;
    }

    /** Waits for what was left to go on by itself. */
    int await(Job job) {
        jobs.remove(job);
        return end(job.end());
    }

    private void simple(Node.Simple node) {
        InputStream mine = given;
        given = null;
        expansion.asked = 0;
        List<String> words = expansion.fields(node.words());
        List<Closeable> files = new ArrayList<>();
        boolean stays = !words.isEmpty() && words.get(0).equals("exec");
        try {
            if (words.isEmpty()) {
                for (Node.Assign set : node.sets()) {
                    set(set.name(), expansion.text(set.value()));
                }
                status = expansion.asked;
                if (!node.redirects().isEmpty() && streams(node.redirects(), files) == null) {
                    status = 2;
                }
            } else {
                Io to = node.redirects().isEmpty() ? io : streams(node.redirects(), files);
                if (to == null) {
                    status = 2;
                    if (stays) {
                        throw new Exit(2);
                    }
                } else if (stays) {
                    io.flush();
                    if (words.size() > 1) {
                        throw new Exit(call(words.subList(1, words.size()), to, false, to.in()));
                    }
                    io = to;
                    opened.addAll(files);
                    files.clear();
                    status = 0;
                } else {
                    boolean own = to.in() != io.in();
                    set(node, words, to, own ? to.in() : mine);
                }
            }
        } finally {
            files.forEach(Shell::shut);
        }
        failed();
    }

    /** Calls a command with what is set for it alone. */
    private void set(Node.Simple node, List<String> words, Io to, InputStream mine) {
        if (node.sets().isEmpty()) {
            status = call(words, to, true, mine);
            return;
        }
        Map<String, String> sets = new LinkedHashMap<>();
        for (Node.Assign set : node.sets()) {
            sets.put(set.name(), expansion.text(set.value()));
        }
        if (Builtins.SPECIAL.contains(words.get(0)) && !functions.containsKey(words.get(0))) {
            sets.forEach(this::set);
            status = call(words, to, true, mine);
            return;
        }
        Map<String, String> before = new HashMap<>();
        Set<String> told = new HashSet<>();
        sets.forEach((key, value) -> {
            before.put(key, values.get(key));
            set(key, value);
            if (exported.add(key)) {
                told.add(key);
            }
        });
        try {
            status = call(words, to, true, mine);
        } finally {
            exported.removeAll(told);
            before.forEach((key, value) -> {
                if (value == null) {
                    values.remove(key);
                } else {
                    values.put(key, value);
                }
            });
        }
    }

    /**
     * A command that another one asks for.
     *
     * @param its true when what it reads was meant for it alone
     */
    int call(List<String> words, Io streams, boolean its) {
        Io before = io;
        io = streams;
        try {
            return call(words, streams, false, its ? streams.in() : null);
        } finally {
            io = before;
        }
    }

    /** @param own false for one that is not asked by the script itself: the functions of the script are not known to it */
    private int call(List<String> words, Io to, boolean own, InputStream mine) {
        String asked = words.get(0);
        List<String> rest = words.subList(1, words.size());
        try {
            if (own && functions.containsKey(asked)) {
                return function(functions.get(asked), rest, to);
            }
            if (Builtins.has(asked)) {
                return builtin(asked, rest, to, mine);
            }
            return tool(asked, rest, to, mine);
        } catch (IOException e) {
            run.check();
            if (e instanceof Conduit.Left) {
                // Nobody listens any more: a command ends there, and so does a script that speaks by itself.
                if (Builtins.has(asked)) {
                    throw new Exit(141);
                }
                return 141;
            }
            if (e instanceof InterruptedIOException) {
                return 130;
            }
            complainTo(to, asked + ": " + Disk.why(e));
            return 1;
        } catch (InterruptedException e) {
            run.check();
            return 130;
        } finally {
            to.flush();
        }
    }

    private void complainTo(Io to, String why) {
        try {
            to.err().write(Bytes.raw(why + "\n"));
        } catch (IOException nobody) {
            // There is nobody to tell.
        }
    }

    private int function(Node body, List<String> given, Io to) {
        List<String> before = args;
        Io outside = io;
        args = List.copyOf(given);
        io = to;
        locals.push(new HashMap<>());
        if (++depth > 500) {
            throw new Fault("Maximum function recursion depth reached");
        }
        try {
            run(body);
            return status;
        } catch (Back back) {
            return back.status;
        } finally {
            depth--;
            locals.pop().forEach((key, value) -> {
                if (value == null) {
                    values.remove(key);
                } else {
                    values.put(key, value);
                }
            });
            args = before;
            io = outside;
        }
    }

    private int builtin(String asked, List<String> rest, Io to, InputStream mine) throws IOException, InterruptedException {
        Io before = io;
        io = to;
        given = mine;
        try {
            return Builtins.run(this, asked, rest);
        } finally {
            given = null;
            io = before;
        }
    }

    private int tool(String asked, List<String> rest, Io to, InputStream mine) throws IOException, InterruptedException {
        int slash = asked.lastIndexOf('/');
        String short1 = asked.substring(slash + 1);
        Tool tool = slash < 0 || usual(asked.substring(0, slash)) ? world.tool(short1) : null;
        if (tool != null) {
            Call call = new Call(this, short1, rest, to, mine != null);
            try {
                return tool.run(call);
            } finally {
                call.over();
            }
        }
        String where = world.program(asked, values.get("PATH"), folder);
        if (where == null) {
            boolean there = slash >= 0 && world.disk().there(whole(asked));
            complainTo(to, name + ": 1: " + asked + (there ? ": Permission denied" : ": not found"));
            return there ? 126 : 127;
        }
        return world.start(where, rest, new Call(this, asked, rest, to, mine != null), mine != null);
    }

    static boolean usual(String folder) {
        return folder.equals("/bin") || folder.equals("/usr/bin") || folder.equals("/sbin") || folder.equals("/usr/sbin")
                || folder.equals("/usr/local/bin") || folder.equals("/usr/local/sbin");
    }

    // Streams

    /** Where the streams go once these are followed, or null when one of them cannot be: it was told, where those before it send what is wrong. */
    private Io streams(List<Redirect> redirects, List<Closeable> files) {
        Io to = io;
        for (Redirect one : redirects) {
            String target = expansion.text(one.target());
            String op = one.op();
            if (op.equals("<<")) {
                to = to.with(one.fd(), new Io.End(new ByteArrayInputStream(Bytes.raw(target)), null));
                continue;
            }
            if (op.equals("<&") || op.equals(">&")) {
                if (target.equals("-")) {
                    to = to.with(one.fd(), null);
                    continue;
                }
                Io.End end = target.length() == 1 && Character.isDigit(target.charAt(0)) ? to.end(target.charAt(0) - '0') : null;
                if (end == null) {
                    complainTo(to, name + ": 1: " + target + ": Bad file descriptor");
                    return null;
                }
                to = to.with(one.fd(), end);
                continue;
            }
            Io.End known = switch (target) {
                case "/dev/stdin", "/dev/fd/0", "/proc/self/fd/0" -> to.end(0);
                case "/dev/stdout", "/dev/fd/1", "/proc/self/fd/1" -> to.end(1);
                case "/dev/stderr", "/dev/fd/2", "/proc/self/fd/2" -> to.end(2);
                default -> null;
            };
            if (known != null) {
                to = to.with(one.fd(), known);
                continue;
            }
            String path = whole(target);
            boolean reads = op.equals("<");
            try {
                if (target.isEmpty() || target.equals("/dev/tty")) {
                    throw new java.nio.file.NoSuchFileException(target);
                }
                if (reads) {
                    InputStream in = world.disk().open(path);
                    files.add(in);
                    to = to.with(one.fd(), new Io.End(in, null));
                } else if (op.equals("<>")) {
                    if (!world.disk().there(path)) {
                        world.disk().write(path, false, false).close();
                    }
                    InputStream in = world.disk().open(path);
                    files.add(in);
                    OutputStream out = world.disk().write(path, true, false);
                    files.add(out);
                    to = to.with(one.fd(), new Io.End(in, out));
                } else {
                    OutputStream out = world.disk().write(path, op.equals(">>"), keeps && op.equals(">"));
                    files.add(out);
                    to = to.with(one.fd(), new Io.End(null, out));
                }
            } catch (IOException e) {
                String why = Disk.why(e);
                complainTo(to, name + ": 1: cannot " + (reads ? "open " : "create ") + target + ": "
                        + (why.equals("No such file or directory") ? reads ? "No such file" : "Directory nonexistent" : why));
                return null;
            }
        }
        return to;
    }

    // What the commands of the shell itself need

    /** Runs a text as if it were written there. */
    int read(String script) {
        Node all;
        try {
            all = Reader.read(script);
        } catch (Reader.Odd odd) {
            throw new Fault("1: " + odd.getMessage());
        }
        run(all);
        return status;
    }

    /** What a command is for the shell: the name alone, or where its program is; null when there is none. */
    String find(String asked, boolean own) {
        if (own && functions.containsKey(asked) || Builtins.has(asked)) {
            return asked;
        }
        int slash = asked.lastIndexOf('/');
        if (slash >= 0) {
            boolean ours = usual(asked.substring(0, slash)) && world.tool(asked.substring(slash + 1)) != null;
            return ours || world.disk().executable(whole(asked)) && !world.disk().facts(whole(asked), true).folder() ? asked : null;
        }
        return world.tool(asked) != null ? "/usr/bin/" + asked : world.program(asked, values.get("PATH"), folder);
    }

    /** Goes past the functions of the script. */
    int plain(List<String> words) throws IOException, InterruptedException {
        InputStream mine = given;
        given = null;
        return Builtins.has(words.get(0)) ? Builtins.run(this, words.get(0), words.subList(1, words.size()))
                : tool(words.get(0), words.subList(1, words.size()), io, mine);
    }
}
