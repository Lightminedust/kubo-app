package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;

import com.kubo.conf.ConfKind;
import com.kubo.conf.ConfLexer;
import com.kubo.conf.ConfReading.LinkKind;
import com.kubo.conf.ConfReading.Sign;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import javafx.scene.paint.Color;

import java.util.ArrayList;
import java.util.List;

/**
 * How a configuration file is shown: its text in the colours of what each word is, a sign in the margin for what
 * a line does, and for each thing it leads to, a group, a sign and a colour: cyan for a way in, violet for where
 * requests go, green for files and folders, amber for programs and accounts, red for what refuses or must stay
 * secret.
 */
final class ConfLook {

    private ConfLook() {
    }

    static final Color COMMENT = ScriptLook.COMMENT;
    static final Color KEY = Color.web("#f4f4f7");
    static final Color VALUE = ScriptLook.WORD;
    static final Color PUNCT = Color.web("#7a7a90");
    static final Color BOOL = Color.web("#c9a8ff");

    /** The text of a file of this kind, cut into pieces and painted. */
    static java.util.function.Function<String, List<ShellOverlay.Piece>> cutter(ConfKind kind) {
        return text -> {
            List<ShellOverlay.Piece> out = new ArrayList<>();
            for (ConfLexer.Span span : ConfLexer.lex(kind, text)) {
                Color colour = colour(span.part());
                if (span.part() == ConfLexer.Part.KEY && kind == ConfKind.NGINX) {
                    String word = text.substring(span.start(), span.end());
                    if (blockWord(word)) {
                        colour = KuboCard.VIOLET;
                    } else if (word.equals("deny") || word.equals("return") || word.equals("rewrite")) {
                        colour = Color.web("#ff8fa6");
                    }
                }
                out.add(new ShellOverlay.Piece(span.start(), span.end(), colour));
            }
            return out;
        };
    }

    private static boolean blockWord(String word) {
        return switch (word) {
            case "http", "server", "location", "upstream", "events", "map", "if", "types", "geo", "stream", "mail",
                 "limit_except", "split_clients", "match" -> true;
            default -> false;
        };
    }

    static Color colour(ConfLexer.Part part) {
        return switch (part) {
            case COMMENT -> COMMENT;
            case SECTION -> KuboCard.VIOLET;
            case KEY -> KEY;
            case VALUE -> VALUE;
            case STRING -> ScriptLook.STRING;
            case NUMBER -> ScriptLook.NUMBER;
            case PATH -> ScriptLook.PATH;
            case VARIABLE -> ScriptLook.VARIABLE;
            case PUNCT -> PUNCT;
            case ADDRESS, URL -> KuboCard.CYAN;
            case BOOL -> BOOL;
        };
    }

    /** True for what the margin shows. */
    static boolean marked(Sign sign) {
        return sign != null && sign != Sign.SETTING && sign != Sign.BLOCK;
    }

    static Glyph.Kind glyph(Sign sign) {
        return switch (sign) {
            case DOOR -> Glyph.Kind.PORT;
            case NAME -> Glyph.Kind.GLOBE;
            case FORWARD -> Glyph.Kind.ARROWS;
            case FOLDER -> Glyph.Kind.FOLDER;
            case FILE -> Glyph.Kind.FILE;
            case CERT -> Glyph.Kind.SHIELD_CHECK;
            case INCLUDE -> Glyph.Kind.LINK;
            case SECRET -> Glyph.Kind.KEY;
            case PROGRAM -> Glyph.Kind.TERMINAL;
            case ACCOUNT -> Glyph.Kind.USER;
            case UNIT -> Glyph.Kind.BOX;
            case PEER -> Glyph.Kind.LAPTOP;
            case NETWORK -> Glyph.Kind.GLOBE;
            case REDIRECT -> Glyph.Kind.ARROWS;
            case DENY -> Glyph.Kind.CROSS;
            case LOG -> Glyph.Kind.LOG;
            case SCHEDULE -> Glyph.Kind.CLOCK;
            case BOOT -> Glyph.Kind.POWER;
            case SETTING -> Glyph.Kind.WRENCH;
            case BLOCK -> Glyph.Kind.BRANCH;
        };
    }

    static Color colour(Sign sign) {
        return switch (sign) {
            case DOOR, NAME, BOOT, PEER -> KuboCard.CYAN;
            case FORWARD, REDIRECT, SCHEDULE -> KuboCard.VIOLET;
            case FOLDER, FILE, CERT -> KuboCard.GREEN;
            case PROGRAM, ACCOUNT -> KuboCard.AMBER;
            case SECRET, DENY -> KuboCard.RED;
            case INCLUDE, UNIT, NETWORK, LOG, SETTING, BLOCK -> KuboCard.GREY;
        };
    }

    /** What a line does, in a word, translated. */
    static String word(Sign sign) {
        return switch (sign) {
            case DOOR -> com.kubo.i18n.Words.context("conf", "listens");
            case NAME -> com.kubo.i18n.Words.context("conf", "answers");
            case FORWARD -> com.kubo.i18n.Words.context("conf", "forwards");
            case FOLDER -> com.kubo.i18n.Words.context("conf", "folder");
            case FILE -> com.kubo.i18n.Words.context("conf", "file");
            case CERT -> com.kubo.i18n.Words.context("conf", "certificate");
            case INCLUDE -> com.kubo.i18n.Words.context("conf", "includes");
            case SECRET -> com.kubo.i18n.Words.context("conf", "secret");
            case PROGRAM -> com.kubo.i18n.Words.context("conf", "runs");
            case ACCOUNT -> com.kubo.i18n.Words.context("conf", "account");
            case UNIT -> com.kubo.i18n.Words.context("conf", "unit");
            case PEER -> com.kubo.i18n.Words.context("conf", "peer");
            case NETWORK -> com.kubo.i18n.Words.context("conf", "network");
            case REDIRECT -> com.kubo.i18n.Words.context("conf", "redirects");
            case DENY -> com.kubo.i18n.Words.context("conf", "refuses");
            case LOG -> com.kubo.i18n.Words.context("conf", "log");
            case SCHEDULE -> com.kubo.i18n.Words.context("conf", "schedule");
            case BOOT -> com.kubo.i18n.Words.context("conf", "boot");
            case SETTING -> com.kubo.i18n.Words.context("conf", "setting");
            case BLOCK -> com.kubo.i18n.Words.context("conf", "block");
        };
    }

    /** The heading a thing it leads to is drawn under. */
    static String group(LinkKind kind) {
        return switch (kind) {
            case ADDRESS, SOCKET, UPSTREAM -> t("goes to");
            case PATH -> t("files");
            case FOLDER -> t("folders");
            case CERT, KEY -> t("certificates");
            case INCLUDE -> t("includes");
            case PROGRAM -> t("programs");
            case ACCOUNT -> t("accounts");
            case UNIT -> t("units");
            case PEER -> t("peers");
            case NETWORK -> t("networks");
            case REDIRECT -> t("redirects");
            case LOG -> t("logs");
        };
    }

    static Glyph.Kind glyph(LinkKind kind) {
        return switch (kind) {
            case ADDRESS -> Glyph.Kind.PORT;
            case SOCKET -> Glyph.Kind.LINK;
            case UPSTREAM -> Glyph.Kind.SERVER;
            case PATH -> Glyph.Kind.FILE;
            case FOLDER -> Glyph.Kind.FOLDER;
            case CERT -> Glyph.Kind.SHIELD_CHECK;
            case KEY -> Glyph.Kind.KEY;
            case INCLUDE -> Glyph.Kind.LINK;
            case PROGRAM -> Glyph.Kind.TERMINAL;
            case ACCOUNT -> Glyph.Kind.USER;
            case UNIT -> Glyph.Kind.BOX;
            case PEER -> Glyph.Kind.LAPTOP;
            case NETWORK -> Glyph.Kind.GLOBE;
            case REDIRECT -> Glyph.Kind.ARROWS;
            case LOG -> Glyph.Kind.LOG;
        };
    }

    static Color colour(LinkKind kind) {
        return switch (kind) {
            case ADDRESS, SOCKET, UPSTREAM, REDIRECT -> KuboCard.VIOLET;
            case PATH, FOLDER, CERT, KEY -> KuboCard.GREEN;
            case PROGRAM, ACCOUNT -> KuboCard.AMBER;
            case PEER, NETWORK -> KuboCard.CYAN;
            case INCLUDE, UNIT, LOG -> KuboCard.GREY;
        };
    }

    /** The colour of a verb of the reading, for its pill. */
    static Color verb(String verb) {
        return switch (verb) {
            case "forwards", "redirects", "runs on a schedule" -> KuboCard.VIOLET;
            case "encrypts", "serves files", "lets in by key" -> KuboCard.GREEN;
            case "refuses", "lets root in", "routes all traffic" -> KuboCard.RED;
            case "lets in by password", "asks a password", "limits", "restarts", "changes a unit" -> KuboCard.AMBER;
            default -> KuboCard.CYAN;
        };
    }

    /** Every verb a reading can give, for the words to translate. */
    static List<String> verbs() {
        return com.kubo.conf.ConfReading.verbWords();
    }

    /** Every word a fact line can start with. */
    static List<String> facts() {
        return com.kubo.conf.ConfReading.factWords();
    }
}
