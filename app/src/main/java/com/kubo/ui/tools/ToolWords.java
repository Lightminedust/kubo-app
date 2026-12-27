package com.kubo.ui.tools;

import com.kubo.model.tools.Helper;
import com.kubo.model.tools.HelpersReport.Reason;

import static com.kubo.i18n.Words.t;

/** What is said of the programs a server has or has not. */
final class ToolWords {

    private ToolWords() {
    }

    /** What was found on the server that this one would open. */
    static String reason(Reason reason) {
        int many = reason.many();
        return switch (reason.found()) {
            case OPEN -> many == 1 ? t("1 port open to everybody") : t("{0} ports open to everybody", many);
            case GUESSES -> t("{0} passwords refused in a day", many);
            case DISKS -> many == 1 ? t("1 disk never checked") : t("{0} disks never checked", many);
            case ALONE -> t("docker is here without it");
            case CONTAINERS -> many == 1 ? t("1 docker file") : t("{0} docker files", many);
            case CLONES -> many == 1 ? t("1 clone here") : t("{0} clones here", many);
            case GITHUB -> many == 1 ? t("1 clone from github") : t("{0} clones from github", many);
            case NODE -> many == 1 ? t("1 javascript project") : t("{0} javascript projects", many);
            case PYTHON -> many == 1 ? t("1 python project") : t("{0} python projects", many);
            case ARCHIVES -> many == 1 ? t("1 {0} file", ending(reason.helper())) : t("{0} {1} files", many, ending(reason.helper()));
            case BASES -> many == 1 ? t("1 sqlite database") : t("{0} sqlite databases", many);
            case BANS -> t("the bans of fail2ban");
            case SCRIPTS -> many == 1 ? t("1 {0} file", ".sh") : t("{0} {1} files", many, ".sh");
        };
    }

    private static String ending(Helper helper) {
        return switch (helper) {
            case UNZIP -> ".zip";
            case XZ -> ".xz";
            case ZSTD -> ".zst";
            default -> ".bz2";
        };
    }
}
