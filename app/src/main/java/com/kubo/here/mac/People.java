package com.kubo.here.mac;

import com.kubo.here.Here;
import com.kubo.here.Kept;
import com.kubo.here.Twin;
import com.kubo.here.sh.Bytes;
import com.kubo.here.sh.Call;
import com.kubo.here.system.Came;
import com.kubo.here.system.Getent;
import com.kubo.here.system.Ids;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The accounts of this Mac, which it keeps in a directory and not in files. */
final class People {

    /** The group whose members may do anything. */
    private static final String ADMIN = "admin";
    private static final Pattern CAME = Pattern.compile("^(\\S+)\\s+(\\S+)\\s+(?:(\\S+)\\s+)?(?:Mon|Tue|Wed|Thu|Fri|Sat|Sun) ([A-Z][a-z]{2}) +(\\d+) (\\d\\d:\\d\\d)(.*)$");
    private static final Pattern LASTED = Pattern.compile("\\((?:(\\d+)\\+)?(\\d+):(\\d+)\\)");
    private static final DateTimeFormatter AT = DateTimeFormatter.ofPattern("yyyy MMM d HH:mm", Locale.ENGLISH);

    private final Mac mac;
    private final Kept<List<Map<String, String>>> users;
    private final Kept<List<Map<String, String>>> groups;
    private final Kept<List<Came>> comings;

    People(Mac mac) {
        this.mac = mac;
        users = new Kept<>(Duration.ofSeconds(20),
                () -> records(ask("/Users", "RecordName", "UniqueID", "PrimaryGroupID", "RealName", "NFSHomeDirectory", "UserShell")));
        groups = new Kept<>(Duration.ofSeconds(20), () -> records(ask("/Groups", "RecordName", "PrimaryGroupID", "GroupMembership")));
        comings = new Kept<>(Duration.ofSeconds(20), () -> came(mac.say("last"), LocalDateTime.now()));
    }

    private String ask(String where, String... keys) throws InterruptedException {
        List<String> command = new ArrayList<>(List.of("dscl", ".", "-readall", where));
        command.addAll(List.of(keys));
        return mac.say(command.toArray(String[]::new));
    }

    /** What {@code dscl -readall} says: a value that has spaces in it is on the line below its name. */
    static List<Map<String, String>> records(String said) {
        List<Map<String, String>> all = new ArrayList<>();
        Map<String, String> one = new HashMap<>();
        String key = "";
        for (String line : (said + "\n-\n").split("\n")) {
            if (line.equals("-")) {
                if (!one.isEmpty()) {
                    all.add(one);
                    one = new HashMap<>();
                }
                key = "";
            } else if (line.startsWith(" ")) {
                one.merge(key, line.strip(), (before, more) -> before.isEmpty() ? more : before + " " + more);
            } else {
                String bare = line.replaceFirst("^dsAttrType\\w+:", "");
                int colon = bare.indexOf(':');
                key = colon < 0 ? "" : bare.substring(0, colon);
                if (colon > 0) {
                    one.put(key, bare.substring(colon + 1).strip());
                }
            }
        }
        return all;
    }

    /** One record may have several names: the first is its own. */
    private static String name(Map<String, String> record) {
        return record.getOrDefault("RecordName", "").split(" ")[0];
    }

    /** Has the numbers of the accounts known. */
    void known() throws IOException, InterruptedException {
        for (Map<String, String> user : users.get()) {
            Ids.add(Bytes.in(name(user)), (int) Mac.whole(user.getOrDefault("UniqueID", "")));
        }
    }

    String home(String name) throws IOException, InterruptedException {
        return users.get().stream().filter(user -> Bytes.in(name(user)).equals(name)).map(user -> user.getOrDefault("NFSHomeDirectory", "").split(" ")[0]).findFirst().orElse("");
    }

    String passwd() throws IOException, InterruptedException {
        StringBuilder said = new StringBuilder();
        for (Map<String, String> user : users.get()) {
            said.append(String.join(":", name(user), "x", user.getOrDefault("UniqueID", ""), user.getOrDefault("PrimaryGroupID", ""),
                    user.getOrDefault("RealName", "").replace(':', ' '), user.getOrDefault("NFSHomeDirectory", "").split(" ")[0], user.getOrDefault("UserShell", ""))).append('\n');
        }
        return Bytes.in(said.toString());
    }

    String group() throws IOException, InterruptedException {
        StringBuilder said = new StringBuilder();
        for (Map<String, String> group : groups.get()) {
            // Whoever is in there may do anything with a password: that is what this group is on a Linux.
            String name = name(group).equals(ADMIN) ? "sudo" : name(group);
            said.append(String.join(":", name, "x", group.getOrDefault("PrimaryGroupID", ""), group.getOrDefault("GroupMembership", "").replace(' ', ','))).append('\n');
        }
        return Bytes.in(said.toString());
    }

    /** What its {@code last} says, which has no year: it is the latest one that is not to come. */
    static List<Came> came(String said, LocalDateTime now) {
        List<Came> all = new ArrayList<>();
        for (String line : said.split("\n")) {
            Matcher one = CAME.matcher(line);
            if (!one.matches() || one.group(1).equals("reboot") || one.group(1).equals("shutdown")) {
                continue;
            }
            LocalDateTime at;
            try {
                String moment = one.group(4) + " " + one.group(5) + " " + one.group(6);
                at = LocalDateTime.parse(now.getYear() + " " + moment, AT);
                at = at.isAfter(now.plusDays(1)) ? LocalDateTime.parse(now.getYear() - 1 + " " + moment, AT) : at;
            } catch (java.time.DateTimeException odd) {
                continue;
            }
            long from = at.atZone(ZoneId.systemDefault()).toEpochSecond();
            Matcher lasted = LASTED.matcher(one.group(7));
            long until = one.group(7).contains("still") ? 0 : lasted.find()
                    ? from + 86_400 * Mac.whole(lasted.group(1) == null ? "" : lasted.group(1)) + 3600 * Mac.whole(lasted.group(2)) + 60 * Mac.whole(lasted.group(3)) : from;
            all.add(new Came(Bytes.in(one.group(1)), from, until, one.group(2), one.group(3) == null ? "" : one.group(3)));
        }
        return all;
    }

    // Commands

    int getent(Call call) throws IOException, InterruptedException {
        return Getent.answer(call, kind -> switch (kind) {
            case "passwd" -> passwd();
            case "group" -> group();
            // It keeps them where only what may do everything looks.
            default -> "";
        });
    }

    int last(Call call) throws IOException, InterruptedException {
        return Came.last(call, comings.get(), false);
    }

    int who(Call call) throws IOException, InterruptedException {
        return Came.who(call, comings.get());
    }

    /**
     * The real one is asked whether the password is right, and starts one Kubo that may do everything: what is to be done with
     * those rights is said in the words of a Linux, which only Kubo understands here.
     */
    int sudo(Call call) throws IOException, InterruptedException {
        List<String> args = new ArrayList<>(call.args());
        boolean never = false;
        boolean typed = false;
        boolean again = false;
        while (!args.isEmpty() && args.get(0).startsWith("-")) {
            String arg = args.remove(0);
            if (arg.equals("--")) {
                break;
            }
            switch (arg) {
                case "-V" -> {
                    call.line("Sudo of Kubo for macOS");
                    return 0;
                }
                case "-U" -> {
                    String who = args.isEmpty() ? "" : args.remove(0);
                    boolean may = groups.get().stream().filter(group -> name(group).equals(ADMIN))
                            .anyMatch(group -> List.of(group.getOrDefault("GroupMembership", "").split(" ")).contains(Bytes.out(who)));
                    call.line("User " + who + (may ? " may run the following commands on " + Here.name() + ":\n    (ALL : ALL) ALL"
                            : " is not allowed to run sudo on " + Here.name() + "."));
                    return 0;
                }
                case "-n" -> never = true;
                case "-S" -> typed = true;
                case "-k" -> again = true;
                case "-p", "-u" -> {
                    if (!args.isEmpty()) {
                        args.remove(0);
                    }
                }
                default -> {
                    // Nothing else changes what is done here.
                }
            }
        }
        if (Here.account().equals("root")) {
            return args.isEmpty() ? 0 : call.other(args);
        }
        char[] password = typed ? line(call) : null;
        try {
            if (args.isEmpty()) {
                return 0;
            }
            boolean only = args.equals(List.of("true"));
            if (only && (typed || !Twin.there())) {
                return asked(call, password, never);
            }
            if (again && typed) {
                int code = asked(call, password, false);
                if (code != 0) {
                    return code;
                }
            }
            if (!Twin.there()) {
                if (password == null && !never) {
                    return call.fail("a password is required");
                }
                String why = Twin.ask(password);
                if (why != null) {
                    return call.fail(why.replaceFirst("^sudo: ", ""));
                }
            }
            int code = Twin.run(args, call);
            // What was read before may not be true any more.
            mac.changed();
            return code;
        } finally {
            if (password != null) {
                Arrays.fill(password, '\0');
            }
        }
    }

    /** Has the real one say whether it would. */
    private int asked(Call call, char[] password, boolean never) throws IOException, InterruptedException {
        if (password == null && !never) {
            return call.fail("a password is required");
        }
        List<String> words = new ArrayList<>(Mac.sudo(password));
        words.add("/usr/bin/true");
        String why = mac.tell(password == null ? null : (new String(password) + "\n").toCharArray(), words.toArray(String[]::new));
        return why.isEmpty() ? 0 : call.fail(why.replaceFirst("^sudo: ", ""));
    }

    /** The first line of what is given: a password. */
    private static char[] line(Call call) throws IOException {
        ByteArrayOutputStream said = new ByteArrayOutputStream();
        for (int one = call.in().read(); one >= 0 && one != '\n'; one = call.in().read()) {
            said.write(one);
        }
        return said.toString(StandardCharsets.UTF_8).toCharArray();
    }
}
