package com.kubo.docker;

import com.kubo.files.ShellQuote;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Reads how Docker itself runs, and has it take other settings: they are put back as they were when it does not start with them. */
public final class EngineCommands {

    /** The settings were refused before anything was changed. */
    public static final int REFUSED = 21;
    /** Docker did not start with them: those from before are back. */
    public static final int PUT_BACK = 22;
    /** Docker does not answer, with those from before either. */
    public static final int DOWN = 23;

    /**
     * What a container that runs does with what it writes.
     *
     * @param back whether Docker starts it again by itself
     */
    public record Runs(String name, String driver, String most, String files, boolean back) {
        /** Whether nothing stops its log from filling the disk. */
        public boolean endless() {
            return driver.equals("json-file") && (most.isEmpty() || most.equals("-1"));
        }
    }

    /**
     * @param version empty when Docker does not answer
     * @param goesOn  whether containers go on while it is not there, as it runs now
     * @param swarm   it is one of several servers that work together
     */
    public record Now(String version, boolean goesOn, boolean swarm, List<Runs> runs) {
        public static final Now NONE = new Now("", false, false, List.of());

        public boolean answers() {
            return !version.isEmpty();
        }
    }

    private static final String INSPECT = "{{.Name}}\t{{.HostConfig.LogConfig.Type}}\t{{with .HostConfig.LogConfig.Config}}{{with index . \"max-size\"}}{{.}}{{end}}{{end}}\t"
            + "{{with .HostConfig.LogConfig.Config}}{{with index . \"max-file\"}}{{.}}{{end}}{{end}}\t{{.HostConfig.RestartPolicy.Name}}";

    private EngineCommands() {
    }

    public static String look() {
        return "V=$(docker version -f '{{.Server.Version}}' 2>/dev/null | head -1); [ -n \"$V\" ] || exit 0; "
                + "printf '%s\\t%s\\n' \"$V\" \"$(docker info -f '{{.LiveRestoreEnabled}}\t{{.Swarm.LocalNodeState}}' 2>/dev/null)\"; "
                + "docker ps -q --no-trunc | xargs -r docker inspect -f " + ShellQuote.quote(INSPECT) + " 2>/dev/null; echo @@end";
    }

    public static Now parse(String output) {
        List<String> lines = output.lines().toList();
        if (lines.isEmpty() || !lines.get(lines.size() - 1).equals("@@end")) {
            return Now.NONE;
        }
        String[] first = lines.get(0).split("\t", -1);
        List<Runs> runs = new ArrayList<>();
        for (String line : lines.subList(1, lines.size() - 1)) {
            String[] part = line.split("\t", -1);
            if (part.length == 5) {
                runs.add(new Runs(part[0].replaceFirst("^/", ""), part[1], part[2], part[3], !part[4].isEmpty() && !part[4].equals("no")));
            }
        }
        return new Now(first[0], first.length > 1 && first[1].equals("true"), first.length > 2 && first[2].equals("active"), List.copyOf(runs));
    }

    /**
     * Writes the settings and has Docker take them, as root; the text comes on the standard input, and the version of the file is the
     * only thing that is said when all went well.
     *
     * <p>Containers go on while Docker is started again whenever that can be: it is told beforehand to let them, whatever the file
     * says of it. When it cannot, those that ran are started again afterwards, including those Docker would have left as they are.
     *
     * @param expected the version the file has to have still, empty not to look
     */
    public static String apply(String before, String after, Optional<String> expected) {
        EngineFile old = EngineFile.of(before);
        EngineFile next = EngineFile.of(after);
        boolean gentle = next.gentle(old);
        String version = "find -L \"$F\" -maxdepth 0 -printf '%T@:%s:%i' 2>/dev/null";
        StringBuilder script = new StringBuilder();
        script.append("F=").append(EngineFile.PATH).append('\n');
        script.append("mkdir -p /etc/docker || exit 1\n");
        expected.ifPresent(one -> script.append("if [ \"$(").append(version).append(")\" != ").append(ShellQuote.quote(one))
                .append(" ]; then echo changed >&2; exit 9; fi\n"));
        script.append("""
                W=$(mktemp -d) || exit 1
                cat > "$W/new"
                if ! dockerd --validate --config-file="$W/new" >"$W/said" 2>&1; then
                  sed 's/^unable to configure the Docker daemon with file [^:]*: //' "$W/said" | head -2 >&2; rm -rf "$W"; exit 21
                fi
                if [ -e "$F" ]; then cp -p "$F" "$W/old"; fi
                RAN=$(docker ps -q --no-trunc 2>/dev/null)
                LIVE=$(docker info -f '{{.LiveRestoreEnabled}}' 2>/dev/null)
                SWARM=$(docker info -f '{{.Swarm.LocalNodeState}}' 2>/dev/null)
                put() { if [ ! -e "$F" ]; then : > "$F"; chmod 644 "$F"; fi; cat "$1" > "$F"; }
                say() { if [ ! -e "$F" ]; then : > "$F"; chmod 644 "$F"; fi; printf '%s' "$1" > "$F"; }
                old() { if [ -e "$W/old" ]; then put "$W/old"; else rm -f "$F"; fi; }
                sysd() { command -v systemctl >/dev/null 2>&1 && systemctl cat docker.service >/dev/null 2>&1; }
                again() { if sysd; then systemctl reset-failed docker.service 2>/dev/null; systemctl restart docker.service >/dev/null 2>&1; elif command -v rc-service >/dev/null 2>&1; then rc-service docker restart >/dev/null 2>&1; else service docker restart >/dev/null 2>&1; fi; }
                up() { N=0; while [ $N -lt 40 ]; do timeout 5 docker info >/dev/null 2>&1 && return 0; if sysd && systemctl is-failed -q docker.service; then return 1; fi; sleep 0.5; N=$((N+1)); done; return 1; }
                lives() { kill -HUP $(pidof dockerd) 2>/dev/null; N=0; while [ $N -lt 20 ]; do [ "$(docker info -f '{{.LiveRestoreEnabled}}' 2>/dev/null)" = "$1" ] && return 0; sleep 0.2; N=$((N+1)); done; return 1; }
                rest() { for ONE in $RAN; do if [ "$(docker inspect -f '{{.State.Running}}' "$ONE" 2>/dev/null)" = false ]; then docker start "$ONE" >/dev/null 2>&1; fi; done; }
                why() { if sysd; then journalctl -u docker.service -n 60 --no-pager -o cat 2>/dev/null; else tail -60 /var/log/docker.log 2>/dev/null; fi | grep -i 'failed to start daemon\\|unable to configure\\|level=fatal\\|level=error' | tail -1 | sed 's/^.*failed to start daemon: //; s/^.*unable to configure[^:]*: //; s/^time=[^ ]* level=[a-z]* msg=//' | head -c 400; }
                """);
        script.append("OK=0\n");
        if (gentle) {
            script.append("if [ \"$SWARM\" != active ] && [ -n \"$LIVE\" ]; then\n");
            // Docker is told to let them go on: with what it runs with now, then with the new settings.
            script.append("  say ").append(ShellQuote.quote(old.goesOn(true))).append("; if [ \"$LIVE\" = true ] || lives true; then\n");
            script.append("    say ").append(ShellQuote.quote(next.goesOn(true))).append("\n");
            script.append("    if again && up; then OK=1; else why > \"$W/why\"; say ").append(ShellQuote.quote(old.goesOn(true)))
                    .append("; OK=2; again && up || OK=3; fi\n");
            // What is not in the file any more is not taken back by reading it again: it has to be said.
            script.append("    if [ $OK = 1 ]").append(next.on(EngineFile.GOES_ON) ? " && false" : "").append("; then say ")
                    .append(ShellQuote.quote(next.goesOn(false))).append("; lives false; fi\n");
            script.append("    if [ $OK = 2 ]").append(old.on(EngineFile.GOES_ON) ? " && false" : "").append("; then say ")
                    .append(ShellQuote.quote(old.goesOn(false))).append("; lives false; fi\n");
            script.append("  fi\nfi\n");
        }
        script.append("if [ $OK = 0 ]; then\n");
        if (!next.on(EngineFile.GOES_ON) && old.broken() == null) {
            // Those that went on without Docker are stopped by it when it starts, and stay so: they have to be stopped by it now.
            script.append("  if [ \"$LIVE\" = true ]; then say ").append(ShellQuote.quote(old.goesOn(false))).append("; lives false; fi\n");
        }
        script.append("""
                  put "$W/new"
                  if again && up; then OK=1; else why > "$W/why"; old; OK=2; again && up || OK=3; fi
                  [ $OK = 3 ] || rest
                fi
                if [ $OK = 1 ]; then put "$W/new"; rm -rf "$W"; %s; exit 0; fi
                old; cat "$W/why" >&2; rm -rf "$W"; [ $OK = 2 ] && exit 22; exit 23
                """.formatted(version));
        return script.toString();
    }
}
