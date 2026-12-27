package com.kubo.github.file;

import static com.kubo.i18n.Words.t;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * A workflow ready to be used, for a file that has nothing in it yet.
 *
 * @param signs the files that tell the repository is one for it, none for what anybody may want
 */
public record WorkflowMade(String name, String said, List<String> signs, String text) {

    private static final String READ = "permissions:\n  contents: read\n\n";
    private static final String CODE = "      - uses: actions/checkout@v7\n";

    public static List<WorkflowMade> all() {
        List<WorkflowMade> all = new ArrayList<>();
        all.add(test("node.js", List.of("package.json"), "      - uses: actions/setup-node@v7\n        with:\n          node-version: lts/*\n"
                + "          cache: npm\n      - run: npm ci\n      - run: npm test\n"));
        all.add(test("python", List.of("requirements.txt", "pyproject.toml"), "      - uses: actions/setup-python@v7\n        with:\n"
                + "          python-version: 3.x\n          cache: pip\n      - run: pip install -r requirements.txt pytest\n      - run: pytest\n"));
        all.add(test("java", List.of("build.gradle", "build.gradle.kts", "gradlew"), "      - uses: actions/setup-java@v6\n        with:\n"
                + "          distribution: temurin\n          java-version: 21\n          cache: gradle\n      - run: ./gradlew test\n"));
        all.add(test("maven", List.of("pom.xml"), "      - uses: actions/setup-java@v6\n        with:\n          distribution: temurin\n"
                + "          java-version: 21\n          cache: maven\n      - run: mvn -B verify\n"));
        all.add(test("go", List.of("go.mod"), "      - uses: actions/setup-go@v7\n        with:\n          go-version-file: go.mod\n"
                + "      - run: go test ./...\n"));
        all.add(test("php", List.of("composer.json"), "      - uses: shivammathur/setup-php@v2\n        with:\n          php-version: \"8.4\"\n"
                + "      - run: composer install --no-progress\n      - run: vendor/bin/phpunit\n"));
        all.add(test("rust", List.of("Cargo.toml"), "      - uses: dtolnay/rust-toolchain@stable\n      - run: cargo test\n"));
        all.add(new WorkflowMade(t("publish an image"), t("built at each push, kept on ghcr.io"), List.of("Dockerfile"),
                "name: image\n\non:\n  push:\n    branches: [main]\n\npermissions:\n  contents: read\n  packages: write\n\njobs:\n  image:\n"
                        + "    runs-on: ubuntu-latest\n    timeout-minutes: 30\n    steps:\n" + CODE + "      - uses: docker/setup-buildx-action@v4\n"
                        + "      - uses: docker/login-action@v4\n        with:\n          registry: ghcr.io\n          username: ${{ github.actor }}\n"
                        + "          password: ${{ secrets.GITHUB_TOKEN }}\n      - uses: docker/metadata-action@v6\n        id: meta\n        with:\n"
                        + "          images: ghcr.io/${{ github.repository }}\n          tags: |\n            type=sha\n"
                        + "            type=raw,value=latest\n      - uses: docker/build-push-action@v7\n        with:\n          push: true\n"
                        + "          tags: ${{ steps.meta.outputs.tags }}\n          cache-from: type=gha\n          cache-to: type=gha,mode=max\n"));
        all.add(new WorkflowMade(t("update a server"), t("by ssh, at each push"), List.of("compose.yml", "compose.yaml", "docker-compose.yml"),
                "name: deploy\n\non:\n  push:\n    branches: [main]\n  workflow_dispatch:\n\n" + READ + "concurrency: deploy\n\njobs:\n  deploy:\n"
                        + "    runs-on: ubuntu-latest\n    timeout-minutes: 15\n    environment: production\n    steps:\n"
                        + "      - uses: appleboy/ssh-action@v1\n        with:\n          host: ${{ secrets.SSH_HOST }}\n"
                        + "          username: ${{ secrets.SSH_USER }}\n          key: ${{ secrets.SSH_KEY }}\n          script: |\n"
                        + "            set -e\n            cd /srv/app\n            git pull --ff-only\n            docker compose up -d --build\n"));
        all.add(new WorkflowMade(t("github pages"), t("the site, at each push"), List.of("index.html"),
                "name: pages\n\non:\n  push:\n    branches: [main]\n\npermissions:\n  contents: read\n  pages: write\n  id-token: write\n\n"
                        + "concurrency: pages\n\njobs:\n  pages:\n    runs-on: ubuntu-latest\n    timeout-minutes: 15\n    environment: github-pages\n"
                        + "    steps:\n" + CODE + "      - uses: actions/configure-pages@v6\n      - uses: actions/upload-pages-artifact@v5\n"
                        + "        with:\n          path: .\n      - uses: actions/deploy-pages@v5\n"));
        all.add(new WorkflowMade(t("make a release"), t("when a tag v… is pushed"), List.of(),
                "name: release\n\non:\n  push:\n    tags: [\"v*\"]\n\npermissions:\n  contents: write\n\njobs:\n  release:\n"
                        + "    runs-on: ubuntu-latest\n    timeout-minutes: 30\n    steps:\n" + CODE
                        + "      - uses: softprops/action-gh-release@v3\n        with:\n          generate_release_notes: true\n"));
        all.add(new WorkflowMade(t("every night"), t("a command at 3, utc"), List.of(),
                "name: nightly\n\non:\n  schedule:\n    - cron: \"0 3 * * *\"\n  workflow_dispatch:\n\n" + READ + "jobs:\n  nightly:\n"
                        + "    runs-on: ubuntu-latest\n    timeout-minutes: 30\n    steps:\n" + CODE + "      - run: ls -la\n"));
        return all;
    }

    private static WorkflowMade test(String kind, List<String> signs, String steps) {
        return new WorkflowMade(t("test {0}", kind), t("at each push and pull request"), signs,
                "name: test\n\non:\n  push:\n    branches: [main]\n  pull_request:\n\n" + READ + "jobs:\n  test:\n    runs-on: ubuntu-latest\n"
                        + "    timeout-minutes: 15\n    steps:\n" + CODE + steps);
    }

    public boolean is(Collection<String> names) {
        return signs.stream().anyMatch(names::contains);
    }

    /** Those the repository looks like first, and of the tests only those it is for. */
    public static List<WorkflowMade> of(Collection<String> names) {
        List<WorkflowMade> found = new ArrayList<>(all().stream().filter(one -> one.is(names)).toList());
        boolean test = found.stream().anyMatch(one -> one.text().startsWith("name: test"));
        all().stream().filter(one -> !found.contains(one) && (!one.text().startsWith("name: test") || !test && !one.signs().contains("Cargo.toml")
                && !one.signs().contains("pom.xml"))).forEach(found::add);
        return found.subList(0, Math.min(9, found.size()));
    }
}
