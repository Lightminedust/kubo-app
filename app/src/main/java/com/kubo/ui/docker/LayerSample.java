package com.kubo.ui.docker;

import java.util.LinkedHashMap;
import java.util.Map;

/** Invented Dockerfiles and what stands beside them, for the pictures. */
public final class LayerSample {

    private static final String API = """
            # syntax=docker/dockerfile:1
            FROM node:26-alpine AS deps
            WORKDIR /app
            COPY package.json package-lock.json ./
            RUN npm ci

            FROM deps AS build
            COPY . .
            RUN npm run build && npm prune --omit=dev

            FROM node:26-alpine
            WORKDIR /app
            ENV NODE_ENV=production
            ENV PORT=3000 LOG_LEVEL=info
            RUN apk add --no-cache curl tini
            COPY --from=build --chown=node:node /app/node_modules ./node_modules
            COPY --from=build --chown=node:node /app/dist ./dist
            COPY config/ ./config/
            VOLUME /app/uploads
            EXPOSE 3000 9229
            USER node
            HEALTHCHECK --interval=30s --timeout=3s CMD wget -qO- http://127.0.0.1:3000/health || exit 1
            ENTRYPOINT ["tini", "--"]
            CMD ["node", "dist/server.js"]
            """;
    private static final String WORKER = """
            FROM python
            MAINTAINER alex@example.com
            ENV API_TOKEN=tok-example-4821
            RUN cd /opt
            COPY . /app
            WORKDIR /app
            RUN apt-get update
            RUN apt-get install gcc libpq-dev
            RUN pip install -r requirements.txt
            COPY settings.ini /etc/worker/
            EXPSE 8000
            CMD python worker.py
            """;
    private static final String SITE = """
            FROM nginx:1.30-alpine
            COPY . /usr/share/nginx/html
            EXPOSE 80
            """;

    private LayerSample() {
    }

    /** What is in each file, by its path. */
    public static Map<String, String> files() {
        Map<String, String> all = new LinkedHashMap<>();
        all.put("/srv/shop/api/Dockerfile", API);
        all.put("/srv/shop/api/.dockerignore", ".git\nnode_modules\n.env\n*.log\ndist\n");
        for (String name : new String[]{".env", ".git", "README.md", "config", "node_modules", "package-lock.json", "package.json", "public", "src",
                "tsconfig.json"}) {
            all.put("/srv/shop/api/" + name, "");
        }
        all.put("/srv/figures/worker/Dockerfile", WORKER);
        for (String name : new String[]{".env", ".git", "requirements.txt", "worker.py", "models"}) {
            all.put("/srv/figures/worker/" + name, "");
        }
        all.put("/srv/notes/web/Dockerfile", SITE);
        for (String name : new String[]{"index.html", "style.css", "pictures"}) {
            all.put("/srv/notes/web/" + name, "");
        }
        all.put("/srv/new/Dockerfile", "");
        for (String name : new String[]{"package.json", "server.js", "yarn.lock", "node_modules"}) {
            all.put("/srv/new/" + name, "");
        }
        return all;
    }
}
