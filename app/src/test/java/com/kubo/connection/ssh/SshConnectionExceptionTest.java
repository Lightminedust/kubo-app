package com.kubo.connection.ssh;

import com.kubo.connection.ssh.SshConnectionException.Met;
import com.kubo.connection.ssh.SshConnectionException.Reason;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** What was met on the way to a server that was not reached: a refusal is an answer, a silence is none. */
class SshConnectionExceptionTest {

    private static Met met(IOException cause) {
        return new SshConnectionException(Reason.UNREACHABLE, "Not reached", cause).met();
    }

    @Test
    void eachIsToldFromTheOthers() {
        assertEquals(Met.REFUSAL, met(new ConnectException("Connection refused: getsockopt")));
        assertEquals(Met.SILENCE, met(new ConnectException("Connection timed out: getsockopt")));
        assertEquals(Met.SILENCE, met(new SocketTimeoutException("Connect timed out")));
        assertEquals(Met.NO_NAME, met(new UnknownHostException("web.example.com")));
        assertEquals(Met.BREAK, met(new IOException("Connection reset")));
        assertEquals(Met.SILENCE, met(null));
    }
}
