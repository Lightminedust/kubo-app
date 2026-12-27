package com.kubo.github.file;

import com.kubo.docker.Book;
import com.kubo.docker.Book.Term;
import com.kubo.github.file.Flaw.What;
import com.kubo.github.file.GitSettings.Entry;
import com.kubo.github.file.GitSettings.Follows;
import com.kubo.github.file.GitSettings.Remote;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;

/** What is wrong in the settings of git: a key left open, what is sent without a lock, what leads nowhere. */
public final class SettingsCheck {

    private static final Pattern NEAR = Pattern.compile("https?://(localhost|127\\.|10\\.|192\\.168\\.|172\\.(1[6-9]|2\\d|3[01])\\.|\\[::1]).*");

    private SettingsCheck() {
    }

    public static List<Flaw> of(GitSettings its) {
        List<Flaw> all = new ArrayList<>();
        if (its.wrong() > 0) {
            all.add(new Flaw(What.BROKEN, true, "", "", its.wrong(), null));
        }
        for (Remote one : its.remotes()) {
            address(one, "remote", all);
        }
        its.modules().values().forEach(one -> address(one, "submodule", all));
        for (Follows one : its.branches()) {
            boolean there = one.remote().isEmpty() || one.remote().equals(".") || one.remote().contains("/")
                    || its.remotes().stream().anyMatch(remote -> remote.name().equals(one.remote()));
            if (!there && !its.remotes().isEmpty()) {
                String only = its.remotes().size() == 1 ? its.remotes().get(0).name() : "";
                all.add(new Flaw(What.NO_REMOTE, true, one.branch(), one.remote(), one.line(), only.isEmpty() ? null
                        : text -> GitSettings.set(text, "branch", one.branch(), "remote", only)));
            }
        }
        Book book = SettingsBook.book();
        for (Entry one : its.all()) {
            entry(one, book, its, all);
        }
        all.sort(Comparator.comparing((Flaw one) -> !one.grave()));
        return List.copyOf(all);
    }

    private static void address(Remote one, String section, List<Flaw> all) {
        if (one.told()) {
            all.add(new Flaw(What.TOKEN, true, one.name(), "", one.line(), text -> GitSettings.set(text, section, one.name(), "url", one.bare())));
        }
        if ((one.url().startsWith("http://") || one.url().startsWith("git://")) && !NEAR.matcher(one.url()).matches()) {
            all.add(new Flaw(What.PLAIN_HTTP, true, one.name(), "", one.line(), text -> GitSettings.set(text, section, one.name(), "url",
                    one.url().replaceFirst("^(http|git)://", "https://"))));
        }
    }

    private static void entry(Entry one, Book book, GitSettings its, List<Flaw> all) {
        String key = one.section() + "." + one.key().toLowerCase(java.util.Locale.ROOT);
        if (key.equals("credential.helper") && one.value().matches("store(\\s.*)?")) {
            all.add(new Flaw(What.KEPT_OPEN, false, one.key(), "", one.line(), text -> GitSettings.set(text, one.section(), one.sub(), one.key(),
                    "cache --timeout=3600")));
        }
        if (key.equals("safe.directory") && one.value().equals("*")) {
            all.add(new Flaw(What.ANY_FOLDER, false, one.key(), "", one.line(), text -> GitSettings.set(text, one.section(), one.sub(), one.key(),
                    "")));
        }
        if (key.equals("http.sslverify") && one.value().equalsIgnoreCase("false")) {
            all.add(new Flaw(What.NO_CHECK, true, one.key(), "", one.line(), text -> GitSettings.set(text, one.section(), one.sub(), one.key(), "")));
        }
        List<Term> known = book.under(List.of(one.section()));
        if (!known.isEmpty() && known.stream().noneMatch(term -> term.key().equalsIgnoreCase(one.key()))) {
            String near = known.stream().map(Term::key).filter(name -> Book.near(name, one.key())
                    && its.value(one.section(), one.sub(), name).isEmpty()).findFirst().orElse("");
            if (!near.isEmpty()) {
                all.add(new Flaw(What.UNKNOWN, true, one.key(), near, one.line(), text -> Rules.put(text, one.line(),
                        text.split("\n", -1)[one.line() - 1].replaceFirst("\r$", "").replaceFirst(Pattern.quote(one.key()), near))));
            }
        }
    }
}
