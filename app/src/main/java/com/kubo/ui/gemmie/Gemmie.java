package com.kubo.ui.gemmie;

import com.kubo.platform.Host;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;

/**
 * The studio that makes Kubo, and every address of it Kubo can point to. Each one is handed to this computer's
 * browser or mail program; Kubo fetches none of them.
 */
public final class Gemmie {

    /** The studio's own site: its page is the contact page, where a project starts. */
    public static final String STUDIO = "https://gemmi-e.com/contact";
    public static final String CONTACT = STUDIO;
    public static final String KUBO_SITE = "https://kubo.gemmi-e.com";
    public static final String REDDIT = "https://www.reddit.com/r/Gemmie/";
    public static final String YOUTUBE = "https://www.youtube.com/@gemmie_a";
    public static final String GITHUB = "https://github.com/Lightminedust/Kubo";
    public static final String ISSUES = "https://github.com/Lightminedust/Kubo/issues";
    public static final String SOURCE = "https://github.com/Lightminedust/kubo-app";
    public static final String EMAIL = "nellawassi@gmail.com";

    private Gemmie() {
    }

    /** The address without its scheme, as it is read aloud. */
    public static String shown(String url) {
        String bare = url.replaceFirst("^https://(www\\.)?", "").replaceFirst("^mailto:", "");
        return bare.endsWith("/") ? bare.substring(0, bare.length() - 1) : bare;
    }

    /**
     * Hands the address to the browser, or the mail program for an address of mail. False when this computer has
     * nothing to open it with; the address is then on the clipboard.
     */
    public static boolean open(String url) {
        try {
            if (url.startsWith("mailto:")) {
                java.awt.Desktop.getDesktop().mail(java.net.URI.create(url));
            } else {
                Host.openLink(url);
            }
            return true;
        } catch (java.io.IOException | RuntimeException unavailable) {
            copy(url.replaceFirst("^mailto:", ""));
            return false;
        }
    }

    public static boolean copy(String text) {
        ClipboardContent content = new ClipboardContent();
        content.putString(text);
        return Clipboard.getSystemClipboard().setContent(content);
    }
}
