package com.kubo.connection.ssh;

/**
 * Why a connection could not be opened, with a message meant for the user.
 */
public final class SshConnectionException extends Exception {

    public enum Reason {
        KEY_UNREADABLE,
        UNREACHABLE,
        HOST_KEY_REJECTED,
        HOST_KEY_CHANGED,
        AUTH_FAILED
    }

    private final Reason reason;
    private final String host;

    public SshConnectionException(Reason reason, String message) {
        this(reason, message, null);
    }

    public SshConnectionException(Reason reason, String message, Throwable cause) {
        this(reason, message, cause, "");
    }

    /**
     * @param host the server whose key changed, as the trusted keys name it ({@code host}, or {@code [host]:port}
     *             off port 22); empty for any other failure
     */
    public SshConnectionException(Reason reason, String message, Throwable cause, String host) {
        super(message, cause);
        this.reason = reason;
        this.host = host == null ? "" : host;
    }

    public Reason reason() {
        return reason;
    }

    /** The server whose key changed, for {@link SshConnection#forgetHostKey}; empty for any other failure. */
    public String host() {
        return host;
    }
}
