package com.kubo.ui.servers;

import static com.kubo.i18n.Words.t;

import com.kubo.command.RemoteRunner;
import com.kubo.links.LinkService;
import com.kubo.links.Peer;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Parts;
import javafx.application.Platform;
import javafx.scene.control.Button;

import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;

/**
 * What an account coming into this server may do here, changed, or the account removed: done as root here, with no
 * need to reach the server it comes from. That server keeps its side of the link and finds it shut.
 */
final class PeerCard extends KuboCard {

    /** What the card asks of its screen. */
    interface Hands {
        void close();

        void changed();

        void pickFolder(String start, Consumer<String> chosen);
    }

    private final Peer peer;
    private final RemoteRunner here;
    private final ExecutorService worker;
    private final Hands hands;
    private final LinkPicture picture = new LinkPicture();
    private final String hostname;
    private RightsForm rights;

    /**
     * @param remove   true to remove the account, false to change its rights
     * @param hostname this server's name
     * @param here     this server, with root on
     */
    PeerCard(boolean remove, Peer peer, String hostname, RemoteRunner here, ExecutorService worker, Hands hands) {
        super(remove ? Glyph.Kind.TRASH : Glyph.Kind.LINK, remove ? RED : CYAN,
                remove ? t("remove {0}", peer.account()) : t("rights of {0}", peer.from().isBlank()
                        ? peer.account() : peer.from()), "", hands::close);
        this.peer = peer;
        this.here = here;
        this.worker = worker;
        this.hands = hands;
        this.hostname = hostname;
        setPrefWidth(640);
        picture(picture);
        if (remove) {
            drawRemove();
        } else {
            drawChange();
        }
    }

    private void drawPicture(LinkPicture.Stage stage) {
        picture.show(peer.from().isBlank() ? "?" : peer.from(), "", hostname, peer.account(),
                rights == null ? peer.access() : rights.access(),
                rights == null ? peer.paths() : rights.paths(), peer.address(), stage);
    }

    private void drawChange() {
        rights = new RightsForm(peer.access(), peer.paths(), null, hands::pickFolder,
                () -> drawPicture(LinkPicture.Stage.PLANNED));
        section(t("it may"), rights);
        drawPicture(LinkPicture.Stage.PLANNED);
        secondary(t("cancel"), hands::close);
        primary(t("change"), this::change);
    }

    private void change() {
        if (!rights.ready()) {
            say(Tone.PROBLEM, t("pick a folder it may write in"));
            return;
        }
        body().setDisable(true);
        say(Tone.WORKING, t("changing the rights"));
        com.kubo.links.Access access = rights.access();
        java.util.List<String> paths = rights.paths();
        worker.execute(() -> {
            String trouble = null;
            try {
                LinkService.change(here, peer, access, paths);
            } catch (RuntimeException failed) {
                trouble = failed.getMessage() == null ? t("the server did not answer") : failed.getMessage();
            }
            String said = trouble;
            Platform.runLater(() -> {
                body().setDisable(false);
                if (said != null) {
                    say(Tone.PROBLEM, Parts.lower(said));
                    return;
                }
                drawPicture(LinkPicture.Stage.MADE);
                say(Tone.DONE, t("changed"));
                hands.changed();
                clearActions();
                primary(t("close"), hands::close);
            });
        });
    }

    private void drawRemove() {
        drawPicture(LinkPicture.Stage.CUT);
        Button go = primary(t("remove"), () -> { });
        add(KuboCard.typedGuard(peer.account(), go));
        go.setOnAction(event -> remove());
        secondary(t("cancel"), hands::close);
    }

    private void remove() {
        body().setDisable(true);
        say(Tone.WORKING, t("removing {0}", peer.account()));
        worker.execute(() -> {
            String trouble = null;
            boolean later = false;
            try {
                later = LinkService.revoke(here, peer.account()).stream()
                        .anyMatch(one -> one.kind().equals("LATER"));
            } catch (RuntimeException failed) {
                trouble = failed.getMessage() == null ? t("the server did not answer") : failed.getMessage();
            }
            String said = trouble;
            boolean waits = later;
            Platform.runLater(() -> {
                body().setDisable(false);
                if (said != null) {
                    say(Tone.PROBLEM, Parts.lower(said));
                    return;
                }
                say(Tone.DONE, waits ? t("removed once its session ends") : t("removed"));
                hands.changed();
                clearActions();
                primary(t("close"), hands::close);
            });
        });
    }
}
