package com.kubo.github.file;

import static com.kubo.docker.Book.one;
import static com.kubo.i18n.Words.t;

import com.kubo.docker.Book.Kind;
import com.kubo.docker.Book.Term;
import java.util.List;
import java.util.Locale;

/**
 * An action many people use: what it does, its newest version when this was written, and what it can be given.
 *
 * @param version what its authors ask to write after the at sign
 * @param dead    its versions up to this one no longer run, 0 when all still do
 */
public record KnownAction(String name, String version, int dead, String said, List<Term> with) {

    public KnownAction {
        with = List.copyOf(with);
    }

    private static KnownAction of(String name, String version, String said, Term... with) {
        return new KnownAction(name, version, 0, said, List.of(with));
    }

    private static KnownAction dead(int dead, KnownAction one) {
        return new KnownAction(one.name, one.version, dead, one.said, one.with);
    }

    /** Read in the language of the words. */
    public static List<KnownAction> all() {
        return List.of(
                of("actions/checkout", "v7", t("takes the code of the repository"),
                        one("ref", Kind.WORD, t("another branch, tag or commit")),
                        one("fetch-depth", Kind.FIGURE, t("how many commits, 0 for the whole history"), "0", "1"),
                        one("submodules", Kind.CHOICE, t("with the repositories inside it"), "true", "recursive", "false"),
                        one("path", Kind.WORD, t("the folder it is put in")),
                        one("repository", Kind.WORD, t("another repository, owner/name")),
                        one("token", Kind.WORD, t("the key to a private one"), "${{ secrets.GITHUB_TOKEN }}"),
                        one("ssh-key", Kind.WORD, ""), one("persist-credentials", Kind.TRUTH, t("whether later steps can push")),
                        one("lfs", Kind.TRUTH, t("with the large files")), one("clean", Kind.TRUTH, "")),
                of("actions/setup-node", "v7", t("puts node.js there"),
                        one("node-version", Kind.WORD, t("which version"), "lts/*", "24", "22"),
                        one("node-version-file", Kind.WORD, t("the file that says which version"), ".nvmrc", "package.json"),
                        one("cache", Kind.CHOICE, t("keeps what was downloaded for the next time"), "npm", "pnpm", "yarn"),
                        one("cache-dependency-path", Kind.WORD, ""),
                        one("registry-url", Kind.WORD, t("where packages are published"), "https://registry.npmjs.org"), one("scope", Kind.WORD, ""),
                        one("check-latest", Kind.TRUTH, "")),
                of("actions/setup-python", "v7", t("puts python there"),
                        one("python-version", Kind.WORD, t("which version"), "3.x", "3.13", "3.12"),
                        one("python-version-file", Kind.WORD, t("the file that says which version"), ".python-version", "pyproject.toml"),
                        one("cache", Kind.CHOICE, t("keeps what was downloaded for the next time"), "pip", "pipenv", "poetry"),
                        one("cache-dependency-path", Kind.WORD, ""), one("architecture", Kind.WORD, "")),
                of("actions/setup-java", "v6", t("puts java there"),
                        one("distribution", Kind.CHOICE, t("who makes it"), "temurin", "zulu", "corretto", "microsoft", "oracle", "liberica"),
                        one("java-version", Kind.WORD, t("which version"), "21", "17"),
                        one("java-version-file", Kind.WORD, ""),
                        one("cache", Kind.CHOICE, t("keeps what was downloaded for the next time"), "gradle", "maven", "sbt")),
                of("actions/setup-go", "v7", t("puts go there"),
                        one("go-version", Kind.WORD, t("which version"), "stable"),
                        one("go-version-file", Kind.WORD, t("the file that says which version"), "go.mod"), one("cache", Kind.TRUTH, "")),
                of("actions/setup-dotnet", "v6", t("puts .net there"), one("dotnet-version", Kind.WORD, t("which version"), "9.0.x", "8.0.x")),
                of("ruby/setup-ruby", "v1", t("puts ruby there"), one("ruby-version", Kind.WORD, t("which version")),
                        one("bundler-cache", Kind.TRUTH, t("keeps what was downloaded for the next time"))),
                of("shivammathur/setup-php", "v2", t("puts php there"), one("php-version", Kind.WORD, t("which version"), "8.4", "8.3"),
                        one("extensions", Kind.WORD, t("its extensions, with commas")), one("tools", Kind.WORD, "", "composer"),
                        one("coverage", Kind.CHOICE, "", "none", "xdebug", "pcov")),
                of("dtolnay/rust-toolchain", "stable", t("puts rust there"), one("toolchain", Kind.WORD, t("which version")),
                        one("components", Kind.WORD, "", "clippy, rustfmt"), one("targets", Kind.WORD, "")),
                of("pnpm/action-setup", "v6", t("puts pnpm there"), one("version", Kind.WORD, t("which version")),
                        one("run_install", Kind.WORD, "")),
                dead(2, of("actions/cache", "v6", t("keeps a folder for the next time"), one("path", Kind.WORD, t("the folder")),
                        one("key", Kind.WORD, t("another key, another copy"), "${{ runner.os }}-${{ hashFiles('**/package-lock.json') }}"),
                        one("restore-keys", Kind.WORD, t("the ones that will do when it is not there")))),
                dead(3, of("actions/upload-artifact", "v7", t("keeps files other jobs can take"),
                one("name", Kind.WORD, t("the name it is kept under")),
                        one("path", Kind.WORD, t("the files")), one("retention-days", Kind.FIGURE, t("how many days it is kept"), "7"),
                        one("if-no-files-found", Kind.CHOICE, "", "error", "warn", "ignore"), one("overwrite", Kind.TRUTH, ""),
                        one("include-hidden-files", Kind.TRUTH, ""), one("compression-level", Kind.FIGURE, ""))),
                dead(3, of("actions/download-artifact", "v8", t("takes the files another job kept"),
                        one("name", Kind.WORD, t("the name it is kept under")), one("path", Kind.WORD, t("the folder it is put in")),
                        one("pattern", Kind.WORD, ""), one("merge-multiple", Kind.TRUTH, ""), one("run-id", Kind.WORD, ""),
                        one("github-token", Kind.WORD, ""), one("repository", Kind.WORD, ""))),
                of("docker/login-action", "v4", t("signs in to a registry"),
                        one("registry", Kind.WORD, t("which one, docker hub when not said"), "ghcr.io"),
                        one("username", Kind.WORD, t("the account"), "${{ github.actor }}"),
                        one("password", Kind.WORD, t("its password or a token"), "${{ secrets.GITHUB_TOKEN }}"), one("logout", Kind.TRUTH, "")),
                of("docker/setup-buildx-action", "v4", t("gets docker ready to build")),
                of("docker/setup-qemu-action", "v4", t("builds for other processors"), one("platforms", Kind.WORD, "")),
                of("docker/metadata-action", "v6", t("names an image after the tag or the branch"),
                        one("images", Kind.WORD, t("the names of the image"), "ghcr.io/${{ github.repository }}"),
                        one("tags", Kind.WORD, t("the versions it is given")), one("labels", Kind.WORD, ""), one("flavor", Kind.WORD, "")),
                of("docker/build-push-action", "v7", t("builds an image and sends it"),
                one("context", Kind.WORD, t("the folder it is built from"), "."),
                        one("file", Kind.WORD, t("its Dockerfile")), one("push", Kind.TRUTH, t("whether it is sent to the registry")),
                        one("tags", Kind.WORD, t("the names it is given"), "ghcr.io/${{ github.repository }}:latest"),
                        one("platforms", Kind.WORD, t("for which processors"), "linux/amd64,linux/arm64"), one("labels", Kind.WORD, ""),
                        one("build-args", Kind.WORD, t("the values of ARG")), one("target", Kind.WORD, t("which stage")),
                        one("load", Kind.TRUTH, ""), one("cache-from", Kind.WORD, t("the layers it starts from"), "type=gha"),
                        one("cache-to", Kind.WORD, t("where its layers are kept"), "type=gha,mode=max"), one("secrets", Kind.WORD, ""),
                        one("no-cache", Kind.TRUTH, ""), one("pull", Kind.TRUTH, "")),
                of("appleboy/ssh-action", "v1", t("runs commands on a server"), one("host", Kind.WORD, t("the address of the server"),
                                "${{ secrets.SSH_HOST }}"), one("username", Kind.WORD, t("the account"), "${{ secrets.SSH_USER }}"),
                        one("key", Kind.WORD, t("the private key"), "${{ secrets.SSH_KEY }}"), one("port", Kind.FIGURE, t("22 when not said"), "22"),
                        one("script", Kind.WORD, t("what it runs there")), one("password", Kind.WORD, ""), one("passphrase", Kind.WORD, ""),
                        one("fingerprint", Kind.WORD, t("refuses any other server")), one("envs", Kind.WORD, ""),
                        one("script_stop", Kind.TRUTH, ""), one("command_timeout", Kind.TIME, "")),
                of("softprops/action-gh-release", "v3", t("makes a release"), one("files", Kind.WORD, t("the files it offers")),
                        one("name", Kind.WORD, t("its title")), one("body", Kind.WORD, t("what it says")), one("tag_name", Kind.WORD, ""),
                        one("draft", Kind.TRUTH, t("not shown yet")), one("prerelease", Kind.TRUTH, ""),
                        one("generate_release_notes", Kind.TRUTH, t("github writes what changed"))),
                of("actions/configure-pages", "v6", t("gets github pages ready")),
                of("actions/upload-pages-artifact", "v5", t("gives the site to github pages"), one("path", Kind.WORD, t("the folder of the site"))),
                of("actions/deploy-pages", "v5", t("puts the site online")),
                of("github/codeql-action/init", "v4", t("looks for holes in the code"), one("languages", Kind.WORD, t("which languages")),
                        one("queries", Kind.WORD, "")),
                of("github/codeql-action/analyze", "v4", t("tells the holes it found")));
    }

    /** @return null for one nobody told Kubo about */
    public static KnownAction find(String action) {
        String its = action.toLowerCase(Locale.ROOT);
        return its.isBlank() ? null : all().stream().filter(one -> one.name.equals(its)).findFirst().orElse(null);
    }

    /** Whether GitHub refuses to run this version of it. */
    public boolean gone(String version) {
        if (dead == 0 || !version.matches("v\\d+(\\..*)?")) {
            return false;
        }
        return Integer.parseInt(version.substring(1).replaceAll("\\..*", "")) <= dead;
    }

    public Term term(String key) {
        return with.stream().filter(one -> one.key().equals(key)).findFirst().orElse(null);
    }
}
