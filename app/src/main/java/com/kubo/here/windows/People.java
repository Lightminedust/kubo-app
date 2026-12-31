package com.kubo.here.windows;

import com.kubo.here.Here;
import com.kubo.here.Kept;
import com.kubo.here.Twin;
import com.kubo.here.sh.Bytes;
import com.kubo.here.sh.Call;
import com.kubo.here.sh.Disk;
import com.kubo.here.system.Came;
import com.kubo.here.system.Getent;
import com.kubo.here.system.Ids;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** The accounts of this Windows. */
final class People {

    /** The group whose members may do anything, whatever this Windows calls it in its language. */
    static final String ADMINISTRATORS = "S-1-5-32-544";

    /** @param enabled false for one nobody can come in with */
    record User(String name, int number, boolean enabled, String fullName, String home, long last, long set, long ends, boolean secret, String sid) {
    }

    record Group(String name, int number, boolean admin, List<String> members) {
    }

    record All(List<User> users, List<Group> groups) {
    }

    private final Windows windows;
    private final Kept<All> all;
    private final Kept<List<Came>> comings;

    People(Windows windows) {
        this.windows = windows;
        this.all = new Kept<>(Duration.ofSeconds(20), this::read);
        this.comings = new Kept<>(Duration.ofSeconds(20), this::sessions);
    }

    void forget() {
        all.forget();
        comings.forget();
    }

    private All read() throws IOException, InterruptedException {
        List<User> users = new ArrayList<>();
        List<Group> groups = new ArrayList<>();
        for (String line : windows.power().lines("people")) {
            String[] part = line.split("\t", -1);
            if (part[0].equals("user") && part.length >= 12) {
                User user = new User(word(part[1]), Windows.number(part[2]), part[3].equalsIgnoreCase("true"), Bytes.in(part[4]).replace(':', ' '),
                        part[6].isEmpty() ? "" : Disk.named(Path.of(part[6])), Windows.whole(part[7]), Windows.whole(part[8]), Windows.whole(part[10]),
                        part[9].equalsIgnoreCase("true") && !part[8].equals("0") || part[11].equals("MicrosoftAccount"), part[2]);
                Ids.add(user.name(), user.number());
                users.add(user);
            } else if (part[0].equals("group") && part.length >= 5) {
                List<String> members = new ArrayList<>();
                for (String one : part[4].split(",")) {
                    if (!one.isBlank()) {
                        members.add(word(one));
                    }
                }
                groups.add(new Group(word(part[1]), Windows.number(part[2]), part[2].equals(ADMINISTRATORS), members));
            }
        }
        return new All(users, groups);
    }

    /** A name in one word, as a Linux has them. */
    private static String word(String name) {
        return Bytes.in(name.strip().replaceAll("\\s+", "_"));
    }

    All all() throws IOException, InterruptedException {
        return all.get();
    }

    String passwd() throws IOException, InterruptedException {
        StringBuilder said = new StringBuilder();
        for (User user : all().users()) {
            said.append(user.name()).append(":x:").append(user.number()).append(":513:").append(user.fullName()).append(':')
                    .append(user.home().isEmpty() ? "/nonexistent" : user.home()).append(':').append(user.enabled() ? "/bin/sh" : "/usr/sbin/nologin").append('\n');
        }
        return said.toString();
    }

    String group() throws IOException, InterruptedException {
        StringBuilder said = new StringBuilder();
        for (Group group : all().groups()) {
            // Whoever is in there may do anything once asked: that is what this group is on a Linux.
            said.append(group.admin() ? "sudo" : group.name()).append(":x:").append(group.number()).append(':').append(String.join(",", group.members())).append('\n');
        }
        return said.toString();
    }

    /**
     * What is known of each password without reading any: one that cannot come in is shut, and Windows says which ones have to have
     * one. Of the others it says nothing, and neither is it said here.
     */
    private String shadow() throws IOException, InterruptedException {
        StringBuilder said = new StringBuilder();
        for (User user : all().users()) {
            if (!user.enabled() || user.secret()) {
                said.append(user.name()).append(':').append(user.enabled() ? "$" : "!").append(':').append(user.set() / 86_400 == 0 ? "" : user.set() / 86_400)
                        .append(":0:99999:7::").append(user.ends() == 0 ? "" : user.ends() / 86_400).append(":\n");
            }
        }
        return said.toString();
    }

    private List<Came> sessions() throws IOException, InterruptedException {
        List<Came> all = new ArrayList<>();
        java.util.Map<String, Long> closed = new java.util.HashMap<>();
        long boot = windows.boot() / 1000;
        for (String line : windows.power().lines("came", "in")) {
            String[] f = line.split("\t", -1);
            if (f.length < 4) {
                continue;
            }
            String which = f[2] + " " + f[3];
            long at = Windows.whole(f[1]);
            if (f[0].equals("out")) {
                closed.put(which, at);
                continue;
            }
            String who = all().users().stream().filter(one -> one.sid().equals(f[2])).map(User::name).findFirst().orElse(null);
            Long until = closed.remove(which);
            if (who != null) {
                // Where nothing says that it ended, a computer that was switched off ended it.
                all.add(new Came(who, at, until != null ? until : at < boot ? boot : 0, "tty" + f[3], ""));
            }
        }
        return all;
    }

    private String me() throws IOException, InterruptedException {
        return windows.elevated() ? "root" : Bytes.in(Here.account());
    }

    private List<Group> mine(String name) throws IOException, InterruptedException {
        List<Group> groups = new ArrayList<>();
        for (Group group : all().groups()) {
            if (group.members().contains(name)) {
                groups.add(group);
            }
        }
        return groups;
    }

    // Commands

    int whoami(Call call) throws IOException, InterruptedException {
        call.line(me());
        return 0;
    }

    int groups(Call call) throws IOException, InterruptedException {
        String name = call.args().isEmpty() ? Bytes.in(Here.account()) : call.args().get(0);
        List<String> names = new ArrayList<>();
        mine(name).forEach(one -> names.add(one.admin() ? "sudo" : one.name()));
        call.line((call.args().isEmpty() ? "" : name + " : ") + String.join(" ", names));
        return 0;
    }

    int id(Call call) throws IOException, InterruptedException {
        String asked = "";
        String name = null;
        for (String arg : call.args()) {
            if (arg.startsWith("-") && !arg.equals("--")) {
                asked += arg.substring(1);
            } else if (!arg.equals("--")) {
                name = arg;
            }
        }
        boolean named = asked.contains("n");
        boolean me = name == null || name.equals(Bytes.in(Here.account()));
        // The commonest questions do not need the accounts to be read.
        windows.machine("sid");
        if (asked.contains("u") && me) {
            call.line(named ? name == null ? me() : name : Integer.toString(name == null ? Ids.mine() : Windows.number(windows.machine("sid"))));
            return 0;
        }
        String who = me ? Bytes.in(Here.account()) : name;
        User user = all().users().stream().filter(one -> one.name().equalsIgnoreCase(who)).findFirst().orElse(null);
        if (user == null && !me) {
            return call.fail("'" + name + "': no such user");
        }
        int number = name == null ? Ids.mine() : user == null ? Windows.number(windows.machine("sid")) : user.number();
        List<Group> groups = mine(who);
        if (asked.contains("u")) {
            call.line(named ? who : Integer.toString(number));
        } else if (asked.contains("G")) {
            List<String> all = new ArrayList<>();
            groups.forEach(one -> all.add(named ? one.admin() ? "sudo" : one.name() : Integer.toString(one.number())));
            call.line(String.join(" ", all));
        } else if (asked.contains("g")) {
            call.line(named ? groups.isEmpty() ? who : groups.get(0).name() : groups.isEmpty() ? "513" : Integer.toString(groups.get(0).number()));
        } else {
            List<String> all = new ArrayList<>();
            groups.forEach(one -> all.add(one.number() + "(" + (one.admin() ? "sudo" : one.name()) + ")"));
            // Nothing has to be asked for before docker answers here.
            if (call.find("docker") != null) {
                all.add("999(docker)");
            }
            call.line("uid=" + number + "(" + (name == null ? me() : who) + ") gid=513(users)" + (all.isEmpty() ? "" : " groups=" + String.join(",", all)));
        }
        return 0;
    }

    int getent(Call call) throws IOException, InterruptedException {
        return Getent.answer(call, kind -> switch (kind) {
            case "passwd" -> passwd();
            case "group" -> group();
            default -> shadow();
        });
    }

    /** {@code last}, and {@code lastb} for those who were refused. */
    int last(Call call) throws IOException, InterruptedException {
        if (!call.name().equals("lastb")) {
            return Came.last(call, comings.get(), false);
        }
        if (!windows.elevated()) {
            return call.fail("cannot open /var/log/btmp: Permission denied");
        }
        List<Came> all = new ArrayList<>();
        for (String line : windows.power().lines("came", "refused")) {
            String[] f = line.split("\t", -1);
            if (f.length > 3) {
                String from = f[3].isBlank() || f[3].equals("-") || f[3].equals("127.0.0.1") || f[3].equals("::1") ? "" : f[3];
                all.add(new Came(word(f[2]), Windows.whole(f[1]), 0, "tty1", from));
            }
        }
        return Came.last(call, all, true);
    }

    int who(Call call) throws IOException, InterruptedException {
        return Came.who(call, comings.get());
    }

    /** The rights Windows keeps back until somebody says yes to it. */
    int sudo(Call call) throws IOException, InterruptedException {
        List<String> args = new ArrayList<>(call.args());
        boolean never = false;
        while (!args.isEmpty() && args.get(0).startsWith("-")) {
            String arg = args.remove(0);
            if (arg.equals("--")) {
                break;
            }
            never |= arg.contains("n") && !arg.startsWith("--");
            if (arg.equals("-V")) {
                call.line("Sudo of Kubo for Windows");
                return 0;
            }
            if (arg.equals("-U") && !args.isEmpty()) {
                String who = args.remove(0);
                boolean may = mine(who).stream().anyMatch(Group::admin);
                call.line("User " + who + (may ? " may run the following commands on " + Here.name() + ":\n    (ALL : ALL) ALL"
                        : " is not allowed to run sudo on " + Here.name() + "."));
                return 0;
            }
            if ((arg.equals("-p") || arg.equals("-u")) && !args.isEmpty()) {
                args.remove(0);
            }
        }
        if (windows.elevated()) {
            return args.isEmpty() ? 0 : call.other(args);
        }
        if (Twin.there()) {
            int code = args.isEmpty() ? 0 : Twin.run(args, call);
            // What was read before may not be true any more.
            windows.changed();
            return code;
        }
        call.complain(never ? "a password is required" : "Windows has not been asked for the rights");
        return 1;
    }
}
