package com.kubo.model.secrets;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Every key, token and certificate found on the server: who holds it, where it lives, what it opens, and what is
 * wrong with how it is kept. Read from what the scan printed, which never holds a secret itself: a token comes as
 * its kind, a key as its type and fingerprint, a file as its mode and owner.
 *
 * @param me      the account the scan ran as: root, or the signed in one
 * @param closed  places the scan could not open: unknown, never "nothing there"
 * @param homes   the accounts whose home was looked at, and where each is
 * @param letIn   the public keys that open this server, by the account they open
 */
public record Secrets(String me, List<Secret> secrets, List<Identity> identities, List<String> closed,
                      Map<String, String> homes, List<LetIn> letIn) {

    /** A key that opens an account of this server, as its authorized_keys names it. */
    public record LetIn(String account, String fingerprint, String type, String name) {
    }

    /** Who may read a file. */
    public enum Reach { OWNER, GROUP, EVERYONE, UNREAD }

    /**
     * How the file of a secret lies on the disk.
     *
     * @param group   the group it is given to, empty when not read
     * @param with    who is in that group besides the one who holds it
     * @param written when it was last written, null when not read
     */
    public record Lying(Reach reach, String group, List<String> with, Instant written) {
        static final Lying UNREAD = new Lying(Reach.UNREAD, "", List.of(), null);
    }

    /** How a secret is kept. */
    public enum Tone { BAD, WARN, OK, UNSEEN }

    /** What a secret is. */
    public enum Kind {
        SSH_KEY("ssh key"), AUTHORIZED("keys let in"), GH_LOGIN("gh login"), CREDENTIAL("git password"),
        REMOTE("token in an address"), SHELL_VAR("variable"), DOTENV(".env"), DOCKER("docker login"),
        NPM("npm token"), PYPI("pypi password"), AWS("aws keys"), KUBE("cluster access"), NETRC("netrc password"),
        GPG("gpg keys"), HOST_KEY("host key"), CERTIFICATE("certificate"), TLS_KEY("tls key");

        private final String word;

        Kind(String word) {
            this.word = word;
        }

        public String word() {
            return word;
        }
    }

    /**
     * One secret.
     *
     * @param name   what to call it: a file name, a variable, a site
     * @param opens  what it gives access to, empty when that cannot be told
     * @param flags  what is wrong, in a few words each, worst first
     * @param facts  what else was read: its fingerprint, its kind of token, its mode
     * @param mode   its file mode, such as 600, empty when not read
     * @param lying  who may read its file, and when it was written
     */
    public record Secret(Kind kind, String owner, String path, String name, String opens, Tone tone,
                         List<String> flags, Map<String, String> facts, String mode, Lying lying) {

        Secret(Kind kind, String owner, String path, String name, String opens, Tone tone, List<String> flags,
               Map<String, String> facts, String mode) {
            this(kind, owner, path, name, opens, tone, flags, facts, mode, Lying.UNREAD);
        }

        /** The places it opens, one by one. */
        public List<String> places() {
            return opens.isBlank() ? List.of() : List.of(opens.split(",\\s*"));
        }

        /** The file its rights are read on: what is inside a folder, for those that are named by one. */
        public String file() {
            return kind == Kind.CERTIFICATE ? path.replaceFirst("/?$", "/") + "privkey.pem"
                    : kind == Kind.REMOTE ? path + "/.git/config" : path;
        }

        /** True when what is wrong with it is who may read it. */
        public boolean tooOpen() {
            return flags.stream().anyMatch(flag -> flag.contains("can read it") || flag.contains("can change it"));
        }

        private Secret with(String opens, Tone tone, List<String> flags, Lying lying) {
            return new Secret(kind, owner, path, name, opens, tone, List.copyOf(flags), facts, mode, lying);
        }

        /** True when a group or everyone may read the file. */
        public boolean shared() {
            return Secrets.shared(mode);
        }

        /** True when it is about GitHub: a login, a password for it, a key it pulls with. */
        public boolean github() {
            return opens.contains("github.com") || kind == Kind.GH_LOGIN
                    || name.toUpperCase(Locale.ROOT).contains("GITHUB") || name.toUpperCase(Locale.ROOT).startsWith("GH_");
        }
    }

    /**
     * Who an account commits as: its name and address, and the key its commits are signed with, if any.
     *
     * @param signingKey where the signing key is, or its id; empty when none is set
     * @param signs      true when commits are signed by default
     * @param helper     where git keeps passwords for it: store (a file in clear), cache, manager, or empty
     */
    public record Identity(String owner, String file, String name, String email, String signingKey, String format,
                           boolean signs, String helper) {
    }

    public List<Secret> of(Tone tone) {
        return secrets.stream().filter(secret -> secret.tone() == tone).toList();
    }

    /** The secrets that have to do with GitHub, and who commits as whom. */
    public List<Secret> github() {
        return secrets.stream().filter(Secret::github).toList();
    }

    // Reading

    /** Reads what the scan printed. Lines it does not know are skipped. */
    public static Secrets parse(String output, Instant now) {
        String me = "";
        List<Secret> secrets = new ArrayList<>();
        Map<String, List<String[]>> routes = new LinkedHashMap<>();
        Map<String, Map<String, String>> git = new LinkedHashMap<>();
        Map<String, String> gitFile = new LinkedHashMap<>();
        Map<String, String> homes = new LinkedHashMap<>();
        Set<String> closed = new LinkedHashSet<>();
        List<String[]> keys = new ArrayList<>();
        List<LetIn> letIn = new ArrayList<>();
        Map<String, List<String>> groups = new LinkedHashMap<>();
        for (String line : (output == null ? "" : output).split("\\R")) {
            String[] f = line.split("\t", -1);
            if (f.length < 2) {
                continue;
            }
            int had = secrets.size();
            try {
                switch (f[0]) {
                    case "ME" -> me = f[1];
                    case "HOME" -> {
                        homes.put(f[1], f[2]);
                        if (f.length > 3 && f[3].equals("closed")) {
                            closed.add(f[2]);
                        }
                    }
                    case "CLOSED" -> closed.add(f[2]);
                    case "GROUP" -> groups.put(f[1], List.of(f[2].strip().split(" +")));
                    case "LETIN" -> letIn.add(new LetIn(f[1], f[2], f[3].toLowerCase(Locale.ROOT),
                            f.length > 4 && !f[4].equals("no comment") ? f[4] : ""));
                    case "SSHKEY" -> keys.add(f);
                    case "SSHROUTE" -> routes.computeIfAbsent(f[1] + "\t" + f[4], key -> new ArrayList<>()).add(new String[]{f[3], f[5]});
                    case "AUTHORIZED" -> {
                        int count = number(f[4]);
                        secrets.add(new Secret(Kind.AUTHORIZED, f[1], f[2], "authorized_keys",
                                "ssh as " + f[1], shared(mode(f[3])) && writable(mode(f[3])) ? Tone.BAD : Tone.OK,
                                shared(mode(f[3])) && writable(mode(f[3])) ? List.of("others can change it") : List.of(),
                                facts("keys", String.valueOf(count)), mode(f[3])));
                    }
                    case "GITCONF" -> {
                        git.computeIfAbsent(f[1], owner -> new LinkedHashMap<>()).put(f[3], f.length > 4 ? f[4] : "");
                        gitFile.putIfAbsent(f[1], f[2]);
                    }
                    case "CREDENTIAL" -> secrets.add(kept(Kind.CREDENTIAL, f[1], f[2], f[3],
                            ".git-credentials", f[4].replaceAll("(?i)%3a", ":"), token(f[6]), "user", f[5]));
                    case "GHLOGIN" -> {
                        boolean keyring = f[6].equals("keyring");
                        List<String> flags = new ArrayList<>();
                        if (shared(mode(f[3])) && !keyring) {
                            flags.add("others can read it");
                        }
                        if (!keyring) {
                            flags.add("kept in clear");
                        }
                        Map<String, String> facts = facts("account", f[5], "token", token(f[6]));
                        if (f.length > 7 && !f[7].isEmpty()) {
                            facts.put("git through", f[7]);
                        }
                        secrets.add(new Secret(Kind.GH_LOGIN, f[1], f[2], "gh " + f[5], f[4],
                                flags.contains("others can read it") ? Tone.BAD : keyring ? Tone.OK : Tone.WARN,
                                List.copyOf(flags), facts, mode(f[3])));
                    }
                    case "REMOTE" -> secrets.add(new Secret(Kind.REMOTE, f[1], f[2], folder(f[2]), f[4], Tone.BAD,
                            List.of("token in the remote's address"), facts("user", f[5], "token", token(f[6])),
                            mode(f[3])));
                    case "SHELLVAR" -> secrets.add(new Secret(Kind.SHELL_VAR, f[1], f[2], f[5], opensOf(f[5]),
                            shared(mode(f[3])) ? Tone.BAD : Tone.WARN, shared(mode(f[3]))
                            ? List.of("others can read it", "in a shell file") : List.of("in a shell file"),
                            facts("line", f[4]), mode(f[3])));
                    case "DOTENV" -> {
                        int count = number(f[4]);
                        if (count == 0) {
                            break;
                        }
                        String mode = mode(f[3]);
                        boolean world = world(mode);
                        boolean group = !world && shared(mode);
                        secrets.add(new Secret(Kind.DOTENV, f[1], f[2], folder(parent(f[2])) + "/" + name(f[2]),
                                folder(parent(f[2])), world ? Tone.BAD : group ? Tone.WARN : Tone.OK,
                                world ? List.of("everyone can read it") : group ? List.of("its group can read it")
                                        : List.of(), facts("secrets", String.valueOf(count)), mode));
                    }
                    case "DOCKER" -> {
                        int count = number(f[4]);
                        String store = f.length > 5 ? f[5] : "";
                        if (count == 0 && store.isEmpty()) {
                            break;
                        }
                        secrets.add(store.isEmpty() ? kept(Kind.DOCKER, f[1], f[2], f[3], "docker login",
                                count == 1 ? "1 registry" : count + " registries", "", "registries",
                                String.valueOf(count))
                                : new Secret(Kind.DOCKER, f[1], f[2], "docker login", "registries", Tone.OK,
                                List.of(), facts("kept by", store), mode(f[3])));
                    }
                    case "NPM", "PYPI", "AWS", "KUBE", "NETRC" -> {
                        int count = number(f[4]);
                        if (count == 0) {
                            break;
                        }
                        Kind kind = Kind.valueOf(f[0]);
                        secrets.add(kept(kind, f[1], f[2], f[3], name(f[2]), switch (kind) {
                            case NPM -> "npm";
                            case PYPI -> "pypi";
                            case AWS -> "aws";
                            case KUBE -> "a cluster";
                            default -> "";
                        }, "", "entries", String.valueOf(count)));
                    }
                    case "GPG" -> {
                        int count = number(f[4]);
                        if (count > 0) {
                            secrets.add(new Secret(Kind.GPG, f[1], f[2], "gpg", "", Tone.OK, List.of(),
                                    facts("keys", String.valueOf(count)), mode(f[3])));
                        }
                    }
                    case "HOSTKEY" -> secrets.add(hostKey(f));
                    case "TLS" -> secrets.add(certificate(f, now));
                    case "TLSKEY" -> {
                        String mode = mode(f[3]);
                        secrets.add(new Secret(Kind.TLS_KEY, f[1], f[2], name(f[2]), "", shared(mode) ? Tone.BAD
                                : Tone.OK, shared(mode) ? List.of("others can read it") : List.of(), facts(),
                                mode));
                    }
                    default -> {
                    }
                }
            } catch (RuntimeException unreadable) {
                // A line cut short: skipped.
            }
            if (secrets.size() > had) {
                secrets.set(had, lain(secrets.get(had), f, groups));
            }
        }
        for (String[] f : keys) {
            secrets.add(lain(opening(sshKey(f, routes, homes), letIn), f, groups));
        }
        List<Identity> identities = new ArrayList<>();
        for (Map.Entry<String, Map<String, String>> entry : git.entrySet()) {
            Map<String, String> values = entry.getValue();
            if (entry.getKey().equals("*") && !values.containsKey("user.signingkey")) {
                continue;
            }
            identities.add(new Identity(entry.getKey(), gitFile.get(entry.getKey()), values.getOrDefault("user.name", ""),
                    values.getOrDefault("user.email", ""), values.getOrDefault("user.signingkey", ""),
                    values.getOrDefault("gpg.format", values.containsKey("user.signingkey") ? "openpgp" : ""),
                    "true".equalsIgnoreCase(values.getOrDefault("commit.gpgsign", "")),
                    values.getOrDefault("credential.helper", "")));
        }
        secrets.sort(java.util.Comparator.comparing(Secret::tone).thenComparing(Secret::owner)
                .thenComparing(Secret::path));
        return new Secrets(me, List.copyOf(secrets), List.copyOf(identities), List.copyOf(closed),
                java.util.Collections.unmodifiableMap(homes), List.copyOf(letIn));
    }

    /** A key of this server that opens this server too, by itself or from another account. */
    private static Secret opening(Secret key, List<LetIn> letIn) {
        List<String> places = new ArrayList<>(key.places());
        letIn.stream().filter(one -> one.fingerprint().equals(key.facts().get("fingerprint")))
                .map(one -> "ssh as " + one.account()).distinct().forEach(places::add);
        return key.with(String.join(", ", places), key.tone(), key.flags(), key.lying());
    }

    /** What the scan read of its file: "640:root:www-data:1767000000". A group that holds nobody else shares nothing. */
    private static Secret lain(Secret secret, String[] fields, Map<String, List<String>> groups) {
        String raw = java.util.Arrays.stream(fields).filter(field -> field.matches("[0-7]{3,4}:[^:]*:[^:]*:\\d+")).findFirst().orElse("");
        Reach reach = secret.mode().isEmpty() ? Reach.UNREAD : world(secret.mode()) ? Reach.EVERYONE : shared(secret.mode()) ? Reach.GROUP
                : Reach.OWNER;
        if (raw.isEmpty()) {
            return secret.with(secret.opens(), secret.tone(), secret.flags(), new Lying(reach, "", List.of(), null));
        }
        String[] parts = raw.split(":");
        Instant written = Instant.ofEpochSecond(Long.parseLong(parts[3]));
        List<String> with = groups.getOrDefault(parts[2], List.of()).stream().filter(one -> !one.equals(parts[1])).distinct().toList();
        if (reach != Reach.GROUP || groups.isEmpty() || !with.isEmpty()) {
            return secret.with(secret.opens(), secret.tone(), secret.flags(), new Lying(reach, parts[2], with, written));
        }
        List<String> flags = secret.flags().stream().filter(flag -> !flag.contains("can read it")).toList();
        Tone tone = secret.kind() == Kind.REMOTE ? Tone.BAD : flags.isEmpty() ? Tone.OK : flags.contains("expired") || secret.kind() == Kind.HOST_KEY
                ? Tone.BAD : Tone.WARN;
        return secret.with(secret.opens(), tone, flags, new Lying(Reach.OWNER, parts[2], with, written));
    }

    private static Secret sshKey(String[] f, Map<String, List<String[]>> routes, Map<String, String> homes) {
        String owner = f[1];
        String path = f[2];
        String mode = mode(f[3]);
        String pass = f.length > 5 ? f[5] : "?";
        String print = f.length > 6 ? f[6] : "";
        List<String> opens = new ArrayList<>();
        List<String> called = new ArrayList<>();
        String home = homes.getOrDefault(owner, "");
        for (Map.Entry<String, List<String[]>> route : routes.entrySet()) {
            String[] key = route.getKey().split("\t", 2);
            String identity = key[1].replaceFirst("^~", home).replace("%d", home);
            if (key[0].equals(owner) && identity.equals(path)) {
                for (String[] way : route.getValue()) {
                    opens.add(way[1]);
                    called.add(way[0]);
                }
            }
        }
        List<String> flags = new ArrayList<>();
        if (shared(mode)) {
            flags.add("others can read it");
        }
        if (pass.equals("none")) {
            flags.add("no passphrase");
        }
        Map<String, String> facts = new LinkedHashMap<>();
        String[] parts = print.split(" ");
        if (parts.length >= 3) {
            facts.put("type", parts[parts.length - 1].replace("(", "").replace(")", "").toLowerCase(Locale.ROOT) + " "
                    + parts[0]);
            facts.put("fingerprint", parts[1]);
        }
        facts.put("passphrase", pass.equals("none") ? "none" : pass.equals("yes") ? "yes" : "?");
        if (!called.isEmpty()) {
            facts.put("ssh name", String.join(", ", called));
        }
        Tone tone = shared(mode) ? Tone.BAD : pass.equals("none") ? Tone.WARN : Tone.OK;
        return new Secret(Kind.SSH_KEY, owner, path, name(path), String.join(", ", opens), tone, List.copyOf(flags),
                facts, mode);
    }

    private static Secret hostKey(String[] f) {
        String mode = mode(f[3]);
        String info = f.length > 4 ? f[4] : "";
        String[] parts = info.split(" ");
        List<String> flags = new ArrayList<>();
        String type = parts.length >= 3 ? parts[parts.length - 1].replace("(", "").replace(")", "").toLowerCase(Locale.ROOT)
                : "";
        int bits = parts.length >= 1 ? number(parts[0]) : 0;
        if (shared(mode)) {
            flags.add("others can read it");
        }
        if (type.equals("dsa")) {
            flags.add("dsa, refused by openssh");
        } else if (type.equals("rsa") && bits > 0 && bits < 2048) {
            flags.add("too short");
        }
        Map<String, String> facts = new LinkedHashMap<>();
        if (!type.isEmpty()) {
            facts.put("type", type + " " + bits);
            facts.put("fingerprint", parts[1]);
        }
        return new Secret(Kind.HOST_KEY, "root", f[2], name(f[2]), "this server's identity",
                flags.isEmpty() ? Tone.OK : Tone.BAD, List.copyOf(flags), facts, mode);
    }

    private static final DateTimeFormatter OPENSSL = DateTimeFormatter.ofPattern("MMM d HH:mm:ss yyyy", Locale.ROOT);

    private static Secret certificate(String[] f, Instant now) {
        String name = f[3];
        String end = f.length > 4 ? f[4].replace(" GMT", "").replaceAll("\\s+", " ").strip() : "";
        String names = f.length > 5 ? f[5].strip() : "";
        String keyMode = f.length > 6 ? mode(f[6]) : "";
        List<String> flags = new ArrayList<>();
        Tone tone = Tone.OK;
        Map<String, String> facts = new LinkedHashMap<>();
        if (!end.isEmpty()) {
            try {
                Instant until = LocalDateTime.parse(end, OPENSSL).toInstant(ZoneOffset.UTC);
                long days = java.time.Duration.between(now, until).toDays();
                facts.put("days left", String.valueOf(days));
                facts.put("until", until.toString().substring(0, 10));
                if (days < 0) {
                    flags.add("expired");
                    tone = Tone.BAD;
                } else if (days < com.kubo.model.network.Certificate.SOON_DAYS) {
                    flags.add("expires soon");
                    tone = Tone.WARN;
                }
            } catch (java.time.format.DateTimeParseException unreadable) {
                facts.put("until", end);
            }
        }
        if (shared(keyMode)) {
            flags.add(0, "its key: others can read it");
            tone = Tone.BAD;
        }
        if (!names.isEmpty()) {
            facts.put("names", names);
        }
        return new Secret(Kind.CERTIFICATE, "root", f[2], name, names.isEmpty() ? name : names.split(" ")[0], tone,
                List.copyOf(flags), facts, keyMode);
    }

    /** A secret written in clear in a file: worse when others may read the file. */
    private static Secret kept(Kind kind, String owner, String path, String rawMode, String name, String opens,
                               String token, String factName, String factValue) {
        String mode = mode(rawMode);
        List<String> flags = new ArrayList<>();
        if (shared(mode)) {
            flags.add("others can read it");
        }
        flags.add("kept in clear");
        Map<String, String> facts = new LinkedHashMap<>();
        if (!factValue.isEmpty()) {
            facts.put(factName, factValue);
        }
        if (!token.isEmpty()) {
            facts.put("token", token);
        }
        return new Secret(kind, owner, path, name, opens, shared(mode) ? Tone.BAD : Tone.WARN, List.copyOf(flags),
                facts, mode);
    }

    /** A token's kind from the prefix the scan saw, never the token. */
    static String token(String kind) {
        return switch (kind) {
            case "ghp" -> "github classic token";
            case "github_pat" -> "github fine-grained token";
            case "gho" -> "github oauth token";
            case "ghu", "ghs" -> "github app token";
            case "glpat" -> "gitlab token";
            case "slack" -> "slack token";
            case "stripe" -> "stripe live key";
            case "aws" -> "aws key";
            case "keyring" -> "in the keyring";
            case "empty" -> "empty";
            default -> kind.startsWith("other:") ? "password" : kind;
        };
    }

    private static String opensOf(String variable) {
        String upper = variable.toUpperCase(Locale.ROOT);
        if (upper.startsWith("GITHUB") || upper.startsWith("GH_")) {
            return "github.com";
        }
        if (upper.startsWith("GITLAB")) {
            return "gitlab";
        }
        if (upper.startsWith("AWS")) {
            return "aws";
        }
        if (upper.startsWith("NPM")) {
            return "npm";
        }
        return "";
    }

    /** "600:alex" gives 600. */
    static String mode(String field) {
        int colon = field == null ? -1 : field.indexOf(':');
        return colon < 0 ? field == null ? "" : field.strip() : field.substring(0, colon);
    }

    /** True when the group or others may read: 640, 644, 604. */
    static boolean shared(String mode) {
        if (mode == null || !mode.matches("[0-7]{3,4}")) {
            return false;
        }
        String last = mode.substring(mode.length() - 3);
        return (last.charAt(1) - '0' & 4) != 0 || (last.charAt(2) - '0' & 4) != 0;
    }

    private static boolean world(String mode) {
        return mode != null && mode.matches("[0-7]{3,4}") && (mode.charAt(mode.length() - 1) - '0' & 4) != 0;
    }

    private static boolean writable(String mode) {
        if (mode == null || !mode.matches("[0-7]{3,4}")) {
            return false;
        }
        String last = mode.substring(mode.length() - 3);
        return (last.charAt(1) - '0' & 2) != 0 || (last.charAt(2) - '0' & 2) != 0;
    }

    private static int number(String text) {
        try {
            return Integer.parseInt(text.strip());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String name(String path) {
        String trimmed = path.replaceFirst("/+$", "");
        int slash = trimmed.lastIndexOf('/');
        return slash < 0 ? trimmed : trimmed.substring(slash + 1);
    }

    private static String parent(String path) {
        int slash = path.lastIndexOf('/');
        return slash <= 0 ? "/" : path.substring(0, slash);
    }

    private static String folder(String path) {
        return name(path);
    }

    private static Map<String, String> facts(String... pairs) {
        Map<String, String> facts = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            facts.put(pairs[i], pairs[i + 1]);
        }
        return facts;
    }
}
