package com.kubo.docker;

import com.kubo.model.docker.ComposeFile;
import com.kubo.model.docker.ComposeFile.Service;
import com.kubo.model.docker.ComposeFile.Var;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Who calls whom, as far as the file alone tells: the names of the others in the variables and the command of each one. */
public final class FileLinks {

    /**
     * One service that calls another, or waits for it.
     *
     * @param port    where, 0 when nothing says
     * @param by      the variable that names it, empty for its command or for one that is only waited for
     * @param calls   whether it is named, and not only waited for
     * @param network the one they are both on, empty when they are on none: the call cannot get through
     */
    public record Link(String from, String to, int port, String by, boolean calls, String network) {
    }

    private static final Pattern HOSTED = Pattern.compile("(?i).*(host|server|url|uri|addr|address|endpoint|broker|brokers|upstream|nodes|peer|backend|service|dsn|"
            + "bootstrap|hosts|origin|base|link)s?(_.*)?$");

    private FileLinks() {
    }

    public static List<Link> of(ComposeFile file) {
        Map<String, String> names = new LinkedHashMap<>();
        for (Service one : file.services()) {
            names.put(one.name(), one.name());
            if (!one.container().isEmpty()) {
                names.putIfAbsent(one.container(), one.name());
            }
        }
        List<Link> all = new ArrayList<>();
        for (Service one : file.services()) {
            Map<String, Link> its = new LinkedHashMap<>();
            for (Var variable : one.variables()) {
                if (variable.value() != null) {
                    names.forEach((name, to) -> named(file, one, to, name, variable.name(), variable.value(), its));
                }
            }
            names.forEach((name, to) -> named(file, one, to, name, "", one.command(), its));
            one.needs().forEach(need -> {
                if (file.service(need.service()) != null) {
                    its.putIfAbsent(need.service(), new Link(one.name(), need.service(), 0, "", false, shared(one, file.service(need.service()))));
                }
            });
            all.addAll(its.values());
        }
        return all;
    }

    private static void named(ComposeFile file, Service from, String to, String name, String variable, String text, Map<String, Link> its) {
        if (to.equals(from.name()) || its.containsKey(to) || !text.contains(name)) {
            return;
        }
        Matcher found = Pattern.compile("(^|//|@|[\\s,=\"'\\[(])" + Pattern.quote(name) + "(?::(\\d{2,5}))?(?=$|[/\\s,\"'?\\])])").matcher(text);
        if (!found.find()) {
            return;
        }
        boolean told = found.group(2) != null || found.group(1).equals("//") || found.group(1).equals("@");
        if (!told && !(text.equals(name) && HOSTED.matcher(variable).matches())) {
            return;
        }
        Service other = file.service(to);
        Known known = Known.of(other.image());
        int port = found.group(2) != null ? Integer.parseInt(found.group(2)) : text.startsWith("http://") ? 80 : known == null ? 0 : known.port();
        its.put(to, new Link(from.name(), to, port, variable, true, shared(from, other)));
    }

    /** A network both are on. Those that take the one of the server, or of each other, need none. */
    static String shared(Service one, Service two) {
        if (!one.mode().isEmpty() || !two.mode().isEmpty()) {
            return one.mode().isEmpty() ? two.mode() : one.mode();
        }
        return one.networks().stream().filter(two.networks()::contains).findFirst().orElse("");
    }
}
