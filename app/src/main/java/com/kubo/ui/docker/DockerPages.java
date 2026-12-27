package com.kubo.ui.docker;

import com.kubo.docker.EngineFile;
import com.kubo.docker.FileKind;
import com.kubo.model.files.FileText;
import com.kubo.ui.files.FilePage;
import com.kubo.ui.kubernetes.ManifestPage;

import java.util.Optional;
import java.util.function.UnaryOperator;

/** What the files of Docker and Kubernetes are shown as in the editor of files. */
public final class DockerPages {

    private DockerPages() {
    }

    /**
     * A file that can be opened before anybody wrote it: nothing in it means that all is as usual.
     *
     * @param look asks the server something it only has to read
     */
    public static Optional<FileText> blank(String path, UnaryOperator<String> look) {
        if (!path.equals(EngineFile.PATH)) {
            return Optional.empty();
        }
        String said = look.apply("[ -e " + path + " ] && exit; d=/etc/docker; [ -d $d ] || d=/etc; [ -w $d ] && echo none || echo closed").strip();
        return said.isEmpty() ? Optional.empty()
                : Optional.of(new FileText(path, "", "", false, said.equals("none") ? "" : "No write permission", ""));
    }

    /** @return null for a file that is none of them */
    public static FilePage of(String path, String text, FilePage.Editor editor) {
        FileKind kind = FileKind.of(path, text);
        return kind == null ? null : switch (kind) {
            case COMPOSE -> new ComposePage(editor, path, text);
            case KUBERNETES -> new ManifestPage(editor, path, text);
            case DOCKERFILE -> new DockerfilePage(editor, path, text);
            case DAEMON -> new EnginePage(editor, path, text);
        };
    }
}
