package com.kubo.trust;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * What sshd does with a door, from the settings {@code sshd -T} printed: a key in the file is not enough when sshd
 * keeps the account out.
 *
 * @param read        false when the settings could not be read: they need root, and nothing is said of them
 * @param rootLogin   PermitRootLogin, lower case
 * @param keys        false when PubkeyAuthentication is off and no door opens at all
 * @param fromCommand true when AuthorizedKeysCommand gives doors that no file shows
 */
public record Gate(boolean read, String rootLogin, boolean keys, List<String> allowUsers, List<String> denyUsers,
                   List<String> allowGroups, List<String> denyGroups, boolean fromCommand) {

    public static final Gate UNREAD = new Gate(false, "", true, List.of(), List.of(), List.of(), List.of(), false);

    public Gate {
        rootLogin = rootLogin == null ? "" : rootLogin.toLowerCase(Locale.ROOT);
        allowUsers = List.copyOf(allowUsers);
        denyUsers = List.copyOf(denyUsers);
        allowGroups = List.copyOf(allowGroups);
        denyGroups = List.copyOf(denyGroups);
    }

    /** Reads the settings by name, each list setting with every value it was given. */
    static Gate of(Map<String, List<String>> values) {
        return new Gate(true, first(values, "permitrootlogin", "prohibit-password"),
                !first(values, "pubkeyauthentication", "yes").equalsIgnoreCase("no"),
                words(values, "allowusers"), words(values, "denyusers"), words(values, "allowgroups"),
                words(values, "denygroups"), !first(values, "authorizedkeyscommand", "none").equalsIgnoreCase("none"));
    }

    private static String first(Map<String, List<String>> values, String name, String otherwise) {
        List<String> found = values.get(name);
        return found == null || found.isEmpty() ? otherwise : found.get(0).strip();
    }

    private static List<String> words(Map<String, List<String>> values, String name) {
        List<String> all = new ArrayList<>();
        for (String value : values.getOrDefault(name, List.of())) {
            for (String word : value.strip().split("\\s+")) {
                if (!word.isBlank()) {
                    all.add(word);
                }
            }
        }
        return all;
    }

    /**
     * Why sshd keeps this door shut, in a few untranslated words; empty when it lets it through; null when the
     * settings were not read and nothing can be said.
     */
    public String shut(String account, boolean root, Set<String> groups, Door door) {
        if (!read) {
            return null;
        }
        if (!keys) {
            return "ssh refuses keys";
        }
        if (denyUsers.stream().anyMatch(pattern -> user(pattern, account))) {
            return "in DenyUsers";
        }
        if (!allowUsers.isEmpty() && allowUsers.stream().noneMatch(pattern -> user(pattern, account))) {
            return "not in AllowUsers";
        }
        if (groups != null && denyGroups.stream().anyMatch(pattern -> groups.stream()
                .anyMatch(group -> glob(pattern, group)))) {
            return "in DenyGroups";
        }
        if (groups != null && !allowGroups.isEmpty() && allowGroups.stream().noneMatch(pattern -> groups.stream()
                .anyMatch(group -> glob(pattern, group)))) {
            return "not in AllowGroups";
        }
        if (root) {
            if (rootLogin.equals("no")) {
                return "root kept out";
            }
            if (rootLogin.equals("forced-commands-only") && door.command().isEmpty()) {
                return "root: fixed commands only";
            }
        }
        return "";
    }

    /** A user pattern, which may name the host it comes from after an @: only the user part is read here. */
    private static boolean user(String pattern, String account) {
        int at = pattern.indexOf('@');
        return glob(at < 0 ? pattern : pattern.substring(0, at), account);
    }

    /** sshd's patterns: * for anything, ? for one character. */
    static boolean glob(String pattern, String text) {
        StringBuilder regex = new StringBuilder();
        for (char c : pattern.toCharArray()) {
            switch (c) {
                case '*' -> regex.append(".*");
                case '?' -> regex.append('.');
                default -> regex.append(java.util.regex.Pattern.quote(String.valueOf(c)));
            }
        }
        return text.matches(regex.toString());
    }
}
