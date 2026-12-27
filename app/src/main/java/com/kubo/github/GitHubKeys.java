package com.kubo.github;

import static com.kubo.i18n.Words.t;

import com.kubo.model.users.AuthorizedKey;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * The public keys somebody signs in to GitHub with, which GitHub shows to anybody at {@code github.com/name.keys}: enough to let
 * them in without a password going from hand to hand. Blocks: call it off the UI thread.
 */
public final class GitHubKeys {

    private static final Pattern NAME = Pattern.compile("^[A-Za-z0-9](?:[A-Za-z0-9-]{0,37}[A-Za-z0-9])?$");
    private static final int MOST = 64_000;

    private final String place;

    public GitHubKeys() {
        this("https://github.com/");
    }

    /** @param place where the names are, with a slash at its end; another one than GitHub only in the tests */
    GitHubKeys(String place) {
        this.place = place;
    }

    public static boolean validName(String name) {
        return name != null && NAME.matcher(name).matches();
    }

    /**
     * The keys of this name, as lines that authorized_keys takes, each called after who it belongs to.
     *
     * @throws IOException with a reason fit for the screen: nobody of that name, or GitHub does not answer
     */
    public List<String> of(String name) throws IOException {
        if (!validName(name)) {
            throw new IOException(t("not a name of github"));
        }
        HttpURLConnection connection = (HttpURLConnection) URI.create(place + name + ".keys").toURL().openConnection();
        try {
            connection.setConnectTimeout(8_000);
            connection.setReadTimeout(8_000);
            connection.setInstanceFollowRedirects(false);
            int status = connection.getResponseCode();
            if (status == 404) {
                throw new IOException(t("nobody is called {0} on github", name));
            }
            if (status != 200) {
                throw new IOException(t("github answered {0}", status));
            }
            String text = new String(connection.getInputStream().readNBytes(MOST), StandardCharsets.UTF_8);
            return read(text, name);
        } catch (java.net.UnknownHostException | java.net.SocketTimeoutException | java.net.ConnectException away) {
            throw new IOException(t("github does not answer"), away);
        } finally {
            connection.disconnect();
        }
    }

    static List<String> read(String text, String name) {
        List<String> keys = new ArrayList<>();
        for (String line : text.split("\\R")) {
            String[] words = line.strip().split("\\s+");
            String key = words.length < 2 ? "" : words[0] + " " + words[1] + " " + name + "@github";
            if (!key.isEmpty() && AuthorizedKey.problem(key) == null && !keys.contains(key)) {
                keys.add(key);
            }
        }
        return List.copyOf(keys);
    }
}
