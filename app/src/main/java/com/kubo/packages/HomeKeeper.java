package com.kubo.packages;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kubo.files.ShellQuote;
import com.kubo.model.packages.HomeProgram;
import com.kubo.platform.Host;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What installs the programs of the computer Kubo runs on when that is no Linux: what it is asked with, and what it answers. */
public enum HomeKeeper {

    WINGET("winget") {
        private static final String QUIET = " --accept-source-agreements --disable-interactivity";
        private static final String AGREED = " --exact --silent --accept-package-agreements" + QUIET;

        @Override
        public String list() {
            return "winget list" + QUIET;
        }

        @Override
        public String search(String words) {
            return "winget search --count 40 --query " + ShellQuote.quote(words) + QUIET;
        }

        @Override
        public String install(HomeProgram one) {
            return "winget install --id " + ShellQuote.quote(one.id()) + AGREED;
        }

        @Override
        public String upgrade(HomeProgram one) {
            return "winget upgrade " + (one == null ? "--all" : "--id " + ShellQuote.quote(one.id())) + (one == null ? AGREED.replace(" --exact", "") : AGREED);
        }

        @Override
        public String remove(HomeProgram one) {
            return "winget uninstall --id " + ShellQuote.quote(one.id()) + " --exact --silent" + QUIET;
        }

        @Override
        public List<HomeProgram> read(String said) {
            return table(said, true);
        }

        @Override
        public List<HomeProgram> found(String said) {
            return table(said, false);
        }
    },

    BREW("brew") {
        @Override
        public String list() {
            return "brew list --formula --versions; echo @@casks; brew list --cask --versions; echo @@waits; brew outdated --json=v2";
        }

        @Override
        public String search(String words) {
            return "brew search " + ShellQuote.quote(words);
        }

        @Override
        public String install(HomeProgram one) {
            return "brew install " + ShellQuote.quote(one.id());
        }

        @Override
        public String upgrade(HomeProgram one) {
            return one == null ? "brew upgrade" : "brew upgrade " + ShellQuote.quote(one.id());
        }

        @Override
        public String remove(HomeProgram one) {
            return "brew uninstall " + ShellQuote.quote(one.id());
        }

        @Override
        public List<HomeProgram> read(String said) {
            return brewed(said);
        }

        @Override
        public List<HomeProgram> found(String said) {
            return said.lines().map(String::strip).filter(line -> !line.isEmpty() && !line.startsWith("==>")).flatMap(line -> List.of(line.split("\\s+")).stream())
                    .map(name -> new HomeProgram(name, name, "", "", "brew")).toList();
        }
    };

    private static final Pattern WORD = Pattern.compile("\\S+");
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final String word;

    HomeKeeper(String word) {
        this.word = word;
    }

    /** Null on a Linux, whose own packages are read. */
    public static HomeKeeper ofThisComputer() {
        return switch (Host.kind()) {
            case WINDOWS -> WINGET;
            case MAC -> BREW;
            case LINUX, OTHER -> null;
        };
    }

    public String word() {
        return word;
    }

    public abstract String list();

    public abstract String search(String words);

    public abstract String install(HomeProgram one);

    /** @param one null for all that waits */
    public abstract String upgrade(HomeProgram one);

    public abstract String remove(HomeProgram one);

    /** What is installed, as {@link #list} says it. */
    public abstract List<HomeProgram> read(String said);

    /** What could be, as {@link #search} says it. */
    public abstract List<HomeProgram> found(String said);

    /**
     * The tables of winget: their titles are in the language of the computer, and each column starts where its title does.
     *
     * @param here true for what is installed, where a version that waits has a column of its own once there is one
     */
    static List<HomeProgram> table(String said, boolean here) {
        List<HomeProgram> all = new ArrayList<>();
        int[] starts = null;
        String before = "";
        for (String raw : said.split("\\r?\\n")) {
            // What turns while it looks is written over itself.
            String line = raw.substring(raw.lastIndexOf('\r') + 1);
            if (line.length() > 20 && line.chars().allMatch(letter -> letter == '-')) {
                starts = starts == null ? starts(before) : starts;
                continue;
            }
            before = line;
            if (starts == null || line.isBlank()) {
                continue;
            }
            List<String> cells = cells(line, starts);
            // What follows the table is a sentence, and has nothing in its columns.
            if (cells.size() < 3 || cells.get(1).isEmpty() || cells.get(2).isEmpty() || cells.get(1).indexOf(' ') >= 0 && !cells.get(1).startsWith("ARP\\")) {
                continue;
            }
            boolean waits = here && cells.size() > 4;
            String next = waits ? cells.get(3) : "";
            all.add(new HomeProgram(cells.get(1), cells.get(0).isEmpty() ? cells.get(1) : cells.get(0), cells.get(2), next, cells.get(cells.size() - 1)));
        }
        return all;
    }

    private static int[] starts(String titles) {
        List<Integer> all = new ArrayList<>();
        Matcher one = WORD.matcher(titles);
        while (one.find()) {
            all.add(cells(titles.substring(0, one.start())));
        }
        return all.stream().mapToInt(Integer::intValue).toArray();
    }

    private static List<String> cells(String line, int[] starts) {
        List<String> all = new ArrayList<>();
        int column = 0;
        int at = 0;
        StringBuilder cell = new StringBuilder();
        for (int i = 0; i < line.length(); i++) {
            if (column + 1 < starts.length && at >= starts[column + 1]) {
                all.add(cell.toString().strip());
                cell.setLength(0);
                column++;
            }
            cell.append(line.charAt(i));
            at += wide(line.charAt(i));
        }
        all.add(cell.toString().strip());
        while (all.size() < starts.length) {
            all.add("");
        }
        return all;
    }

    private static int cells(String text) {
        return text.chars().map(letter -> wide((char) letter)).sum();
    }

    /** The letters of China, Japan and Korea take two places in a table. */
    private static int wide(char letter) {
        return letter >= 0x1100 && letter <= 0x115f || letter >= 0x2e80 && letter <= 0xa4cf || letter >= 0xac00 && letter <= 0xd7a3 || letter >= 0xf900 && letter <= 0xfaff
                || letter >= 0xfe30 && letter <= 0xfe6f || letter >= 0xff00 && letter <= 0xff60 || letter >= 0xffe0 && letter <= 0xffe6 ? 2 : 1;
    }

    static List<HomeProgram> brewed(String said) {
        String[] part = said.split("(?m)^@@\\w+\\R?", -1);
        Map<String, String> waits = new HashMap<>();
        if (part.length > 2 && part[2].indexOf('{') >= 0) {
            try {
                JsonNode all = MAPPER.readTree(part[2].substring(part[2].indexOf('{')));
                for (String kind : List.of("formulae", "casks")) {
                    all.path(kind).forEach(one -> waits.put(one.path("name").asText(""), one.path("current_version").asText("")));
                }
            } catch (IOException cut) {
                // What is installed is known all the same.
            }
        }
        List<HomeProgram> all = new ArrayList<>();
        for (int i = 0; i < Math.min(2, part.length); i++) {
            for (String line : part[i].split("\\R")) {
                String[] words = line.strip().split("\\s+");
                if (words.length > 1) {
                    all.add(new HomeProgram(words[0], words[0], words[words.length - 1], waits.getOrDefault(words[0], ""), i == 0 ? "brew" : "cask"));
                }
            }
        }
        return all;
    }
}
