package com.kubo.ui.github.file;

import java.util.LinkedHashMap;
import java.util.Map;

/** Invented workflows of an invented shop, for the pictures. */
public final class FlowSample {

    private static final String DEPLOY = """
            name: deploy

            on:
              push:
                branches: [main]
                paths-ignore: ["**.md"]
              pull_request:
              workflow_dispatch:

            permissions:
              contents: read
              packages: write

            concurrency:
              group: deploy-${{ github.ref }}
              cancel-in-progress: true

            jobs:
              test:
                runs-on: ubuntu-latest
                timeout-minutes: 15
                strategy:
                  matrix:
                    node: [20, 22, 24]
                services:
                  postgres:
                    image: postgres:17
                    env:
                      POSTGRES_PASSWORD: test
                    ports: ["5432:5432"]
                steps:
                  - uses: actions/checkout@v7
                  - uses: actions/setup-node@v7
                    with:
                      node-version: ${{ matrix.node }}
                      cache: npm
                  - run: npm ci
                  - name: the tests, with a real database
                    run: |
                      npm run lint
                      npm test -- --reporter=dot
                    env:
                      DATABASE_URL: postgres://postgres:test@localhost:5432/postgres
                  - uses: actions/upload-artifact@v7
                    if: failure()
                    with:
                      name: report-${{ matrix.node }}
                      path: report/

              image:
                needs: test
                if: github.ref == 'refs/heads/main'
                runs-on: ubuntu-latest
                timeout-minutes: 30
                steps:
                  - uses: actions/checkout@v7
                  - uses: docker/setup-buildx-action@v4
                  - uses: docker/login-action@v4
                    with:
                      registry: ghcr.io
                      username: ${{ github.actor }}
                      password: ${{ secrets.GITHUB_TOKEN }}
                  - uses: docker/build-push-action@v7
                    with:
                      context: .
                      push: true
                      tags: ghcr.io/acme/shop-api:latest
                      cache-from: type=gha
                      cache-to: type=gha,mode=max

              server:
                needs: [test, image]
                runs-on: ubuntu-latest
                environment: production
                steps:
                  - name: update the shop
                    uses: appleboy/ssh-action@v1
                    with:
                      host: ${{ secrets.SSH_HOST }}
                      username: deploy
                      key: ${{ secrets.SSH_KEY }}
                      script: |
                        cd /srv/shop
                        docker compose pull
                        docker compose up -d
                  - name: tell the team
                    if: always()
                    run: curl -d "shop is ${{ job.status }}" "${{ secrets.CHAT_URL }}"
            """;

    private static final String OLD = """
            name: ci
            on:
              pull_request_target:
              schedule:
                - cron: "0 26 * * *"
            permissions: write-all
            jobs:
              build:
                runs-on: ubuntu-20.04
                steps:
                  - uses: actions/checkout@v2
                    with:
                      ref: ${{ github.event.pull_request.head.sha }}
                  - uses: actions/cache@v2
                    with:
                      pat: ~/.npm
                      key: npm
                  - run: echo "building ${{ github.event.pull_request.title }}"
                  - run: echo "::set-output name=version::1.4"
                    id: version
                  - uses: actions/upload-artifact@v3
                    with:
                      name: site
                      path: dist
              publish:
                need: build
                runs-on: ubuntu-latest
                steps:
                  - uses: someone/publish-action@master
                    with:
                      version: ${{ needs.build.outputs.version }}
            """;

    private static final String NIGHTLY = """
            name: nightly
            on:
              schedule:
                - cron: "30 2 * * 1-5"
                  timezone: Europe/Paris
            permissions:
              contents: read
            jobs:
              links:
                runs-on: ubuntu-slim
                timeout-minutes: 10
                steps:
                  - uses: actions/checkout@v7
                  - run: ./scripts/check-links.sh
            """;

    private static final String LISTING = """
            true
            @@followed
            .env.example
            .github/workflows/deploy.yml
            .gitignore
            Dockerfile
            README.md
            compose.yml
            package.json
            package-lock.json
            src/app.js
            src/cart.js
            src/pay.js
            @@new
            notes.txt
            @@held
            node_modules/
            dist/
            .env
            api.log
            @@branches
            main
            checkout-v2
            origin/main
            origin/hotfix
            @@origin
            git@github.com:acme/shop-api.git
            """;

    private FlowSample() {
    }

    /** One with twelve jobs, as a project that is given to others has. */
    private static String release() {
        StringBuilder text = new StringBuilder("""
                name: release
                on:
                  push:
                    tags: ["v*"]
                  workflow_dispatch:
                    inputs:
                      channel:
                        description: which channel
                        type: choice
                        options: [stable, beta]
                permissions:
                  contents: write
                  packages: write
                  id-token: write
                jobs:
                  prepare:
                    runs-on: ubuntu-latest
                    steps:
                      - uses: actions/checkout@v7
                      - run: ./scripts/version.sh
                """);
        for (String one : new String[]{"linux:ubuntu-latest", "linux-arm:ubuntu-24.04-arm", "windows:windows-latest", "macos:macos-latest"}) {
            String[] its = one.split(":");
            text.append("  ").append(its[0]).append(":\n    needs: prepare\n    runs-on: ").append(its[1]).append('\n').append("""
                    steps:
                      - uses: actions/checkout@v7
                      - uses: actions/setup-java@v6
                        with:
                          distribution: temurin
                          java-version: 21
                      - run: ./gradlew package
                      - run: ./gradlew test
                      - name: sign it
                        run: ./scripts/sign.sh
                        env:
                          KEY: ${{ secrets.SIGNING_KEY }}
                      - uses: actions/upload-artifact@v7
                        with:
                          name: package
                          path: build/out
                    """.indent(4));
        }
        text.append("""
                  image:
                    needs: linux
                    runs-on: ubuntu-latest
                    steps:
                      - uses: docker/build-push-action@v7
                        with:
                          push: true
                          tags: ghcr.io/acme/tool:latest
                  try-it:
                    needs: [linux, linux-arm, windows, macos]
                    runs-on: ubuntu-latest
                    steps:
                      - uses: actions/download-artifact@v8
                      - run: ./scripts/smoke.sh
                  notes:
                    needs: prepare
                    runs-on: ubuntu-slim
                    steps:
                      - run: ./scripts/notes.sh
                  publish:
                    needs: [try-it, image, notes]
                    runs-on: ubuntu-latest
                    environment: production
                    steps:
                      - uses: actions/download-artifact@v8
                      - uses: softprops/action-gh-release@v3
                        with:
                          files: "**/*.zip"
                      - run: ./scripts/announce.sh
                        env:
                          HOOK: ${{ secrets.CHAT_URL }}
                """);
        return text.toString();
    }

    public static Map<String, String> files() {
        Map<String, String> all = new LinkedHashMap<>();
        String folder = "/srv/shop/.github/workflows/";
        all.put(folder + "deploy.yml", DEPLOY);
        all.put(folder + "old.yml", OLD);
        all.put(folder + "nightly.yml", NIGHTLY);
        all.put(folder + "release.yml", release());
        all.put(folder + "new.yml", "");
        all.put("$", LISTING);
        return all;
    }
}
