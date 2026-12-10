package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;

import com.kubo.shell.ScriptReading.Act;
import com.kubo.shell.ScriptReading.Role;
import com.kubo.shell.ShellCompletion;
import com.kubo.shell.ShellLexer;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import javafx.scene.paint.Color;

/**
 * How what a script does is shown: one colour per weight of action (red for what cannot be taken back, amber for
 * what changes the server, cyan for what reaches out or runs other code, green for what only reads or copies),
 * one sign per action, and the colours of the text itself.
 */
final class ScriptLook {

    private ScriptLook() {
    }

    static final Color COMMENT = Color.web("#5c5c70");
    static final Color SHEBANG = Color.web("#8f78c8");
    static final Color KEYWORD = KuboCard.VIOLET;
    static final Color COMMAND = Color.web("#f4f4f7");
    static final Color OPTION = Color.web("#9a9ab0");
    static final Color STRING = Color.web("#7fd9b0");
    static final Color VARIABLE = KuboCard.AMBER;
    static final Color SUBSTITUTION = Color.web("#c9a8ff");
    static final Color OPERATOR = Color.web("#ff6b8b");
    static final Color NUMBER = Color.web("#ffd08a");
    static final Color PATH = Color.web("#8fe9f4");
    static final Color HEREDOC = Color.web("#5fb890");
    static final Color WORD = Color.web("#dcdce4");

    /** The colour of a weight of action. */
    static Color colour(Act.Kind kind) {
        if (kind == null) {
            return KuboCard.GREY;
        }
        return switch (kind) {
            case DELETES, POWER, STOPS, USERS, FIREWALL -> KuboCard.RED;
            case PACKAGES, RIGHTS, SERVICE, CONTAINER, SCHEDULE, DATABASE, MOVES, WRITES -> KuboCard.AMBER;
            case NETWORK, RUNS -> KuboCard.CYAN;
            case COPIES, PACKS, READS -> KuboCard.GREEN;
            case ASKS, PRINTS, GOES, WAITS, EXITS, OTHER -> KuboCard.GREY;
        };
    }

    /** True for what is shown in the margin: everything but what does nothing worth a sign. */
    static boolean marked(Act.Kind kind) {
        return kind != null && kind != Act.Kind.OTHER && kind != Act.Kind.EXITS;
    }

    static Glyph.Kind glyph(Act.Kind kind) {
        return switch (kind) {
            case DELETES -> Glyph.Kind.TRASH;
            case POWER -> Glyph.Kind.POWER;
            case STOPS -> Glyph.Kind.CROSS;
            case USERS -> Glyph.Kind.PEOPLE;
            case FIREWALL -> Glyph.Kind.SHIELD;
            case PACKAGES, PACKS -> Glyph.Kind.PACKAGE;
            case RIGHTS -> Glyph.Kind.LOCK;
            case SERVICE -> Glyph.Kind.RESTART;
            case CONTAINER -> Glyph.Kind.BOX;
            case SCHEDULE, WAITS -> Glyph.Kind.CLOCK;
            case DATABASE -> Glyph.Kind.SERVER;
            case MOVES -> Glyph.Kind.ARROWS;
            case WRITES, COPIES -> Glyph.Kind.FILE;
            case NETWORK -> Glyph.Kind.GLOBE;
            case RUNS -> Glyph.Kind.TERMINAL;
            case ASKS -> Glyph.Kind.USER;
            case PRINTS -> Glyph.Kind.LOG;
            case READS -> Glyph.Kind.EYE;
            case GOES -> Glyph.Kind.FOLDER;
            case EXITS, OTHER -> Glyph.Kind.CHECK;
        };
    }

    /** The action in a few words, translated. */
    static String word(Act.Kind kind) {
        String word = ShellCompletion.word(kind);
        return word.isEmpty() ? "" : com.kubo.i18n.Words.context("script", word);
    }

    /** The colour of a word of the script, as the lexer cut it. */
    static Color colour(ShellLexer.Kind kind, String text) {
        return switch (kind) {
            case SHEBANG -> SHEBANG;
            case COMMENT -> COMMENT;
            case KEYWORD -> KEYWORD;
            case COMMAND -> colour(com.kubo.shell.ScriptReading.kindOf(text)) == KuboCard.RED ? KuboCard.RED : COMMAND;
            case OPTION -> OPTION;
            case STRING -> STRING;
            case VARIABLE -> VARIABLE;
            case SUBSTITUTION -> SUBSTITUTION;
            case OPERATOR, REDIRECT -> OPERATOR;
            case NUMBER -> NUMBER;
            case ASSIGN -> VARIABLE;
            case PATH -> PATH;
            case HEREDOC -> HEREDOC;
            case WORD -> WORD;
        };
    }

    /** What a script does to a path, in a word. */
    static String role(Role role) {
        return switch (role) {
            case DELETES -> t("deletes");
            case MOVES -> t("moves");
            case WRITES -> com.kubo.i18n.Words.context("script", "writes");
            case CHANGES -> t("changes rights");
            case LOGS -> t("logs into");
            case RUNS -> com.kubo.i18n.Words.context("script", "runs");
            case WORKS_IN -> t("works in");
            case READS -> t("reads");
        };
    }

    static Color colour(Role role) {
        return switch (role) {
            case DELETES -> KuboCard.RED;
            case MOVES, WRITES, CHANGES -> KuboCard.AMBER;
            case LOGS -> KuboCard.GREY;
            case RUNS -> KuboCard.CYAN;
            case WORKS_IN, READS -> KuboCard.GREEN;
        };
    }
}
