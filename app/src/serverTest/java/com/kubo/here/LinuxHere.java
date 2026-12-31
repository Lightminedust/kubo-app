package com.kubo.here;

import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.connection.ServerConnection;
import com.kubo.model.users.UsersReport;
import com.kubo.privilege.Privilege;
import com.kubo.privilege.RootAccess;
import com.kubo.privilege.SudoAnswer;
import com.kubo.users.UserService;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The computer Kubo runs on when it is a Linux: its own {@code sh} runs what the screens send. From outside this puts Kubo in a
 * container and has it look at that one from within, as an account that types its password to do everything.
 */
public final class LinuxHere {

    private static final String IMAGE = "kubo-here-test";
    static final String INSIDE = "inside";

    private static int passed;
    private static int failed;

    private LinuxHere() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length > 0 && args[0].equals(INSIDE)) {
            within();
            System.out.println("  " + passed + " passed, " + failed + " failed");
            System.exit(failed == 0 ? 0 : 1);
        }
        System.exit(outside(Path.of(args[0]), args[1], LinuxHere.class, "kubo-here-linux", List.of()));
    }

    // From outside

    static int outside(Path report, String image, Class<?> what, String name, List<String> flags, String... environment) throws Exception {
        if (run(null, "docker", "image", "inspect", IMAGE) != 0 && run(null, "docker", "build", "-q", "-t", IMAGE, image) != 0) {
            throw new IllegalStateException("no image");
        }
        Path jars = Files.createDirectories(report.resolve("jars"));
        List<String> command = new ArrayList<>(List.of("docker", "run", "--rm", "--name", name, "-v", jars.toAbsolutePath() + ":/kubo/jars:ro"));
        List<String> path = new ArrayList<>(List.of("/kubo/jars/*"));
        for (String one : System.getProperty("java.class.path").split(File.pathSeparator)) {
            Path at = Path.of(one);
            if (Files.isDirectory(at)) {
                command.addAll(List.of("-v", at.toAbsolutePath() + ":/kubo/" + path.size() + ":ro"));
                path.add("/kubo/" + path.size());
            } else if (Files.isRegularFile(at)) {
                Files.copy(at, jars.resolve(at.getFileName()), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        }
        for (String one : environment) {
            command.addAll(List.of("-e", one));
        }
        command.addAll(List.of(IMAGE, "java", "-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8"));
        command.addAll(flags);
        command.addAll(List.of("-cp", String.join(":", path), what.getName(), INSIDE));
        return run(report.resolve("result.txt").toFile(), command.toArray(String[]::new));
    }

    private static int run(File into, String... command) throws Exception {
        ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true);
        builder.redirectOutput(into == null ? ProcessBuilder.Redirect.DISCARD : ProcessBuilder.Redirect.to(into));
        Process process = builder.start();
        if (!process.waitFor(5, TimeUnit.MINUTES)) {
            process.destroyForcibly();
            return -1;
        }
        return process.exitValue();
    }

    // From within

    private static void within() throws Exception {
        try (ServerConnection line = HereConnection.open()) {
            check("it is this computer: " + line.target(), line.here() && line.target().username().equals("nell"));
            CommandEntry said = line.exec("echo \"é $(id -un)\"; echo no >&2; exit 3");
            check("it answers: " + said.output().strip(), said.output().equals("é nell\n") && said.error().equals("no\n") && said.exitCode() == 3);
            check("its own sh answers: " + line.exec("readlink -f /proc/$$/exe").output().strip(), line.exec("readlink -f /proc/$$/exe").output().contains("dash"));
            check("what it is given is read", line.exec("wc -c", new byte[3_000_000], Duration.ofSeconds(10)).output().strip().equals("3000000"));
            check("it starts in the home: " + line.exec("pwd").output().strip(), line.exec("pwd").output().equals("/home/nell\n"));

            long at = System.nanoTime();
            CommandEntry late = line.read("sleep 321 & sleep 322; echo late", null, Duration.ofSeconds(1));
            Thread.sleep(300);
            String left = line.exec("ps -eo args | grep -c '[s]leep 32'").output().strip();
            check("a reading that lasts is ended with all it started: " + left, !late.success() && System.nanoTime() - at < 4_000_000_000L && left.equals("0"));
            line.exec("sleep 5; touch /tmp/went-on", null, Duration.ofSeconds(1));
            Thread.sleep(5_000);
            check("what changes something goes on", line.exec("test -e /tmp/went-on").success());

            List<String> heard = new CopyOnWriteArrayList<>();
            AtomicReference<ServerConnection.Live> live = new AtomicReference<>();
            CommandEntry talk = line.execInteractive("printf 'your name? '; read -r a; echo \"hello $a\"", one -> {
                heard.add(one.text());
                if (one.waiting()) {
                    live.get().answer("nell".toCharArray());
                }
            }, live::set, Duration.ofSeconds(10));
            check("it is answered when it asks: " + heard, talk.success() && heard.contains("hello nell"));
            check("what is typed runs too", line.execTyped("echo $HOME", Duration.ofSeconds(5)).output().equals("/home/nell\n"));

            RootAccess access = RootAccess.parse(line.read(RootAccess.DETECT).output());
            check("root takes a password here: " + access, access == RootAccess.SUDO_PASSWORD);
            Privilege privilege = new Privilege(access);
            privilege.setPassword("not that".toCharArray());
            check("a wrong one is told", SudoAnswer.of(verify(line, privilege)) == SudoAnswer.WRONG_PASSWORD);
            privilege.setPassword("word-of-nell".toCharArray());
            check("the right one too", SudoAnswer.of(verify(line, privilege)) == SudoAnswer.ACCEPTED);
            Privilege.Command root = privilege.asRoot("id -un; ls /root >/dev/null && echo in");
            check("root is reached", line.exec(root.command(), root.input(), Duration.ofSeconds(10)).output().equals("root\nin\n"));
            Privilege.Command write = privilege.asRootReadingInput("cat > /etc/kubo-here");
            byte[] both = (new String(write.input(), StandardCharsets.UTF_8) + "what is kept\n").getBytes(StandardCharsets.UTF_8);
            line.exec(write.command(), both, Duration.ofSeconds(10));
            check("a file is written as root, without the password in it", line.exec("cat /etc/kubo-here").output().equals("what is kept\n"));

            UsersReport users = new UserService(line, new CommandService(), privilege).read();
            check("nobody comes in by ssh, there is none: " + users.sshd(), users.sshd().absent());
            check("its accounts are read: " + users.accounts().stream().map(one -> one.name()).toList(), users.accounts().stream().anyMatch(one -> one.name().equals("lea")));
        }
    }

    static CommandEntry verify(ServerConnection line, Privilege privilege) {
        Privilege.Command asked = privilege.verifyPassword();
        return line.exec(asked.command(), asked.input(), Duration.ofSeconds(20));
    }

    private static void check(String what, boolean right) {
        System.out.println((right ? "  ok   " : "  FAIL ") + what);
        if (right) {
            passed++;
        } else {
            failed++;
        }
    }
}
