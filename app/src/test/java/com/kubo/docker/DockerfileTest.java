package com.kubo.docker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.docker.Dockerfile.Again;
import com.kubo.docker.Dockerfile.Stage;
import com.kubo.docker.Dockerfile.Step;
import com.kubo.docker.DockerfileCheck.Flaw;
import com.kubo.docker.DockerfileCheck.Kind;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DockerfileTest {

    private static final String SHOP = """
            # syntax=docker/dockerfile:1
            ARG NODE=22
            FROM node:${NODE}-alpine AS deps
            WORKDIR /app
            COPY package*.json ./
            RUN npm ci

            FROM deps AS build
            COPY . .
            # what people see
            RUN npm run build && \\
                # the maps stay out
                rm -r dist/maps

            FROM nginx:1.30-alpine
            COPY --from=build --chown=nginx:nginx /app/dist /usr/share/nginx/html
            ENV TZ=Europe/Paris \\
                NAME="a shop"
            EXPOSE 80 443
            CMD ["nginx", "-g", "daemon off;"]
            """;

    private static Step step(String text, String word) {
        return Dockerfile.of(text).steps().stream().filter(one -> one.is(word)).findFirst().orElseThrow();
    }

    private static List<String> flaws(String text, List<String> there, String ignore) {
        return DockerfileCheck.of(Dockerfile.of(text), there, ignore).stream().map(one -> one.kind() + " " + one.what()).toList();
    }

    /** The text once everything that can be put right by itself is. */
    private static String cured(String text, Kind kind) throws Exception {
        Flaw flaw = DockerfileCheck.of(Dockerfile.of(text), List.of(), "").stream().filter(one -> one.kind() == kind).findFirst().orElseThrow();
        DockerfileEdit pen = new DockerfileEdit(text);
        flaw.cure().on(pen);
        return pen.text();
    }

    @Test
    void theStagesAreRead() {
        Dockerfile file = Dockerfile.of(SHOP);
        assertNull(file.broken());
        assertEquals(List.of("deps", "build", ""), file.stages().stream().map(Stage::name).toList());
        assertEquals("node:22-alpine", file.stages().get(0).image());
        assertEquals(0, file.stages().get(1).from());
        assertEquals("nginx:1.30-alpine", file.image());
        Step run = file.stages().get(1).steps().get(1);
        assertEquals(List.of("npm run build", "rm -r dist/maps"), Dockerfile.commands(run));
        assertEquals("11 13", run.line() + " " + run.end());
        Step copy = file.stages().get(2).steps().get(0);
        assertEquals("build", copy.flags().get("from"));
        assertEquals(List.of(), copy.sources());
        assertEquals("/usr/share/nginx/html", copy.to());
        assertEquals(Map.of("TZ", "Europe/Paris", "NAME", "a shop"), file.fact("ENV").pairs());
        assertTrue(file.fact("CMD").list());
        assertEquals(List.of("nginx", "-g", "daemon off;"), file.fact("CMD").words());
        assertTrue(file.kept(2));
        assertFalse(file.kept(1));
        assertEquals(Dockerfile.Why.EMPTY, Dockerfile.of("# nothing\n").broken());
        assertEquals(Dockerfile.Why.NO_BASE, Dockerfile.of("RUN ls\n").broken());
    }

    @Test
    void whatRunsAgainIsKnown() {
        List<Again> again = Dockerfile.of(SHOP).again();
        // The packages wait for the files that name them; the code, and what is made of it, runs again each time.
        assertEquals(List.of(Again.NEVER, Again.NEVER, Again.NEVER, Again.FILES, Again.FILES, Again.FILES, Again.CODE, Again.CODE, Again.NEVER,
                Again.CODE, Again.CODE,
                Again.CODE, Again.CODE), again);
    }

    @Test
    void whatAFileHoldsItselfIsNotAStep() {
        Dockerfile file = Dockerfile.of("FROM alpine:3.25\nRUN <<EOF\napk add curl\nFROM here\nEOF\nCOPY <<-'END' /etc/motd\n\thello\n\tEND\nCMD ash\n");
        assertEquals(List.of("FROM", "RUN", "COPY", "CMD"), file.steps().stream().map(Step::word).toList());
        assertEquals(List.of("apk add curl", "FROM here"), Dockerfile.commands(file.steps().get(1)));
        assertEquals(List.of(), file.steps().get(2).sources());
        assertEquals(9, file.steps().get(3).line());
    }

    @Test
    void whatIsWrongIsFound() {
        assertEquals(List.of("UNKNOWN COPI", "NO_STAGE biuld", "ASKS apt-get install", "CD /srv", "SECRET API_KEY", "TWICE CMD", "NO_VERSION node",
                "STOPS_LATE node server.js",
                "ROOT node", "LISTS apt-get"), flaws("""
                FROM golang:1.27-alpine AS build
                FROM node
                COPI a b
                COPY --from=biuld /app /app
                RUN cd /srv
                RUN apt-get update && apt-get install curl
                ENV API_KEY=sk_live_abcdefghijklmnop
                CMD npm start
                CMD node server.js
                """, List.of(), ""));
        assertEquals(List.of(), flaws(SHOP, List.of("package.json", "src", ".env.example"), ""));
        // What is written so that it is left alone stays alone.
        assertEquals(List.of(), flaws("FROM debian:13-slim\nRUN apt-get update && apt-get -y install curl && rm -rf /var/lib/apt/lists/*\nUSER 1000\nCMD exec app $PORT\n", List.of(), ""));
        assertEquals(List.of(), flaws("FROM example/app:2\nCMD run it\n", List.of(), ""));
    }

    @Test
    void whatGoesInWithTheCodeIsFound() {
        String text = "FROM alpine:3.25\nCOPY . /app\nUSER app\n";
        List<String> there = List.of(".env", ".env.example", ".git", "node_modules", "server.js");
        assertEquals(List.of("LEAKS .env", "HEAVY .git", "HEAVY node_modules"), flaws(text, there, ""));
        assertEquals(List.of("HEAVY .git"), flaws(text, there, "# not for the image\n.env*\n**/node_modules/\n"));
        assertEquals(List.of("LEAKS .env"), flaws(text, there, "*\n!.env\n"));
        // Only a folder one of its files is in is the one it is built from.
        String copies = "FROM alpine:3.25\nCOPY server.js main.js /app/\nUSER app\n";
        assertEquals(List.of("NO_FILE main.js"), flaws(copies, there, ""));
        assertEquals(List.of(), flaws(copies, List.of("docker", "README.md"), ""));
    }

    @Test
    void whatIsWrongIsPutRight() throws Exception {
        assertEquals("FROM node:26-alpine\nWORKDIR /app\nCOPY package*.json ./\nRUN npm ci\nCOPY . .\nRUN npm run build\nUSER node\n",
                cured("FROM node:26-alpine\nWORKDIR /app\nCOPY . .\nRUN npm ci && npm run build\nUSER node\n", Kind.CODE_FIRST));
        assertEquals("FROM python:3.14-slim\nCOPY --chown=app requirements.txt /app/\nRUN pip install --no-cache-dir -r requirements.txt\nCOPY --chown=app . /app\nUSER app\n",
                cured("FROM python:3.14-slim\nCOPY --chown=app . /app\nRUN pip install --no-cache-dir -r requirements.txt\nUSER app\n",
                Kind.CODE_FIRST));
        String apt = "FROM debian:13-slim\nRUN apt-get update \\\n  && apt-get install -y curl\nUSER a\n";
        assertEquals("FROM debian:13-slim\nRUN apt-get update \\\n  && apt-get install -y curl \\\n  && rm -rf /var/lib/apt/lists/*\nUSER a\n",
                cured(apt, Kind.LISTS));
        assertEquals("FROM debian:13-slim\nRUN apt-get install -y curl\n", cured("FROM debian:13-slim\nRUN apt-get install curl\n", Kind.ASKS));
        assertEquals("FROM alpine:3.25\nRUN apk add --no-cache curl\n", cured("FROM alpine:3.25\nRUN apk add curl\n", Kind.LISTS));
        assertEquals("FROM node:26-slim\nCMD [\"node\", \"a b.js\"]\n", cured("FROM node:26-slim\nCMD node \"a b.js\"\n", Kind.STOPS_LATE));
        assertEquals("FROM node:26-slim\nCMD exec node --port $PORT\n", cured("FROM node:26-slim\nCMD node --port $PORT\n", Kind.STOPS_LATE));
        assertEquals("FROM node:26-alpine\nCOPY a b\nUSER node\nCMD [\"node\"]\n",
                cured("FROM node:26-alpine\nCOPY a b\nCMD [\"node\"]\n", Kind.ROOT));
        assertEquals("FROM python:3.14-slim\nRUN useradd --create-home app\nCOPY a b\nUSER app\nCMD [\"a\"]\n",
                cured("FROM python:3.14-slim\nCOPY a b\nCMD [\"a\"]\n", Kind.ROOT));
        assertEquals("FROM alpine:3.25\nWORKDIR /srv\n", cured("FROM alpine:3.25\nRUN cd /srv\n", Kind.CD));
        assertEquals("FROM a:1\nRUN ls\n", cured("FROM a:1\nRNU ls\n", Kind.UNKNOWN));
    }

    @Test
    void theImageIsChangedWhereItIsWritten() throws Exception {
        Dockerfile file = Dockerfile.of(SHOP);
        DockerfileEdit pen = new DockerfileEdit(SHOP);
        pen.image(file.stages().get(0), "node:26-alpine");
        assertEquals(SHOP.replace("ARG NODE=22", "ARG NODE=26"), pen.text());
        pen.image(file.stages().get(2), "nginx:1.31-alpine");
        assertTrue(pen.text().contains("\nFROM nginx:1.31-alpine\n"));
        assertThrows(ComposeEdit.Refused.class, () -> new DockerfileEdit(SHOP).image(file.stages().get(0), "python:3"));
        DockerfileEdit named = new DockerfileEdit(SHOP);
        named.name(file.stages().get(1), "site");
        assertEquals(SHOP.replace("AS build", "AS site").replace("--from=build", "--from=site"), named.text());
        DockerfileEdit first = new DockerfileEdit(SHOP);
        first.name(file.stages().get(0), "base");
        assertEquals(SHOP.replace("AS deps", "AS base").replace("FROM deps", "FROM base"), first.text());
    }

    @Test
    void whatTheImageIsToldIsChanged() {
        DockerfileEdit pen = new DockerfileEdit(SHOP);
        pen.port("443", "8443");
        assertTrue(pen.text().contains("EXPOSE 80 8443\n"));
        pen.port("80", null);
        assertTrue(pen.text().contains("EXPOSE 8443\n"));
        pen.port(null, "9000");
        assertTrue(pen.text().contains("EXPOSE 8443 9000\n"));
        pen.fact("USER", "nginx");
        assertTrue(pen.text().contains("EXPOSE 8443 9000\nUSER nginx\nCMD ["));
        pen.fact("HEALTHCHECK", "CMD wget -qO- http://127.0.0.1/");
        assertTrue(pen.text().contains("USER nginx\nHEALTHCHECK CMD wget -qO- http://127.0.0.1/\nCMD ["));
        pen.fact("USER", null);
        pen.variable(step(pen.text(), "ENV"), "TZ", "TZ", "UTC");
        assertTrue(pen.text().contains("ENV TZ=UTC \\\n    NAME=\"a shop\"\n"));
        pen.variable("PORT", "80");
        assertTrue(pen.text().contains("NAME=\"a shop\"\nENV PORT=80\nEXPOSE"));
    }

    @Test
    void aStepIsMovedWithWhatIsNotedOverIt() {
        Dockerfile file = Dockerfile.of(SHOP);
        Step run = file.stages().get(1).steps().get(1);
        assertTrue(DockerfileEdit.moves(file, run, -1));
        assertFalse(DockerfileEdit.moves(file, run, 1));
        assertFalse(DockerfileEdit.moves(file, file.stages().get(1).steps().get(0), -1));
        DockerfileEdit pen = new DockerfileEdit(SHOP);
        pen.move(run, -1);
        assertTrue(pen.text().contains("FROM deps AS build\n# what people see\nRUN npm run build && \\\n    # the maps stay out\n    rm -r dist/maps\nCOPY . .\n"));
        DockerfileEdit gone = new DockerfileEdit(SHOP);
        gone.drop(run);
        assertTrue(gone.text().contains("COPY . .\n\nFROM nginx"));
        String windows = "FROM a:1\r\nRUN one\r\nCMD two";
        DockerfileEdit ends = new DockerfileEdit(windows);
        ends.after(step(windows, "RUN"), "RUN more");
        assertEquals("FROM a:1\r\nRUN one\r\nRUN more\r\nCMD two", ends.text());
    }

    @Test
    void packagesComeAndGo() {
        String text = "FROM debian:13-slim\nRUN apt-get update && apt-get install -y --no-install-recommends \\\n    curl \\\n    git \\\n    && rm -rf /var/lib/apt/lists/*\n";
        Step run = step(text, "RUN");
        DockerfileEdit pen = new DockerfileEdit(text);
        assertEquals(List.of("curl", "git"), Installed.of(run, pen.raw(run)).packages().stream().map(Installed.Package::name).toList());
        pen.put(run, "jq");
        assertEquals(text.replace("    git \\\n", "    git \\\n    jq \\\n"), pen.text());
        Step more = step(pen.text(), "RUN");
        pen.take(more, Installed.of(more, pen.raw(more)).packages().get(0));
        assertEquals(text.replace("    curl \\\n", "").replace("    git \\\n", "    git \\\n    jq \\\n"), pen.text());
        String line = "FROM alpine:3.25\nRUN apk add --no-cache -t build curl git\n";
        Step one = step(line, "RUN");
        DockerfileEdit short1 = new DockerfileEdit(line);
        assertEquals(List.of("curl", "git"), Installed.of(one, short1.raw(one)).packages().stream().map(Installed.Package::name).toList());
        short1.take(one, Installed.of(one, short1.raw(one)).packages().get(1));
        assertEquals("FROM alpine:3.25\nRUN apk add --no-cache -t build curl\n", short1.text());
        assertNull(Installed.of(step("FROM a\nRUN npm install express\n", "RUN"), "RUN npm install express"));
    }

    @Test
    void whatIsTypedStartsWithoutAShellWhenItCan() {
        assertEquals("[\"node\", \"server.js\"]", DockerfileEdit.command("node server.js"));
        assertEquals("[\"nginx\", \"-g\", \"daemon off;\"]", DockerfileEdit.command("[\"nginx\", \"-g\", \"daemon off;\"]"));
        assertEquals("[\"sh\", \"-c\", \"a b\"]", DockerfileEdit.command("sh -c 'a b'"));
        assertEquals("node server.js $PORT", DockerfileEdit.command("node server.js $PORT"));
        assertEquals("migrate && serve", DockerfileEdit.command("migrate && serve"));
        assertEquals("PORT=80 serve", DockerfileEdit.command("PORT=80 serve"));
    }

    @Test
    void whatIsLeftOutIsWrittenOnce() {
        assertEquals("node_modules\n", DockerfileEdit.left("", "node_modules", true));
        assertEquals(".git\nnode_modules\n", DockerfileEdit.left(".git", "node_modules", true));
        // A pattern leaves it out already.
        assertEquals("*.log\n", DockerfileEdit.left("*.log\n", "a.log", true));
        assertEquals("*.log\n!a.log\n", DockerfileEdit.left("*.log\n", "a.log", false));
        assertEquals("*.log\n", DockerfileEdit.left("*.log\n!a.log\n", "a.log", true));
        assertEquals("# mine\n.git\n", DockerfileEdit.left("# mine\n.git\n/dist/\n", "dist", false));
        assertEquals("*.log\n*.tmp\n", DockerfileEdit.left("*.log\n", "*.tmp", true));
        assertEquals("*.log\n", DockerfileEdit.left("*.log\n", "*.log", true));
        assertEquals("", DockerfileEdit.left("*.log\n", "*.log", false));
        assertEquals("a\r\nb\r\n", DockerfileEdit.left("a\r\n", "b", true));
        assertEquals("docs\n!docs/api.md\n", DockerfileEdit.left("docs\n", "!docs/api.md", true));
    }

    @Test
    void packagesAreInstalledTheWayOfTheImage() {
        assertEquals("RUN apk add --no-cache curl", DockerfileHints.installs("node:26-alpine", "curl"));
        assertTrue(DockerfileHints.installs("python:3.14-slim", "curl git")
                .startsWith("RUN apt-get update && apt-get install -y --no-install-recommends curl git && "));
        assertNull(DockerfileHints.installs("registry.example.com/base:4", "curl"));
        assertNull(DockerfileHints.installs("scratch", "curl"));
    }

    // What is proposed

    private static List<String> labels(String text, List<String> there) {
        int caret = text.indexOf('|');
        String its = text.replace("|", "");
        Hints.Ask ask = DockerfileHints.of(its, caret, Dockerfile.of(its), there, image -> null);
        return ask == null ? List.of("none") : ask.hints().stream().map(Hints.Hint::label).toList();
    }

    @Test
    void whatFitsIsOffered() {
        assertEquals("go", labels("|", List.of("go.mod", "main.go")).get(0));
        assertEquals("node", labels("|", List.of("package.json", "server.js")).get(0));
        assertEquals("node, built", labels("|", List.of("package.json", "vite.config.js")).get(0));
        assertEquals(List.of("RUN"), labels("FROM a:1\nR|", List.of()));
        assertEquals(List.of("deps", "build"), labels(SHOP + "COPY --from=|", List.of()));
        assertEquals(List.of("package.json", "package*.json"), labels("FROM a:1\nCOPY pack|", List.of("package.json", "src")));
        assertEquals("--from=", labels("FROM a:1\nCOPY --fr|", List.of()).get(0));
        assertEquals("apk add", labels("FROM alpine:3.25\nRUN ap|", List.of()).get(0));
        assertTrue(labels("FROM no|", List.of()).contains("node:26-alpine"));
        assertEquals(List.of("none"), labels("FROM a:1\nLABEL x|", List.of()));
        assertEquals("node", DockerfileHints.of("FROM node:", 10, Dockerfile.of("FROM node:"), List.of(), image -> null).image());
        assertEquals("RUN", DockerfileHints.said(SHOP, SHOP.indexOf("rm -r dist")).key());
        assertNull(DockerfileHints.said(SHOP, 3));
    }

    @Test
    void whatIsMadeHasNothingWrong() {
        for (DockerfileMade one : DockerfileMade.ALL) {
            Dockerfile file = Dockerfile.of(one.text());
            assertNull(file.broken(), one.name());
            assertEquals(List.of(), DockerfileCheck.of(file, one.signs(), "").stream().filter(flaw -> flaw.kind() != Kind.NO_FILE).toList(),
                    one.name());
        }
        String yarn = DockerfileMade.of(List.of("package.json", "yarn.lock", "app.js")).get(0).text();
        assertTrue(yarn.contains("COPY package.json yarn.lock ./\nRUN yarn install --frozen-lockfile --production\n"));
        assertTrue(yarn.contains("CMD [\"node\", \"app.js\"]"));
    }
}
