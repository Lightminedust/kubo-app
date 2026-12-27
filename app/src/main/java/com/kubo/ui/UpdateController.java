package com.kubo.ui;

import static com.kubo.i18n.Words.t;

import com.kubo.platform.Host;
import com.kubo.update.BuildInfo;
import com.kubo.update.Release;
import com.kubo.update.ReleaseClient;
import com.kubo.update.UpdateInstaller;
import com.kubo.update.UpdateSettings;
import javafx.application.Platform;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;

/** One asynchronous check per launch. Download and installation both require a user action. */
public final class UpdateController implements AutoCloseable {
    private final Stage owner;
    private final BuildInfo build;
    private final ReleaseClient client;
    private final Path cache;
    private final UpdateSettings settings;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "kubo-updates"); thread.setDaemon(true); return thread;
    });
    private StackPane layer;
    private Sheet sheet;
    private UpdateWay way;
    private Consumer<String> onFound = version -> { };
    private Future<?> operation;
    private volatile long generation;
    private volatile boolean closed;
    private boolean busy, handingOff, handedOff;
    private Release release;
    private Release.Asset asset;
    private UpdateInstaller.Prepared prepared;

    public UpdateController(Stage owner) {
        this(owner, BuildInfo.current(), new ReleaseClient(), Path.of(System.getProperty("user.home"), ".kubo", "updates"));
    }

    UpdateController(Stage owner, BuildInfo build, ReleaseClient client, Path cache) {
        this.owner = owner;
        this.build = build;
        this.client = client;
        this.cache = cache;
        this.settings = new UpdateSettings(cache.resolve("settings.properties"));
        owner.addEventFilter(javafx.stage.WindowEvent.WINDOW_CLOSE_REQUEST, event -> {
            if (handingOff && !handedOff) event.consume();
        });
    }

    public void start() {
        operation = worker.submit(() -> {
            Path result = cache.resolve("last-result.txt");
            try {
                if (Files.isRegularFile(result)) {
                    String outcome = Files.readString(result).replace("\uFEFF", "").strip();
                    Files.delete(result);
                    if (outcome.startsWith("failed:")) {
                        Platform.runLater(() -> { if (!closed) {
                            step(UpdateWay.Step.UNREACHED);
                            sheet.say(KuboCard.Tone.PROBLEM, t("the update did not finish") + ": " + outcome.substring(7).strip());
                        } });
                        return;
                    }
                }
            } catch (IOException ignored) { }
            if (settings.automatic()) Platform.runLater(() -> { if (!closed) check(false); });
        });
    }

    public void checkManually() { check(true); }

    /** Told of a version that can be had and does not run here yet. */
    public void setOnFound(Consumer<String> onFound) { this.onFound = onFound; }

    /** The one that was found, or null. */
    public String found() { return release == null ? null : release.version().toString(); }

    private void check(boolean manual) {
        if (closed) return;
        if (busy || prepared != null) { show(); return; }
        long ticket = ++generation;
        busy = true;
        if (manual) {
            step(UpdateWay.Step.LOOKING);
            sheet.say(KuboCard.Tone.WORKING, t("looking for a version"));
        }
        operation = worker.submit(() -> {
            try {
                var latest = client.latest();
                ui(ticket, () -> {
                    busy = false;
                    if (latest.isPresent() && latest.get().version().compareTo(build.version()) > 0) {
                        release = latest.get();
                        asset = release.assetFor(build).orElse(null);
                        onFound.accept(release.version().toString());
                        offer();
                    } else if (manual) {
                        step(latest.isPresent() ? UpdateWay.Step.CURRENT : UpdateWay.Step.NONE);
                        sheet.say(latest.isPresent() ? KuboCard.Tone.DONE : KuboCard.Tone.NOTE,
                                latest.isPresent() ? t("up to date") : t("no version published"));
                    }
                });
            } catch (IOException | RuntimeException failure) {
                ui(ticket, () -> {
                    busy = false;
                    if (manual) {
                        step(UpdateWay.Step.UNREACHED);
                        sheet.say(KuboCard.Tone.PROBLEM, said(failure));
                        sheet.primary(t("try again"), this::checkManually);
                    }
                });
            }
        });
    }

    /** Why it did not work; a computer without a connection only names the address it did not find. */
    private static String said(Exception failure) {
        return failure instanceof java.net.UnknownHostException ? t("no connection to {0}", failure.getMessage())
                : failure instanceof java.net.SocketTimeoutException ? t("no answer") : failure.getMessage() == null ? t("no answer")
                : failure.getMessage();
    }

    /** Whether Kubo can put it in place by itself. */
    private boolean able() {
        return asset != null && build.launcher() != null;
    }

    private void offer() {
        step(UpdateWay.Step.FOUND);
        way.found(release.version().toString(), asset == null ? 0 : asset.size(), able());
        if (able()) {
            sheet.section(t("file"), Sheet.words(asset.name()));
        } else {
            sheet.section(t("file"), Sheet.quiet(asset == null ? t("none for this build") : t("this build does not update itself")));
        }
        sheet.secondary(t("release notes"), this::openRelease);
        sheet.primary(able() ? t("download") : t("open its page"), able() ? this::download : this::openRelease);
    }

    private void download() {
        long ticket = ++generation;
        busy = true;
        step(UpdateWay.Step.COMING);
        way.coming(0);
        sheet.section(t("file"), Sheet.words(asset.name()));
        sheet.secondary(t("cancel"), this::dismiss);
        operation = worker.submit(() -> {
            UpdateInstaller.Prepared pending = null;
            try {
                Files.createDirectories(cache);
                Path job = Files.createTempDirectory(cache, "update-");
                Path file = client.download(asset, job, value -> ui(ticket, () -> way.coming(value)));
                ui(ticket, () -> way.show(UpdateWay.Step.CHECKING));
                pending = UpdateInstaller.prepare(build, asset, file);
                UpdateInstaller.Prepared ready = pending;
                if (closed || ticket != generation) { ready.discard(); return; }
                Platform.runLater(() -> {
                    if (closed || ticket != generation) { discard(ready); return; }
                    busy = false;
                    prepared = ready;
                    ready();
                });
            } catch (IOException | RuntimeException failure) {
                if (pending != null) discard(pending);
                ui(ticket, () -> { busy = false; offer(); sheet.say(KuboCard.Tone.PROBLEM, said(failure)); });
            }
        });
    }

    private void ready() {
        step(UpdateWay.Step.READY);
        sheet.section(t("then"), Sheet.words(t("Kubo closes, installs {0} and opens again", release.version())));
        sheet.section("", Sheet.tone(Sheet.words(t("the SSH connections that are open are closed")), "warn"));
        sheet.secondary(t("later"), this::dismiss);
        sheet.primary(build.kind().portable() ? t("restart and update") : t("close and install"), this::install);
    }

    private void install() {
        if (prepared == null || handingOff) return;
        if (Window.getWindows().stream().anyMatch(window -> window instanceof Stage && window.isShowing() && window != owner)) {
            sheet.say(KuboCard.Tone.PROBLEM, t("close the other Kubo windows first"));
            return;
        }
        handingOff = true;
        way.show(UpdateWay.Step.INSTALLING);
        sheet.say(KuboCard.Tone.WORKING, t("installing"));
        long ticket = ++generation;
        UpdateInstaller.Prepared ready = prepared;
        operation = worker.submit(() -> {
            try {
                ready.start();
                ui(ticket, () -> { handedOff = true; prepared = null; Platform.exit(); });
            } catch (IOException failure) {
                ui(ticket, () -> {
                    handingOff = false;
                    way.show(UpdateWay.Step.READY);
                    sheet.say(KuboCard.Tone.PROBLEM, said(failure));
                });
            }
        });
    }

    /** The window as it stands at that step: what runs here, and under it what the step adds. */
    private void step(UpdateWay.Step step) {
        show();
        way.show(step);
        sheet.clearBody();
        sheet.clearActions();
        sheet.say(KuboCard.Tone.NOTE, "");
        sheet.section(com.kubo.i18n.Words.context("version", "installed"), Sheet.words(build.version() + "  \u00b7  " + build.description()));
        sheet.section(t("at startup"), new Sheet.Check(t("look for a version"), "", settings.automatic(), on -> {
            try {
                settings.automatic(on);
            } catch (IOException failure) {
                sheet.say(KuboCard.Tone.PROBLEM, t("not saved: {0}", failure.getMessage()));
            }
        }));
    }

    private void show() {
        if (sheet == null) {
            way = new UpdateWay(build.version().toString());
            sheet = new Sheet(t("updates"), this::dismiss);
            sheet.pin(way);
        }
        if (layer == null) {
            sheet.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
            layer = new StackPane(sheet);
            layer.getStyleClass().add("picker-scrim");
            // Nothing goes through to the screen under it.
            layer.addEventHandler(MouseEvent.MOUSE_CLICKED, MouseEvent::consume);
            layer.addEventHandler(KeyEvent.KEY_PRESSED, event -> {
                if (event.getCode() == KeyCode.ESCAPE) {
                    dismiss();
                } else if (event.getCode() == KeyCode.ENTER && sheet.primaryButton() != null) {
                    sheet.primaryButton().fire();
                }
                event.consume();
            });
            KuboWindow.of(owner).cover(layer);
            sheet.requestFocus();
        }
    }

    private void openRelease() {
        try { Host.openLink(release.page().toString()); }
        catch (IOException failure) { sheet.say(KuboCard.Tone.PROBLEM, t("not opened: {0}", failure.getMessage())); }
    }

    private void dismiss() {
        if (handingOff) return;
        generation++;
        if (operation != null) operation.cancel(true);
        busy = false;
        if (prepared != null) { discard(prepared); prepared = null; }
        KuboWindow.of(owner).cover(null);
        layer = null;
        // Built again next time, in the language spoken then.
        sheet = null;
    }

    private void ui(long ticket, Runnable action) { Platform.runLater(() -> { if (!closed && generation == ticket) action.run(); }); }

    /** Only for the previews and the tests: the window as it is drawn at that step, without anything being fetched. */
    void stepForPreview(UpdateWay.Step step, Release its, double done) {
        release = its;
        asset = its == null ? null : its.assetFor(build).orElse(null);
        switch (step) {
            case FOUND -> offer();
            case READY -> { way(); ready(); }
            default -> { way(); step(step); if (step == UpdateWay.Step.COMING) way.coming(done); }
        }
    }

    private void way() {
        show();
        if (release != null) way.found(release.version().toString(), asset == null ? 0 : asset.size(), able());
    }

    private void discard(UpdateInstaller.Prepared value) {
        // This directory was created by prepare(), outside the live application and user data.
        Thread cleanup = new Thread(() -> { try { value.discard(); } catch (IOException ignored) { } }, "kubo-update-cleanup");
        cleanup.setDaemon(true); cleanup.start();
    }

    @Override public void close() {
        closed = true;
        generation++;
        if (operation != null) operation.cancel(true);
        if (!handedOff && prepared != null) discard(prepared);
        worker.shutdownNow();
    }
}
