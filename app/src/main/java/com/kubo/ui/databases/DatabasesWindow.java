package com.kubo.ui.databases;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandService;
import com.kubo.connection.ServerConnection;
import com.kubo.privilege.RootSession;
import com.kubo.ui.ScreenWindow;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The databases screen in its own window, one per session. */
public final class DatabasesWindow {

    private DatabasesWindow() {
    }

    public static void open(ServerConnection connection, CommandService commands, RootSession root) {
        open(connection, commands, root, "");
    }

    /** @param wanted what to show first: a container, or an engine such as "redis"; empty for the first one found */
    public static void open(ServerConnection connection, CommandService commands, RootSession root, String wanted) {
        boolean[] made = {false};
        DatabasesView[] view = new DatabasesView[1];
        DatabasesView shown = ScreenWindow.open("databases", connection, DatabasesView.ATTENTION, () -> {
            made[0] = true;
            view[0] = new DatabasesView(connection, commands, root, wanted);
            return view[0];
        }, DatabasesView::shutdown, DatabasesView::resume);
        if (!made[0]) {
            shown.want(wanted);
        }
    }

    private static final Pattern IN_CONTAINER = Pattern.compile("docker exec -i '?([A-Za-z0-9][A-Za-z0-9_.-]*)'? ");

    /** What one of this window's commands asks, in a few words, or null for one not worth a line. */
    public static String words(String command) {
        if (command == null) {
            return null;
        }
        String text = command.strip();
        if (text.equals(t("the databases of the server"))) {
            return t("databases");
        }
        if (text.equals("redis-cli ping")) {
            return "redis";
        }
        if (text.contains("docker") && text.contains(" ps ")) {
            return t("containers");
        }
        if (text.endsWith(" ping")) {
            return t("does redis answer");
        }
        if (text.contains("redis-cli")) {
            return text.contains("SCAN") ? t("a page of keys") : text.toLowerCase(java.util.Locale.ROOT).endsWith(" info") ? "info" : null;
        }
        Matcher container = IN_CONTAINER.matcher(text);
        if (container.find()) {
            return container.group(1);
        }
        if (text.contains("runuser -u postgres -- psql")) {
            return "postgres";
        }
        if (text.contains("command -v mariadb || command -v mysql")) {
            return "mysql";
        }
        return null;
    }
}
