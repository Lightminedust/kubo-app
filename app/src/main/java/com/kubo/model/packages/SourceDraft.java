package com.kubo.model.packages;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A place to fetch packages from that is about to be added.
 *
 * @param name  what its file is called
 * @param uri   its address, or {@code ppa:owner/name}
 * @param key   where the key it signs with is had, empty for none
 * @param arch  only for this one, empty for all those of the server
 */
public record SourceDraft(String name, String uri, String suite, String components, String arch, String key) {

    public static final SourceDraft EMPTY = new SourceDraft("", "", "", "", "", "");

    private static final Pattern LINE = Pattern.compile("(?m)(?:^|[\\s\"'`])deb(?:\\s*\\[([^]]*)])?\\s+([a-z+]+:/[^\\s\"'|>]+)"
            + "(?:\\s+([^\\s\"'|>]+))?((?:[ \\t]+[A-Za-z0-9][A-Za-z0-9._-]*)*)");
    private static final Pattern FIELD = Pattern.compile("(?m)^\\s*(URIs|Suites|Components|Architectures):[ \\t]*(.*)$");
    private static final Pattern FILE = Pattern.compile("/etc/apt/sources\\.list\\.d/([A-Za-z0-9._-]+?)\\.(?:list|sources)");
    private static final Pattern ADDRESS = Pattern.compile("https?://[^\\s\"'|<>()]+");
    private static final Pattern PPA = Pattern.compile("ppa:([a-z0-9][a-z0-9.+-]*)/([A-Za-z0-9][A-Za-z0-9.+-]*)");
    /** What a page has the shell fill in: the name of the version of the system, and the kind of its processor. */
    private static final Pattern CODE = Pattern.compile("\\$\\([^()]*(?:lsb_release\\s+-[a-z]*c|os-release|_CODENAME)[^()]*\\)"
            + "|`[^`]*(?:lsb_release\\s+-[a-z]*c|os-release)[^`]*`|\\$\\{[A-Z_]*CODENAME[^}]*}|\\$[A-Z_]*CODENAME\\b");
    private static final Pattern ARCH = Pattern.compile("\\$\\([^()]*print-architecture[^()]*\\)|`[^`]*print-architecture[^`]*`");
    private static final Pattern SYSTEM = Pattern.compile("\\$\\([^()]*lsb_release\\s+-[a-z]*i[a-z]*[^()]*(?:\\([^()]*\\)[^()]*)*\\)"
            + "|\\$\\{?ID}?(?![A-Za-z_])");

    /**
     * What the page of a program says to type, read back into what it does: the line of the source, whatever writes it, and the
     * address its key is fetched from.
     *
     * @param code what the system calls its version, "noble"
     * @param id   what it calls itself, "ubuntu"
     * @return {@link #EMPTY} when there is no address in it
     */
    public static SourceDraft read(String text, String code, String id, String arch) {
        String whole = text.replace("\r", "").replaceAll("\\\\\n\\s*", " ");
        whole = ARCH.matcher(whole).replaceAll(Matcher.quoteReplacement(arch));
        whole = CODE.matcher(whole).replaceAll(Matcher.quoteReplacement(code));
        whole = SYSTEM.matcher(whole).replaceAll(Matcher.quoteReplacement(id));
        Matcher ppa = PPA.matcher(whole);
        if (ppa.find()) {
            return new SourceDraft((ppa.group(1) + "-" + ppa.group(2)).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "-"), ppa.group(),
                    code, "main", "", "");
        }
        String uri = "";
        String suite = "";
        String components = "";
        String its = "";
        Matcher line = LINE.matcher(whole);
        if (line.find()) {
            uri = line.group(2);
            suite = line.group(3) == null ? "" : line.group(3);
            components = line.group(4).strip();
            Matcher only = Pattern.compile("arch=([a-z0-9,-]+)").matcher(line.group(1) == null ? "" : line.group(1));
            its = only.find() ? only.group(1) : "";
        } else {
            Matcher field = FIELD.matcher(whole);
            while (field.find()) {
                String value = field.group(2).strip();
                switch (field.group(1)) {
                    case "URIs" -> uri = value.split("\\s+")[0];
                    case "Suites" -> suite = value.split("\\s+")[0];
                    case "Components" -> components = value;
                    default -> its = value.replaceAll("\\s+", ",");
                }
            }
        }
        String key = "";
        String other = "";
        Matcher address = ADDRESS.matcher(whole);
        while (address.find()) {
            String one = address.group().replaceFirst("[.,;]+$", "");
            if (!uri.isEmpty() && one.equals(uri)) {
                continue;
            }
            if (key.isEmpty() && one.matches("(?i).*(gpg|key|\\.asc|\\.pgp|signing).*")) {
                key = one;
            } else if (other.isEmpty() && !one.matches(".*\\.(list|sources|sh|deb)|.*/setup[^/]*")) {
                // A script to run, or a file that holds the line: neither is a place to fetch packages from.
                other = one;
            }
        }
        uri = uri.isEmpty() ? other : uri;
        if (uri.isEmpty() && key.isEmpty()) {
            return EMPTY;
        }
        Matcher file = FILE.matcher(whole);
        return new SourceDraft(file.find() ? file.group(1).toLowerCase(Locale.ROOT).replace('.', '-') : named(uri), uri, suite, components,
                its, key);
    }

    /** "docker" for download.docker.com, "postgresql" for apt.postgresql.org: what people call the place. */
    static String named(String uri) {
        String host = uri.replaceFirst("^[a-z+]+://(?:[^@/]*@)?", "").replaceFirst("[:/].*$", "");
        List<String> labels = List.of(host.toLowerCase(Locale.ROOT).split("\\."));
        String name = labels.size() < 2 ? host : labels.get(labels.size() - 2);
        return name.replaceAll("[^a-z0-9_-]", "-");
    }

    public boolean ppa() {
        return uri.startsWith("ppa:");
    }

    /** Nothing was understood. */
    public boolean isEmpty() {
        return uri.isEmpty() && key.isEmpty();
    }
}
