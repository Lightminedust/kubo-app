package com.kubo.connection.ssh;

import java.nio.charset.Charset;
import net.schmizz.concurrent.Event;
import net.schmizz.sshj.common.Buffer;
import net.schmizz.sshj.connection.Connection;
import net.schmizz.sshj.connection.ConnectionException;
import net.schmizz.sshj.connection.channel.direct.SessionChannel;
import net.schmizz.sshj.transport.TransportException;

/**
 * A session that asks nothing more once it was closed. OpenSSH cuts the whole line at one request about a session it has let go, and a
 * command often ends at the very moment somebody stops it.
 */
final class KeptChannel extends SessionChannel {

    private final Object turn = new Object();
    private boolean over;

    KeptChannel(Connection connection, Charset charset) {
        super(connection, charset);
    }

    @Override
    protected void sendClose() throws TransportException {
        synchronized (turn) {
            over = true;
            super.sendClose();
        }
    }

    @Override
    protected Event<ConnectionException> sendChannelRequest(String what, boolean answered, Buffer.PlainBuffer about) throws TransportException {
        synchronized (turn) {
            if (over) {
                throw new TransportException("The session is over");
            }
            return super.sendChannelRequest(what, answered, about);
        }
    }
}
