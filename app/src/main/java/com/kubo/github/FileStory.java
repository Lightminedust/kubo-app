package com.kubo.github;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * One file of a cloned repository as git knows it: where it stands since the last commit, and the commits that made it.
 *
 * @param root   the folder of the repository, empty when the file is in none
 * @param file   the file from there
 * @param owner  whose repository it is
 * @param branch empty when detached
 * @param state  the two letters of git: "??" when it was never given to git, "!!" when git is told to leave it alone, empty when nothing changed
 * @param ahead  how many commits wait to be pushed, -1 when the branch follows nothing
 * @param past   the commits that changed it, the last one first
 */
public record FileStory(String root, String file, String owner, String branch, String origin, String github, Git.Author author, String state,
                        int ahead, List<Past> past) {

    public static final FileStory NONE = new FileStory("", "", "", "", "", "", Git.Author.NOBODY, "", -1, List.of());

    /** A commit that changed the file, and what the file was called then. */
    public record Past(Git.Commit commit, String file) {
    }

    /** Git has something to say of it. */
    public boolean told() {
        return !root.isEmpty() && !state.equals("!!");
    }

    /** Never given to git, or given and not committed yet. */
    public boolean fresh() {
        return state.equals("??") || past.isEmpty();
    }

    /** The answer to {@link GitCommands#about(String)}. */
    static FileStory parse(String output) {
        String root = Git.section(output, "root").strip();
        if (root.isEmpty()) {
            return NONE;
        }
        List<Past> past = new ArrayList<>();
        for (String one : Git.section(output, "log").split("\u001e")) {
            String[] lines = one.strip().split("\\R+");
            List<Git.Commit> commit = Git.commits(lines[0]);
            if (!commit.isEmpty()) {
                past.add(new Past(commit.get(0), lines.length > 1 ? Git.unquote(lines[lines.length - 1].strip()) : ""));
            }
        }
        String origin = Git.clean(Git.section(output, "origin").strip());
        String ahead = Git.section(output, "ahead").strip();
        String state = Git.section(output, "state");
        return new FileStory(root, Git.section(output, "file").strip(), Git.section(output, "owner").strip(), Git.section(output, "branch").strip(),
                origin, GitHubCommands.repository(origin).orElse(""), new Git.Author(Git.section(output, "name").strip(),
                Git.section(output, "email").strip(), Git.section(output, "merging").strip().equals("yes")),
                state.isBlank() ? "" : state.replace("\n", "").replace("\r", ""), ahead.matches("\\d{1,9}") ? Integer.parseInt(ahead) : -1,
                List.copyOf(past));
    }

    /** Who last wrote each line of the file as it was committed, counted from 1. */
    static Map<Integer, Git.Commit> written(String output) {
        Map<String, String[]> known = new HashMap<>();
        Map<Integer, Git.Commit> lines = new HashMap<>();
        List<int[]> spans = new ArrayList<>();
        List<String> whose = new ArrayList<>();
        String now = "";
        for (String line : output.split("\\R")) {
            if (line.matches("\\^?[0-9a-f]{40,64} \\d+ \\d+ \\d+")) {
                String[] parts = line.split(" ");
                now = parts[0];
                known.computeIfAbsent(now, key -> new String[]{"", "", ""});
                spans.add(new int[]{Integer.parseInt(parts[2]), Integer.parseInt(parts[3])});
                whose.add(now);
            } else if (line.startsWith("author ")) {
                known.get(now)[0] = line.substring(7).strip();
            } else if (line.startsWith("author-time ")) {
                known.get(now)[1] = line.substring(12).strip();
            } else if (line.startsWith("summary ")) {
                known.get(now)[2] = line.substring(8).strip();
            }
        }
        for (int i = 0; i < spans.size(); i++) {
            String[] said = known.get(whose.get(i));
            Instant when = said[1].matches("\\d{1,12}") ? Instant.ofEpochSecond(Long.parseLong(said[1])) : null;
            Git.Commit commit = new Git.Commit(whose.get(i).substring(0, 7), said[0], when, said[2]);
            for (int line = spans.get(i)[0]; line < spans.get(i)[0] + spans.get(i)[1]; line++) {
                lines.put(line, commit);
            }
        }
        return lines;
    }
}
