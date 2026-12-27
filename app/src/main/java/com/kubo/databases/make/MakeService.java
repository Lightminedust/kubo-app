package com.kubo.databases.make;

import static com.kubo.i18n.Words.t;

import com.kubo.command.RemoteRunner;
import com.kubo.databases.make.NewStore.Home;
import com.kubo.docker.BoxBook;
import com.kubo.docker.DockerService;
import com.kubo.docker.Jobs;
import com.kubo.docker.Overhaul;
import com.kubo.files.ShellQuote;
import com.kubo.model.docker.DockerStatus;
import com.kubo.model.docker.Stack;
import com.kubo.model.docker.Yard;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/** What is asked of the server before a database is made on it, and what makes it. Methods block: call them off the UI thread. */
public final class MakeService {

    private static final Duration READ = Duration.ofSeconds(20);
    /** Never a project: it only asks which Compose there is. */
    private static final String NOBODY = "kubo-nobody";

    private final DockerService docker;
    private final RemoteRunner runner;

    public MakeService(DockerService docker, RemoteRunner runner) {
        this.docker = docker;
        this.runner = runner;
    }

    public DockerService docker() {
        return docker;
    }

    public Ground look() {
        DockerStatus status = docker.detect();
        String said = runner.run("echo \"H $HOME\"; { ss -Hltn 2>/dev/null || netstat -ltn 2>/dev/null; } | awk '{print \"P \" $4}'", READ).answered()
                .output();
        Set<Integer> ports = new TreeSet<>();
        String home = "";
        for (String line : said.lines().toList()) {
            if (line.startsWith("H /") && line.length() > 3) {
                home = line.substring(2).strip();
            } else if (line.matches("P .*:\\d+")) {
                ports.add(Integer.parseInt(line.substring(line.lastIndexOf(':') + 1)));
            }
        }
        if (status.availability() != DockerStatus.Availability.USABLE) {
            return new Ground(status, Stack.Tool.NONE, Yard.EMPTY, List.of(), ports, Set.of(), home, runner.elevated());
        }
        Yard yard = new BoxBook().take(docker.look(""), Instant.now());
        List<String> projects = yard.stacks().keySet().stream().filter(one -> !one.isEmpty()).toList();
        Stack none = docker.stack(NOBODY, Stack.asleep(NOBODY, "/" + NOBODY, List.of("/" + NOBODY + "/compose.yaml")));
        return new Ground(status, none.tool(), yard, projects, ports, new HashSet<>(docker.volumeNames()), home, runner.elevated());
    }

    /** The files of a project that is there, to have one more service in them. */
    public Home home(String project) {
        Stack stack = docker.stack(project, null);
        String why = stack.access() == Stack.Access.ELSEWHERE ? t("its file is not on this server")
                : stack.access() == Stack.Access.CLOSED ? t("its file is closed to this account")
                : stack.files().isEmpty() || stack.access() == Stack.Access.UNKNOWN ? t("no file known") : stack.problem();
        if (!why.isEmpty()) {
            throw new IllegalStateException(project + ": " + why);
        }
        List<Jobs.Text> files = new ArrayList<>();
        for (String path : stack.files()) {
            String text = docker.text(path);
            if (text == null) {
                throw new IllegalStateException(project + ": " + t("its file is closed to this account"));
            }
            files.add(new Jobs.Text(path, text));
        }
        String env = stack.envFiles().isEmpty() ? stack.folder() + "/.env" : stack.envFiles().get(stack.envFiles().size() - 1);
        String values = docker.text(env);
        return new Home(stack, files, new Jobs.Text(env, values), values == null && docker.there(env));
    }

    /**
     * What makes it. Its files are still those it was written in, nothing of that name is there, and no data of another one waits in its
     * volume: with that it would start on data whose password nobody knows.
     *
     * @throws IllegalStateException with why it cannot be made
     */
    public Jobs.Change ready(NewStore its) {
        for (Jobs.Text one : its.draft().read()) {
            String now = docker.text(one.path());
            boolean there = now != null || docker.there(one.path());
            String name = one.path().substring(one.path().lastIndexOf('/') + 1);
            if (its.home().own() && there) {
                throw new IllegalStateException(t("{0} is there already", one.path()));
            }
            if (!its.home().own() && !Objects.equals(now, one.content())) {
                throw new IllegalStateException(t("{0} changed on the server since", name));
            }
        }
        if (!its.volume().isEmpty() && docker.volumeNames().contains(its.volume())) {
            throw new IllegalStateException(t("a volume {0} is there already, with data in it", its.volume()));
        }
        String folder = its.asked().folder();
        if (!folder.isEmpty() && !runner.unrecorded("ls -A " + ShellQuote.quote(folder) + " 2>/dev/null | head -n 1", null, runner.elevated(), READ)
                .answered().output().isBlank()) {
            throw new IllegalStateException(t("{0} is not empty", folder));
        }
        Yard yard = its.home().own() ? Yard.EMPTY : new BoxBook().take(docker.look(""), Instant.now());
        return new Overhaul(yard, its.home().stack(), its.draft(), true).change(false, true);
    }

    /** One that did not hold leaves nothing: neither its volume, that was not there before it, nor its folder when that is empty. */
    public void clear(NewStore its) {
        if (!its.volume().isEmpty()) {
            docker.removeVolume(its.volume());
        }
        if (its.home().own()) {
            docker.removeEmptyFolder(its.home().stack().folder());
        }
    }
}
