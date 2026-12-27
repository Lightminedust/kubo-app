package com.kubo.connection;

import java.io.IOException;
import java.io.InputStream;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What answers at a server's port before anybody signs in: an SSH server says its name first, by itself. The connection is
 * made, that line is read, and it is closed; nothing is sent.
 *
 * @param millis how long the connection took to be made, or -1 when it was not
 * @param line   what the server said it was, such as "SSH-2.0-OpenSSH_9.6p1 Ubuntu-3ubuntu13", or empty
 */
public record Knock(Found found, int millis, String line) {

    public enum Found {
        SSH,
        /** Something took the connection and did not speak SSH. */
        OTHER,
        /** A machine is there, and nothing answers on that port. */
        REFUSED,
        SILENT,
        /** Its name leads nowhere from this computer. */
        NO_NAME
    }

    private static final int PATIENCE = 5000;
    /** A server may greet with a few lines before it says what it is. */
    private static final int MOST = 4096;
    private static final Pattern SAID = Pattern.compile("SSH-[\\d.]+-(\\S+)(?:\\s+(.*))?");
    private static final Pattern PROGRAM = Pattern.compile("([A-Za-z]+(?:_for_Windows)?)[_-]([\\d.]+).*");
    private static final Pattern DEBIAN = Pattern.compile("Debian-.*?(?:deb|\\+deb)(\\d+).*");

    /** Blocks for as long as {@link #PATIENCE} twice: never on the thread that draws. */
    public static Knock at(String host, int port) {
        return at(host, port, PATIENCE);
    }

    static Knock at(String host, int port, int patience) {
        InetAddress to;
        try {
            to = InetAddress.getByName(host);
        } catch (UnknownHostException | SecurityException nowhere) {
            return new Knock(Found.NO_NAME, -1, "");
        }
        try (Socket socket = new Socket()) {
            long from = System.nanoTime();
            socket.connect(new InetSocketAddress(to, port), patience);
            int millis = (int) Math.max(1, Math.round((System.nanoTime() - from) / 1e6));
            socket.setSoTimeout(patience);
            String line;
            try {
                line = greeting(socket.getInputStream());
            } catch (IOException mute) {
                line = "";
            }
            return new Knock(line.isEmpty() ? Found.OTHER : Found.SSH, millis, line);
        } catch (ConnectException refused) {
            String why = String.valueOf(refused.getMessage()).toLowerCase(Locale.ROOT);
            return new Knock(why.contains("refused") ? Found.REFUSED : Found.SILENT, -1, "");
        } catch (IOException | IllegalArgumentException silence) {
            return new Knock(Found.SILENT, -1, "");
        }
    }

    private static String greeting(InputStream in) throws IOException {
        StringBuilder line = new StringBuilder();
        for (int read = 0; read < MOST; read++) {
            int one = in.read();
            if (one < 0) {
                return "";
            }
            if (one != '\n') {
                line.append((char) one);
                continue;
            }
            String said = new String(line.toString().strip().getBytes(StandardCharsets.ISO_8859_1), StandardCharsets.UTF_8);
            if (said.startsWith("SSH-")) {
                return said;
            }
            line.setLength(0);
        }
        return "";
    }

    public boolean answers() {
        return found == Found.SSH;
    }

    /** Which program it is, such as "OpenSSH 9.6", or empty. */
    public String program() {
        Matcher said = SAID.matcher(line);
        if (!said.matches()) {
            return "";
        }
        Matcher program = PROGRAM.matcher(said.group(1));
        return program.matches() ? program.group(1).replace("_for_Windows", "") + " " + program.group(2) : said.group(1);
    }

    /** The system it comes with, when it says it: "Ubuntu", "Debian 12"; or empty. */
    public String system() {
        Matcher said = SAID.matcher(line);
        if (!said.matches()) {
            return "";
        }
        if (said.group(1).contains("_for_Windows")) {
            return "Windows";
        }
        String more = said.group(2) == null ? "" : said.group(2);
        Matcher debian = DEBIAN.matcher(more);
        return debian.matches() ? "Debian " + debian.group(1) : more.startsWith("Ubuntu") ? "Ubuntu" : more.startsWith("Raspbian") ? "Raspbian"
                : more.startsWith("Debian") ? "Debian" : more.startsWith("FreeBSD") ? "FreeBSD" : "";
    }
}
