package com.kubo.ui;

import com.kubo.update.BuildInfo;
import com.kubo.update.PackageKind;
import com.kubo.update.Release;
import com.kubo.update.ReleaseClient;
import com.kubo.update.Version;
import javafx.stage.Stage;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;

/** The updates as they are used, against a publisher of this computer's own: nothing is asked of GitHub. */
public final class UpdateSteps {

    /** What GitHub would answer. */
    public enum Answer { SAME, NEWER, NOTHING }

    private static final byte[] FILE = "not a real installer".repeat(4_000).getBytes(StandardCharsets.UTF_8);

    private UpdateSteps() {
    }

    /** @param answer changed by the caller from one question to the next */
    public static UpdateController against(Stage owner, Answer[] answer) throws Exception {
        String print = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(FILE));
        BuildInfo build = new BuildInfo(Version.parse("1.8.0").orElseThrow(), PackageKind.EXE, "x86_64", Files.createTempFile("Kubo", ".exe"));
        return new UpdateController(owner, build, new ReleaseClient(address -> {
            if (answer[0] == Answer.NOTHING) {
                throw new java.net.UnknownHostException("api.github.com");
            }
            if (!address.equals(ReleaseClient.LATEST)) {
                return new ByteArrayInputStream(FILE);
            }
            String version = answer[0] == Answer.SAME ? "1.8.0" : "1.9.0";
            URI file = URI.create(Release.REPOSITORY + "/releases/download/v" + version + "/kubo-setup.exe");
            return new ByteArrayInputStream(("{\"draft\":false,\"prerelease\":false,\"tag_name\":\"v" + version
                    + "\",\"assets\":[{\"name\":\"kubo-setup.exe\","
                    + "\"digest\":\"sha256:" + print + "\",\"size\":" + FILE.length + ",\"state\":\"uploaded\",\"browser_download_url\":\"" + file
                    + "\"}]}")
                    .getBytes(StandardCharsets.UTF_8));
        }), Path.of(System.getProperty("user.home"), "updates-here"));
    }

    /** Whether nothing was put in place: the steps before that are all that is tried here. */
    public static boolean untouched() throws IOException {
        Path cache = Path.of(System.getProperty("user.home"), "updates-here");
        try (var all = Files.walk(cache)) {
            return all.noneMatch(one -> one.getFileName().toString().equals("install.log"));
        }
    }
}
