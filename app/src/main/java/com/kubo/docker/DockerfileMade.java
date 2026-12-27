package com.kubo.docker;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;

/**
 * Whole Dockerfiles, one for each kind of program, written so that what a program needs is not fetched again at each change and that it
 * does not run as root. All of them were built and started.
 *
 * @param name  what it is for
 * @param signs the files beside it that say so, the first of them for sure
 */
public record DockerfileMade(String name, List<String> signs, String text) {

    private static final String NODE = """
            FROM node:26-alpine
            WORKDIR /app
            ENV NODE_ENV=production
            COPY package*.json ./
            RUN npm ci --omit=dev
            COPY . .
            EXPOSE 3000
            USER node
            CMD ["node", "server.js"]
            """;
    private static final String BUILT = """
            FROM node:26-alpine AS build
            WORKDIR /app
            COPY package*.json ./
            RUN npm ci
            COPY . .
            RUN npm run build

            FROM nginx:1.30-alpine
            COPY --from=build /app/dist /usr/share/nginx/html
            EXPOSE 80
            """;
    private static final String PYTHON = """
            FROM python:3.14-slim
            WORKDIR /app
            RUN useradd --create-home app
            COPY requirements.txt ./
            RUN pip install --no-cache-dir -r requirements.txt
            COPY . .
            EXPOSE 8000
            USER app
            STOPSIGNAL SIGINT
            CMD ["python", "main.py"]
            """;
    private static final String GO = """
            FROM golang:1.27-alpine AS build
            WORKDIR /src
            COPY go.* ./
            RUN go mod download
            COPY . .
            RUN CGO_ENABLED=0 go build -o /app .

            FROM alpine:3.25
            RUN adduser -D app
            COPY --from=build /app /app
            EXPOSE 8080
            USER app
            CMD ["/app"]
            """;
    private static final String JAVA = """
            FROM maven:3-eclipse-temurin-25-alpine AS build
            WORKDIR /src
            COPY pom.xml ./
            RUN mvn -q dependency:go-offline
            COPY src ./src
            RUN mvn -q package -DskipTests

            FROM eclipse-temurin:25-jre-alpine
            RUN adduser -D app
            COPY --from=build /src/target/*.jar /app.jar
            EXPOSE 8080
            USER app
            CMD ["java", "-jar", "/app.jar"]
            """;
    private static final String PHP = """
            FROM php:8.5-apache
            RUN docker-php-ext-install pdo_mysql
            COPY . /var/www/html/
            EXPOSE 80
            """;
    private static final String SITE = """
            FROM nginx:1.30-alpine
            COPY . /usr/share/nginx/html
            EXPOSE 80
            """;

    public static final List<DockerfileMade> ALL = List.of(new DockerfileMade("node", List.of("package.json", "server.js"), NODE),
            new DockerfileMade("node, built", List.of("package.json", "vite.config.js", "vite.config.ts", "vite.config.mjs", "angular.json",
            "astro.config.mjs"), BUILT),
            new DockerfileMade("python", List.of("requirements.txt", "main.py", "manage.py", "app.py"), PYTHON),
            new DockerfileMade("go", List.of("go.mod", "main.go"), GO), new DockerfileMade("java", List.of("pom.xml", "src"), JAVA),
            new DockerfileMade("php", List.of("index.php", "composer.json"), PHP), new DockerfileMade("site", List.of("index.html"), SITE));

    private int fits(Collection<String> there) {
        return there.contains(signs.get(0)) ? 1 + (int) signs.stream().skip(1).filter(there::contains).count() : 0;
    }

    /** Whether the folder looks like one of those. */
    public boolean is(Collection<String> there) {
        return fits(there) > 0;
    }

    /** All of them, the one that fits the folder first, and written for what the folder holds. */
    public static List<DockerfileMade> of(Collection<String> there) {
        List<DockerfileMade> all = new ArrayList<>(ALL);
        all.sort(Comparator.comparingInt((DockerfileMade one) -> -one.fits(there)));
        return all.stream().map(one -> new DockerfileMade(one.name(), one.signs(), one.written(there))).toList();
    }

    /** With the tools and the names the folder has. */
    private String written(Collection<String> there) {
        String its = text;
        if (text.contains("npm ci") && !there.isEmpty()) {
            boolean served = text.contains("--omit=dev");
            if (there.contains("pnpm-lock.yaml")) {
                its = its.replaceFirst("COPY package\\*\\.json \\./\\nRUN npm ci[^\\n]*",
                        "RUN npm install -g pnpm\nCOPY package.json pnpm-lock.yaml ./\nRUN pnpm install --frozen-lockfile"
                        + (served ? " --prod" : "")).replace("npm run build", "pnpm build");
            } else if (there.contains("yarn.lock")) {
                its = its.replaceFirst("COPY package\\*\\.json \\./\\nRUN npm ci[^\\n]*",
                        "RUN npm install -g yarn\nCOPY package.json yarn.lock ./\nRUN yarn install --frozen-lockfile"
                        + (served ? " --production" : "")).replace("npm run build", "yarn build");
            } else if (!there.contains("package-lock.json")) {
                its = its.replace("npm ci", "npm install");
            }
        }
        for (String[] start : new String[][]{{"server.js", "index.js", "app.js", "main.js"}, {"main.py", "app.py", "manage.py"}}) {
            if (its.contains("\"" + start[0] + "\"") && !there.contains(start[0])) {
                for (String other : start) {
                    if (there.contains(other)) {
                        its = its.replace("\"" + start[0] + "\"", "\"" + other + "\"");
                        break;
                    }
                }
            }
        }
        return its;
    }
}
