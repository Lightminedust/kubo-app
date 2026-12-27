package com.kubo.ui.github;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.github.GitService;
import com.kubo.github.ServerGitHub;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import javafx.application.Platform;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;


/**
 * Signs a server in to GitHub: the server gets a code from GitHub, somebody types it on github.com, and the server is in. What is
 * typed there, password included, goes from the browser to GitHub and never through Kubo.
 */
final class SignInCard extends Sheet {

    interface Hands {
        void browse(String url);

        /** Has gh installed on the server. */
        void install();

        /** What is known of the account now, after it changed. */
        void changed(ServerGitHub.State state);

        void close();
    }

    /** The three it goes through: the server, the code, github.com in a browser. */
    private static final class Way extends Flow {

        private static final Font CODE = Font.font("Consolas", FontWeight.BOLD, 26);
        private String server = "";
        private String code = "";
        private String login = "";

        Way() {
            super(118, true);
        }

        @Override
        protected void paint(GraphicsContext gc, double w, double h, double t) {
            double y = 50;
            double left = 52;
            double right = w - 52;
            boolean in = !login.isEmpty();
            Color colour = in ? MapSigns.GREEN : code.isEmpty() ? FineSigns.DEAD : MapSigns.CYAN;
            double half = code.isEmpty() ? 74 : 104;
            double middle = w / 2;
            for (Strand strand : new Strand[]{Strand.line(left + 26, y, middle - half, y), Strand.line(middle + half, y, right - 26, y)}) {
                if (code.isEmpty() && !in) {
                    FineSigns.dashed(gc, strand, colour, 1.3);
                } else {
                    fibre(gc, strand, colour, !in, t, 0);
                }
            }
            FineSigns.sign(gc, left - 22, y, 44, 34, Glyph.Kind.SERVER, MapSigns.CYAN, true);
            FineSigns.sign(gc, right - 22, y, 44, 34, Glyph.Kind.GLOBE, MapSigns.MAGENTA, true);
            FineSigns.box(gc, middle - half, y - 22, half * 2, 44, colour, 0.1, colour, 1.2);
            String said = in ? "@" + login : code.isEmpty() ? t("code") : code;
            Font font = code.isEmpty() || in ? FineSigns.WHO : CODE;
            gc.setTextBaseline(javafx.geometry.VPos.CENTER);
            FineSigns.text(gc, said, middle - width(said, font) / 2, y, code.isEmpty() && !in ? QUIET : Color.WHITE, font);
            under(gc, server, left, w);
            under(gc, "github.com", right, w);
        }

        private static void under(GraphicsContext gc, String words, double x, double w) {
            double wide = width(words, FineSigns.LINE);
            FineSigns.text(gc, words, Math.max(2, Math.min(w - wide - 2, x - wide / 2)), 86, MUTED, FineSigns.LINE);
        }
    }

    private final GitService git;
    private final String owner;
    private final Hands hands;
    private final Way way = new Way();
    private boolean waiting;
    private boolean left;
    private String code = "";

    /**
     * @param git   null for the previews
     * @param owner the account of the server that signs in
     */
    SignInCard(GitService git, String owner, String host, ServerGitHub.State state, Hands hands) {
        super(t("github on this server"), null);
        this.git = git;
        this.owner = owner;
        this.hands = hands;
        setPrefWidth(620);
        way.server = owner + "@" + host;
        show(state);
    }

    private void show(ServerGitHub.State state) {
        clearBody();
        clearActions();
        say(Tone.NOTE, "");
        code = "";
        way.code = "";
        way.login = state.in() ? state.login() : "";
        add(way);
        way.paint();
        secondary(t("close"), this::leave);
        if (!state.installed()) {
            section(t("missing"), words(t("gh, the tool of github")));
            primary(t("install it"), hands::install);
            return;
        }
        section(t("kept in"), words("~/.config/gh/hosts.yml"));
        if (state.in()) {
            section("git", words(state.git() ? t("goes through this account") : t("does not go through it")));
            add(link(t("sign out"), this::out));
            if (!state.git()) {
                primary(t("sign in again"), this::ask);
            }
            return;
        }
        if (state.expired()) {
            say(Tone.PROBLEM, t("github no longer takes @{0}", state.login()));
        }
        primary(t("get a code"), this::ask);
    }

    private void ask() {
        if (waiting || git == null) {
            return;
        }
        waiting = true;
        clearActions();
        secondary(t("cancel"), this::leave);
        say(Tone.WORKING, t("asking github for a code"));
        apart(() -> {
            CommandEntry entry = git.signIn(owner, given -> Platform.runLater(() -> given(given)));
            ServerGitHub.State state = null;
            if (entry.success()) {
                state = git.signedIn(owner);
            }
            ServerGitHub.State now = state;
            Platform.runLater(() -> {
                waiting = false;
                if (now != null && now.in()) {
                    hands.changed(now);
                    if (!left) {
                        show(now);
                        say(Tone.DONE, t("signed in as @{0}", now.login()));
                    }
                } else if (!left) {
                    show(new ServerGitHub.State(true, "", false, false));
                    say(Tone.PROBLEM, entry.exitCode() == 124 || entry.output().contains("expired") ? t("the code was not typed in time")
                            : GitService.firstLine(entry));
                }
            });
        });
    }

    /** GitHub gave a code: it is shown, copied when its page is opened. */
    void given(String its) {
        if (left) {
            return;
        }
        code = its;
        way.code = its;
        way.paint();
        clearActions();
        secondary(t("cancel"), this::leave);
        primary(t("copy it and open github"), () -> {
            ClipboardContent content = new ClipboardContent();
            content.putString(code);
            Clipboard.getSystemClipboard().setContent(content);
            hands.browse(ServerGitHub.PAGE);
        });
        say(Tone.NOTE, t("waiting for the code to be typed on {0}", "github.com/login/device"));
    }

    private void out() {
        if (waiting || git == null) {
            return;
        }
        waiting = true;
        say(Tone.WORKING, t("signing out"));
        apart(() -> {
            CommandEntry entry = git.signOut(owner);
            ServerGitHub.State state = git.signedIn(owner);
            Platform.runLater(() -> {
                waiting = false;
                hands.changed(state);
                if (!left) {
                    show(state);
                    if (state.in()) {
                        say(Tone.PROBLEM, GitService.firstLine(entry));
                    }
                }
            });
        });
    }

    /** On a thread of its own: a code is waited for up to a quarter of an hour. */
    private void apart(Runnable work) {
        Thread.ofVirtual().name("kubo-github-sign-in").start(() -> {
            try {
                work.run();
            } catch (RuntimeException failed) {
                Platform.runLater(() -> {
                    waiting = false;
                    if (!left) {
                        clearActions();
                        secondary(t("close"), this::leave);
                        say(Tone.PROBLEM, failed.getMessage());
                    }
                });
            }
        });
    }

    void leave() {
        if (left) {
            return;
        }
        left = true;
        if (waiting && git != null) {
            Thread.ofVirtual().start(() -> {
                try {
                    git.forgetSignIn(owner);
                } catch (RuntimeException gone) {
                    // The server is not there any more: nothing waits on it either.
                }
            });
        }
        hands.close();
    }
}
