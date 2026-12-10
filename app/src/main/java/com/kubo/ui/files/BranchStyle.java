package com.kubo.ui.files;

import com.kubo.model.files.RemoteEntry;
import com.kubo.ui.Fibers;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The look shared by the file manager: colours by kind of entry, the lines of the tree, its type, and the small
 * maths used to draw it.
 */
final class BranchStyle {

    static final Color BACKGROUND = Color.web("#050508");
    static final Color FOLDER = Color.web("#9d4dff");
    static final Color CODE = Color.web("#6ee0c8");
    static final Color MEDIA = Color.web("#e5484d");
    static final Color ARCHIVE = Color.web("#5b6fd6");
    static final Color OTHER = Color.web("#8a8fb0");
    static final Color LINK = Color.web("#ffb347");
    // Everything coming from the user's own computer.
    static final Color LOCAL = Color.web("#35e8ff");
    static final Color TEXT = Color.web("#e6e6ec");
    static final Color FOLDER_TEXT = Color.web("#c9c9d4");
    static final Color FILE_TEXT = Color.web("#8d8d9b");
    static final Color MUTED = Color.web("#6e6e7d");
    static final Color FAINT = Color.web("#1c1c24");
    static final Color ALERT = Color.web("#ff2d55");
    static final Color DENIED_TEXT = Color.web("#ff6b81");
    /** A system column's spine, and the rule under the titles. */
    static final Color SPINE = Color.web("#262633");
    static final Color RULE = FAINT;
    /** A fibre's plain grey, before it takes the colour of what it reaches. */
    static final Color STRAND = Color.web("#3a3a4e");
    /** What is picked, in inverse video: light ground, dark words, as a terminal shows it. */
    static final Color SELECTION = Color.web("#d8d8e2");
    static final Color SELECTED_TEXT = Color.web("#08080d");

    static final Font SMALL_FONT = Font.font("Consolas", 9.5);
    static final Font CHIP_FONT = Font.font("Consolas", FontWeight.SEMI_BOLD, 9.5);
    static final Font HEADER_FONT = Font.font("Consolas", FontWeight.BOLD, 11.5);
    static final Font TOOLTIP_FONT = Font.font("Consolas", 11);

    private static final Set<String> CODE_EXTENSIONS = Set.of("java", "kt", "kts", "py", "js", "mjs", "cjs", "ts",
            "tsx", "jsx", "vue", "go", "rs", "c", "h", "cpp", "cs", "php", "rb", "sh", "bash", "zsh", "json", "yml",
            "yaml", "xml", "toml", "ini", "conf", "cfg", "env", "md", "txt", "log", "csv", "html", "css", "scss",
            "sql", "properties", "gradle", "lock", "service", "map", "d.ts");
    private static final Set<String> MEDIA_EXTENSIONS = Set.of("png", "jpg", "jpeg", "gif", "webp", "svg", "ico",
            "bmp", "mp4", "mkv", "mov", "avi", "webm", "mp3", "wav", "flac", "ogg", "pdf", "woff", "woff2", "ttf");
    private static final Set<String> ARCHIVE_EXTENSIONS = Set.of("zip", "tar", "gz", "tgz", "xz", "bz2", "7z", "rar",
            "jar", "war", "deb", "rpm", "iso", "img", "bin", "so", "exe", "dll", "db", "sqlite", "dump", "bak", "node",
            "zst", "tzst", "txz", "tbz", "tbz2", "ear", "whl");

    private static final Text RULER = new Text();
    private static final Map<String, Double> WIDTHS = new HashMap<>();

    private BranchStyle() {
    }

    /**
     * How wide a text is in a font, measured once and kept: where the font is missing, another stands in for it,
     * and its letters are not all as wide.
     */
    static double textWidth(String text, Font font) {
        if (text.isEmpty()) {
            return 0;
        }
        if (WIDTHS.size() > 8_000) {
            WIDTHS.clear();
        }
        return WIDTHS.computeIfAbsent(font.getName() + '|' + font.getSize() + '|' + text, key -> {
            RULER.setFont(font);
            RULER.setText(text);
            return RULER.getLayoutBounds().getWidth();
        });
    }

    static Color color(RemoteEntry entry) {
        return switch (entry.type()) {
            case DIRECTORY -> FOLDER;
            case LINK -> LINK;
            case OTHER -> OTHER;
            case FILE -> {
                String extension = entry.extension();
                String name = entry.name().toLowerCase(Locale.ROOT);
                if (CODE_EXTENSIONS.contains(extension) || name.equals("dockerfile") || name.equals("makefile")) {
                    yield CODE;
                }
                if (MEDIA_EXTENSIONS.contains(extension)) {
                    yield MEDIA;
                }
                if (ARCHIVE_EXTENSIONS.contains(extension)) {
                    yield ARCHIVE;
                }
                yield OTHER;
            }
        };
    }

    /**
     * A stable pseudo-random number in [0, 1] for a text, so what is drawn for it keeps its place from frame to frame.
     */
    static double hash(String text, int salt) {
        return Fibers.hash(text, salt);
    }

    static double clamp(double value, double min, double max) {
        return Fibers.clamp(value, min, max);
    }
}
