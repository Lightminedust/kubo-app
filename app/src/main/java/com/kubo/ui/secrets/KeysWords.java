package com.kubo.ui.secrets;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.model.secrets.Secrets;
import com.kubo.model.secrets.Secrets.Kind;
import com.kubo.model.secrets.Secrets.Reach;
import com.kubo.model.secrets.Secrets.Secret;
import com.kubo.model.secrets.Secrets.Tone;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import javafx.scene.paint.Color;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/** What is said of a key, a token or a certificate, and the sign and the colour it is said with. */
final class KeysWords {

    /** What stands between a secret and whoever comes across its file. */
    record Guard(Glyph.Kind sign, String words, Color ink) {
    }

    private KeysWords() {
    }

    static Color ink(Tone tone) {
        return switch (tone) {
            case BAD -> FineSigns.FAULT;
            case WARN -> MapSigns.AMBER;
            case OK -> MapSigns.GREEN;
            case UNSEEN -> Flow.QUIET;
        };
    }

    static Glyph.Kind sign(Kind kind) {
        return switch (kind) {
            case SSH_KEY, GPG, TLS_KEY -> Glyph.Kind.KEY;
            case AUTHORIZED -> Glyph.Kind.PEOPLE;
            case GH_LOGIN, CREDENTIAL, REMOTE -> Glyph.Kind.BRANCH;
            case SHELL_VAR -> Glyph.Kind.TERMINAL;
            case DOTENV, NETRC -> Glyph.Kind.FILE;
            case DOCKER, KUBE -> Glyph.Kind.BOX;
            case NPM, PYPI -> Glyph.Kind.PACKAGE;
            case AWS -> Glyph.Kind.GLOBE;
            case HOST_KEY -> Glyph.Kind.SERVER;
            case CERTIFICATE -> Glyph.Kind.SHIELD_CHECK;
        };
    }

    /** Whose it is; what proves the server itself belongs to no account. */
    static String holder(Secret secret) {
        return switch (secret.kind()) {
            case HOST_KEY, CERTIFICATE, TLS_KEY -> "";
            default -> secret.owner();
        };
    }

    /** What it is, under its name. */
    static String what(Secret secret, Instant now) {
        if (secret.kind() == Kind.DOTENV) {
            int name = secret.path().lastIndexOf('/');
            return name > 0 ? secret.path().substring(0, name) : secret.path();
        }
        String type = secret.facts().getOrDefault("type", "");
        String more = secret.kind() == Kind.SSH_KEY && !type.isEmpty() ? type.split(" ")[0]
                : secret.facts().getOrDefault("token", "").isEmpty() ? "" : t(secret.facts().get("token"));
        String said = more.isEmpty() ? t(secret.kind().word()) : secret.kind() == Kind.SSH_KEY ? t(secret.kind().word()) + "  \u00b7  " + more : more;
        String age = secret.kind() == Kind.SSH_KEY ? age(secret.lying().written(), now) : "";
        return age.isEmpty() ? said : said + "  \u00b7  " + age;
    }

    /** How long ago, in the largest unit that fits; empty when it was not read. */
    static String age(Instant written, Instant now) {
        if (written == null) {
            return "";
        }
        long days = Math.max(0, Duration.between(written, now).toDays());
        return days == 0 ? t("today") : days == 1 ? t("1 day") : days < 60 ? t("{0} days", days) : days < 730 ? t("{0} months", days / 30)
                : t("{0} years", days / 365);
    }

    /** Who may read its file. */
    static Guard readers(Secret secret) {
        Reach reach = secret.lying().reach();
        if (secret.kind() == Kind.AUTHORIZED) {
            // It holds no secret: what counts is who may write in it.
            return secret.tooOpen() ? new Guard(Glyph.Kind.EYE, t("others write in it"), FineSigns.FAULT)
                    : new Guard(Glyph.Kind.LOCK, secret.owner(), MapSigns.GREEN);
        }
        return switch (reach) {
            case EVERYONE -> new Guard(Glyph.Kind.EYE, t("everyone"), secret.tone() == Tone.WARN ? MapSigns.AMBER : FineSigns.FAULT);
            case GROUP -> new Guard(Glyph.Kind.EYE, group(secret), secret.tone() == Tone.BAD ? FineSigns.FAULT : MapSigns.AMBER);
            case OWNER -> new Guard(Glyph.Kind.LOCK, secret.owner(), MapSigns.GREEN);
            case UNREAD -> new Guard(Glyph.Kind.EYE, "?", Flow.QUIET);
        };
    }

    private static String group(Secret secret) {
        List<String> with = secret.lying().with();
        return with.isEmpty() ? t("its group") : with.size() == 1 ? with.get(0) : with.size() == 2 ? String.join(", ", with)
                : t("{0} accounts", with.size());
    }

    /** What protects it besides the rights of its file. */
    static Guard guard(Secret secret) {
        String pass = secret.facts().getOrDefault("passphrase", "");
        return switch (secret.kind()) {
            case SSH_KEY -> switch (pass) {
                case "yes" -> new Guard(Glyph.Kind.LOCK, t("passphrase"), MapSigns.GREEN);
                case "none" -> new Guard(Glyph.Kind.FILE, t("no passphrase"), MapSigns.AMBER);
                default -> new Guard(Glyph.Kind.FILE, "?", Flow.QUIET);
            };
            case GH_LOGIN -> secret.flags().contains("kept in clear") ? clear() : new Guard(Glyph.Kind.LOCK, t("keyring"), MapSigns.GREEN);
            case DOCKER -> secret.facts().containsKey("kept by") ? new Guard(Glyph.Kind.LOCK, secret.facts().get("kept by"), MapSigns.GREEN)
                    : clear();
            case CREDENTIAL, NPM, PYPI, AWS, KUBE, NETRC -> clear();
            case REMOTE -> new Guard(Glyph.Kind.LINK, t("in the address"), FineSigns.FAULT);
            case SHELL_VAR -> new Guard(Glyph.Kind.TERMINAL, t("shell file"), MapSigns.AMBER);
            case DOTENV -> new Guard(Glyph.Kind.FILE, many(secret, "secrets", t("1 secret"), "{0} secrets"), Flow.MUTED);
            case AUTHORIZED, GPG -> new Guard(Glyph.Kind.KEY, many(secret, "keys", t("1 key"), "{0} keys"), Flow.MUTED);
            case HOST_KEY -> new Guard(Glyph.Kind.KEY, secret.facts().getOrDefault("type", ""),
                    secret.tone() == Tone.OK ? Flow.MUTED : ink(secret.tone()));
            case TLS_KEY -> new Guard(Glyph.Kind.FILE, t("in clear"), Flow.MUTED);
            case CERTIFICATE -> new Guard(Glyph.Kind.CLOCK, days(secret), ink(secret.flags().stream().anyMatch(flag -> flag.startsWith("expire"))
                    ? secret.tone() : Tone.OK));
        };
    }

    private static Guard clear() {
        return new Guard(Glyph.Kind.FILE, t("in clear"), MapSigns.AMBER);
    }

    private static String many(Secret secret, String fact, String one, String more) {
        String count = secret.facts().getOrDefault(fact, "0");
        return count.equals("1") ? one : t(more, count);
    }

    /** How long a certificate holds; below 0 it no longer does, and -1000 stands for not read. */
    static int left(Secret secret) {
        try {
            return Integer.parseInt(secret.facts().getOrDefault("days left", "-1000"));
        } catch (NumberFormatException unread) {
            return -1000;
        }
    }

    private static String days(Secret secret) {
        int left = left(secret);
        return left == -1000 ? "?" : left < 0 ? t("expired") : left == 1 ? t("1 day") : t("{0} days", left);
    }

    /** A place in the reader's words. */
    static String place(String place) {
        return place.startsWith("ssh as ") ? t("account {0}, here", place.substring("ssh as ".length())) : place.equals("this server's identity")
                || place.equals("registries") || place.equals("a cluster") || place.equals("1 registry") ? t(place)
                : place.endsWith(" registries") ? t("{0} registries", place.substring(0, place.indexOf(' '))) : place;
    }

    static Glyph.Kind placeSign(String place) {
        return place.startsWith("ssh as ") || place.startsWith("this server") ? Glyph.Kind.SERVER : place.contains("github")
                || place.contains("gitlab")
                ? Glyph.Kind.BRANCH : place.contains("registr") || place.contains("cluster") ? Glyph.Kind.BOX : place.equals("npm")
                || place.equals("pypi")
                ? Glyph.Kind.PACKAGE : place.contains(".") ? Glyph.Kind.GLOBE : Glyph.Kind.FOLDER;
    }

    static Color placeInk(String place) {
        return switch (placeSign(place)) {
            case SERVER -> MapSigns.GREEN;
            case BRANCH -> FineSigns.VIOLET;
            case GLOBE -> MapSigns.CYAN;
            default -> MapSigns.SAPPHIRE;
        };
    }

    /** What is wrong with it, in one line. */
    static String fault(Secret secret, String flag) {
        List<String> with = secret.lying().with();
        if (flag.endsWith("others can read it") || flag.equals("its group can read it")) {
            return secret.lying().reach() == Reach.EVERYONE ? t("everyone can read it") : with.isEmpty() ? t(flag)
                    : t("{0} can read it", with.size() > 3 ? t("{0} accounts", with.size()) : String.join(", ", with));
        }
        return flag.equals("no passphrase") ? t("no passphrase: a copy is enough") : t(flag);
    }

    /** The word that puts it right, or null when nothing here does. */
    static String cure(Secret secret, String flag) {
        if (flag.contains("can read it") || flag.contains("can change it")) {
            return t("keep to its owner");
        }
        return switch (flag) {
            case "no passphrase" -> t("lock it");
            case "token in the remote's address" -> t("move it out");
            case "in a shell file", "kept in clear" -> t("open the file");
            default -> null;
        };
    }

    static String state(Tone tone) {
        return switch (tone) {
            case BAD -> t("at risk");
            case WARN -> t("to look at");
            case OK -> t("well kept");
            case UNSEEN -> t("not read");
        };
    }

    static String who(Secrets read) {
        return read.me().equals("root") ? Words.context("state", "read as root") : t("read as {0}", read.me());
    }
}
