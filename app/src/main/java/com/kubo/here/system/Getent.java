package com.kubo.here.system;

import com.kubo.here.sh.Call;

import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;

/** The accounts, the groups and the names of computers, asked the way a Linux is. */
public final class Getent {

    /** What holds {@code passwd}, {@code group} or {@code shadow}, a line for each. */
    @FunctionalInterface
    public interface Book {
        String of(String kind) throws IOException, InterruptedException;
    }

    private Getent() {
    }

    public static int answer(Call call, Book book) throws IOException, InterruptedException {
        if (call.args().isEmpty()) {
            return 1;
        }
        List<String> asked = call.args().subList(1, call.args().size());
        switch (call.args().get(0)) {
            case "passwd", "group", "shadow" -> {
                String text = book.of(call.args().get(0));
                int found = 0;
                for (String line : text.split("\n")) {
                    String[] part = line.split(":");
                    if (asked.isEmpty() || asked.contains(part[0]) || part.length > 2 && asked.contains(part[2])) {
                        call.line(line);
                        found++;
                    }
                }
                return asked.isEmpty() || found >= asked.size() ? 0 : 2;
            }
            case "hosts", "ahosts", "ahostsv4" -> {
                if (asked.isEmpty()) {
                    return 0;
                }
                try {
                    for (InetAddress address : InetAddress.getAllByName(asked.get(0))) {
                        call.line(String.format("%-15s %s", address.getHostAddress(), call.args().get(0).equals("hosts") ? asked.get(0) : "STREAM " + asked.get(0)));
                    }
                    return 0;
                } catch (UnknownHostException nowhere) {
                    return 2;
                }
            }
            default -> {
                return 1;
            }
        }
    }
}
