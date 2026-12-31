package com.kubo.docker;

import com.kubo.files.ShellQuote;
import com.kubo.model.docker.Stack;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * What takes several steps on the server, one of which stops a container: another version, a port, a volume put back.
 *
 * <p>Such a job is one script, run on the server by itself: a line that is cut in the middle does not leave a container stopped. It
 * tells each step in a file of its own, which Kubo follows and may come back to. It puts everything back when the container does not
 * hold, and leaves nothing of itself behind.
 */
public final class Jobs {

    /** What may be made again when the server does what it is told. */
    public enum Step {
        FETCH, CHECK, BUILD, STOP, COPY, FILL, MAKE, START, WAIT, BACK, PACK
    }

    /** How a job ended. */
    public enum End {
        /** Done, and it holds. */
        OK,
        /** It could not be done, and everything is as it was: why is said by {@link Told#words}. */
        FAILED,
        /** The container did not hold, and the one before is back. */
        BACK,
        /** The container does not hold, and it was asked to be left so. */
        LEFT,
        /** The one before did not come back either. */
        BROKEN
    }

    /** What a line is about when it is the container that says it, or Docker of what it refuses. */
    public static final String SAID = "said";

    /**
     * One line of a job.
     *
     * @param step  the step it begins, or null
     * @param end   how it ended, or null
     * @param about what the step is about: a volume, an image; why it ended so
     * @param words what a container or Docker said, for a line that is neither
     * @param away  how many seconds the container was away, or negative
     * @param at    the folder the job is followed in, or empty
     */
    public record Told(Step step, End end, String about, String words, int away, String at) {
    }

    /**
     * Something copied into a volume of its own.
     *
     * @param labels what is written on this one, empty for what the job writes on all of them
     */
    public record Copy(String from, String to, Map<String, String> labels) {
        public Copy {
            labels = Map.copyOf(labels);
        }

        public Copy(String from, String to) {
            this(from, to, Map.of());
        }
    }

    /** What takes the place of a file. */
    public record Text(String path, String content) {
    }

    /**
     * Something changed in a container, so that it has to be made again.
     *
     * @param hand     how it is made
     * @param was      the image it runs, by name
     * @param wasId    the same by its id, to have it back once its name went to another
     * @param fetch    the image to fetch first, empty when there is nothing to fetch
     * @param files    the files that change, each given back as it was if the container does not hold
     * @param copies   what is copied before, and put back if it does not hold
     * @param moves    what is copied to where the new one looks for it
     * @param labels   what is written on the copies
     * @param back     whether the one before comes back when the new one does not hold
     * @param starts   whether it is started: one that was stopped stays so
     * @param job      whether it is there to end by itself
     */
    public record Change(Hand hand, String was, String wasId, String fetch, List<Text> files, List<Copy> copies, List<Copy> moves,
                         Map<String, String> labels, boolean back, boolean starts, boolean job) {
        public Change {
            files = List.copyOf(files);
            copies = List.copyOf(copies);
            moves = List.copyOf(moves);
            labels = Map.copyOf(labels);
        }
    }

    /** What a container is made by. */
    public sealed interface Hand permits ByFile, ByHand, HandOver, Whole {
    }

    /**
     * @param services the services that change
     * @param ids      their containers
     * @param behind   the services that use the network of one of them, and lose it when it is made again
     * @param anew     made again even when their file says the same as before
     */
    public record ByFile(Stack stack, List<String> services, List<String> ids, List<String> behind, boolean anew) implements Hand {
        public ByFile {
            services = List.copyOf(services);
            ids = List.copyOf(ids);
            behind = List.copyOf(behind);
        }
    }

    /** @param body what Docker is told, from {@link Recipe#create} */
    public record ByHand(String id, String name, String body, List<Recipe.Plug> others) implements Hand {
        public ByHand {
            others = List.copyOf(others);
        }
    }

    /** One started by hand, given to a stack of its own whose file is among those that are written. */
    public record HandOver(String id, String name, Stack stack, String service) implements Hand {
    }

    /**
     * A whole stack at once: some of its services change, some come, some go.
     *
     * @param changed those that are made again and started
     * @param asleep  those that are made again and stay stopped
     * @param added   new ones
     * @param dropped those that ran and that the file no longer has
     * @param cut     the containers that are stopped for it
     * @param gone    the containers of all that the file no longer has
     * @param behind  the services that use the network of one of them, and lose it when it is made again
     * @param images  what has to be there before anything stops
     * @param built   the services whose image is made from a folder, once more before anything stops
     * @param ending  the services that are there to end by themselves
     * @param nets    the networks that are made again: Docker changes nothing of one that is there
     * @param unused  the networks the file no longer has
     */
    public record Whole(Stack stack, List<String> changed, List<String> asleep, List<String> added, List<String> dropped, List<String> cut,
                        List<String> gone, List<String> behind, List<String> images, List<String> built, List<String> ending, List<String> nets,
                        List<String> unused) implements Hand {
        public Whole {
            changed = List.copyOf(changed);
            asleep = List.copyOf(asleep);
            added = List.copyOf(added);
            dropped = List.copyOf(dropped);
            cut = List.copyOf(cut);
            gone = List.copyOf(gone);
            behind = List.copyOf(behind);
            images = List.copyOf(images);
            built = List.copyOf(built);
            ending = List.copyOf(ending);
            nets = List.copyOf(nets);
            unused = List.copyOf(unused);
        }

        /** No container has to change: its files are written, and that is all. */
        public boolean quiet() {
            return changed.isEmpty() && asleep.isEmpty() && added.isEmpty() && gone.isEmpty();
        }

        /** Those that are there once it is done. */
        private List<String> up() {
            List<String> all = new ArrayList<>(changed);
            all.addAll(added);
            return all;
        }

        /** Those that ran before. */
        private List<String> before() {
            List<String> all = new ArrayList<>(changed);
            all.addAll(dropped);
            return all;
        }
    }

    private static final Pattern FOLDER = Pattern.compile("/(?:[^/\u0000-\u001f]+/)*[^/\u0000-\u001f]+");

    private Jobs() {
    }

    /** What every job opens with: how it speaks, and how it reaches what a volume holds. */
    private static final String HEAD = """
            D=$1; rm -f "$D/job"
            say() { printf '@@%s\\n' "$*"; }
            finish() { say end "$1" "$2"; (sleep 900; rm -rf "$D") >/dev/null 2>&1 & exit 0; }
            if [ "$(id -u)" = 0 ] && [ ! -f "${HOME:-/root}/.docker/config.json" ] && [ -n "${SUDO_USER:-}" ]; then
              H=$(getent passwd "$SUDO_USER" | cut -d: -f6)
              [ -f "$H/.docker/config.json" ] && export DOCKER_CONFIG="$H/.docker"
            fi
            place() {
              [ "$(id -u)" = 0 ] || return 0
              case $1 in
                /*) [ -d "$1" ] && printf '%s' "$1";;
                *) i=$(docker volume inspect -f '{{.Driver}}|{{len .Options}}|{{.Mountpoint}}' "$1" 2>/dev/null) || return 0
                   case $i in 'local|0|/'*) i=${i#local|0|}; [ -d "$i" ] && printf '%s' "$i";; esac;;
              esac
              return 0
            }
            TOOL=
            tool() {
              [ -n "$TOOL" ] && return 0
              for i in $WAS $(docker ps -a --format '{{.Image}}' | sort -u) $(docker images -q | head -n 20); do
                docker run --rm --network none --user 0 --entrypoint sh "$i" -c 'command -v cp && command -v tar' >/dev/null 2>&1 && { TOOL=$i; return 0; }
              done
              return 1
            }
            inside() { docker run --rm --network none --user 0 --entrypoint sh "$@"; }
            copy() {
              a=$(place "$1"); b=$(place "$2")
              if [ -n "$a" ] && [ -n "$b" ]; then cp -a "$a/." "$b/"
              else tool || return 1; inside -v "$1:/from:ro" -v "$2:/to" "$TOOL" -c 'cp -a /from/. /to/'; fi
            }
            clear() {
              a=$(place "$1")
              if [ -n "$a" ]; then find "$a" -mindepth 1 -maxdepth 1 -exec rm -rf {} +
              else tool || return 1; inside -v "$1:/to" "$TOOL" -c 'rm -rf /to/..?* /to/.[!.]* /to/*'; fi
            }
            fits() {
              a=$(place "$1"); [ -z "$a" ] && return 0
              n=$(du -sk "$a" 2>/dev/null | cut -f1); f=$(df -Pk "$(docker info -f '{{.DockerRootDir}}')" 2>/dev/null | awk 'NR == 2 { print $4 }')
              [ -z "$n" ] || [ -z "$f" ] || [ "$f" -gt $((n + 204800)) ]
            }
            keep() {
              if docker volume inspect "$2" >/dev/null 2>&1; then
                [ -n "$(docker volume inspect -f '{{index .Labels "kubo.copy"}}' "$2" 2>/dev/null)" ] && docker volume rm "$2" >/dev/null 2>&1 || return 1
              fi
              docker volume create --label "kubo.copy=$1" --label "kubo.at=$(date +%s)" $LABELS "$2" >/dev/null || return 1
              copy "$1" "$2" || { docker volume rm "$2" >/dev/null 2>&1; return 1; }
            }
            pack() {
              a=$(place "$1")
              if [ -n "$a" ]; then tar -C "$a" -czf - .
              else tool || return 1; inside -v "$1:/from:ro" "$TOOL" -c 'tar -C /from -czf - .'; fi
            }
            unpack() {
              a=$(place "$1")
              if [ -n "$a" ]; then tar -C "$a" -xzpf -
              else tool || return 1; inside -i -v "$1:/to" "$TOOL" -c 'tar -C /to -xzpf -'; fi
            }
            words() { docker logs --tail 4 "$1" 2>&1 | tail -n 4 | while IFS= read -r l; do say said "$l"; done; }
            well() {
              n=0; calm=0
              while :; do
                state=ok
                for i in "$@"; do
                  s=$(docker inspect -f '{{.State.Status}}|{{.State.Restarting}}|{{.RestartCount}}|{{.State.ExitCode}}|{{with index .State "Health"}}{{.Status}}{{end}}' "$i" 2>/dev/null) || { state=bad; break; }
                  case $s in
                    'running|false|0|'*'|healthy') ;;
                    'running|false|0|'*'|starting') state=wait;;
                    'running|false|0|'*'|') [ "$calm" -lt 8 ] && state=wait;;
                    'created|'*) state=wait;;
                    'exited|false|0|0|'*) [ "$JOB" = 1 ] || job "$i" || { state=bad; BAD=$i; break; };;
                    *) state=bad; BAD=$i; break;;
                  esac
                done
                [ $state = ok ] && return 0
                [ $state = bad ] && return 1
                [ "$n" -ge 300 ] && { BAD=$1; return 1; }
                sleep 1; n=$((n + 1)); calm=$((calm + 1))
              done
            }
            sane() {
              for i in "$@"; do
                case $(docker inspect -f '{{.State.Status}}|{{with index .State "Health"}}{{.Status}}{{end}}' "$i" 2>/dev/null) in
                  'running|'|'running|healthy') ;;
                  *) return 1;;
                esac
              done
            }
            ran() {
              for i in "$@"; do
                case $(docker inspect -f '{{.State.StartedAt}}' "$i" 2>/dev/null) in ''|0001*) ;; *) return 0;; esac
              done
              return 1
            }
            job() { return 1; }
            who() { :; }
            sweep() { :; }
            """;

    /** The words between single quotes, each its own. */
    private static String words(List<String> all) {
        return String.join(" ", all.stream().map(ShellQuote::quote).toList());
    }

    private static String file(String name, String content) {
        String told = Base64.getMimeEncoder(120, new byte[] {'\n'}).encodeToString(content.getBytes(StandardCharsets.UTF_8));
        return "base64 -d > \"$D/" + name + "\" <<'KUBO'\n" + told + "\nKUBO\n";
    }

    /** What a job is told of the copies it makes; Docker takes no space in the name of a label. */
    private static String labels(Map<String, String> labels) {
        List<String> all = new ArrayList<>();
        labels.forEach((key, value) -> {
            if (value.matches("[A-Za-z0-9._:/@+-]+")) {
                all.add("--label " + key + "=" + value);
            }
        });
        return "LABELS=" + ShellQuote.quote(String.join(" ", all)) + "\n";
    }

    /** Makes a container again with something changed. */
    public static String change(Change change) {
        for (Copy copy : change.copies()) {
            check(copy);
        }
        change.moves().forEach(Jobs::check);
        StringBuilder script = new StringBuilder(HEAD);
        script.append("WAS=").append(ShellQuote.quote(change.was())).append('\n').append("JOB=").append(change.job() ? 1 : 0).append('\n')
                .append(labels(change.labels()));
        int number = 0;
        StringBuilder restore = new StringBuilder("files() {\n  :\n");
        StringBuilder keep = new StringBuilder();
        StringBuilder write = new StringBuilder();
        for (Text text : change.files()) {
            String path = ShellQuote.quote(text.path());
            String mark = String.valueOf(number++);
            script.append(file("new" + mark, text.content()));
            // All of them are kept before any is written. One that was not there is taken away again, rather than left empty.
            keep.append("if [ -e ").append(path).append(" ]; then cat ").append(path).append(" > \"$D/now\" && mv \"$D/now\" \"$D/old").append(mark)
                    .append("\" || finish failed file; fi\n");
            write.append("put ").append(path).append(" \"$D/new").append(mark).append("\" || { files; finish failed file; }\n");
            restore.append("  if [ -e \"$D/old").append(mark).append("\" ]; then cat \"$D/old").append(mark).append("\" > ").append(path)
                    .append("; else rm -f ").append(path).append("; fi\n");
        }
        script.append(restore).append("}\n");
        hand(script, change);
        // From here on, in the order it is done.
        if (!change.fetch().isEmpty()) {
            script.append("say step fetch ").append(ShellQuote.quote(change.fetch())).append("\ndocker pull ")
                    .append(ShellQuote.quote(change.fetch())).append(" || finish failed fetch\n");
        }
        if (change.hand() instanceof Whole whole) {
            for (String image : whole.images()) {
                String its = ShellQuote.quote(image);
                script.append("docker image inspect ").append(its).append(" >/dev/null 2>&1 || { say step fetch ").append(its)
                        .append("; docker pull ")
                        .append(its).append(" || finish failed fetch; }\n");
            }
        }
        for (Copy copy : change.copies()) {
            script.append("fits ").append(ShellQuote.quote(copy.from())).append(" || finish failed space\n");
        }
        if (!change.copies().isEmpty() || !change.moves().isEmpty()) {
            script.append("[ \"$(id -u)\" = 0 ] || tool || finish failed tool\n");
        }
        if (!change.files().isEmpty()) {
            script.append("say step check\n").append(keep).append("""
                    put() {
                      if [ -e "$1" ]; then cat "$2" > "$1"; return; fi
                      ( umask 027; case $1 in *.env) umask 077;; esac; w=$(dirname "$1"); f=0; [ -d "$w" ] || { mkdir -p "$w" && f=1; } && cat "$2" > "$1" || exit 1
                        if [ -n "${SUDO_UID:-}" ]; then chown "$SUDO_UID:$SUDO_GID" "$1"; [ $f = 1 ] && chown "$SUDO_UID:$SUDO_GID" "$w"; fi; exit 0 )
                    }
                    """).append(write).append("sound || { files; finish failed check; }\n");
        }
        if (change.hand() instanceof Whole whole) {
            for (String service : whole.built()) {
                script.append("say step build ").append(ShellQuote.quote(service)).append("\ncompose build ").append(ShellQuote.quote(service))
                        .append(" || { files; finish failed build; }\n");
            }
            if (whole.quiet()) {
                return script.append("finish ok\n").toString();
            }
        }
        boolean stops = !(change.hand() instanceof Whole whole) || !whole.cut().isEmpty();
        script.append("SANE=0; sane $(old) && SANE=1\n").append(stops ? "say step stop\n" : "")
                .append("A=$(date +%s)\nhalt || { files; again; finish failed stop; }\n");
        for (Copy copy : change.copies()) {
            script.append(copy.labels().isEmpty() ? "" : labels(copy.labels())).append("say step copy ").append(ShellQuote.quote(copy.from()))
                    .append("\nkeep ").append(ShellQuote.quote(copy.from()))
                    .append(' ').append(ShellQuote.quote(copy.to())).append(" || { files; again; finish failed copy; }\n");
        }
        for (Copy move : change.moves()) {
            script.append("say step fill ").append(ShellQuote.quote(move.to())).append("\ndocker volume inspect ")
                    .append(ShellQuote.quote(move.to())).append(" >/dev/null 2>&1 && { files; again; finish failed there; }\n")
                    .append("docker volume create ").append(volumeLabels(change.hand(), move.to())).append(ShellQuote.quote(move.to()))
                    .append(" >/dev/null && copy ").append(ShellQuote.quote(move.from())).append(' ').append(ShellQuote.quote(move.to()))
                    .append(" || { docker volume rm ").append(ShellQuote.quote(move.to()))
                    .append(" >/dev/null 2>&1; files; again; finish failed copy; }\n");
        }
        StringBuilder undo = new StringBuilder("undo() {\n  say step back\n  RAN=0; ran $(fresh) && RAN=1\n  gone\n  files\n");
        if (!change.wasId().isEmpty() && !change.was().isEmpty() && !change.was().contains("@") && change.fetch().equals(change.was())) {
            undo.append("  docker tag ").append(ShellQuote.quote(change.wasId())).append(' ').append(ShellQuote.quote(change.was())).append('\n');
        }
        for (Copy copy : change.copies()) {
            undo.append("  [ \"$RAN\" = 1 ] && { clear ").append(ShellQuote.quote(copy.from())).append(" && copy ")
                    .append(ShellQuote.quote(copy.to())).append(' ').append(ShellQuote.quote(copy.from()))
                    .append(" || { say said ").append(ShellQuote.quote(copy.to())).append("; finish broken data; }; }\n");
        }
        for (Copy move : change.moves()) {
            undo.append("  docker volume rm ").append(ShellQuote.quote(move.to())).append(" >/dev/null 2>&1\n");
        }
        // Whoever shares the network of one that was stopped lost it, whichever of the two comes back.
        undo.append("  again || finish broken \"$1\"\n  behind\n  sweep\n  [ $SANE = 0 ] || well $(old) || finish broken \"$1\"\n  finish back \"$1\"\n}\n");
        script.append(undo).append("say step make\nWHY=make; make || undo \"$WHY\"\n");
        if (change.starts()) {
            script.append("say away $(($(date +%s) - A))\nsay step wait\nif well $(fresh); then behind; tidy; finish ok; fi\nwords \"$BAD\"\n")
                    .append(change.back() ? "undo" : "finish left").append(" \"hold$(who \"$BAD\")\"\n");
        } else {
            script.append("tidy\nfinish ok\n");
        }
        return script.toString();
    }

    private static void check(Copy copy) {
        if (copy.from().startsWith("/") ? !own(copy.from()) : !copy.from().matches("[A-Za-z0-9][A-Za-z0-9_.-]*")) {
            throw new IllegalArgumentException("not something to copy: " + copy.from());
        }
        if (!copy.to().matches("[A-Za-z0-9][A-Za-z0-9_.-]*")) {
            throw new IllegalArgumentException("not a volume name: " + copy.to());
        }
    }

    /** Whether a folder is somebody's own, and none of those the server itself lives in: it is emptied when a copy is put back. */
    public static boolean own(String folder) {
        if (!FOLDER.matcher(folder).matches() || folder.contains("/../") || folder.endsWith("/..")) {
            return false;
        }
        String[] part = folder.substring(1).split("/");
        return switch (part[0]) {
            case "bin", "boot", "dev", "etc", "lib", "lib32", "lib64", "proc", "run", "sbin", "sys", "usr" -> false;
            case "home", "Users", "volume1", "volume2" -> part.length >= 3;
            case "var" -> part.length >= 3 && !(part[1].equals("lib") && part[2].equals("docker"));
            default -> part.length >= 2;
        };
    }

    private static String volumeLabels(Hand hand, String volume) {
        if (hand instanceof ByFile file && volume.startsWith(file.stack().name() + "_")) {
            return "--label com.docker.compose.project=" + file.stack().name() + " --label com.docker.compose.volume="
                    + volume.substring(file.stack().name().length() + 1) + " ";
        }
        return "";
    }

    /** How this one is stopped, made, given back: the rest of the job is the same for all. */
    private static void hand(StringBuilder script, Change change) {
        script.append("MADE=\nBAD=\n");
        switch (change.hand()) {
            case ByFile file -> {
                String its = "docker ps -aq --no-trunc " + "--filter label=com.docker.compose.project=" + ShellQuote.quote(file.stack().name());
                String services = words(file.services());
                String up = "up -d --no-deps " + (file.anew() ? "--force-recreate " : "") + (change.starts() ? "" : "--no-start ");
                script.append("compose() { ( ").append(ComposeCommands.compose(file.stack(), true)).append(" \"$@\" ) }\n")
                        .append("sound() { compose config -q; }\n")
                        .append("halt() { docker stop ").append(words(file.ids())).append(" >/dev/null; }\n")
                        .append("again() { ").append(change.starts() ? "docker start " + words(file.ids()) + " >/dev/null 2>&1 || compose " + up
                                + services : "compose " + up + services).append("; }\n")
                        .append("make() { compose ").append(up).append(services).append("; }\n")
                        .append("fresh() { for s in ").append(services).append("; do ").append(its)
                        .append(" --filter \"label=com.docker.compose.service=$s\"; done; }\nold() { fresh; }\n")
                        // Stopped, not removed: Compose takes from the one there is the volumes nobody named.
                        .append("gone() { compose stop ").append(services).append(" >/dev/null 2>&1; }\n")
                        .append("behind() { ").append(file.behind().isEmpty() ? ":" : "compose up -d --no-deps --force-recreate "
                        + words(file.behind()))
                        .append("; }\ntidy() { :; }\n");
            }
            case ByHand hand -> {
                String name = ShellQuote.quote(hand.name());
                String id = ShellQuote.quote(hand.id());
                script.append(file("body", hand.body())).append(before(hand.name())).append("""
                        ask() {
                          { printf '%s %s HTTP/1.1\\r\\nHost: docker\\r\\nContent-Type: application/json\\r\\nContent-Length: %s\\r\\nConnection: close\\r\\n\\r\\n' "$1" "$2" "$(wc -c < "$3" | tr -d ' ')"; cat "$3"; } | docker system dial-stdio
                        }
                        """)
                        .append("sound() { :; }\nhalt() { docker stop ").append(id).append(" >/dev/null && docker rename ").append(id)
                        .append(" \"$BEFORE\"; }\n")
                        .append("again() { docker rename ").append(id).append(' ').append(name).append(" 2>/dev/null; ")
                        .append(change.starts() ? "docker start " + id + " >/dev/null" : ":").append("; }\n")
                        .append("make() {\n  ask POST '/containers/create?name=").append(hand.name().replaceAll("[^A-Za-z0-9_.-]", ""))
                        .append("' \"$D/body\" > \"$D/answer\" 2>&1\n  MADE=$(sed -n 's/.*\"Id\":\"\\([0-9a-f]*\\)\".*/\\1/p' \"$D/answer\")\n")
                        .append("  [ -n \"$MADE\" ] || { say said \"$(sed -n 's/.*\"message\":\"\\(.*\\)\"}.*/\\1/p' \"$D/answer\")\"; return 1; }\n");
                for (Recipe.Plug plug : hand.others()) {
                    script.append("  docker network connect ");
                    plug.aliases().forEach(alias -> script.append("--alias ").append(ShellQuote.quote(alias)).append(' '));
                    if (!plug.address().isEmpty()) {
                        script.append("--ip ").append(ShellQuote.quote(plug.address())).append(' ');
                    }
                    script.append(ShellQuote.quote(plug.network())).append(" \"$MADE\" || return 1\n");
                }
                script.append(change.starts() ? "  docker start \"$MADE\" >/dev/null\n}\n" : "  :\n}\n")
                        .append("fresh() { echo \"$MADE\"; }\nold() { echo ").append(id).append("; }\n")
                        .append("gone() { [ -n \"$MADE\" ] && docker rm -f \"$MADE\" >/dev/null 2>&1; }\nbehind() { :; }\n")
                        .append("tidy() { docker rm ").append(id).append(" >/dev/null 2>&1; }\n");
            }
            case HandOver over -> {
                String name = ShellQuote.quote(over.name());
                String id = ShellQuote.quote(over.id());
                String its = "docker ps -aq --no-trunc --filter label=com.docker.compose.project=" + ShellQuote.quote(over.stack().name());
                script.append(before(over.name())).append("compose() { ( ").append(ComposeCommands.compose(over.stack(), true))
                        .append(" \"$@\" ) }\nsound() { compose config -q; }\nhalt() { docker stop ").append(id)
                        .append(" >/dev/null && docker rename ").append(id)
                        .append(" \"$BEFORE\"; }\n")
                        .append("again() { docker rename ").append(id).append(' ').append(name).append(" 2>/dev/null; ")
                        .append(change.starts() ? "docker start " + id + " >/dev/null" : ":").append("; }\nmake() { compose up -d ")
                        .append(change.starts() ? "" : "--no-start ")
                        .append(ShellQuote.quote(over.service())).append("; }\nfresh() { ").append(its).append("; }\nold() { echo ").append(id)
                        .append("; }\ngone() { compose rm -sf >/dev/null 2>&1; }\nbehind() { :; }\ntidy() { docker rm ").append(id)
                        .append(" >/dev/null 2>&1; }\n");
            }
            case Whole its -> whole(script, its);
        }
    }

    private static void whole(StringBuilder script, Whole its) {
        String label = "--filter label=com.docker.compose.";
        String project = label + "project=" + ShellQuote.quote(its.stack().name());
        String up = "compose up -d --no-deps " + (its.nets().isEmpty() ? "" : "--force-recreate ");
        String asleep = its.asleep().isEmpty() ? "" : "compose up -d --no-deps --no-start " + words(its.asleep());
        script.append("compose() { ( ").append(ComposeCommands.compose(its.stack(), true)).append(" \"$@\" ) }\nsound() { compose config -q; }\n")
                .append("ENDING=").append(ShellQuote.quote(" " + String.join(" ", its.ending()) + " ")).append('\n')
                .append("who() { docker inspect -f ' {{index .Config.Labels \"com.docker.compose.service\"}}' \"$1\" 2>/dev/null; }\n")
                .append("job() { case $ENDING in *\"$(who \"$1\") \"*) return 0;; esac; return 1; }\n")
                .append("those() { for s in \"$@\"; do docker ps -aq --no-trunc ").append(project).append(' ').append(label)
                .append("oneoff=False --filter \"label=com.docker.compose.service=$s\"; done; }\n")
                .append("fresh() { those ").append(words(its.up())).append("; }\nold() { those ").append(words(its.before())).append("; }\n")
                .append("nets() { for n in \"$@\"; do for i in $(docker network ls -q ").append(project)
                .append(" --filter \"label=com.docker.compose.network=$n\"); do docker network rm \"$i\" >/dev/null || return 1; done; done; }\n")
                // What it brings with it goes again when it does not hold: a database keeps the first password it was given.
                .append("volumes() { docker volume ls -q ").append(project).append("; }\nlinks() { docker network ls --format '{{.Name}}' ")
                        .append(project)
                .append("; }\nVOLUMES=\" $(volumes | tr '\\n' ' ') \"; LINKS=\" $(links | tr '\\n' ' ') \"\n")
                .append("""
                        sweep() {
                          for i in $(volumes); do case $VOLUMES in *" $i "*) ;; *) docker volume rm "$i" >/dev/null 2>&1;; esac; done
                          for i in $(links); do case $LINKS in *" $i "*) ;; *) docker network rm "$i" >/dev/null 2>&1;; esac; done
                        }
                        worst() {
                          for i in $(fresh); do
                            case $(docker inspect -f '{{.State.Status}}|{{.State.ExitCode}}|{{with index .State "Health"}}{{.Status}}{{end}}' "$i" 2>/dev/null) in
                              'exited|0|'*) ;;
                              exited*|dead*|restarting*|*'|unhealthy') BAD=$i; WHY="hold$(who "$i")"; words "$i"; return;;
                            esac
                          done
                        }
                        """)
                .append("halt() { ").append(its.cut().isEmpty() ? ":" : "docker stop " + words(its.cut()) + " >/dev/null")
                .append(its.nets().isEmpty() ? "" : " && nets " + words(its.nets())).append("; }\n")
                .append("again() {\n  r=0\n");
        if (!its.nets().isEmpty() && !its.before().isEmpty()) {
            script.append("  ").append(up).append(words(its.before())).append(" || r=1\n");
        } else if (!its.cut().isEmpty()) {
            script.append("  docker start ").append(words(its.cut())).append(" >/dev/null 2>&1 || ").append(up).append(words(its.before()))
                    .append(" || r=1\n");
        }
        script.append(asleep.isEmpty() ? "" : "  " + asleep + " || r=1\n").append("  return $r\n}\nmake() {\n")
                .append(its.up().isEmpty() ? "" : "  " + up + words(its.up()) + " || { worst; return 1; }\n")
                .append(asleep.isEmpty() ? "" : "  " + asleep + " || return 1\n").append("  :\n}\ngone() {\n")
                .append(its.changed().isEmpty() ? "" : "  compose stop " + words(its.changed()) + " >/dev/null 2>&1\n")
                .append(its.added().isEmpty() ? "" : "  compose rm -sfv " + words(its.added()) + " >/dev/null 2>&1\n").append("  :\n}\nbehind() { ")
                .append(its.behind().isEmpty() ? ":" : "compose up -d --no-deps --force-recreate " + words(its.behind())).append("; }\ntidy() { ")
                .append(its.gone().isEmpty() ? "" : "docker rm -f " + words(its.gone()) + " >/dev/null 2>&1; ")
                .append(its.unused().isEmpty() ? "" : "nets " + words(its.unused()) + " 2>/dev/null; ").append(":; }\n");
    }

    /** What the one before is called until the new one holds. */
    private static String before(String name) {
        return "BEFORE=" + ShellQuote.quote(name) + "-before-$(date +%d%H%M%S)\n";
    }

    // What a volume holds

    /**
     * Copies what a volume or a folder holds.
     *
     * @param to     another volume, or a path ending in .tar.gz
     * @param paused the containers that are stopped meanwhile, so that nothing is written in the middle of the copy
     */
    public static String save(String from, String to, List<String> paused, Map<String, String> labels, String was) {
        boolean packed = to.startsWith("/");
        check(new Copy(from, packed ? "a" : to));
        if (packed && !(FOLDER.matcher(to).matches() && to.endsWith(".tar.gz"))) {
            throw new IllegalArgumentException("not a place for a copy: " + to);
        }
        StringBuilder script = new StringBuilder(HEAD).append("WAS=").append(ShellQuote.quote(was)).append("\nJOB=0\n").append(labels(labels));
        String source = ShellQuote.quote(from);
        String target = ShellQuote.quote(to);
        script.append("up() { ").append(paused.isEmpty() ? ":" : "docker start " + words(paused) + " >/dev/null; say away $(($(date +%s) - A))")
                .append("; }\n").append("[ \"$(id -u)\" = 0 ] || tool || finish failed tool\n");
        if (packed) {
            script.append("mkdir -p \"$(dirname ").append(target).append(")\" || finish failed file\n[ -e ").append(target)
                    .append(" ] && finish failed there\n");
        } else {
            script.append("fits ").append(source).append(" || finish failed space\n");
        }
        if (!paused.isEmpty()) {
            script.append("say step stop\nA=$(date +%s)\ndocker stop ").append(words(paused)).append(" >/dev/null || { up; finish failed stop; }\n");
        }
        script.append("say step ").append(packed ? "pack" : "copy").append(' ').append(source).append('\n');
        script.append(packed ? "umask 077; pack " + source + " > " + target + " || { rm -f " + target + "; up; finish failed copy; }\n"
                : "keep " + source + " " + target + " || { up; finish failed copy; }\n");
        script.append("up\nfinish ok\n");
        return script.toString();
    }

    /** The same into a file of this computer: what it prints is the file. A line that is cut starts what was stopped all the same. */
    public static String pour(String from, List<String> paused, String was) {
        check(new Copy(from, "a"));
        String up = paused.isEmpty() ? "" : "docker stop " + words(paused) + " >/dev/null || exit 1\ntrap 'docker start " + words(paused)
                .replace("'", "'\\''") + " >/dev/null' EXIT\ntrap 'exit 1' HUP INT TERM PIPE\n";
        return HEAD + "WAS=" + ShellQuote.quote(was) + "\n" + up + "pack " + ShellQuote.quote(from) + "\n";
    }

    /** Fills a new volume with a file of this computer, given on the standard input. */
    public static String receive(String to, Map<String, String> labels) {
        check(new Copy(to, to));
        String name = ShellQuote.quote(to);
        return HEAD + "WAS=\n" + labels(labels) + "docker volume create $LABELS " + name
                + " >/dev/null && unpack " + name + " || { docker volume rm " + name + " >/dev/null 2>&1; exit 1; }\n";
    }

    /**
     * Puts what a copy holds back where it was taken from.
     *
     * @param copy   a volume, or a file ending in .tar.gz on the server
     * @param to     the volume or folder, which is emptied first
     * @param users  the running containers that use it: stopped before and started after
     * @param safe   where what it holds now is copied first, empty for nowhere
     * @param passing whether the copy was only there for this
     */
    public static String put(String copy, String to, List<String> users, String safe, boolean passing, Map<String, String> labels, String was) {
        check(new Copy(to, safe.isEmpty() ? "a" : safe));
        boolean packed = copy.startsWith("/");
        if (!packed) {
            check(new Copy(copy, copy));
        }
        String source = ShellQuote.quote(copy);
        String target = ShellQuote.quote(to);
        String fill = packed ? "unpack " + target + " < " + source : "copy " + source + " " + target;
        StringBuilder script = new StringBuilder(HEAD).append("WAS=").append(ShellQuote.quote(was)).append("\nJOB=0\n")
                .append(labels(labels)).append("up() { ").append(users.isEmpty() ? ":" : "docker start " + words(users) + " >/dev/null; "
                        + "say away $(($(date +%s) - A))").append("; }\n")
                .append("[ \"$(id -u)\" = 0 ] || tool || finish failed tool\n");
        script.append(packed ? "gzip -t " + source + " 2>/dev/null || finish failed copy\n"
                : "docker volume inspect " + source + " >/dev/null 2>&1 || finish failed copy\n");
        if (!safe.isEmpty()) {
            script.append("fits ").append(target).append(" || finish failed space\n");
        }
        script.append("A=$(date +%s)\n");
        if (!users.isEmpty()) {
            script.append("say step stop\ndocker stop ").append(words(users)).append(" >/dev/null || { up; finish failed stop; }\n");
        }
        if (!safe.isEmpty()) {
            script.append("say step copy ").append(target).append("\nkeep ").append(target).append(' ').append(ShellQuote.quote(safe))
                    .append(" || { up; finish failed copy; }\n");
        }
        script.append("say step fill ").append(target).append("\nif clear ").append(target).append(" && ").append(fill).append("; then\n");
        if (passing && !packed) {
            script.append("  docker volume rm ").append(source).append(" >/dev/null 2>&1\n");
        }
        script.append("  say step start\n  up\n");
        if (!users.isEmpty()) {
            script.append("  say step wait\n  well ").append(words(users)).append(" || { words \"$BAD\"; finish left hold; }\n");
        }
        script.append("  finish ok\nfi\n");
        if (safe.isEmpty()) {
            script.append("up\nfinish broken data\n");
        } else {
            script.append("say step back\nclear ").append(target).append(" && copy ").append(ShellQuote.quote(safe)).append(' ').append(target)
                    .append(" && { up; finish failed copy; }\nup\nfinish broken data\n");
        }
        return script.toString();
    }

    // Following

    /** The folder stays: on a line that was cut, this speaks to nobody. Whoever heard the end says so with {@link #over}. */
    private static final String FOLLOW = "n=0; while :; do e=0; grep -q '^@@end ' \"$D/out\" 2>/dev/null && e=1; kill -0 \"$P\" 2>/dev/null || e=1; "
            + "m=$(wc -l 2>/dev/null < \"$D/out\") || exit 3; if [ \"$m\" -gt \"$n\" ]; then sed -n \"$((n + 1)),${m}p\" \"$D/out\" || exit 3; n=$m; fi; "
            + "[ $e = 1 ] && break; sleep 1; done";

    /** Starts the job it is given on its standard input, and tells what it says until it ends. */
    public static final String START = "umask 077; D=$(mktemp -d \"${TMPDIR:-/tmp}/kubo.XXXXXXXX\") && cat > \"$D/job\" && : > \"$D/out\" || exit 1; "
            + "S=; command -v setsid >/dev/null 2>&1 && S=setsid; $S nohup sh \"$D/job\" \"$D\" >> \"$D/out\" 2>&1 < /dev/null & "
            + "P=$!; echo \"$P\" > \"$D/pid\"; echo \"@@at $D\"; " + FOLLOW;

    /** Takes up again a job whose line was cut: it tells everything from its beginning. */
    public static String again(String folder) {
        return "D=" + its(folder) + "; [ -d \"$D\" ] || exit 3; P=$(cat \"$D/pid\"); " + FOLLOW;
    }

    /** Its end was heard: what it wrote down can go. One nobody heard goes by itself a quarter of an hour later. */
    public static String over(String folder) {
        return "rm -rf " + its(folder);
    }

    private static String its(String folder) {
        if (!folder.matches("/[A-Za-z0-9._/-]*/kubo\\.[A-Za-z0-9]{8}")) {
            throw new IllegalArgumentException("not a job: " + folder);
        }
        return folder;
    }

    /** What a line of a job says, or null for an empty one. */
    public static Told told(String line) {
        if (!line.startsWith("@@")) {
            return line.isBlank() ? null : new Told(null, null, "", line.strip(), -1, "");
        }
        String[] part = line.substring(2).split(" ", 3);
        String second = part.length > 1 ? part[1] : "";
        String rest = part.length > 2 ? part[2].strip() : "";
        try {
            return switch (part[0]) {
                case "step" -> new Told(Step.valueOf(second.toUpperCase(java.util.Locale.ROOT)), null, rest, "", -1, "");
                case "end" -> new Told(null, End.valueOf(second.toUpperCase(java.util.Locale.ROOT)), rest, "", -1, "");
                case "away" -> new Told(null, null, "", "", Integer.parseInt(second), "");
                case "at" -> new Told(null, null, "", "", -1, second);
                case SAID -> new Told(null, null, SAID, line.substring(7).strip(), -1, "");
                default -> null;
            };
        } catch (IllegalArgumentException | IndexOutOfBoundsException other) {
            return null;
        }
    }

    /** What the copy of a volume or a folder is called: pg-data-before-16.4. */
    public static String copyName(String from, String before) {
        String name = from.replaceAll("^/+", "").replaceAll("[^A-Za-z0-9_.-]+", "-");
        return name + "-before-" + before.replaceAll("[^A-Za-z0-9_.-]+", "-");
    }

    /** The orders a job comes down to, as somebody would type them: what the journal shows. */
    public static String plain(Change change) {
        List<String> all = new ArrayList<>();
        if (!change.fetch().isEmpty()) {
            all.add("docker pull " + change.fetch());
        }
        switch (change.hand()) {
            case ByFile file -> all.add(ComposeCommands.compose(file.stack(), true) + " up -d --no-deps " + String.join(" ", file.services()));
            case ByHand hand -> all.add("docker stop " + hand.name() + " && docker create --name " + hand.name() + " "
                    + (change.fetch().isEmpty() ? change.was() : change.fetch()) + " && docker start " + hand.name());
            case Whole its -> {
                its.images().forEach(image -> all.add("docker pull " + image));
                if (!its.gone().isEmpty()) {
                    all.add("docker rm -f " + String.join(" ", its.gone().stream().map(one -> one.substring(0, Math.min(12, one.length())))
                            .toList()));
                }
                if (!its.up().isEmpty()) {
                    all.add(ComposeCommands.compose(its.stack(), true) + " up -d --no-deps " + String.join(" ", its.up()));
                }
                if (all.isEmpty()) {
                    all.add(ComposeCommands.compose(its.stack(), true) + " config -q");
                }
            }
            case HandOver over -> all.add("docker stop " + over.name() + " && " + ComposeCommands.compose(over.stack(), true) + " up -d");
        }
        return String.join(" && ", all);
    }

    /** What is written on a copy, so that Kubo and people know what it is. */
    public static Map<String, String> labels(String container, String before) {
        Map<String, String> labels = new LinkedHashMap<>();
        labels.put("kubo.of", container);
        if (!before.isEmpty()) {
            labels.put("kubo.before", before);
        }
        return labels;
    }
}
