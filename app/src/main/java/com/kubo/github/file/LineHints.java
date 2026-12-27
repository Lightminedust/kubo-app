package com.kubo.github.file;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.Book;
import com.kubo.docker.Book.Kind;
import com.kubo.docker.Book.Term;
import com.kubo.docker.Hints;
import com.kubo.docker.Hints.Ask;
import com.kubo.docker.Hints.Hint;
import com.kubo.docker.Hints.Said;
import com.kubo.github.file.GitSettings.Entry;
import com.kubo.github.file.GitSettings.Part;
import com.kubo.github.file.Rules.Item;
import com.kubo.github.file.Rules.State;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** What can be written where somebody is in a file of git with one thing on each line: patterns, owners, settings. */
public final class LineHints {

    private LineHints() {
    }

    /** How git can be told to treat a file, with what each word does. */
    public static Map<String, String> ways() {
        Map<String, String> all = new LinkedHashMap<>();
        all.put("text=auto", t("git finds out what is a text"));
        all.put("eol=lf", t("lines end as on linux"));
        all.put("eol=crlf", t("lines end as on windows"));
        all.put("binary", t("not a text"));
        all.put("filter=lfs", t("kept by git lfs"));
        all.put("export-ignore", t("left out of the archives"));
        all.put("linguist-generated", t("written by a program"));
        all.put("linguist-vendored", t("not counted as yours"));
        all.put("merge=union", t("both sides are kept"));
        all.put("-diff", t("its changes are not shown"));
        all.put("-text", t("left as it is"));
        all.put("text", t("a text"));
        return all;
    }

    /** The words of one way to treat a file, or the word itself. */
    public static String way(String word) {
        String its = word.replaceFirst("=true$", "");
        String said = ways().get(its);
        return said != null ? said : its.startsWith("linguist-language=") ? t("counted as {0}", its.substring(18)) : word;
    }

    /** @param files what is in the folder, as far as it is known */
    public static Ask rules(Rules rules, List<Item> files, String text, int caret) {
        int start = text.lastIndexOf('\n', caret - 1) + 1;
        String before = text.substring(start, caret);
        if (before.startsWith("#") || caret < text.length() && !Character.isWhitespace(text.charAt(caret))) {
            return null;
        }
        int word = Math.max(before.lastIndexOf(' '), before.lastIndexOf('\t')) + 1;
        String typed = before.substring(word);
        List<Hint> all = new ArrayList<>();
        if (word > 0 && rules.kind() != GitKind.IGNORE) {
            if (rules.kind() == GitKind.OWNERS) {
                Set<String> owners = new LinkedHashSet<>();
                rules.all().forEach(one -> owners.addAll(one.said()));
                owners.stream().filter(one -> starts(one, typed) && !one.equals(typed))
                        .forEach(one -> all.add(new Hint(one, one, "", Hints.Kind.NAME)));
            } else {
                ways().forEach((one, said) -> {
                    if (starts(one, typed) || typed.length() > 2 && said.contains(typed)) {
                        String whole = one.equals("filter=lfs") ? "filter=lfs diff=lfs merge=lfs -text" : one;
                        all.add(new Hint(whole, one, said, Hints.Kind.KEY));
                    }
                });
            }
            return new Ask(start + word, typed, true, "", all);
        }
        boolean back = typed.startsWith("!");
        String its = back ? typed.substring(1) : typed;
        String root = its.startsWith("/") ? "/" : "";
        Set<String> seen = new LinkedHashSet<>();
        for (Item one : files) {
            boolean ask = rules.kind() == GitKind.IGNORE ? one.state() == State.NEW || back : one.state() == State.FOLLOWED;
            if (ask) {
                String path = one.path();
                int slash = path.indexOf('/', its.substring(root.length()).lastIndexOf('/') + 1);
                String name = slash > 0 ? path.substring(0, slash + 1) : one.folder() ? path + "/" : path;
                if (starts(root + name, its) && !rules.has(root + name) && seen.size() < 60) {
                    seen.add(root + name);
                }
            }
        }
        seen.forEach(one -> all.add(new Hint((back ? "!" : "") + one, one, rules.kind() == GitKind.IGNORE ? t("not in a commit yet") : "",
                Hints.Kind.NAME)));
        if (rules.kind() == GitKind.IGNORE && !back) {
            for (RuleSet set : RuleSet.all()) {
                for (String one : set.lines()) {
                    if (starts(one, typed) && !rules.has(one) && all.stream().noneMatch(hint -> hint.label().equals(one))) {
                        all.add(new Hint(one, one, set.name(), Hints.Kind.VALUE));
                    }
                }
            }
        }
        return new Ask(start, typed, false, "", all);
    }

    private static boolean starts(String word, String typed) {
        return word.toLowerCase(Locale.ROOT).startsWith(typed.toLowerCase(Locale.ROOT));
    }

    // The settings of git

    public static Ask settings(String text, int caret) {
        int start = text.lastIndexOf('\n', caret - 1) + 1;
        String before = text.substring(start, caret);
        String bare = before.stripLeading();
        if (bare.startsWith("#") || bare.startsWith(";") || caret < text.length() && !Character.isWhitespace(text.charAt(caret))) {
            return null;
        }
        Book book = SettingsBook.book();
        List<Hint> all = new ArrayList<>();
        if (bare.startsWith("[")) {
            String typed = bare.substring(1);
            for (Term one : book.under(List.of())) {
                if (!one.said().isEmpty() && starts(one.key(), typed)) {
                    String insert = one.kind() == Kind.NAMED ? "[" + one.key() + " \"" + Hints.CARET + "\"]" : "[" + one.key() + "]\n\t"
                            + Hints.CARET;
                    all.add(new Hint(insert, one.key(), one.said(), Hints.Kind.KEY));
                }
            }
            return new Ask(caret - bare.length(), bare, false, "", all);
        }
        GitSettings its = GitSettings.of(text.substring(0, start));
        if (its.parts().isEmpty()) {
            if (bare.isEmpty()) {
                all.add(new Hint("[user]\n\tname = " + Hints.CARET, "user", t("who signs the commits"), Hints.Kind.READY));
            }
            return new Ask(caret, "", false, "", all);
        }
        Part in = its.parts().get(its.parts().size() - 1);
        int equal = bare.indexOf('=');
        if (equal >= 0) {
            Term term = term(book, in.section(), bare.substring(0, equal).strip());
            String typed = bare.substring(equal + 1).stripLeading();
            if (term != null) {
                for (String one : term.kind() == Kind.TRUTH ? List.of("true", "false") : term.values()) {
                    if (starts(one, typed)) {
                        all.add(new Hint(one, one, "", Hints.Kind.VALUE));
                    }
                }
            }
            return new Ask(caret - typed.length(), typed, true, "", all);
        }
        for (Term one : book.under(List.of(in.section()))) {
            if (!one.said().isEmpty() && (starts(one.key(), bare) || bare.length() > 2 && one.said().contains(bare.toLowerCase(Locale.ROOT)))) {
                all.add(new Hint(one.key() + " = " + Hints.CARET, one.key(), one.said(), Hints.Kind.KEY));
            }
        }
        return new Ask(caret - bare.length(), bare, false, "", all);
    }

    private static Term term(Book book, String section, String key) {
        return book.under(List.of(section)).stream().filter(one -> one.key().equalsIgnoreCase(key)).findFirst().orElse(null);
    }

    public static Said said(String text, int caret) {
        int line = 1 + (int) text.substring(0, caret).chars().filter(c -> c == '\n').count();
        GitSettings its = GitSettings.of(text);
        Book book = SettingsBook.book();
        for (Entry one : its.all()) {
            if (one.line() == line) {
                Term term = term(book, one.section(), one.key());
                return term == null || term.said().isEmpty() ? null : new Said(term.key(), term.said());
            }
        }
        for (Part one : its.parts()) {
            if (one.line() == line) {
                Term term = term(book, "", one.section());
                term = term == null ? book.under(List.of()).stream().filter(its1 -> its1.key().equalsIgnoreCase(one.section())).findFirst()
                        .orElse(null)
                        : term;
                return term == null || term.said().isEmpty() ? null : new Said(term.key(), term.said());
            }
        }
        return null;
    }
}
