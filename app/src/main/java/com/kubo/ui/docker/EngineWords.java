package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.EngineCheck.Flaw;
import com.kubo.docker.EngineCommands.Now;
import com.kubo.docker.EngineCommands.Runs;
import com.kubo.docker.EngineFile;
import com.kubo.model.docker.ComposeFile.Log;
import java.util.List;
import java.util.Set;

/** What the drawing of Docker's own settings says. */
final class EngineWords {

    /** The settings that have a line of their own: the others are said as they are written. */
    static final Set<String> TOLD = Set.of("log-driver", "log-opts", "ip", "default-network-opts", EngineFile.GOES_ON, "dns", "registry-mirrors");

    private EngineWords() {
    }

    static String said(Flaw flaw) {
        return switch (flaw.what()) {
            case BROKEN -> flaw.said().isEmpty() ? t("line {0} cannot be read", flaw.line()) : t("line {0}: {1}", flaw.line(), flaw.said());
            case UNKNOWN -> t("{0} is unknown", flaw.key());
            case SHAPE -> t("{0} is not written as it has to be", flaw.key());
            case NO_DRIVER -> t("docker knows no log called {0}", flaw.said());
            case NO_SIZE -> t("{0} is no size", flaw.said());
            case NO_SCHEME -> t("{0} without https", flaw.said().replaceFirst("^https://", ""));
            case OPEN -> t("anybody can give docker orders");
            case TWICE -> t("{0} is there twice", flaw.key());
            case NO_LOG_LIMIT -> t("logs without a limit");
        };
    }

    /** What puts it right, null when somebody has to choose. */
    static String cure(Flaw flaw) {
        if (flaw.cure() == null) {
            return null;
        }
        return switch (flaw.what()) {
            case UNKNOWN -> flaw.said().isEmpty() ? t("remove it") : t("write {0}", flaw.said());
            case SHAPE -> flaw.key().equals("log-opts") ? t("put it right") : t("write {0}", flaw.said());
            case NO_SCHEME -> t("with https");
            case OPEN -> t("close it");
            case NO_LOG_LIMIT -> t("keep {0}", BoxWords.whole(30L << 20));
            default -> t("put it right");
        };
    }

    /** What becomes of what a new container writes. */
    static String log(Log log) {
        if (log == null || log.driver().isEmpty() && log.most().isEmpty()) {
            return t("no limit");
        }
        return BenchTold.log(log);
    }

    static String opens(EngineFile file) {
        String at = file.opensAt();
        return at.isEmpty() || at.equals("0.0.0.0") ? t("everyone") : at.startsWith("127.") ? t("this server only") : at;
    }

    static String some(List<String> all, String none) {
        return all.isEmpty() ? none : all.get(0).replaceFirst("^https?://", "") + (all.size() > 1 ? " +" + (all.size() - 1) : "");
    }

    static String many(EngineFile file) {
        int many = file.keys().size();
        return many == 0 ? t("nothing in it") : many == 1 ? t("1 setting") : t("{0} settings", many);
    }

    static String runs(Now now) {
        int many = now.runs().size();
        return many == 0 ? t("nothing runs") : many == 1 ? t("1 container") : t("{0} containers", many);
    }

    static List<String> endless(Now now) {
        return now.runs().stream().filter(Runs::endless).map(Runs::name).toList();
    }
}
