package com.kubo.ui.look;

import com.kubo.ui.look.Style.Frame;
import javafx.scene.paint.Color;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The style sheets of Kubo in the look of the user: the same rules, their colours, their letters and their corners turned into those of the
 * look. A rule that is written for Kubo is dressed with all the others, nothing has to be written twice.
 */
final class Sheets {

    private static final Pattern PART = Pattern.compile("#([0-9a-fA-F]{8}|[0-9a-fA-F]{6}|[0-9a-fA-F]{3})\\b"
            + "|rgba?\\(\\s*(\\d+)\\s*,\\s*(\\d+)\\s*,\\s*(\\d+)\\s*(?:,\\s*([0-9.]+)\\s*)?\\)"
            + "|-fx-font-family:[^;}]*"
            + "|-fx-font-size:\\s*([0-9.]+)(?:px)?"
            + "|(-fx-(?:background|border)-radius:)[^;}]*"
            + "|(?<=-fx-text-fill: )white\\b"
            + "|-fx-highlight-fill:\\s*(#[0-9a-fA-F]{6})\\b");
    private static final Pattern RULE = Pattern.compile("([^{}]*)(\\{[^{}]*})");
    /** What is red in these is so because something is wrong, or would be. In all the others it is only the red of Kubo. */
    private static final Pattern WRONG = Pattern.compile("error|alert|public|danger|problem|missing|conflict|internet|broken|banned|lockout|traffic-open|-root|root-|warning|delete"
            + "|failed|stream-over|-hot|bad(?!ge)|-fix|reading-cut|unread|wrong|cross|close|token-strong");
    /** Corners that are hardly round, or not at all. */
    private static final Pattern SLIGHT = Pattern.compile(":\\s*[0-6](?:\\.\\d+)?(?:px)?\\s*$");
    private static final int KEPT = 2000;

    private static final Map<String, String> PLAIN = new HashMap<>();
    private static final Map<Style, Map<String, String>> MADE = new HashMap<>();
    /** Rules of a single node, by themselves. */
    private static final Map<Style, Map<String, String>> ALONE = new HashMap<>();

    private Sheets() {
    }

    private static String read(String sheet) {
        try (InputStream its = Sheets.class.getResourceAsStream(sheet)) {
            return new String(its.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** What a window has to add to its style sheets in place of this one, found by its path among the resources. */
    static synchronized String dressed(String sheet, Style style) {
        if (MADE.size() > 6 && !MADE.containsKey(style)) {
            MADE.clear();
        }
        return MADE.computeIfAbsent(style, key -> new HashMap<>()).computeIfAbsent(sheet, path -> "data:text/css;base64," + Base64.getEncoder().encodeToString(
                turned(PLAIN.computeIfAbsent(path, Sheets::read), style).getBytes(StandardCharsets.UTF_8)));
    }

    /** What a node is given for itself, in the look: there red is what is wrong. */
    static String alone(String rules, Style style) {
        if (rules == null || rules.isEmpty() || style.equals(Style.KUBO)) {
            return rules;
        }
        if (ALONE.size() > 6 && !ALONE.containsKey(style)) {
            ALONE.clear();
        }
        Map<String, String> known = ALONE.computeIfAbsent(style, key -> new HashMap<>());
        if (known.size() > KEPT) {
            known.clear();
        }
        return known.computeIfAbsent(rules, key -> colours(key, style, Dye.of(style)));
    }

    static String turned(String rules, Style style) {
        Dye dye = Dye.of(style);
        Matcher rule = RULE.matcher(rules.replaceAll("(?s)/\\*.*?\\*/", ""));
        StringBuilder out = new StringBuilder(rules.length() + rules.length() / 4);
        while (rule.find()) {
            String of = rule.group(1);
            out.append(of).append(colours(rule.group(2), style, dye == null || WRONG.matcher(of).find() ? dye : dye.named()));
        }
        return out.append(own(style)).toString();
    }

    private static String colours(String rules, Style style, Dye dye) {
        boolean square = style.frame() != Frame.PANE && style.frame() != Frame.ROUNDED;
        boolean rounds = style.frame() == Frame.ROUNDED;
        Matcher part = PART.matcher(rules);
        StringBuilder out = new StringBuilder(rules.length() + rules.length() / 4);
        while (part.find()) {
            String now = part.group();
            String its = now;
            if (part.group(1) != null) {
                its = css(dye == null ? Color.web(now) : dye.of(Color.web(now)));
            } else if (part.group(2) != null) {
                Color colour = Color.rgb(Integer.parseInt(part.group(2)), Integer.parseInt(part.group(3)), Integer.parseInt(part.group(4)),
                        part.group(5) == null ? 1 : Math.min(1, Double.parseDouble(part.group(5))));
                its = css(dye == null ? colour : dye.of(colour));
            } else if (now.startsWith("-fx-font-family")) {
                its = "-fx-font-family: \"" + style.letters().family() + "\"";
            } else if (part.group(6) != null) {
                its = "-fx-font-size: " + String.format(Locale.ROOT, "%.2f", style.letters().close(Double.parseDouble(part.group(6)))) + "px";
            } else if (part.group(7) != null) {
                its = square ? part.group(7) + " 0" : rounds && SLIGHT.matcher(now).find() ? part.group(7) + " 7" : now;
            } else if (part.group(8) != null) {
                its = "-fx-highlight-fill: " + css(dye == null ? Color.web(part.group(8)) : behind(dye.of(Color.web(part.group(8))), style));
            } else if (now.equals("white")) {
                its = css(style.text());
            }
            part.appendReplacement(out, Matcher.quoteReplacement(its));
        }
        return part.appendTail(out).toString();
    }

    /** What lies behind letters that are picked: dark enough for them to be read. */
    static Color behind(Color colour, Style style) {
        Color its = colour;
        for (int i = 0; i < 12 && contrast(style.text(), its) < 4.5; i++) {
            its = its.interpolate(style.pane(), 0.15);
        }
        return its;
    }

    static double contrast(Color one, Color other) {
        double a = light(one);
        double b = light(other);
        return (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05);
    }

    private static double light(Color colour) {
        return 0.2126 * linear(colour.getRed()) + 0.7152 * linear(colour.getGreen()) + 0.0722 * linear(colour.getBlue());
    }

    private static double linear(double part) {
        return part <= 0.04045 ? part / 12.92 : Math.pow((part + 0.055) / 1.055, 2.4);
    }

    static String css(Color colour) {
        return String.format(Locale.ROOT, "rgba(%d, %d, %d, %.3f)", Math.round(colour.getRed() * 255), Math.round(colour.getGreen() * 255), Math.round(colour.getBlue() * 255),
                colour.getOpacity());
    }

    /** The ground and the frame of a card that does not draw them. */
    private static String frame(Style style) {
        String ground = css(Dress.glass(style));
        String edge = css(style.edge());
        if (style.frame() == Frame.DOTS) {
            // Without the dot of each corner.
            return "-fx-background-color: " + edge + ", " + edge + ", " + ground + "; -fx-background-insets: 0 3 0 3, 3 0 3 0, 3; -fx-background-radius: 0; -fx-border-color: transparent;";
        }
        int round = style.frame() == Frame.ROUNDED ? 14 : 0;
        return "-fx-background-color: " + ground + "; -fx-background-insets: 0; -fx-background-radius: " + round + "; -fx-border-color: " + edge + "; -fx-border-radius: " + round
                + "; -fx-border-width: " + (style.frame() == Frame.STICKER ? 2 : 1) + ";";
    }

    /** What only a look has: the panes are drawn by themselves, over the picture far behind. */
    private static String own(Style style) {
        List<String> rules = new ArrayList<>();
        rules.add(style.colours().replace(".dressed {", ".root {"));
        if (style.frame() == Frame.PANE) {
            return "\n" + rules.getFirst();
        }
        rules.add(".scope-view, .files-view, .editor-view, .editor-area, .editor-area .content, .editor-area:readonly .content, .kubo-window { -fx-background-color: transparent; }");
        rules.add(".tile, .tile-name, .tile-tag, .button.tile-way, .button.tile-way:hover, .ghost-button.tile-corner, .tile .zoom-bar { -fx-background-color: transparent; }");
        rules.add(".tile { -fx-border-color: transparent; }");
        rules.add(".term-bar { -fx-background-color: " + css(style.bar().deriveColor(0, 1, 1, 0.90)) + "; }");
        rules.add(".home-nav { -fx-background-color: " + css(style.bar().deriveColor(0, 1, 1, 0.86)) + "; }");
        // A card has the frame of the look: drawn, or as close as a rule comes to it.
        rules.add(".float-card, .kcard, .reading-block { -fx-effect: null; " + frame(style) + " }");
        rules.add(".root .framed, .root .ksheet { -fx-background-color: transparent; -fx-border-color: transparent; -fx-effect: null; }");
        rules.add(".ksheet .kcard-title, .ksheet .kcard-sub, .ksheet .kcard-close, .ksheet .kcard-close:hover { -fx-background-color: transparent; }");
        // What waits for its answer goes back into its pane, it is no other one laid over it.
        rules.add(".reading-overlay, .waiting-veil { -fx-background-color: transparent; }");
        // The letters of some looks have no round dot, and those that would lend them theirs are larger.
        rules.add(".port-dot { -fx-font-family: \"" + Letters.CONSOLE.family() + "\"; -fx-font-size: 8px; }");
        if (style.letters().proportional() || style.letters() == Letters.DOTS) {
            rules.add(".password-field { -fx-skin: \"" + SmallDots.class.getName() + "\"; }");
        }
        // What is seen of a file is drawn over this, letter by letter.
        rules.add(".root .editor-area-coloured { -fx-font-family: \"" + Letters.CONSOLE.family() + "\"; }");
        if (style.letters().proportional()) {
            // A file, a key or what a command answered keeps its columns.
            rules.add(".root .text-area, .root .conf-diff-line, .root .diff-line, .root .log-lines .list-cell, .root .stream-lines .list-cell, .root .book-code, "
                    + ".root .command-out, .root .install-line, .root .script-output-lines { -fx-font-family: \"" + Letters.CONSOLE.family() + "\"; }");
        }
        if (style.frame() == Frame.ROUNDED) {
            // They stand half on the picture, which is as blue as some of them.
            rules.add(".root .tile .tile-name { -fx-text-fill: -look-text; -fx-font-weight: bold; }");
            rules.add(".root .tile .tile-tag { -fx-text-fill: -look-soft; }");
            rules.add(".root .kcard-mark { -fx-background-radius: 6; -fx-text-fill: -look-on; }");
        }
        if (!style.coloured()) {
            // Red and amber are for what is to be repaired or looked at.
            rules.add(".root .tile .tile-name { -fx-text-fill: -look-ink; }");
        }
        return "\n" + String.join("\n", rules) + "\n";
    }
}
