package com.kubo.here;

import java.io.IOException;
import java.nio.charset.Charset;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Where a Windows says its programs are. Kubo was told once, as it started: what was installed since is only known to
 * the settings of the system, which are read again now and then, aside.
 */
final class Settings {

    private static final List<String> KEYS = List.of("HKLM\\SYSTEM\\CurrentControlSet\\Control\\Session Manager\\Environment", "HKCU\\Environment");
    private static final Pattern VALUE = Pattern.compile("(?im)^\\s+Path\\s+REG_(?:EXPAND_)?SZ\\s+(.*?)\\s*$");
    private static final Pattern NAMED = Pattern.compile("%([^%]+)%");
    private static final long FRESH = TimeUnit.SECONDS.toNanos(60);

    private static volatile String read = "";
    private static long asked;

    private Settings() {
    }

    static String path() {
        synchronized (Settings.class) {
            if (asked == 0 || System.nanoTime() - asked > FRESH) {
                asked = System.nanoTime();
                Thread aside = new Thread(Settings::ask, "kubo-here-path");
                aside.setDaemon(true);
                aside.start();
            }
        }
        return System.getenv().getOrDefault("PATH", System.getenv().getOrDefault("Path", "")) + ";" + read;
    }

    private static void ask() {
        Set<String> all = new LinkedHashSet<>();
        for (String key : KEYS) {
            try {
                Process reg = new ProcessBuilder("reg", "query", key, "/v", "Path").redirectErrorStream(true).start();
                reg.getOutputStream().close();
                String said = new String(reg.getInputStream().readAllBytes(), Charset.forName(System.getProperty("native.encoding", "UTF-8")));
                Matcher found = VALUE.matcher(said);
                if (found.find()) {
                    all.add(open(found.group(1)));
                }
            } catch (IOException | IllegalArgumentException closed) {
                // What Kubo was told as it started stays true.
            }
        }
        read = String.join(";", all);
    }

    /** With the names written between percent signs as what they stand for. */
    static String open(String value) {
        return NAMED.matcher(value).replaceAll(found -> {
            String held = System.getenv(found.group(1));
            return Matcher.quoteReplacement(held == null ? found.group() : held);
        });
    }
}
