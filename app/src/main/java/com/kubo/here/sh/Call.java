package com.kubo.here.sh;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;
import java.util.Map;

/** A command as it is called: its words, its streams, and what surrounds it. */
public final class Call {

    private final Shell shell;
    private final String name;
    private final List<String> args;
    private final Io io;
    private final boolean given;
    private OutputStream out;

    Call(Shell shell, String name, List<String> args, Io io, boolean given) {
        this.shell = shell;
        this.name = name;
        this.args = args;
        this.io = io;
        this.given = given;
    }

    public String name() {
        return name;
    }

    /** The same with other words. */
    public Call with(List<String> words) {
        return new Call(shell, name, words, io, given);
    }

    public List<String> args() {
        return args;
    }

    public Io io() {
        return io;
    }

    public InputStream in() {
        return io.in();
    }

    /** Kept until there is enough of it, or until the command is over. */
    public OutputStream out() {
        if (out == null) {
            out = new BufferedOutputStream(io.out(), 16 * 1024);
        }
        return out;
    }

    void over() throws IOException {
        if (out != null) {
            out.flush();
        }
    }

    public void say(String text) throws IOException {
        out().write(Bytes.raw(text));
    }

    public void line(String text) throws IOException {
        say(text);
        out().write('\n');
    }

    /** What went wrong, told in the way of the tools. */
    public void complain(String why) {
        try {
            io.err().write(Bytes.raw(name + ": " + why + "\n"));
        } catch (IOException nobody) {
            // There is nobody to tell.
        }
    }

    public int fail(String why) {
        complain(why);
        return 1;
    }

    public Disk disk() {
        return shell.world().disk();
    }

    public World world() {
        return shell.world();
    }

    public Run run() {
        return shell.run();
    }

    public String folder() {
        return shell.folder();
    }

    /** The whole name of a file given to it. */
    public String path(String given) {
        return Disk.whole(shell.folder(), given);
    }

    /** What a file given to it holds; {@code -} is what it reads. */
    public InputStream open(String given) throws IOException {
        return given.equals("-") || given.equals("/dev/stdin") ? io.in() : disk().open(path(given));
    }

    public byte[] all(String given) throws IOException {
        if (given.equals("-") || given.equals("/dev/stdin")) {
            return all(io.in());
        }
        try (InputStream in = disk().open(path(given))) {
            return all(in);
        }
    }

    static byte[] all(InputStream in) throws IOException {
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        in.transferTo(all);
        return all.toByteArray();
    }

    /** What a variable holds, or null. */
    public String variable(String name) {
        return shell.get(name);
    }

    public void check() {
        shell.run().check();
    }

    /** Another command, with the streams of this one. */
    public int other(List<String> words) throws IOException {
        over();
        return shell.call(words, io, given);
    }

    /** The same with streams of its own. */
    public int other(List<String> words, Io streams) throws IOException {
        over();
        return shell.call(words, streams, false);
    }

    /** Another command, in a part of the script that can be stopped alone. */
    public int within(Run part, List<String> words) throws IOException {
        over();
        return shell.within(part).call(words, io, given);
    }

    /** Where a command is, as the shell says it; null when there is none of that name. */
    public String find(String name) {
        return shell.find(name, false);
    }

    /** Another command where some variables are set, or gone when they are null. */
    public int other(List<String> words, Map<String, String> sets, boolean bare) throws IOException {
        over();
        return shell.with(sets, bare).call(words, io, given);
    }

    /** A script in a sh of its own. */
    public int script(String script, String named, List<String> given, String options) throws IOException {
        over();
        return shell.fresh(named, given, options).whole(script, io);
    }

    /** What a command prints. */
    public String output(List<String> words) throws IOException {
        ByteArrayOutputStream said = new ByteArrayOutputStream();
        shell.call(words, new Io(InputStream.nullInputStream(), said, OutputStream.nullOutputStream()), false);
        return Bytes.of(said.toByteArray());
    }

    /** What it does goes on when what called it is over. */
    public void loose() {
        shell.run().loose();
    }

    public Map<String, String> exported() {
        return shell.environment();
    }
}
