package com.kubo.ui.github.file;

import java.util.LinkedHashMap;
import java.util.Map;

/** Invented files of git of an invented shop, for the pictures. */
public final class LineSample {

    private static final String IGNORE = """
            # node
            node_modules/
            dist/
            *.log
            coverage/

            # what only this server knows
            .env
            !.env.example
            uploads/*
            config/local.json
            .idea/
            .vscode/
            *.swp
            .DS_Store
            dist/
            """;
    private static final String ATTRIBUTES = """
            * text=auto
            *.sh text eol=lf
            *.bat text eol=crlf
            *.psd filter=lfs diff=lfs merge=lfs -text
            *.png binary
            package-lock.json linguist-generated -diff
            """;
    private static final String OWNERS = """
            * @nell
            /src/ @acme/shop
            /src/pay.js @alex @acme/money
            /.github/ alex@example.com
            /docs/
            """;
    private static final String SETTINGS = """
            [core]
            \trepositoryformatversion = 0
            \tfilemode = true
            \tbare = false
            [remote "origin"]
            \turl = git@github.com:acme/shop-api.git
            \tfetch = +refs/heads/*:refs/remotes/origin/*
            [remote "backup"]
            \turl = http://git.example.com/acme/shop-api.git
            \tfetch = +refs/heads/*:refs/remotes/backup/*
            [branch "main"]
            \tremote = origin
            \tmerge = refs/heads/main
            [branch "checkout-v2"]
            \tremote = origin
            \tmerge = refs/heads/checkout
            [user]
            \tname = Nell
            \temail = nell@example.com
            [pull]
            \trebase = true
            """;
    private static final String ACCOUNT = """
            [user]
            \tname = deploy
            \temail = deploy@example.com
            [init]
            \tdefaultBranch = main
            [credential]
            \thelper = store
            [safe]
            \tdirectory = *
            [alias]
            \tst = status --short
            """;
    private static final String MODULES = """
            [submodule "theme"]
            \tpath = web/theme
            \turl = https://github.com/acme/theme.git
            \tbranch = main
            [submodule "proto"]
            \tpath = proto
            \turl = git@github.com:acme/proto.git
            """;
    private static final String DEPENDABOT = """
            version: 2
            updates:
              - package-ecosystem: npm
                directory: /
                schedule:
                  interval: weekly
                  day: friday
                  time: "06:00"
                open-pull-requests-limit: 3
                groups:
                  npm:
                    patterns: ["*"]
              - package-ecosystem: docker
                directories: [/, /worker]
                schedule:
                  interval: monthly
              - package-ecosystem: pip
                directory: /figures
                schedule:
                  intervall: daily
            """;
    private static final String LISTING = """
            true
            @@followed
            .env.example
            .gitattributes
            .github/CODEOWNERS
            .github/dependabot.yml
            .github/workflows/deploy.yml
            .gitignore
            Dockerfile
            README.md
            api.log
            compose.yml
            deploy.sh
            docs/setup.md
            figures/requirements.txt
            package-lock.json
            package.json
            src/app.js
            src/cart.js
            src/pay.js
            web/logo.png
            web/shop.psd
            worker/Dockerfile
            @@new
            deploy_key.pem
            notes.txt
            @@held
            .env
            .vscode/
            debug.log
            dist/
            node_modules/
            worker/node_modules/
            uploads/
            @@branches
            main
            checkout-v2
            origin/main
            @@origin
            git@github.com:acme/shop-api.git
            """;

    private LineSample() {
    }

    public static Map<String, String> files() {
        Map<String, String> all = new LinkedHashMap<>();
        all.put("/srv/shop/.gitignore", IGNORE);
        all.put("/srv/shop/web/.gitignore", "");
        all.put("/srv/shop/.gitattributes", ATTRIBUTES);
        all.put("/srv/shop/.github/CODEOWNERS", OWNERS);
        all.put("/srv/shop/.git/config", SETTINGS);
        all.put("/srv/shop/.gitmodules", MODULES);
        all.put("/srv/shop/.github/dependabot.yml", DEPENDABOT);
        all.put("/home/deploy/.gitconfig", ACCOUNT);
        all.put("$", LISTING);
        return all;
    }
}
