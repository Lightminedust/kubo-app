package com.kubo.ui.github.file;

import com.kubo.files.ShellQuote;
import com.kubo.github.file.GitKind;
import com.kubo.model.files.FileText;
import com.kubo.ui.files.FilePage;
import java.util.Optional;
import java.util.function.UnaryOperator;

/** What the files of git and GitHub are shown as in the editor of files. */
public final class GitPages {

    private GitPages() {
    }

    /**
     * One of them can be opened before anybody wrote it, in a repository.
     *
     * @param look asks the server something it only has to read
     */
    public static Optional<FileText> blank(String path, UnaryOperator<String> look) {
        GitKind kind = GitKind.of(path);
        if (kind == null || !kind.begins()) {
            return Optional.empty();
        }
        String folder = ShellQuote.quote(path.substring(0, path.lastIndexOf('/')));
        String said = look.apply("[ -e " + ShellQuote.quote(path) + " ] && exit; [ -d " + folder + " ] || exit; [ -w " + folder
                + " ] && echo none || echo closed").strip();
        return said.isEmpty() ? Optional.empty()
                : Optional.of(new FileText(path, "", "", false, said.equals("none") ? "" : "No write permission", ""));
    }

    /** @return null for a file that is none of them */
    public static FilePage of(String path, String text, FilePage.Editor editor) {
        GitKind kind = GitKind.of(path);
        return kind == null ? null : switch (kind) {
            case WORKFLOW -> new FlowPage(editor, path, text);
            case DEPENDABOT -> new DependPage(editor, path, text);
            case IGNORE, ATTRIBUTES, OWNERS -> new RulePage(editor, kind, path, text);
            case SETTINGS, MODULES -> new SettingsPage(editor, kind, path, text);
        };
    }
}
