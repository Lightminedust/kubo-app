package com.kubo.github.file;

import com.kubo.docker.ComposeEdit.Refused;
import com.kubo.docker.YamlPen;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** What Dependabot looks after in a repository, and how often. */
public record Dependabot(List<Watch> all, Workflow.Broken broken) {

    /** @param every the interval as it is written; @param most how many proposals wait at a time, empty when not said */
    public record Watch(int index, int line, String kind, List<String> folders, String every, String day, String time, String zone, String most,
            boolean grouped) {
        public String folder() {
            return String.join(", ", folders);
        }
    }

    /** What it can look after, the usual ones first. */
    public static final List<String> KINDS = List.of("npm", "github-actions", "docker", "docker-compose", "pip", "composer", "gradle", "maven",
            "gomod",
            "cargo", "bundler", "nuget", "uv", "bun", "gitsubmodule", "terraform", "pub", "mix", "elm", "helm", "swift", "devcontainers",
            "dotnet-sdk",
            "opentofu", "vcpkg", "conda", "rust-toolchain", "pre-commit", "bazel", "julia");
    /** The file that tells there is something of a kind in a folder. */
    private static final Map<String, List<String>> SIGNS = new LinkedHashMap<>();

    static {
        SIGNS.put("npm", List.of("package.json"));
        SIGNS.put("docker", List.of("Dockerfile"));
        SIGNS.put("docker-compose", List.of("compose.yml", "compose.yaml", "docker-compose.yml", "docker-compose.yaml"));
        SIGNS.put("pip", List.of("requirements.txt", "pyproject.toml", "Pipfile"));
        SIGNS.put("composer", List.of("composer.json"));
        SIGNS.put("gradle", List.of("build.gradle", "build.gradle.kts"));
        SIGNS.put("maven", List.of("pom.xml"));
        SIGNS.put("gomod", List.of("go.mod"));
        SIGNS.put("cargo", List.of("Cargo.toml"));
        SIGNS.put("bundler", List.of("Gemfile"));
    }

    private static final List<String> ORDER = List.of("version", "registries", "updates", "package-ecosystem", "directory", "directories", "schedule",
            "interval", "day", "time", "timezone", "open-pull-requests-limit");

    public static Dependabot of(String text) {
        Yam top;
        try {
            top = Yam.of(text);
        } catch (Yam.Broken wrong) {
            return new Dependabot(List.of(), new Workflow.Broken(wrong.line, wrong.getMessage()));
        }
        List<Watch> all = new ArrayList<>();
        for (Yam one : top.at("updates").each()) {
            Yam when = one.at("schedule");
            List<String> folders = new ArrayList<>(one.at("directory").words());
            folders.addAll(one.at("directories").words());
            all.add(new Watch(all.size(), one.line(), one.at("package-ecosystem").word(), folders, when.at("interval").word(), when.at("day").word(),
                    when.at("time").word(), when.at("timezone").word(), one.at("open-pull-requests-limit").word(), one.at("groups").there()));
        }
        return new Dependabot(all, null);
    }

    /** What the files of a repository could be looked after for and are not: a kind and the folder. */
    public List<Watch> missing(Collection<String> files) {
        List<Watch> found = new ArrayList<>();
        if (files.stream().anyMatch(one -> one.startsWith(".github/workflows/")) && !has("github-actions", "/")) {
            found.add(watch("github-actions", "/"));
        }
        SIGNS.forEach((kind, signs) -> {
            for (String file : files) {
                String name = file.substring(file.lastIndexOf('/') + 1);
                String folder = "/" + (file.contains("/") ? file.substring(0, file.lastIndexOf('/')) : "");
                if (signs.contains(name) && !has(kind, folder) && found.stream().noneMatch(one -> one.kind().equals(kind)
                        && one.folder().equals(folder))) {
                    found.add(watch(kind, folder));
                }
            }
        });
        return found;
    }

    private static Watch watch(String kind, String folder) {
        return new Watch(-1, 0, kind, List.of(folder), "weekly", "", "", "", "", false);
    }

    private boolean has(String kind, String folder) {
        return all.stream().anyMatch(one -> one.kind().equals(kind) && one.folders().stream().anyMatch(its -> plain(its).equals(plain(folder))
                || its.contains("*")));
    }

    private static String plain(String folder) {
        return folder.replaceAll("^/|/$", "");
    }

    public static String add(String text, String kind, String folder) throws Refused {
        Map<String, Object> one = new LinkedHashMap<>();
        one.put("package-ecosystem", kind);
        one.put("directory", folder);
        one.put("schedule", Map.of("interval", "weekly"));
        if (text.isBlank()) {
            return "version: 2\nupdates:\n  - package-ecosystem: " + kind + "\n    directory: " + folder
                    + "\n    schedule:\n      interval: weekly\n";
        }
        return YamlPen.of(text).order(ORDER).add(one, "updates").text();
    }

    /** @param value null to take it out */
    public static String set(String text, int index, Object value, String... under) throws Refused {
        Object[] path = new Object[under.length + 2];
        path[0] = "updates";
        path[1] = index;
        System.arraycopy(under, 0, path, 2, under.length);
        YamlPen pen = YamlPen.of(text).order(ORDER);
        return value == null ? pen.has(path) ? pen.drop(path.length - 1, path).text() : text : pen.set(value, path).text();
    }

    /** Where it looks: one folder has its own word, several have another. */
    public static String folders(String text, int index, List<String> folders) throws Refused {
        if (folders.size() == 1) {
            return set(set(text, index, null, "directories"), index, folders.get(0), "directory");
        }
        return set(set(text, index, null, "directory"), index, folders, "directories");
    }

    /** All that is new comes in one proposal, or each on its own. */
    public static String together(String text, int index, String kind, boolean on) throws Refused {
        return on ? set(text, index, Map.of(kind, Map.of("patterns", List.of("*"))), "groups") : set(text, index, null, "groups");
    }

    public static String drop(String text, int index) throws Refused {
        return YamlPen.of(text).drop(1, "updates", index).text();
    }
}
