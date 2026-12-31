package com.kubo.connection.ssh;

/**
 * Why a connection could not be opened, with a message meant for the user.
 */
public final class SshConnectionException extends Exception {

    public enum Reason {
        KEY_UNREADABLE,
        /** No agent answers, or none holds the key that is asked for. */
        AGENT_WITHOUT_KEY,
        /** The server knows the key, and the agent did not sign: somebody said no, or let it wait. */
        AGENT_REFUSED,
        UNREACHABLE,
        HOST_KEY_REJECTED,
        HOST_KEY_CHANGED,
        /** The key it shows was given up: a line of the known hosts says never to believe it. */
        HOST_KEY_REVOKED,
        AUTH_FAILED
    }

    /** What was met on the way to a server that was not reached. */
    public enum Met {
        /** Its name leads nowhere from this computer. */
        NO_NAME,
        /** A machine that takes no connection there. */
        REFUSAL,
        /** Somebody took the connection and ended it. */
        BREAK,
        SILENCE
    }

    private final Reason reason;
    private final String host;
    private final SshConnection.HostKey shown;
    private SshTarget at;

    public SshConnectionException(Reason reason, String message) {
        this(reason, message, null);
    }

    public SshConnectionException(Reason reason, String message, Throwable cause) {
        this(reason, message, cause, "");
    }

    /**
     * @param host the server whose key changed, as the known hosts name it ({@code host}, or {@code [host]:port}
     *             off port 22); empty for any other failure
     */
    public SshConnectionException(Reason reason, String message, Throwable cause, String host) {
        this(reason, message, cause, host, null);
    }

    /** @param shown the key it showed instead of the one it is known by, or null */
    public SshConnectionException(Reason reason, String message, Throwable cause, String host, SshConnection.HostKey shown) {
        super(message, cause);
        this.reason = reason;
        this.host = host == null ? "" : host;
        this.shown = shown;
    }

    /** Says it happened at a server in between. */
    public SshConnectionException at(SshTarget between) {
        if (at == null) {
            at = between;
        }
        return this;
    }

    /** The server in between it stopped at, or null when it was at the one asked for. */
    public SshTarget at() {
        return at;
    }

    /** The key a server showed instead of the one it is known by, or null. */
    public SshConnection.HostKey shown() {
        return shown;
    }

    public Reason reason() {
        return reason;
    }

    /** What was met, for a server that was not reached. */
    public Met met() {
        for (Throwable cause = this; cause != null; cause = cause.getCause()) {
            if (cause instanceof java.net.UnknownHostException) {
                return Met.NO_NAME;
            }
            String said = String.valueOf(cause.getMessage()).toLowerCase(java.util.Locale.ROOT);
            if (cause instanceof java.net.ConnectException && said.contains("refused")) {
                return Met.REFUSAL;
            }
            if (said.contains("connection reset") || said.contains("closed by") || said.contains("eof")) {
                return Met.BREAK;
            }
        }
        return Met.SILENCE;
    }

    /** The server whose key changed or was given up; empty for any other failure. */
    public String host() {
        return host;
    }
}
