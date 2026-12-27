package com.kubo.github.file;

import static com.kubo.i18n.Words.t;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * What is usually kept out of a repository of one kind.
 *
 * @param signs the files that tell a repository is of that kind, none for what holds everywhere
 */
public record RuleSet(String name, List<String> signs, List<String> lines) {

    public static List<RuleSet> all() {
        return List.of(
                new RuleSet(t("passwords and keys"), List.of(), List.of(".env", ".env.*", "!.env.example", "*.pem", "*.key", "id_rsa", "id_ed25519")),
                new RuleSet("node.js", List.of("package.json"), List.of("node_modules/", "dist/", "coverage/", "npm-debug.log*")),
                new RuleSet("python", List.of("requirements.txt", "pyproject.toml", "Pipfile"),
                        List.of("__pycache__/", "*.py[cod]", ".venv/", "venv/", ".pytest_cache/", "*.egg-info/")),
                new RuleSet("java", List.of("pom.xml", "build.gradle", "build.gradle.kts"), List.of("target/", "build/", ".gradle/", "*.class")),
                new RuleSet("php", List.of("composer.json"), List.of("vendor/")),
                new RuleSet("go", List.of("go.mod"), List.of("bin/", "*.test")),
                new RuleSet("rust", List.of("Cargo.toml"), List.of("target/")),
                new RuleSet("ruby", List.of("Gemfile"), List.of(".bundle/", "vendor/bundle/", "tmp/")),
                new RuleSet(t("logs"), List.of(), List.of("*.log")),
                new RuleSet(t("what editors leave"), List.of(), List.of(".DS_Store", "Thumbs.db", ".idea/", ".vscode/", "*.swp")));
    }

    /** Those of this repository, then those of any: what is there already is not offered. */
    public static List<RuleSet> of(Collection<String> names, Rules rules) {
        List<RuleSet> found = new ArrayList<>();
        for (RuleSet one : all()) {
            boolean its = one.signs().isEmpty() || one.signs().stream().anyMatch(names::contains);
            if (its && one.lines().stream().anyMatch(line -> !rules.has(line) && !rules.has(line.replaceFirst("/$", "")))) {
                found.add(one);
            }
        }
        return found;
    }
}
