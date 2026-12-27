package com.kubo.github.file;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The versions of an action, asked of GitHub from this computer the way git asks: without an account, and only its name is told. */
public final class ActionTags {

    private static final Pattern NAME = Pattern.compile("([A-Za-z0-9][\\w.-]*/[A-Za-z0-9_][\\w.-]*)(?:/.*)?");
    private static final Pattern TAG = Pattern.compile("refs/tags/([^\\s\\x00^]+)");
    private static final Pattern FIGURES = Pattern.compile("v?(\\d+)(?:\\.(\\d+))?(?:\\.(\\d+))?");

    private ActionTags() {
    }

    public static List<String> of(String action) throws IOException {
        Matcher name = NAME.matcher(action);
        if (!name.matches()) {
            throw new IOException(action);
        }
        HttpRequest asked = HttpRequest.newBuilder(URI.create("https://github.com/" + name.group(1) + ".git/info/refs?service=git-upload-pack"))
                .header("User-Agent", "Kubo").timeout(Duration.ofSeconds(15)).build();
        try (HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(8)).build()) {
            HttpResponse<byte[]> said;
            try {
                said = client.send(asked, HttpResponse.BodyHandlers.ofByteArray());
            } catch (java.net.ConnectException missed) {
                // A line that only just woke up: once more, then it is told.
                said = client.send(asked, HttpResponse.BodyHandlers.ofByteArray());
            }
            if (said.statusCode() != 200) {
                throw new IOException("github " + said.statusCode());
            }
            return sorted(new String(said.body(), StandardCharsets.UTF_8));
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            throw new IOException(stopped);
        }
    }

    /** The tags of an answer, the ones people follow first, such as v4, then the newest of the others. */
    static List<String> sorted(String said) {
        List<String> all = new ArrayList<>();
        Matcher tag = TAG.matcher(said);
        while (tag.find()) {
            if (FIGURES.matcher(tag.group(1)).matches() && !all.contains(tag.group(1))) {
                all.add(tag.group(1));
            }
        }
        all.sort((one, two) -> {
            int[] a = figures(one);
            int[] b = figures(two);
            if (a[3] != b[3]) {
                return a[3] - b[3];
            }
            for (int i = 0; i < 3; i++) {
                if (a[i] != b[i]) {
                    return b[i] - a[i];
                }
            }
            return 0;
        });
        return List.copyOf(all);
    }

    /** Its three figures, and how many of them it leaves out: the whole ones last. */
    private static int[] figures(String tag) {
        Matcher its = FIGURES.matcher(tag);
        int[] all = new int[4];
        if (its.matches()) {
            for (int i = 0; i < 3; i++) {
                all[i] = its.group(i + 1) == null ? 0 : Integer.parseInt(its.group(i + 1).substring(0, Math.min(9, its.group(i + 1).length())));
            }
            all[3] = its.group(2) == null ? 0 : 1;
        }
        return all;
    }
}
