package com.kubo.databases.line;

import static com.kubo.i18n.Words.t;

import com.kubo.connection.ssh.Pipe;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.net.SocketAddress;
import java.security.GeneralSecurityException;
import java.security.cert.CertPathBuilderException;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/** TLS over two streams that are no socket. */
final class Shut {

    private Shut() {
    }

    /** @param trusting whoever answers is taken at their word, for a certificate nobody signed */
    static Pipe around(Pipe pipe, String host, boolean trusting) throws IOException {
        try {
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(null, trusting ? new TrustManager[]{new Anyone()} : null, null);
            SSLSocket socket = (SSLSocket) context.getSocketFactory().createSocket(new Streams(pipe), host, 0, true);
            if (!trusting) {
                SSLParameters its = socket.getSSLParameters();
                its.setEndpointIdentificationAlgorithm("HTTPS");
                socket.setSSLParameters(its);
            }
            socket.startHandshake();
            return Road.of(socket);
        } catch (SSLException refused) {
            pipe.close();
            for (Throwable why = refused; why != null; why = why.getCause()) {
                if (why instanceof CertificateException || why instanceof CertPathBuilderException) {
                    throw new IOException(Road.unvouched(host), refused);
                }
            }
            throw new IOException(t("no encrypted line with {0}: {1}", host, String.valueOf(refused.getMessage())), refused);
        } catch (IOException | GeneralSecurityException refused) {
            pipe.close();
            throw refused instanceof IOException its ? its : new IOException(refused);
        }
    }

    /** Two streams as the socket the library asks for. */
    private static final class Streams extends Socket {
        private final Pipe pipe;

        Streams(Pipe pipe) {
            this.pipe = pipe;
        }

        @Override
        public InputStream getInputStream() {
            return pipe.in();
        }

        @Override
        public OutputStream getOutputStream() {
            return pipe.out();
        }

        @Override
        public boolean isConnected() {
            return true;
        }

        @Override
        public boolean isClosed() {
            return !pipe.open();
        }

        @Override
        public void close() {
            pipe.close();
        }

        @Override
        public void setSoTimeout(int timeout) {
            // Whoever asks counts the time.
        }

        @Override
        public void setTcpNoDelay(boolean on) {
            // It is the road's.
        }

        @Override
        public InetAddress getInetAddress() {
            return InetAddress.getLoopbackAddress();
        }

        @Override
        public SocketAddress getRemoteSocketAddress() {
            return null;
        }
    }

    private static final class Anyone implements X509TrustManager {
        @Override
        public void checkClientTrusted(X509Certificate[] chain, String type) {
            // Nobody is asked for one.
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String type) {
            // Somebody said to trust it.
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            return new X509Certificate[0];
        }
    }
}
