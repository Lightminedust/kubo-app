package com.kubo.connection;

import com.kubo.command.CommandEntry;
import com.kubo.connection.ssh.LineState;
import com.kubo.connection.ssh.LinkLoss;
import com.kubo.connection.ssh.Pipe;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.connection.ssh.Tunnel;
import com.kubo.keys.KeyAgent;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongConsumer;

/**
 * A machine Kubo is signed in to, for as long as somebody wants it: a server over SSH, or the computer Kubo runs on.
 * The screens know nothing else of where they are.
 */
public interface ServerConnection extends AutoCloseable {

    /**
     * One line from a command that has a terminal.
     *
     * <p>{@code waiting} is the whole reason this is a record rather than a string. A command that is asking
     * for something does not end the line it asks on: the cursor stays there. So a line handed over because
     * the far end went quiet without finishing it is, by that fact alone, a command waiting to be answered.
     * That is knowing rather than guessing, and no reading of the words could do as well: "Password:" is a
     * question and "root@vmi:~#" is a question, and they have nothing in common to match on.
     *
     * @param text    the line as it arrived, escape sequences and all
     * @param waiting true when the line never ended and the command stopped there
     */
    record Line(String text, boolean waiting) {
    }

    /** A command that is running and can be talked to. */
    interface Live {

        /**
         * Sends one line of input, with the newline the waiting program expects.
         *
         * <p>The array is wiped once written. Kubo holds answers as characters rather than as strings for the
         * same reason it holds passwords that way: a string stays in memory until something else needs the
         * space, and there is no way to ask for it back.
         */
        void answer(char[] text);

        /** Control-C, for a command that will not end on its own. */
        void interrupt();

        /** False once the command has finished, whatever it finished as. */
        boolean running();

        /**
         * Stops it and lets the channel go.
         *
         * <p>Control-C first, which is what a program following a log is waiting to be told. Then the channel
         * itself, because a few of them catch the interrupt and carry on, and something closed here must not
         * be left running on the server until the timeout remembers it.
         */
        void stop();
    }

    /** Who is signed in, and where. */
    SshTarget target();

    /** Whether this is the computer Kubo runs on, with nothing between the two. */
    default boolean here() {
        return false;
    }

    /** What starts its services and its timers there, by its own name. */
    default String keeper() {
        return "systemd";
    }

    // The line

    /** From now on, a line that breaks is opened again by itself, until the connection is closed. */
    void keepOpen();

    /** Where the line stands now. */
    LineState state();

    /** Whether the line broke at least once since then, were it already open again. */
    boolean brokeSince(Instant moment);

    /**
     * Tells each time the line changes, off the UI thread.
     *
     * @return what ends it
     */
    Runnable onState(Consumer<LineState> watcher);

    /** Opens the line again without waiting any longer. */
    void reconnect();

    /** Whether a line that breaks now would be opened again without asking anybody anything. */
    boolean opensAgain();

    /**
     * Where the connection broke, or what {@code fallback} says of it when nothing was reported.
     *
     * @param fallback the error a command met
     */
    LinkLoss.Cause dropCause(String fallback);

    /** What was said as the line went down, or why it could not be opened again; or empty. */
    String dropMessage();

    /** True while there is a line: not while it is being opened again. */
    boolean isConnected();

    /**
     * How long the server takes to answer, there and back, through whatever it is reached by.
     *
     * @return null when nothing came back in time
     */
    Duration roundTrip(Duration patience);

    /** Leaves the server, and forgets what signed in. */
    @Override
    void close();

    // What signed in

    /**
     * The SHA256 fingerprint of the key this session signed in with, as {@code ssh-keygen -l} writes it, or
     * empty when it signed in with a password. Screens use it to refuse taking away the way in being used.
     */
    Optional<String> keyFingerprint();

    /** The key of an agent of this computer that signed in; empty after a key file or a password. */
    Optional<KeyAgent.Held> agentKey();

    /**
     * What the private key this session signed in with adds to the key of the server's vault: a copy, for the
     * caller to wipe once used. Empty after a password, or once the connection is closed.
     */
    Optional<byte[]> keySecret();

    /** Why the server's key, trusted during this connection, was not remembered; empty when it was or was known. */
    Optional<String> hostKeyWarning();

    /** The connection this one goes through, when it was opened through one. */
    Optional<ServerConnection> via();

    // Ports and pipes

    /**
     * Opens a port of the server on this computer, through this connection, on 127.0.0.1 only. It stays the same when the
     * line breaks and is opened again.
     *
     * @param remoteHost where the server sends the traffic, as the server sees it
     * @param wanted     the port wanted here; when it is taken, the system picks a free one
     * @throws IOException when no port could be opened here, or the connection is gone
     */
    Tunnel openTunnel(String remoteHost, int remotePort, int wanted) throws IOException;

    /** Closes one tunnel. Nothing happens when it is already closed. */
    void closeTunnel(Tunnel tunnel);

    /** The tunnels open now, oldest first. */
    List<Tunnel> tunnels();

    /**
     * A port as the server reaches it, without opening one here.
     *
     * @throws IOException when nobody answers there, when the server does not let ports through, or when the line is gone
     */
    Pipe reach(String host, int port, Duration within) throws IOException;

    /**
     * A command that stays open, talked to on its two streams. It is of no journal: whoever opens it says so there.
     *
     * @param first what it is given before anything else, null for nothing
     */
    Pipe pipe(String command, byte[] first, Duration within) throws IOException;

    // Commands

    /**
     * Runs a command on the server and waits for it to finish. Never throws: a command that cannot run
     * comes back with {@link CommandEntry#NOT_RUN} and the reason in {@code error}.
     *
     * <p>For what changes something: it is sent once, whatever becomes of the line, and never stopped half way. Past its
     * limit it goes on by itself on the server. What only reads goes through {@link #read}, or is sent from
     * {@link com.kubo.command.OnlyReading}.
     */
    CommandEntry exec(String command);

    /**
     * Runs a command with bytes on its standard input and its own time limit, e.g. to save a file or copy
     * a large folder. The input is not part of the command, so it never appears in the history.
     *
     * @param input sent then closed; null to send nothing
     */
    CommandEntry exec(String command, byte[] input, Duration timeout);

    /**
     * Runs a command fed with a stream, such as a file being uploaded, reporting the bytes sent as they go.
     * Cancelling stops the stream early: the command sees its input end and must notice it is incomplete.
     *
     * @param input     sent then closed; null to send nothing
     * @param onSent    receives the total of bytes sent so far
     * @param cancelled checked between chunks
     * @param timeout   how long the command may run once its whole input is sent
     */
    CommandEntry exec(String command, InputStream input, LongConsumer onSent, BooleanSupplier cancelled, Duration timeout);

    /** Runs a command that changes nothing. See {@link #read(String, byte[], Duration)}. */
    CommandEntry read(String command);

    /**
     * Runs a command that changes nothing, whose answer is all that matters. Past its limit it is stopped on the server
     * too, where it would go on for nobody, next to the one asked after it; and it is asked again when the line broke
     * under it.
     */
    CommandEntry read(String command, byte[] input, Duration timeout);

    /** Runs a command somebody typed, in the shell they chose for their account. */
    CommandEntry execTyped(String command, Duration timeout);

    /** {@link #execInteractive(String, Consumer, Consumer, Duration, boolean)}, for a command Kubo wrote. */
    CommandEntry execInteractive(String command, Consumer<Line> onLine, Consumer<Live> started, Duration timeout);

    /**
     * Runs one command with a terminal, so that anything it asks can be answered.
     *
     * @param onLine  called on a reader thread as output arrives, never on the UI thread
     * @param started called once, with the handle for answering, once the output is being read
     * @param timeout how long the command may run in total; Control-C is the way out before then
     * @param typed   true for a command left to the shell of whoever typed it
     */
    CommandEntry execInteractive(String command, Consumer<Line> onLine, Consumer<Live> started, Duration timeout, boolean typed);

    /**
     * Runs a command and hands its output over line by line as it comes, on a reader thread. A carriage return ends a
     * line as well as a newline. The output is kept and returned all the same.
     *
     * @param input sent then closed; null to send nothing
     */
    CommandEntry execWatching(String command, byte[] input, Consumer<String> onLine, Duration timeout);

    /**
     * Runs a command whose output is streamed into {@code sink} instead of being kept, such as a file being
     * downloaded, reporting the bytes received as they come. The entry's output stays empty.
     * A failure of the sink stops the command and comes back as {@link CommandEntry#NOT_RUN} with "Local: …".
     *
     * @param cancelled checked between chunks; cancelling closes the session and comes back as "Cancelled"
     * @param timeout   how long the command may run once its output has ended
     */
    CommandEntry execInto(String command, OutputStream sink, LongConsumer onReceived, BooleanSupplier cancelled, Duration timeout);

    /**
     * The same, for a command that has something to be told before it will produce anything.
     *
     * @param input written to the command's input, then the input is closed; null for nothing
     */
    CommandEntry execInto(String command, byte[] input, OutputStream sink, LongConsumer onReceived, BooleanSupplier cancelled,
                          Duration timeout);
}
