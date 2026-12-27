package com.kubo.github.file;

import com.kubo.github.file.Flaw.What;
import com.kubo.github.file.Rules.Item;
import com.kubo.github.file.Rules.Rule;
import com.kubo.github.file.Rules.State;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** What is wrong in the lines of a file of patterns, seen with the files that are there. */
public final class RuleCheck {

    /** Names that nearly always hold a password or a private key. */
    private static final Pattern SECRET = Pattern.compile("\\.env|\\.env\\.(?!example|sample|template|dist|defaults?|schema)[\\w.-]+"
            + "|id_(?:rsa|ed25519|ecdsa|dsa)|.+\\.(?:pem|pfx|p12|keystore|jks)|.+(?<!pub)\\.key|\\.git-credentials|\\.pgpass|\\.htpasswd"
            + "|credentials\\.json|service-account.*\\.json");
    private static final Pattern OWNER = Pattern.compile("@[A-Za-z0-9][\\w-]*(?:/[\\w.-]+)?|[^@\\s]+@[^@\\s]+\\.[^@\\s]+");

    private RuleCheck() {
    }

    public static boolean secret(Item one) {
        return !one.folder() && SECRET.matcher(one.name()).matches();
    }

    /** @param files what is there, none when it is not known */
    public static List<Flaw> of(Rules rules, Collection<Item> files) {
        List<Flaw> all = new ArrayList<>();
        switch (rules.kind()) {
            case IGNORE -> ignore(rules, files, all);
            case OWNERS -> owners(rules, all);
            default -> twice(rules, all);
        }
        all.sort(Comparator.comparing((Flaw one) -> !one.grave()));
        return List.copyOf(all);
    }

    private static void twice(Rules rules, List<Flaw> all) {
        Map<String, Integer> seen = new HashMap<>();
        for (Rule one : rules.all()) {
            Integer before = seen.put(one.written(), one.line());
            if (before != null) {
                int line = rules.kind() == GitKind.IGNORE ? one.line() : before;
                all.add(new Flaw(What.TWICE, false, one.written(), "", line, text -> Rules.drop(text, line)));
            }
        }
    }

    private static void ignore(Rules rules, Collection<Item> files, List<Flaw> all) {
        twice(rules, all);
        for (Item one : files) {
            if (secret(one) && one.state() != State.HELD && !rules.holds(one)) {
                all.add(new Flaw(What.NOT_HELD, true, one.path(), one.state() == State.FOLLOWED ? "followed" : "", 0,
                        text -> Rules.add(text, one.name().startsWith(".env.") ? "/" + one.path() : one.name(), false)));
            }
        }
        rules.about(files.stream().filter(one -> one.state() == State.FOLLOWED).toList()).forEach((rule, its) -> {
            if (!rule.not() && !its.isEmpty()) {
                all.add(new Flaw(What.FOLLOWED, its.stream().anyMatch(RuleCheck::secret), rule.written(),
                        its.size() == 1 ? its.get(0).path() : String.valueOf(its.size()), rule.line(), null));
            }
        });
        for (Rule one : rules.all()) {
            int hash = one.pattern().indexOf(" #");
            if (hash > 0) {
                String its = one.written().substring(0, one.written().indexOf(" #")).strip();
                String words = one.pattern().substring(hash + 1);
                all.add(new Flaw(What.SPACE, true, one.written(), its, one.line(), text -> Rules.put(text, one.line(), words + "\n" + its)));
            }
            Rule over = one.not() ? over(rules, one) : null;
            if (over != null) {
                all.add(new Flaw(What.UNDER_HELD, true, one.written(), over.written(), one.line(),
                        text -> Rules.put(text, over.line(), over.pattern().replaceFirst("/$", "") + "/*")));
            }
        }
    }

    /** The line that takes away the folder of what another one brings back: git never looks in there. */
    private static Rule over(Rules rules, Rule back) {
        String its = back.pattern().replaceFirst("^/", "").replaceFirst("/$", "");
        if (!its.contains("/") || its.substring(0, its.lastIndexOf('/')).contains("*")) {
            return null;
        }
        Rule found = rules.rule(its.substring(0, its.lastIndexOf('/')), true);
        return found == null || found.not() ? null : found;
    }

    private static void owners(Rules rules, List<Flaw> all) {
        List<Rule> its = rules.all();
        for (int i = 0; i < its.size(); i++) {
            Rule one = its.get(i);
            if (one.pattern().startsWith("!") || one.pattern().contains("[") || one.pattern().startsWith("\\#")) {
                all.add(new Flaw(What.NOT_TAKEN, true, one.pattern(), "", one.line(), text -> Rules.drop(text, one.line())));
            }
            for (String owner : one.said()) {
                if (!OWNER.matcher(owner).matches()) {
                    boolean name = owner.matches("[A-Za-z0-9][\\w-]*(/[\\w.-]+)?");
                    all.add(new Flaw(What.BAD_OWNER, true, owner, name ? "@" + owner : "", one.line(), !name ? null
                            : text -> Rules.put(text, one.line(), written(one.pattern(), one.said().stream()
                            .map(who -> who.equals(owner) ? "@" + who : who).toList()))));
                }
            }
            if (i > 0 && one.pattern().matches("\\*|/?\\*\\*(/\\*)?")) {
                String line = written(one.pattern(), one.said());
                all.add(new Flaw(What.COVERED, true, one.pattern(), String.valueOf(i), one.line(),
                        text -> Rules.add(Rules.drop(text, one.line()), line, true)));
            }
        }
        twice(rules, all);
    }

    public static String written(String pattern, List<String> said) {
        return said.isEmpty() ? pattern : pattern + " " + String.join(" ", said);
    }

    public static boolean owner(String who) {
        return OWNER.matcher(who).matches();
    }
}
