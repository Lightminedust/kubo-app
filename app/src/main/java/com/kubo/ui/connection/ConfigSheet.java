package com.kubo.ui.connection;

import static com.kubo.i18n.Words.t;

import com.kubo.connection.ConfigImport;
import com.kubo.connection.ConfigImport.Line;
import com.kubo.connection.ConfigImport.Opener;
import com.kubo.connection.SavedSession;
import com.kubo.connection.SavedSession.Auth;
import com.kubo.connection.SshConfig;
import com.kubo.keys.KeyMaker;
import com.kubo.ui.Sheet;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.scene.control.Button;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Servers of ~/.ssh/config, or of another file written the same way, saved here all at once. The file itself is never written. */
final class ConfigSheet extends Sheet {

    private static final double WIDE = 1010;
    private static final double TALLEST = 460;

    /** @param name what it is called on the map */
    private record Way(Opener opener, String name) {
    }

    private final Supplier<List<SavedSession>> saved;
    private final Consumer<List<SavedSession>> onBring;
    private final ConfigMap map;
    private final VBox asked = new VBox();
    private ConfigImport its;
    private SshConfig.Reading read;
    private boolean agent;
    private Way way;
    /** Picked by hand: what is heard later does not change it. */
    private boolean said;

    /**
     * @param saved   the servers that are saved now
     * @param onBring takes the servers to save
     */
    ConfigSheet(String me, Supplier<List<SavedSession>> saved, Consumer<List<SavedSession>> onBring, Runnable onClose) {
        super(t("import servers"), onClose);
        this.saved = saved;
        this.onBring = onBring;
        setPrefWidth(WIDE);
        map = new ConfigMap(me);
        map.setOnChange(this::counted);
        ChangeListener<Number> tall = (observable, before, now) -> tall();
        sceneProperty().addListener((observable, before, now) -> {
            if (before != null) {
                before.heightProperty().removeListener(tall);
            }
            if (now != null) {
                now.heightProperty().addListener(tall);
                tall();
            }
        });
    }

    /** Reads a file away from the thread that draws: it may lie on another machine. */
    void open(Path file) {
        clearBody();
        clearActions();
        unpin();
        setSubtitle(KeysSheet.home(file.toString()));
        say(Tone.WORKING, t("reading"));
        Thread thread = new Thread(() -> {
            SshConfig.Reading reading = SshConfig.look(file);
            Platform.runLater(() -> show(reading));
        }, "kubo-config");
        thread.setDaemon(true);
        thread.start();
    }

    void show(SshConfig.Reading reading) {
        read = reading;
        its = ConfigImport.of(reading, saved.get());
        clearBody();
        clearActions();
        say(Tone.NOTE, "");
        String file = KeysSheet.home(reading.file().toString());
        if (its.lines().isEmpty() && reading.left().isEmpty()) {
            unpin();
            its = null;
            setSubtitle(file);
            add(Sheet.words(switch (reading.problem()) {
                case ABSENT -> t("no file there");
                case UNREADABLE -> t("unreadable file");
                case OTHER -> t("too big for an ssh config file");
                case NONE -> t("no server in it");
            }));
            primary(t("another file"), this::choose);
            return;
        }
        long many = its.lines().stream().filter(Line::named).count() + reading.left().size();
        setSubtitle(file + "  \u00b7  " + (many == 1 ? t("1 server") : t("{0} servers", many)));
        secondary(t("another file"), this::choose);
        primary(t("import"), this::bring);
        asked.getChildren().clear();
        add(asked);
        map.show(its, reading.left());
        tall();
        pin(map);
        ways();
    }

    /** The keys an agent holds have been heard of. */
    void agent(boolean holds) {
        agent = holds;
        if (its != null) {
            ways();
        }
    }

    /** As tall as what is in it, as long as the question and the buttons under it stay in sight. */
    private void tall() {
        if (its == null || getScene() == null) {
            return;
        }
        double tall = Math.min(Math.min(TALLEST, getScene().getHeight() - 270), map.whole(Math.min(WIDE, getScene().getWidth() - 48)));
        map.setMinHeight(tall);
        map.setPrefHeight(tall);
        map.setMaxHeight(tall);
    }

    /** What can sign in where the file names nothing: the keys ssh tries by itself, an agent, a password. */
    private void ways() {
        List<Way> all = new ArrayList<>();
        for (Path key : read.usual()) {
            all.add(new Way(new Opener(Auth.KEY, key.toString()), key.getFileName().toString()));
        }
        if (agent) {
            all.add(new Way(new Opener(Auth.AGENT, ""), t("key agent")));
        }
        all.add(new Way(new Opener(Auth.PASSWORD, ""), t("password")));
        if (!said || !all.contains(way)) {
            way = all.stream().filter(one -> one.name().equals("id_ed25519")).findFirst().orElse(all.get(0));
        }
        map.opener(way.name());
        asked.getChildren().clear();
        long open = its.lines().stream().filter(one -> one.state() == ConfigImport.State.NEW && one.open()).count();
        Sheet.show(asked, open > 0 && all.size() > 1);
        if (open > 0) {
            Segments<Way> pick = new Segments<>(all.stream().map(one -> new Cell<>(one, one.name())).toList(), way, one -> {
                said = true;
                way = one;
                map.opener(one.name());
            });
            asked.getChildren().add(Sheet.lines(List.of(Sheet.quiet(open == 1 ? t("1 server names no key") : t("{0} servers name no key", open)),
                    pick)));
        }
        counted();
    }

    private void counted() {
        Button go = primaryButton();
        if (go == null || its == null) {
            return;
        }
        int many = map.taken().size();
        go.setText(many == 0 ? t("import") : many == 1 ? t("import 1 server") : t("import {0} servers", many));
        go.setDisable(many == 0);
    }

    private void bring() {
        onBring.accept(its.sessions(map.taken(), way.opener()));
    }

    private void choose() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(t("Choose an ssh config file"));
        File folder = read == null ? null : read.file().toAbsolutePath().getParent().toFile();
        File ssh = KeyMaker.folder().toFile();
        chooser.setInitialDirectory(folder != null && folder.isDirectory() ? folder : ssh.isDirectory() ? ssh : null);
        File picked = chooser.showOpenDialog(getScene().getWindow());
        if (picked != null) {
            open(picked.toPath());
        }
    }

    ConfigMap mapForPreview() {
        return map;
    }
}
