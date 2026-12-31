package com.kubo.ui.files;

import com.kubo.model.files.FileText;
import com.kubo.ui.docker.BenchSample;
import com.kubo.ui.docker.DockerfilePage;
import com.kubo.ui.docker.EnginePage;
import com.kubo.ui.docker.EngineSample;
import com.kubo.ui.docker.LayerSample;
import com.kubo.ui.kubernetes.ManifestPage;
import com.kubo.ui.kubernetes.ManifestSample;
import com.kubo.ui.look.Scenery;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.function.Consumer;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Scene;
import javafx.scene.paint.Color;
import javax.imageio.ImageIO;

/** Draws the files of Docker and Kubernetes as the editor shows them. */
public final class PagesPreview {

    private static Path output;

    private PagesPreview() {
    }

    public static void main(String[] args) throws Exception {
        output = Path.of(args[0]);
        Files.createDirectories(output);
        CountDownLatch done = new CountDownLatch(1);
        Platform.startup(() -> {
            try {
                Map<String, String> shop = BenchSample.files();
                file("page-compose", "/srv/shop/compose.yml", shop, false, editor -> { });
                file("page-compose-text", "/srv/shop/compose.yml", shop, false, editor -> {
                    editor.setViewing(false);
                    editor.settlePage("STRIPE_KEY:");
                });
                file("page-compose-image", "/srv/shop/compose.yml", shop, false, editor -> {
                    editor.setViewing(false);
                    editor.proposeAt(shop.get("/srv/shop/compose.yml").indexOf("image: nginx") + 7);
                });
                Map<String, String> cluster = ManifestSample.files();
                file("page-kube", "/srv/k8s/shop.yaml", cluster, false, editor -> { });
                file("page-kube-parts", "/srv/parts/api.yaml", cluster, false, editor -> { });
                file("page-kube-many", "/srv/many/many.yaml", cluster, false, editor -> { });
                file("page-kube-small", "/srv/notes/notes.yaml", cluster, false, editor -> { });
                file("page-kube-flaws", "/srv/old/shop.yaml", cluster, false, editor -> { });
                for (String part : new String[]{"IMAGE", "COPIES", "PORTS", "VARIABLES", "GIVEN", "MEMORY", "CORES", "CHECKS"}) {
                    kube("page-kube-api-" + part.toLowerCase(java.util.Locale.ROOT), cluster, "Deployment", "api", part);
                }
                kube("page-kube-service", cluster, "Service", "api", "WAYS");
                kube("page-kube-leads", cluster, "Service", "api", "LEADS");
                kube("page-kube-door", cluster, "Ingress", "shop", "RULES");
                kube("page-kube-certificates", cluster, "Ingress", "shop", "CERTIFICATES");
                kube("page-kube-config", cluster, "ConfigMap", "shop-config", "VALUES");
                kube("page-kube-secret", cluster, "Secret", "shop-secrets", "VALUES");
                kube("page-kube-claim", cluster, "PersistentVolumeClaim", "uploads", "ROOM");
                kube("page-kube-scaler", cluster, "HorizontalPodAutoscaler", "api", "BETWEEN");
                kube("page-kube-job", cluster, "CronJob", "backup", "SCHEDULE");
                kube("page-kube-add", cluster, "", "", "ADD");
                kube("page-kube-space", cluster, "", "", "SPACE");
                file("page-kube-text", "/srv/k8s/shop.yaml", cluster, false, editor -> {
                    editor.setViewing(false);
                    editor.settlePage("readinessProbe:");
                });
                Map<String, String> made = LayerSample.files();
                file("page-layers", "/srv/shop/api/Dockerfile", made, false, editor -> { });
                file("page-layers-flaws", "/srv/figures/worker/Dockerfile", made, false, editor -> { });
                file("page-layers-small", "/srv/notes/web/Dockerfile", made, false, editor -> { });
                file("page-layers-new", "/srv/new/Dockerfile", made, false, editor -> { });
                for (String part : new String[]{"STARTS", "USER", "PORTS", "VARIABLES", "HEALTH", "LEFT", "IMAGES", "ADD"}) {
                    layers("page-layers-" + part.toLowerCase(java.util.Locale.ROOT), made, 0, part);
                }
                layers("page-layers-from", made, 11, "");
                layers("page-layers-run", made, 15, "");
                layers("page-layers-copy", made, 16, "");
                layers("page-layers-env", made, 14, "");
                layers("page-layers-line", made, 9, "LINE");
                file("page-layers-text", "/srv/figures/worker/Dockerfile", made, false, editor -> {
                    editor.setViewing(false);
                    editor.settlePage("WORKDIR");
                });
                Map<String, String> flows = com.kubo.ui.github.file.FlowSample.files();
                flow("page-flow", flows, "deploy", "", -1, "");
                flow("page-flow-flaws", flows, "old", "", -1, "");
                flow("page-flow-many", flows, "release", "", -1, "");
                flow("page-flow-small", flows, "nightly", "", -1, "");
                flow("page-flow-new", flows, "new", "", -1, "");
                for (String part : new String[]{"RIGHTS", "SECRETS", "SAME"}) {
                    flow("page-flow-" + part.toLowerCase(java.util.Locale.ROOT), flows, "deploy", "", -1, part);
                }
                for (String part : new String[]{"STEPS", "RUNNER", "AFTER", "TIMES", "PLACE", "KEY"}) {
                    flow("page-flow-job-" + part.toLowerCase(java.util.Locale.ROOT), flows, "deploy", "test", -1, part);
                }
                flow("page-flow-step-action", flows, "deploy", "image", 3, "");
                flow("page-flow-step-with", flows, "deploy", "image", 3, "WITH");
                flow("page-flow-step-run", flows, "deploy", "test", 3, "DOES");
                flow("page-flow-step-more", flows, "deploy", "test", 3, "MORE");
                file("page-flow-text", "/srv/shop/.github/workflows/deploy.yml", flows, false, editor -> {
                    editor.setViewing(false);
                    editor.settlePage("services:");
                });
                file("page-flow-text-uses", "/srv/shop/.github/workflows/deploy.yml", flows, false, editor -> {
                    editor.setViewing(false);
                    editor.proposeAt(flows.get("/srv/shop/.github/workflows/deploy.yml").indexOf("uses: docker/login") + 12);
                });
                Map<String, String> lines = com.kubo.ui.github.file.LineSample.files();
                line("page-ignore", lines, "/srv/shop/.gitignore", "", "");
                line("page-ignore-flaws", lines, "/srv/shop/.gitignore", "", "FLAWS");
                line("page-ignore-line", lines, "/srv/shop/.gitignore", "3", "");
                line("page-ignore-add", lines, "/srv/shop/.gitignore", "", "ADD");
                line("page-ignore-new", lines, "/srv/shop/web/.gitignore", "", "");
                line("page-attributes", lines, "/srv/shop/.gitattributes", "", "");
                line("page-attributes-line", lines, "/srv/shop/.gitattributes", "2", "");
                line("page-owners", lines, "/srv/shop/.github/CODEOWNERS", "", "");
                line("page-owners-line", lines, "/srv/shop/.github/CODEOWNERS", "3", "");
                line("page-settings", lines, "/srv/shop/.git/config", "", "");
                line("page-settings-pull", lines, "/srv/shop/.git/config", "", "PULL");
                line("page-settings-remote", lines, "/srv/shop/.git/config", "remote origin", "");
                line("page-settings-account", lines, "/home/deploy/.gitconfig", "", "");
                line("page-modules", lines, "/srv/shop/.gitmodules", "", "");
                line("page-dependabot", lines, "/srv/shop/.github/dependabot.yml", "", "");
                line("page-dependabot-one", lines, "/srv/shop/.github/dependabot.yml", "0", "");
                line("page-dependabot-where", lines, "/srv/shop/.github/dependabot.yml", "1", "WHERE");
                file("page-ignore-text", "/srv/shop/.gitignore", lines, false, editor -> {
                    editor.setViewing(false);
                    editor.settlePage("node_modules");
                });
                engine("page-engine", "set", "");
                engine("page-engine-new", "none", "");
                engine("page-engine-sixty", "many", "");
                engine("page-engine-flaws", "wrong", "FLAWS");
                for (String part : new String[]{"PORTS", "GOES", "NAMES", "MIRRORS", "OTHERS"}) {
                    engine("page-engine-" + part.toLowerCase(java.util.Locale.ROOT), "set", part);
                }
                file("page-engine-text", "/etc/docker/daemon.json", EngineSample.files("wrong"), false, editor -> {
                    editor.setViewing(false);
                    editor.settlePage("live-restore");
                });
            } catch (IOException | RuntimeException e) {
                e.printStackTrace();
            } finally {
                done.countDown();
            }
        });
        done.await();
        Platform.exit();
    }

    private static void flow(String name, Map<String, String> there, String which, String job, int step, String part) throws IOException {
        file(name, "/srv/shop/.github/workflows/" + which + ".yml", there, false, editor -> {
            if (!job.isEmpty() || !part.isEmpty()) {
                ((com.kubo.ui.github.file.FlowPage) editor.drawn()).look(job, step, part);
            }
        });
    }

    /** @param key the line that is looked at, empty for the whole */
    private static void line(String name, Map<String, String> there, String path, String key, String part) throws IOException {
        file(name, path, there, false, editor -> {
            if (key.isEmpty() && part.isEmpty()) {
                return;
            }
            if (editor.drawn() instanceof com.kubo.ui.github.file.RulePage page) {
                page.look(key.isEmpty() ? 0 : Integer.parseInt(key), part);
            } else if (editor.drawn() instanceof com.kubo.ui.github.file.DependPage page) {
                page.look(key.isEmpty() ? -1 : Integer.parseInt(key), part);
            } else if (editor.drawn() instanceof com.kubo.ui.github.file.SettingsPage page) {
                page.look(key, part);
            }
        });
    }

    private static void engine(String name, String which, String part) throws IOException {
        file(name, "/etc/docker/daemon.json", EngineSample.files(which), false, editor -> {
            if (!part.isEmpty()) {
                ((EnginePage) editor.drawn()).look(part);
            }
        });
    }

    private static void layers(String name, Map<String, String> there, int line, String part) throws IOException {
        file(name, "/srv/shop/api/Dockerfile", there, false, editor -> ((DockerfilePage) editor.drawn()).look(line, part));
    }

    private static void kube(String name, Map<String, String> there, String kind, String its, String part) throws IOException {
        file(name, "/srv/k8s/shop.yaml", there, false, editor -> ((ManifestPage) editor.drawn()).look(kind, its, part));
    }

    private static void file(String name, String path, Map<String, String> there, boolean reading, Consumer<FileEditor> set) throws IOException {
        String only = System.getProperty("kubo.only", "");
        if (!only.isEmpty() && !name.matches(only)) {
            return;
        }
        FileEditor editor = new FileEditor(null, path, reading);
        there.forEach((its, text) -> {
            if (!its.equals(path)) {
                editor.knowFile(its, text);
            }
        });
        Scene scene = new Scene(Scenery.behind(editor), 1365, 732, Color.web("#050508"));
        editor.getScene().getRoot().applyCss();
        editor.getScene().getRoot().layout();
        editor.show(new FileText(path, there.get(path), "1726400000.123456789:7412:393221", false, "", ""));
        turns(editor);
        set.accept(editor);
        turns(editor);
        ImageIO.write(SwingFXUtils.fromFXImage(scene.snapshot(null), null), "png", output.resolve(name + ".png").toFile());
        editor.shutdown();
    }

    /** What is put off to the next turn happens here, as it does in a window. */
    private static void turns(FileEditor editor) {
        for (int i = 0; i < 4; i++) {
            editor.getScene().getRoot().applyCss();
            editor.getScene().getRoot().layout();
            Object turn = new Object();
            Platform.runLater(() -> Platform.exitNestedEventLoop(turn, null));
            Platform.enterNestedEventLoop(turn);
        }
    }
}
