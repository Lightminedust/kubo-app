package com.kubo.shell;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Secrets written in plain text: tokens of the services that issue recognisable ones, a password inside an
 * address, a value given to a variable named for a password, a private key. What is found is the secret part alone:
 * the prefix that says what it is ("github_pat_", "AKIA") stays readable, so the warning can say which kind.
 */
public final class ShellSecrets {

    /** A secret: where it is in the text, from {@code start} to {@code end}, on which line, and what kind. */
    public record Secret(int line, int start, int end, String kind) {
    }

    private record Rule(String kind, Pattern pattern, int group) {
    }

    private static final List<Rule> RULES = List.of(
            new Rule("GitHub token", Pattern.compile("\\bgithub_pat_([A-Za-z0-9_]{20,})"), 1),
            new Rule("GitHub token", Pattern.compile("\\bgh[pousr]_([A-Za-z0-9]{30,})"), 1),
            new Rule("GitLab token", Pattern.compile("\\bglpat-([A-Za-z0-9_-]{20,})"), 1),
            new Rule("API key", Pattern.compile("\\bsk-(?:ant-|proj-|live-)?([A-Za-z0-9_-]{20,})"), 1),
            new Rule("Stripe key", Pattern.compile("\\b[rs]k_live_([A-Za-z0-9]{16,})"), 1),
            new Rule("AWS key", Pattern.compile("\\bAKIA([0-9A-Z]{16})\\b"), 1),
            new Rule("AWS key", Pattern.compile("(?i)aws_secret_access_key\\s*[=:]\\s*['\"]?([A-Za-z0-9/+=]{30,})"), 1),
            new Rule("Slack token", Pattern.compile("\\bxox[baprs]-([A-Za-z0-9-]{10,})"), 1),
            new Rule("Google key", Pattern.compile("\\bAIza([0-9A-Za-z_-]{35})"), 1),
            new Rule("bearer token", Pattern.compile("\\bBearer\\s+([A-Za-z0-9._~+/=-]{16,})"), 1),
            new Rule("password in an address",
                    Pattern.compile("\\b[a-z][a-z0-9+.-]*://[^/\\s:@'\"]+:([^@\\s'\"/$][^@\\s'\"/]*)@"), 1),
            new Rule("password", Pattern.compile("(?i)\\b[A-Z0-9_]*(?:PASSWORD|PASSWD|PASSPHRASE|SECRET|TOKEN|API_?KEY|_PWD(?==)|_PASS(?==))"
                    + "[A-Z0-9_]*=(?:\"([^\"$\\s][^\"]*)\"|'([^']+)'|([^\\s\"'$;&|][^\\s;&|]*))"), -1),
            new Rule("password", Pattern.compile("--password[= ](?:\"([^\"$][^\"]*)\"|'([^']+)'|([^\\s\"'$-][^\\s]*))"),
                    -1),
            new Rule("password", Pattern.compile("\\bsshpass\\s+-p\\s*(?:\"([^\"$][^\"]*)\"|'([^']+)'|([^\\s\"'$-]\\S*))"),
                    -1),
            // mysql takes it stuck to the letter.
            new Rule("password", Pattern.compile("\\b(?:mysql|mariadb)[a-z-]*\\b[^|;&\\n]*?\\s-p(?:\"([^\"$][^\"]*)\"|'([^']+)'"
                    + "|([^\\s\"'$-]\\S*))"), -1),
            new Rule("private key", Pattern.compile("-----BEGIN [A-Z ]*PRIVATE KEY-----([\\s\\S]*?)-----END [A-Z ]*"
                    + "PRIVATE KEY-----"), 1));

    /** A name that says where a secret is kept or how it is used, not the secret: TOKEN_FILE, PASSWORD_LENGTH. */
    private static final Pattern NOT_A_SECRET = Pattern.compile(
            "(?i)^[A-Z0-9_]*_(?:FILE|PATH|DIR|NAME|USER|LEN|LENGTH|URL|HEADER|COUNT|ENV|VAR|CMD|COMMAND)=");

    private ShellSecrets() {
    }

    /** Every kind of secret told apart, as the findings name them. */
    public static java.util.Set<String> kinds() {
        java.util.Set<String> kinds = new java.util.TreeSet<>();
        RULES.forEach(rule -> kinds.add(rule.kind()));
        return kinds;
    }

    /** Every secret in a text, in order; one place found by two rules counts once. */
    public static List<Secret> find(String text) {
        if (text == null || text.isEmpty()) {
            return List.of();
        }
        List<Secret> found = new ArrayList<>();
        for (Rule rule : RULES) {
            Matcher matcher = rule.pattern().matcher(text);
            while (matcher.find()) {
                int group = rule.group() >= 0 ? rule.group() : firstGroup(matcher);
                if (group < 0 || matcher.start(group) < 0 || matcher.end(group) <= matcher.start(group)) {
                    continue;
                }
                if (rule.group() < 0 && NOT_A_SECRET.matcher(matcher.group()).find()) {
                    continue;
                }
                int start = matcher.start(group);
                int end = matcher.end(group);
                if (found.stream().anyMatch(other -> start < other.end() && end > other.start())) {
                    continue;
                }
                found.add(new Secret(lineOf(text, start), start, end, rule.kind()));
            }
        }
        found.sort(Comparator.comparingInt(Secret::start));
        return List.copyOf(found);
    }

    /** The text with every secret's characters put out of sight, one dot each, so nothing else moves. */
    public static String mask(String text) {
        List<Secret> secrets = find(text);
        if (secrets.isEmpty()) {
            return text;
        }
        StringBuilder out = new StringBuilder(text);
        for (Secret secret : secrets) {
            for (int k = secret.start(); k < secret.end(); k++) {
                if (out.charAt(k) != '\n' && out.charAt(k) != '\r') {
                    out.setCharAt(k, '•');
                }
            }
        }
        return out.toString();
    }

    private static int firstGroup(Matcher matcher) {
        for (int k = 1; k <= matcher.groupCount(); k++) {
            if (matcher.group(k) != null) {
                return k;
            }
        }
        return -1;
    }

    private static int lineOf(String text, int offset) {
        int line = 1;
        for (int k = 0; k < offset && k < text.length(); k++) {
            if (text.charAt(k) == '\n') {
                line++;
            }
        }
        return line;
    }
}
