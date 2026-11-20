package com.kubo.ui.github;

import com.kubo.github.Git;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;

/**
 * What the colours of the github screen mean, and what each button sends.
 */
final class GitHubHelp extends KuboCard {

    GitHubHelp(Runnable onClose) {
        super(Glyph.Kind.BRANCH, GREEN, "reading the repositories", "one row is one git folder on the server",
                onClose);
        setPrefWidth(640);

        section("the colours", "a repository shows the first of these that is true.", table(
                Glyph.of(Glyph.Kind.BRANCH, 14, GitHubScope.colour(Git.State.CONFLICT)), "a conflict",
                "a merge stopped half way: finish it in the shell",
                Glyph.of(Glyph.Kind.BRANCH, 14, GitHubScope.colour(Git.State.CHANGED)), "changed here",
                "files edited on the server and not committed",
                Glyph.of(Glyph.Kind.BRANCH, 14, GitHubScope.colour(Git.State.BEHIND)), "can pull",
                "github has commits the server does not",
                Glyph.of(Glyph.Kind.BRANCH, 14, GitHubScope.colour(Git.State.AHEAD)), "not pushed",
                "the server has commits github does not",
                Glyph.of(Glyph.Kind.BRANCH, 14, GitHubScope.colour(Git.State.CLEAN)), "up to date",
                "as of the last fetch"));

        section("what the buttons send", "every git command kubo sends is in the log, word for word.", table(
                null, "fetch", "git fetch --all --prune: asks github, changes no file",
                null, "pull", "git pull --ff-only: never merges, never rewrites",
                null, "switch", "git switch, refused by git if a change would be lost",
                null, "put aside", "git stash push -u: the changes are kept, not thrown away",
                null, "clone", "git clone, into a folder that is empty or not there yet"));

        section("whose files", null, line("git runs as the account kubo signed in with. with root on, a repository "
                + "that belongs to another account (www-data, deploy) is worked on as that account, so the files a "
                + "pull writes stay theirs."));
        add(locked("keys stay on the server", "a deploy key is made on the server by the account that pulls. only "
                + "its public half goes to github, through gh on this computer. kubo keeps neither."));
    }

    private static GridPane table(Object... rows) {
        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(7);
        for (int i = 0; i < rows.length; i += 3) {
            int row = i / 3;
            if (rows[i] instanceof Node mark) {
                HBox box = new HBox(mark);
                box.setAlignment(Pos.CENTER);
                box.setMinWidth(18);
                grid.add(box, 0, row);
            }
            Label name = new Label((String) rows[i + 1]);
            name.getStyleClass().add("ktile-title");
            name.setMinWidth(110);
            grid.add(name, 1, row);
            Label what = line((String) rows[i + 2]);
            if (rows[i] == null) {
                what.getStyleClass().setAll("label", "kfact-value");
            }
            grid.add(what, 2, row);
        }
        return grid;
    }
}
