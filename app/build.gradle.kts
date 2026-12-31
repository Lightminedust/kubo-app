plugins {
    application
    jacoco
    alias(libs.plugins.javafx)
}

repositories {
    mavenCentral()
}

// The version stamped on the packaged app and its installers. It lives in gradle.properties so there is one
// place to bump at release time; -PappVersion=... still overrides it for a one-off build.
// Windows installers need a plain numeric version (major.minor.patch); jpackage rejects anything else.
val appVersion = project.property("appVersion") as String
version = appVersion

dependencies {
    implementation(libs.sshj)
    implementation(libs.jackson.databind)
    // Reads YAML into the same tree as JSON, for the structured view of compose files and manifests.
    implementation(libs.jackson.yaml)
    implementation(libs.commons.compress)
    // Argon2id and HMAC for PuTTY .ppk files; the same jar sshj already brings.
    implementation(libs.bcprov)
    runtimeOnly(libs.slf4j.simple)
}

testing {
    suites {
        val test by getting(JvmTestSuite::class) {
            useJUnitJupiter("6.0.1")
        }

        // Real SSH round trips against a server started inside the test (Apache MINA SSHD).
        register<JvmTestSuite>("integrationTest") {
            useJUnitJupiter("6.0.1")
            dependencies {
                implementation(project())
                implementation(libs.sshd.core)
                runtimeOnly(libs.slf4j.simple)
            }
            targets {
                all {
                    testTask.configure {
                        shouldRunAfter(tasks.named("test"))
                    }
                }
            }
        }
    }
}

tasks.named("check") {
    dependsOn(testing.suites.named("integrationTest"))
}

// End to end on real servers: Kubo's own windows, driven against two throwaway Debian servers in Docker. It needs
// Docker and a screen and takes a few minutes, so it is not part of check: run it before a release.
val serverTest by sourceSets.creating {
    compileClasspath += sourceSets.main.get().runtimeClasspath
    // The road that can be cut, which the tests of the connection use too.
    compileClasspath += testing.suites.named<JvmTestSuite>("integrationTest").get().sources.output
    runtimeClasspath += output + compileClasspath
}

tasks.register<JavaExec>("serverTest") {
    group = "verification"
    description = "Links two throwaway Docker servers through Kubo's windows, sends files both ways, then removes " +
        "the link. Pictures and result.txt in build/reports/server-test. -PkeepServers leaves the servers up."
    classpath = serverTest.runtimeClasspath
    mainClass = "com.kubo.ui.files.LinksEndToEnd"
    val reports = layout.buildDirectory.dir("reports/server-test")
    val home = layout.buildDirectory.dir("server-test/home")
    args(reports.get().asFile.absolutePath, file("src/serverTest/docker").absolutePath)
    // Its own home folder: sessions, known hosts and logs of the test never mix with the ones of whoever runs it.
    systemProperty("user.home", home.get().asFile.absolutePath)
    systemProperty("kubo.language", "en")
    systemProperty("kubo.keepServers", project.hasProperty("keepServers").toString())
    doFirst {
        delete(reports, home)
        home.get().asFile.mkdirs()
    }
}

tasks.register<JavaExec>("archiveTest") {
    group = "verification"
    description = "Archives on a throwaway Docker server: listed, read, extracted, packed and installed for, then " +
        "the same through the Files screen. Pictures and result.txt in build/reports/archive-test."
    classpath = serverTest.runtimeClasspath
    mainClass = "com.kubo.ui.files.ArchivesOnServer"
    val reports = layout.buildDirectory.dir("reports/archive-test")
    val home = layout.buildDirectory.dir("archive-test/home")
    args(reports.get().asFile.absolutePath, file("src/serverTest/docker").absolutePath)
    systemProperty("user.home", home.get().asFile.absolutePath)
    systemProperty("kubo.language", "en")
    systemProperty("kubo.keepServers", project.hasProperty("keepServers").toString())
    doFirst {
        delete(reports, home)
        home.get().asFile.mkdirs()
    }
}

tasks.register<JavaExec>("confTest") {
    group = "verification"
    description = "Configuration files on a throwaway Docker server with nginx and sshd: checked, enabled, a change " +
        "refused and put back, one applied, an sshd lockout told, then the same through the editor's workbench. " +
        "Pictures and result.txt in build/reports/conf-test."
    classpath = serverTest.runtimeClasspath
    mainClass = "com.kubo.ui.files.ConfsOnServer"
    val reports = layout.buildDirectory.dir("reports/conf-test")
    val home = layout.buildDirectory.dir("conf-test/home")
    args(reports.get().asFile.absolutePath, file("src/serverTest/docker").absolutePath)
    systemProperty("user.home", home.get().asFile.absolutePath)
    systemProperty("kubo.language", "en")
    systemProperty("kubo.keepServers", project.hasProperty("keepServers").toString())
    doFirst {
        delete(reports, home)
        home.get().asFile.mkdirs()
    }
}

tasks.register<JavaExec>("dataTest") {
    group = "verification"
    description = "Databases on a throwaway Docker server: PostgreSQL and MariaDB installed on it, PostgreSQL, " +
        "MySQL and Redis in containers. Found, read, a queue of locks undone, tables cleaned, measures turned on, " +
        "copies saved. result.txt in build/reports/data-test. -PkeepServers leaves the servers up."
    classpath = serverTest.runtimeClasspath
    mainClass = "com.kubo.ui.files.DataOnServer"
    val reports = layout.buildDirectory.dir("reports/data-test")
    val home = layout.buildDirectory.dir("data-test/home")
    args(reports.get().asFile.absolutePath, file("src/serverTest/docker-data").absolutePath)
    systemProperty("user.home", home.get().asFile.absolutePath)
    systemProperty("kubo.language", "en")
    systemProperty("kubo.keepServers", project.hasProperty("keepServers").toString())
    doFirst {
        delete(reports, home)
        home.get().asFile.mkdirs()
    }
}

tasks.register<JavaExec>("appsTest") {
    group = "verification"
    description = "The apps screen on a throwaway Docker server with PM2, supervisor and nginx, which is restarted on the " +
        "way: read with and without root, scaled, saved, started at boot, lost and found again, installed. Pictures " +
        "and result.txt in build/reports/apps-test. -Plang=fr for the French words, -Pvm=user@host -PvmPassword=... " +
        "for a virtual machine instead."
    classpath = serverTest.runtimeClasspath
    mainClass = "com.kubo.ui.apps.AppsOnServer"
    val reports = layout.buildDirectory.dir("reports/apps-test")
    val home = layout.buildDirectory.dir("apps-test/home")
    args(reports.get().asFile.absolutePath, file("src/serverTest/docker-apps").absolutePath,
        (project.findProperty("vm") ?: "").toString(), (project.findProperty("vmPassword") ?: "").toString())
    systemProperty("user.home", home.get().asFile.absolutePath)
    systemProperty("kubo.language", (project.findProperty("lang") ?: "en").toString())
    systemProperty("kubo.keepServers", project.hasProperty("keepServers").toString())
    doFirst {
        delete(reports, home)
        home.get().asFile.mkdirs()
    }
}

tasks.register<JavaExec>("lineTest") {
    group = "verification"
    description = "Kubo's windows while the line to a throwaway Docker server goes silent, breaks, comes back and is given " +
        "up. Two parts at once, pictures and result.txt of each in build/reports/line-test. -Plang=fr for the French " +
        "words, -Pvm=user@host -PvmPassword=... to do it to a virtual machine instead, and start it again."
    classpath = serverTest.runtimeClasspath
    mainClass = "com.kubo.ui.scope.LineOnServer"
    val reports = layout.buildDirectory.dir("reports/line-test")
    val home = layout.buildDirectory.dir("line-test/home")
    args(reports.get().asFile.absolutePath, file("src/serverTest/docker-tasks").absolutePath,
        (project.findProperty("vm") ?: "").toString(), (project.findProperty("vmPassword") ?: "").toString())
    systemProperty("user.home", home.get().asFile.absolutePath)
    systemProperty("kubo.language", (project.findProperty("lang") ?: "en").toString())
    systemProperty("kubo.keepServers", project.hasProperty("keepServers").toString())
    doFirst {
        delete(reports, home)
        home.get().asFile.mkdirs()
    }
}

tasks.register<JavaExec>("tasksTest") {
    group = "verification"
    description = "The tasks screen on a throwaway Docker server with cron, timers and a journal: read with and without " +
        "root, set right, run now, added, held back, given other hours, deleted, with cron stopped and nothing kept. " +
        "Three parts at once, pictures and result.txt of each in build/reports/tasks-test. -Plang=fr for the French words."
    classpath = serverTest.runtimeClasspath
    mainClass = "com.kubo.ui.tasks.TasksOnServer"
    val reports = layout.buildDirectory.dir("reports/tasks-test")
    val home = layout.buildDirectory.dir("tasks-test/home")
    args(reports.get().asFile.absolutePath, file("src/serverTest/docker-tasks").absolutePath)
    systemProperty("user.home", home.get().asFile.absolutePath)
    systemProperty("kubo.language", (project.findProperty("lang") ?: "en").toString())
    systemProperty("kubo.keepServers", project.hasProperty("keepServers").toString())
    doFirst {
        delete(reports, home)
        home.get().asFile.mkdirs()
    }
}

tasks.register<JavaExec>("githubTest") {
    group = "verification"
    description = "The github screen on a throwaway Docker server where GitHub is a folder and gh a script: " +
        "signed in, committed in part, taken back, pushed, pulled, refused. Pictures and result.txt in " +
        "build/reports/github-test. -Plang=fr for the French words."
    classpath = serverTest.runtimeClasspath
    mainClass = "com.kubo.ui.github.GitHubOnServer"
    val reports = layout.buildDirectory.dir("reports/github-test")
    val home = layout.buildDirectory.dir("github-test/home")
    args(reports.get().asFile.absolutePath, file("src/serverTest/docker-github").absolutePath)
    systemProperty("user.home", home.get().asFile.absolutePath)
    systemProperty("kubo.language", (project.findProperty("lang") ?: "en").toString())
    systemProperty("kubo.keepServers", project.hasProperty("keepServers").toString())
    doFirst {
        delete(reports, home)
        home.get().asFile.mkdirs()
    }
}

tasks.register<JavaExec>("keysTest") {
    group = "verification"
    description = "The keys screen on a throwaway Docker server: rights taken and put back, a key tried, made and locked, " +
        "a token taken out of an address. Pictures and result.txt in build/reports/keys-test. -Plang=fr for the French words."
    classpath = serverTest.runtimeClasspath
    mainClass = "com.kubo.ui.secrets.KeysOnServer"
    val reports = layout.buildDirectory.dir("reports/keys-test")
    val home = layout.buildDirectory.dir("keys-test/home")
    args(reports.get().asFile.absolutePath, file("src/serverTest/docker-keys").absolutePath)
    systemProperty("user.home", home.get().asFile.absolutePath)
    systemProperty("kubo.language", (project.findProperty("lang") ?: "en").toString())
    systemProperty("kubo.keepServers", project.hasProperty("keepServers").toString())
    doFirst {
        delete(reports, home)
        home.get().asFile.mkdirs()
    }
}

tasks.register<JavaExec>("gitFilesTest") {
    group = "verification"
    description = "The files of git and GitHub in the editor, on a throwaway Docker server: workflows, .gitignore, settings and Dependabot " +
        "drawn, changed and saved with nothing else touched. Pictures and result.txt in build/reports/git-files-test. " +
        "-Plang=fr for the French words."
    classpath = serverTest.runtimeClasspath
    mainClass = "com.kubo.ui.github.GitFilesOnServer"
    val reports = layout.buildDirectory.dir("reports/git-files-test")
    val home = layout.buildDirectory.dir("git-files-test/home")
    args(reports.get().asFile.absolutePath, file("src/serverTest/docker-github").absolutePath)
    systemProperty("user.home", home.get().asFile.absolutePath)
    systemProperty("kubo.language", (project.findProperty("lang") ?: "en").toString())
    systemProperty("kubo.keepServers", project.hasProperty("keepServers").toString())
    doFirst {
        delete(reports, home)
        home.get().asFile.mkdirs()
    }
}

tasks.register<JavaExec>("cloneTest") {
    group = "verification"
    description = "Files and the editor inside cloned repositories, on a throwaway Docker server: what changed in the tree, " +
        "committed, pushed, pulled, who wrote a line, old versions. Pictures and result.txt in build/reports/clone-test. " +
        "-Plang=fr for the French words."
    classpath = serverTest.runtimeClasspath
    mainClass = "com.kubo.ui.files.CloneOnServer"
    val reports = layout.buildDirectory.dir("reports/clone-test")
    val home = layout.buildDirectory.dir("clone-test/home")
    args(reports.get().asFile.absolutePath, file("src/serverTest/docker-github").absolutePath)
    systemProperty("user.home", home.get().asFile.absolutePath)
    systemProperty("kubo.language", (project.findProperty("lang") ?: "en").toString())
    systemProperty("kubo.keepServers", project.hasProperty("keepServers").toString())
    doFirst {
        delete(reports, home)
        home.get().asFile.mkdirs()
    }
}

tasks.register<JavaExec>("servicesTest") {
    group = "verification"
    description = "The services screen on throwaway Docker servers: why each does not run, its cure, and all that can be " +
        "done to one. Three parts at once, pictures and result.txt of each in build/reports/services-test. -Plang=fr for " +
        "the French words."
    classpath = serverTest.runtimeClasspath
    mainClass = "com.kubo.ui.services.ServicesOnServer"
    val reports = layout.buildDirectory.dir("reports/services-test")
    val home = layout.buildDirectory.dir("services-test/home")
    args(reports.get().asFile.absolutePath, file("src/serverTest/docker-services").absolutePath)
    systemProperty("user.home", home.get().asFile.absolutePath)
    systemProperty("kubo.language", (project.findProperty("lang") ?: "en").toString())
    systemProperty("kubo.keepServers", project.hasProperty("keepServers").toString())
    doFirst {
        delete(reports, home)
        home.get().asFile.mkdirs()
    }
}

tasks.register<JavaExec>("logsTest") {
    group = "verification"
    description = "The logs of a throwaway Docker server: what is done told in words, older sessions found by the day, a word or what was " +
        "touched, written to a file, let go of. Pictures and result.txt in build/reports/logs-test. -Plang=fr for the French words."
    classpath = serverTest.runtimeClasspath
    mainClass = "com.kubo.ui.logs.LogsOnServer"
    val reports = layout.buildDirectory.dir("reports/logs-test")
    val home = layout.buildDirectory.dir("logs-test/home")
    args(reports.get().asFile.absolutePath, file("src/serverTest/docker-services").absolutePath)
    systemProperty("user.home", home.get().asFile.absolutePath)
    systemProperty("kubo.language", (project.findProperty("lang") ?: "en").toString())
    systemProperty("kubo.keepServers", project.hasProperty("keepServers").toString())
    doFirst {
        delete(reports, home)
        home.get().asFile.mkdirs()
    }
}

tasks.register<JavaExec>("toolsTest") {
    group = "verification"
    description = "The programs Kubo works with, on a throwaway Docker server that lacks them: which are of use there and why, what they take, " +
        "installed on a click. Pictures and result.txt in build/reports/tools-test. -Plang=fr for the French words."
    classpath = serverTest.runtimeClasspath
    mainClass = "com.kubo.ui.tools.ToolsOnServer"
    val reports = layout.buildDirectory.dir("reports/tools-test")
    val home = layout.buildDirectory.dir("tools-test/home")
    args(reports.get().asFile.absolutePath, file("src/serverTest/docker-packages").absolutePath)
    systemProperty("user.home", home.get().asFile.absolutePath)
    systemProperty("kubo.language", (project.findProperty("lang") ?: "en").toString())
    systemProperty("kubo.keepServers", project.hasProperty("keepServers").toString())
    doFirst {
        delete(reports, home)
        home.get().asFile.mkdirs()
    }
}

tasks.register<JavaExec>("serverPageTest") {
    group = "verification"
    description = "The page the main window opens on, on a throwaway Docker server: who uses it, what is wrong and its cure, " +
        "what a disk could be rid of, the shell. Pictures and result.txt in build/reports/server-page-test. -Plang=fr for " +
        "the French words."
    classpath = serverTest.runtimeClasspath
    mainClass = "com.kubo.ui.server.ServerOnServer"
    val reports = layout.buildDirectory.dir("reports/server-page-test")
    val home = layout.buildDirectory.dir("server-page-test/home")
    args(reports.get().asFile.absolutePath, file("src/serverTest/docker-services").absolutePath)
    systemProperty("user.home", home.get().asFile.absolutePath)
    systemProperty("kubo.language", (project.findProperty("lang") ?: "en").toString())
    systemProperty("kubo.keepServers", project.hasProperty("keepServers").toString())
    doFirst {
        delete(reports, home)
        home.get().asFile.mkdirs()
    }
}

tasks.register<JavaExec>("homeTest") {
    group = "verification"
    description = "The home of a server in the main window, on throwaway Docker servers: what each tile says against what the server says, " +
        "every tile opens its screen and every thing on it opens on itself, the page behind them, the shell, what broke meanwhile and the " +
        "keys. Two parts at once, pictures and result.txt of each in build/reports/home-test. -Plang=fr for the French words."
    classpath = serverTest.runtimeClasspath
    mainClass = "com.kubo.ui.home.HomeOnServer"
    val reports = layout.buildDirectory.dir("reports/home-test")
    val home = layout.buildDirectory.dir("home-test/home")
    args(reports.get().asFile.absolutePath, file("src/serverTest").absolutePath)
    systemProperty("user.home", home.get().asFile.absolutePath)
    systemProperty("kubo.language", (project.findProperty("lang") ?: "en").toString())
    systemProperty("kubo.keepServers", project.hasProperty("keepServers").toString())
    doFirst {
        delete(reports, home)
    }
}

tasks.register<JavaExec>("closeTest") {
    group = "verification"
    description = "Every screen of a server closed again at any moment, on throwaway Docker servers: Kubo writes nothing of the readings it " +
        "stopped itself, the line is the same one and nothing goes on on the server. Two parts at once, result.txt of each in " +
        "build/reports/close-test."
    classpath = serverTest.runtimeClasspath
    mainClass = "com.kubo.ui.scope.ClosedOnServer"
    val reports = layout.buildDirectory.dir("reports/close-test")
    val home = layout.buildDirectory.dir("close-test/home")
    args(reports.get().asFile.absolutePath, file("src/serverTest").absolutePath)
    systemProperty("user.home", home.get().asFile.absolutePath)
    systemProperty("kubo.language", (project.findProperty("lang") ?: "en").toString())
    systemProperty("kubo.keepServers", project.hasProperty("keepServers").toString())
    doFirst {
        delete(reports, home)
    }
}

tasks.register<JavaExec>("connectionTest") {
    group = "verification"
    description = "The first screen on throwaway SSH servers: a pasted command, an unknown key, a wrong password, a key made there, a " +
        "server that only takes keys, one whose key changed, one behind another, one that is silent. Pictures and result.txt in " +
        "build/reports/connection-test. -Plang=fr for the French words."
    classpath = serverTest.runtimeClasspath
    mainClass = "com.kubo.ui.connection.WayOnServer"
    val reports = layout.buildDirectory.dir("reports/connection-test")
    val home = layout.buildDirectory.dir("connection-test/home")
    args(reports.get().asFile.absolutePath, file("src/serverTest/docker").absolutePath)
    systemProperty("user.home", home.get().asFile.absolutePath)
    systemProperty("kubo.language", (project.findProperty("lang") ?: "en").toString())
    systemProperty("kubo.keepServers", project.hasProperty("keepServers").toString())
    doFirst {
        delete(reports, home)
        home.get().asFile.mkdirs()
    }
}

tasks.register<JavaExec>("besideTest") {
    group = "verification"
    description = "Another server asked for in the middle of a session, on throwaway SSH servers: one nothing joins to the first, one its " +
        "link leads to, one a bridge names, a saved one, a second account, and the way back. Pictures and result.txt in " +
        "build/reports/beside-test. -Plang=fr for the French words."
    classpath = serverTest.runtimeClasspath
    mainClass = "com.kubo.ui.connection.BesideOnServer"
    val reports = layout.buildDirectory.dir("reports/beside-test")
    val home = layout.buildDirectory.dir("beside-test/home")
    args(reports.get().asFile.absolutePath, file("src/serverTest/docker").absolutePath)
    systemProperty("user.home", home.get().asFile.absolutePath)
    systemProperty("kubo.language", (project.findProperty("lang") ?: "en").toString())
    systemProperty("kubo.keepServers", project.hasProperty("keepServers").toString())
    doFirst {
        delete(reports, home)
        home.get().asFile.mkdirs()
    }
}

tasks.register<JavaExec>("dockerTest") {
    group = "verification"
    description = "The Docker screen on throwaway servers that each run their own Docker: what is read, what is changed in place, " +
        "versions and data, whole stacks, a stack by its file. Five parts at once, pictures and result.txt of each in " +
        "build/reports/docker-test. -Plang=fr for the French words."
    classpath = serverTest.runtimeClasspath
    mainClass = "com.kubo.ui.docker.DockerOnServer"
    val reports = layout.buildDirectory.dir("reports/docker-test")
    val home = layout.buildDirectory.dir("docker-test/home")
    args(reports.get().asFile.absolutePath, file("src/serverTest/docker-docker").absolutePath)
    systemProperty("user.home", home.get().asFile.absolutePath)
    systemProperty("kubo.language", (project.findProperty("lang") ?: "en").toString())
    systemProperty("kubo.keepServers", project.hasProperty("keepServers").toString())
    doFirst {
        delete(reports, home)
    }
}

tasks.register<JavaExec>("wiringTest") {
    group = "verification"
    description = "The editor of the networks on throwaway servers that each run their own Docker and firewall: closed and open networks, " +
        "who is on them, ports and who comes in, what fails or is cut is put back, a network others were made on that goes, all of it " +
        "by hand in the window, the same ports behind firewalld instead of ufw, and ports opened for a time behind each. Eight parts at once, pictures and result.txt of each in " +
        "build/reports/wiring-test. -Plang=fr for the French words."
    classpath = serverTest.runtimeClasspath
    mainClass = "com.kubo.wiring.WiringOnServer"
    val reports = layout.buildDirectory.dir("reports/wiring-test")
    val home = layout.buildDirectory.dir("wiring-test/home")
    args(reports.get().asFile.absolutePath, file("src/serverTest/docker-docker").absolutePath)
    systemProperty("user.home", home.get().asFile.absolutePath)
    systemProperty("kubo.language", (project.findProperty("lang") ?: "en").toString())
    systemProperty("kubo.keepServers", project.hasProperty("keepServers").toString())
    doFirst {
        delete(reports, home)
        home.get().asFile.mkdirs()
    }
}

tasks.register<JavaExec>("hereScreens") {
    group = "verification"
    description = "Every screen opened on the computer this runs on, read only, with pictures in build/reports/here-screens: they show " +
        "its own programs, addresses and files, so they are for nobody else. asked.txt has each command with how it ended. -Ponly=files,network " +
        "for some of the screens, -Plang=fr for the French words."
    classpath = serverTest.runtimeClasspath
    mainClass = "com.kubo.here.ScreensHere"
    val reports = layout.buildDirectory.dir("reports/here-screens")
    val home = layout.buildDirectory.dir("here-screens/home")
    args(reports.get().asFile.absolutePath, (project.findProperty("only") ?: "all").toString())
    systemProperty("user.home", home.get().asFile.absolutePath)
    systemProperty("kubo.language", (project.findProperty("lang") ?: "en").toString())
    doFirst {
        delete(reports, home)
        home.get().asFile.mkdirs()
    }
}

tasks.register<JavaExec>("hereTwin") {
    group = "verification"
    description = "What Kubo may do once the owner of this computer agreed: the second Kubo that has the rights, whom it answers, what it " +
        "refuses, and that it ends. Nothing asks for rights here: the second one runs with those of the first."
    classpath = serverTest.runtimeClasspath
    mainClass = "com.kubo.here.TwinHere"
}

tasks.register<JavaExec>("hereWrites") {
    group = "verification"
    description = "What Kubo changes on the Windows this runs on, checked with the programs of Windows and put back. It changes nothing " +
        "unless it is told what to try: -Pparts=task (tasks of its own), program (jq installed with winget, then removed), wall " +
        "(rules of the firewall on two ports nobody uses) and services (two that do nothing here). For the last two Windows asks its owner first."
    classpath = serverTest.runtimeClasspath
    mainClass = "com.kubo.here.WritesHere"
    val home = layout.buildDirectory.dir("here-writes/home")
    args(layout.buildDirectory.dir("reports/here-writes").get().asFile.absolutePath, (project.findProperty("parts") ?: "").toString())
    systemProperty("user.home", home.get().asFile.absolutePath)
    doFirst {
        delete(home)
        home.get().asFile.mkdirs()
    }
}

for ((name, main, what) in listOf(Triple("hereLinux", "LinuxHere", "a Linux: the real shell, the real sudo"),
        Triple("hereMac", "MacHere", "a Mac: programs that say what those of Apple say, and a real sudo"))) {
    tasks.register<JavaExec>(name) {
        group = "verification"
        description = "Kubo on the computer it runs on, as on $what, in a throwaway Docker container. result.txt in build/reports."
        classpath = serverTest.runtimeClasspath
        mainClass = "com.kubo.here.$main"
        val reports = layout.buildDirectory.dir("reports/$name")
        args(reports.get().asFile.absolutePath, file("src/serverTest/docker-here").absolutePath)
        doFirst {
            delete(reports)
            reports.get().asFile.mkdirs()
        }
    }
}

tasks.register<JavaExec>("databasesTest") {
    group = "verification"
    description = "The databases on throwaway servers that each run their own Docker: the map and who calls what, the Redis " +
        "screen with its editor, its settings and what is heard, a server that forwards no port, databases that are elsewhere, a " +
        "PostgreSQL and a MariaDB read, changed and copied, new databases made from nothing, a MongoDB of the server and a set of three that is hosted. Seven parts at once, pictures and result.txt of each in build/reports/databases-test. -Plang=fr for the French words."
    classpath = serverTest.runtimeClasspath
    mainClass = "com.kubo.ui.databases.DatabasesOnServer"
    val reports = layout.buildDirectory.dir("reports/databases-test")
    val home = layout.buildDirectory.dir("databases-test/home")
    args(reports.get().asFile.absolutePath, file("src/serverTest/docker-databases").absolutePath)
    systemProperty("user.home", home.get().asFile.absolutePath)
    systemProperty("kubo.language", (project.findProperty("lang") ?: "en").toString())
    systemProperty("kubo.keepServers", project.hasProperty("keepServers").toString())
    doFirst {
        delete(reports, home)
    }
}

tasks.register<JavaExec>("usersTest") {
    group = "verification"
    description = "The users screen on throwaway Docker servers: who can do what, who is there, keys held to less, somebody " +
        "invited, what somebody else changed. Three parts at once, pictures and result.txt of each in build/reports/users-test. " +
        "-Plang=fr for the French words."
    classpath = serverTest.runtimeClasspath
    mainClass = "com.kubo.ui.users.UsersOnServer"
    val reports = layout.buildDirectory.dir("reports/users-test")
    val home = layout.buildDirectory.dir("users-test/home")
    args(reports.get().asFile.absolutePath, file("src/serverTest/docker-users").absolutePath)
    systemProperty("user.home", home.get().asFile.absolutePath)
    systemProperty("kubo.language", (project.findProperty("lang") ?: "en").toString())
    systemProperty("kubo.keepServers", project.hasProperty("keepServers").toString())
    doFirst {
        delete(reports, home)
        home.get().asFile.mkdirs()
    }
}

tasks.register<JavaExec>("packagesTest") {
    group = "verification"
    description = "The packages screen on throwaway Docker servers whose apt works: read with and without root, " +
        "installed, put back, removed, sources and settings, a failure finished, the line cut, a restart. Four parts at " +
        "once, pictures and result.txt of each in build/reports/packages-test. -Plang=fr for the French words."
    classpath = serverTest.runtimeClasspath
    mainClass = "com.kubo.ui.packages.PackagesOnServer"
    val reports = layout.buildDirectory.dir("reports/packages-test")
    val home = layout.buildDirectory.dir("packages-test/home")
    args(reports.get().asFile.absolutePath, file("src/serverTest/docker-packages").absolutePath)
    systemProperty("user.home", home.get().asFile.absolutePath)
    systemProperty("kubo.language", (project.findProperty("lang") ?: "en").toString())
    systemProperty("kubo.keepServers", project.hasProperty("keepServers").toString())
    doFirst {
        delete(reports, home)
        home.get().asFile.mkdirs()
    }
}

tasks.register<JavaExec>("filesTest") {
    group = "verification"
    description = "The files screen on throwaway Docker servers: what each folder is for, glimpses, weights, names " +
        "narrowed as typed, going and looking, several entries at once, five hundred of them, the trash and back, with " +
        "and without root. Three parts at once, pictures and result.txt of each in build/reports/files-test. " +
        "-Plang=fr for the French words."
    classpath = serverTest.runtimeClasspath
    mainClass = "com.kubo.ui.files.FilesOnServer"
    val reports = layout.buildDirectory.dir("reports/files-test")
    val home = layout.buildDirectory.dir("files-test/home")
    args(reports.get().asFile.absolutePath, file("src/serverTest/docker-files").absolutePath)
    systemProperty("user.home", home.get().asFile.absolutePath)
    systemProperty("kubo.language", (project.findProperty("lang") ?: "en").toString())
    systemProperty("kubo.keepServers", project.hasProperty("keepServers").toString())
    doFirst {
        delete(reports, home)
        home.get().asFile.mkdirs()
    }
}

tasks.register<JavaExec>("clusterTest") {
    group = "verification"
    description = "A k3s cluster of two machines on Docker, reached through a server where only root may ask it: " +
        "read, each cause told apart, logs, copies, memory, versions, a timer, a machine emptied. result.txt in " +
        "build/reports/cluster-test. -PkeepServers leaves the servers up."
    classpath = serverTest.runtimeClasspath
    mainClass = "com.kubo.ui.files.ClusterOnServer"
    val reports = layout.buildDirectory.dir("reports/cluster-test")
    val home = layout.buildDirectory.dir("cluster-test/home")
    args(reports.get().asFile.absolutePath, file("src/serverTest/docker-data").absolutePath)
    systemProperty("user.home", home.get().asFile.absolutePath)
    systemProperty("kubo.language", "en")
    systemProperty("kubo.keepServers", project.hasProperty("keepServers").toString())
    doFirst {
        delete(reports, home)
        home.get().asFile.mkdirs()
    }
}

tasks.register<JavaExec>("machinesTest") {
    group = "verification"
    description = "Real machines under libvirt on Docker, where only root may ask it: read, measured, started, " +
        "paused, shut down, forced off, with the host or not, states kept and gone back to. result.txt in " +
        "build/reports/machines-test. -PkeepServers leaves the server up."
    classpath = serverTest.runtimeClasspath
    mainClass = "com.kubo.ui.files.MachinesOnServer"
    val reports = layout.buildDirectory.dir("reports/machines-test")
    val home = layout.buildDirectory.dir("machines-test/home")
    args(reports.get().asFile.absolutePath, file("src/serverTest/docker-vm").absolutePath)
    systemProperty("user.home", home.get().asFile.absolutePath)
    systemProperty("kubo.language", "en")
    systemProperty("kubo.keepServers", project.hasProperty("keepServers").toString())
    doFirst {
        delete(reports, home)
        home.get().asFile.mkdirs()
    }
}

tasks.register<JavaExec>("fleetTest") {
    group = "verification"
    description = "Several servers at once in Kubo's own window: one connected to, the others saved, looked at together, " +
        "answered, opened side by side, the first left. Pictures and result.txt in build/reports/fleet-test. " +
        "-Plang=fr for the French words."
    classpath = serverTest.runtimeClasspath
    mainClass = "com.kubo.ui.servers.FleetOnScreen"
    val reports = layout.buildDirectory.dir("reports/fleet-test")
    val home = layout.buildDirectory.dir("fleet-test/home")
    args(reports.get().asFile.absolutePath, file("src/serverTest/docker-data").absolutePath,
        file("src/serverTest/docker-vm").absolutePath)
    systemProperty("user.home", home.get().asFile.absolutePath)
    systemProperty("kubo.language", (project.findProperty("lang") ?: "en").toString())
    systemProperty("kubo.keepServers", project.hasProperty("keepServers").toString())
    doFirst {
        delete(reports, home)
        home.get().asFile.mkdirs()
    }
}

tasks.register<JavaExec>("containersWindowTest") {
    group = "verification"
    description = "The containers window on the servers of clusterTest and machinesTest: a door for what each has, what " +
        "fails and why, copies, a machine emptied, one paused, a state kept. Pictures and result.txt in " +
        "build/reports/containers-window-test. -Plang=fr for the French words."
    classpath = serverTest.runtimeClasspath
    mainClass = "com.kubo.ui.files.ContainersOnScreen"
    val reports = layout.buildDirectory.dir("reports/containers-window-test")
    val home = layout.buildDirectory.dir("containers-window-test/home")
    args(reports.get().asFile.absolutePath, file("src/serverTest/docker-data").absolutePath,
        file("src/serverTest/docker-vm").absolutePath)
    systemProperty("user.home", home.get().asFile.absolutePath)
    systemProperty("kubo.language", (project.findProperty("lang") ?: "en").toString())
    systemProperty("kubo.clusterOnly", project.hasProperty("clusterOnly").toString())
    systemProperty("kubo.keepServers", project.hasProperty("keepServers").toString())
    doFirst {
        delete(reports, home)
        home.get().asFile.mkdirs()
    }
}

tasks.register<JavaExec>("scriptTest") {
    group = "verification"
    description = "Shell scripts on a throwaway Docker server: checked, linted, scheduled in cron, run with an " +
        "answer and a stop, then the same through the script editor. Pictures and result.txt in " +
        "build/reports/script-test."
    classpath = serverTest.runtimeClasspath
    mainClass = "com.kubo.ui.files.ScriptsOnServer"
    val reports = layout.buildDirectory.dir("reports/script-test")
    val home = layout.buildDirectory.dir("script-test/home")
    args(reports.get().asFile.absolutePath, file("src/serverTest/docker").absolutePath)
    systemProperty("user.home", home.get().asFile.absolutePath)
    systemProperty("kubo.language", "en")
    systemProperty("kubo.keepServers", project.hasProperty("keepServers").toString())
    doFirst {
        delete(reports, home)
        home.get().asFile.mkdirs()
    }
}

// Tests read what Kubo says in English, whatever language this computer or its user picked, and have a home folder
// of their own: the real one holds the servers of whoever runs them, and their keys.
tasks.withType<Test>().configureEach {
    val home = layout.buildDirectory.dir("test-home/$name").get().asFile
    systemProperty("kubo.language", "en")
    systemProperty("user.home", home.absolutePath)
    doFirst {
        delete(home.resolve(".kubo"), home.resolve(".ssh"))
        home.mkdirs()
    }
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

javafx {
    version = "21.0.8"
    // javafx.media carries its own decoders, which is what the picture, sound and film viewer plays
    // through. It is the one module that adds native libraries of any size to the package.
    modules = listOf("javafx.controls", "javafx.swing", "javafx.media")
}

application {
    mainClass = "com.kubo.Launcher"
}

// Keep the original artwork at the repository root while packaging every size in the application jar.
sourceSets {
    main {
        resources.srcDir(rootProject.file("assets"))
        // macOS generates these for jpackage only. Keep the app jar identical across platforms.
        resources.exclude("kubo.iconset/**", "kubo.icns")
    }
}

// The running version is available in development and in every package. Package type is stamped by
// jpackage below, separately for EXE, MSI, DEB, RPM and each portable archive.
val buildInfo = tasks.register("buildInfo") {
    val output = layout.buildDirectory.dir("generated/build-info")
    inputs.property("appVersion", appVersion)
    outputs.dir(output)
    doLast {
        output.get().file("com/kubo/update/build.properties").asFile.apply {
            parentFile.mkdirs()
            writeText("version=$appVersion\n")
        }
    }
}
sourceSets.main { resources.srcDir(buildInfo) }

// Reproducible archives: no file dates, a fixed file order. The same commit gives a byte-identical app jar, so
// anyone can build it and compare its SHA-256 with the jar inside a release (see "Check a release" in the README).
tasks.withType<AbstractArchiveTask>().configureEach {
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}

// Coverage

// Screens, previews and console entry points are checked visually, not measured.
val notMeasured = listOf(
    "com/kubo/ui/**",
    "com/kubo/Launcher*",
    "com/kubo/KuboApp*",
    "com/kubo/connection/ssh/ConnectionCheck*",
)

tasks.jacocoTestReport {
    dependsOn(tasks.test, tasks.named("integrationTest"))
    executionData.setFrom(fileTree(layout.buildDirectory).include("jacoco/*.exec"))
    reports {
        xml.required = true
        html.required = true
    }
}

tasks.jacocoTestCoverageVerification {
    dependsOn(tasks.jacocoTestReport)
    executionData.setFrom(fileTree(layout.buildDirectory).include("jacoco/*.exec"))
    classDirectories.setFrom(sourceSets.main.get().output.asFileTree.matching { exclude(notMeasured) })
    violationRules {
        rule {
            limit {
                counter = "LINE"
                minimum = "0.70".toBigDecimal()
            }
        }
    }
}

tasks.named("check") {
    dependsOn(tasks.jacocoTestCoverageVerification)
}

// What jpackage is handed: the runtime jars exactly as `installDist` lays them out, Kubo's own jar included and
// readable. Nothing is renamed or stripped, so anyone can open the package and compare it with the source.
// Copied into its own folder so jpackage never sees the launch scripts installDist writes beside them.
val packageLib = tasks.register<Sync>("packageLib") {
    group = "distribution"
    description = "The runtime jars jpackage is given, unchanged."
    dependsOn(tasks.installDist)
    from(layout.buildDirectory.dir("install/app/lib"))
    into(layout.buildDirectory.dir("package-lib"))
}

// Desktop packages. Everything below comes from one application image, so what someone unzips and what an
// installer lays down are the same bytes.
//
//   gradlew jpackage                        a plain folder in build/jpackage
//   gradlew portable                        build/distributions/Kubo-windows-portable.zip
//   gradlew tarball                         build/distributions/Kubo-linux-x86_64.tar.gz
//   gradlew jpackage -PinstallerType=exe    the Windows installer offered on the site
//   gradlew jpackage -PinstallerType=msi    the Windows installer winget runs
//   gradlew jpackage -PinstallerType=deb    Debian, Ubuntu and their derivatives
//   gradlew jpackage -PinstallerType=rpm    Fedora, RHEL, Rocky, Alma, openSUSE
//
// jpackage cannot build for another system than the one it runs on: the Windows installers need Windows and
// the WiX Toolset v3 on the PATH, the Linux ones need Linux with dpkg-deb or rpmbuild. Add -PappVersion=0.2.0
// to stamp a release.

val onWindows = System.getProperty("os.name").lowercase().startsWith("windows")
val onMac = System.getProperty("os.name").lowercase().startsWith("mac")
val packageLauncher = javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of(21) }

/**
 * The jpackage command line. Only the type and the destination change between the folder, the installers and
 * the archives, so everything else is written once and cannot drift apart between them.
 */
fun jpackageCommand(type: String, destination: File): List<String> {
    val binary = if (onWindows) "bin/jpackage.exe" else "bin/jpackage"
    val jpackage = packageLauncher.get().metadata.installationPath.file(binary).asFile.absolutePath
    // Windows wants an .ico; every other system wants a plain PNG.
    val icon = when {
        onWindows -> "assets/kubo.ico"
        onMac -> "assets/kubo.icns"
        else -> "assets/kubo.png"
    }
    val arguments = mutableListOf(
        jpackage,
        "--type", type,
        "--name", "Kubo",
        "--app-version", appVersion,
        "--vendor", "Gemmie",
        "--description", "See and manage your server over SSH",
        "--icon", rootProject.file(icon).absolutePath,
        "--input", layout.buildDirectory.dir("package-lib").get().asFile.absolutePath,
        // Setting the project version renames the jar to app-<version>.jar, so ask the jar task for its
        // real name rather than hard-coding it.
        "--main-jar", tasks.jar.get().archiveFileName.get(),
        "--main-class", "com.kubo.Launcher",
        "--java-options", "-Dfile.encoding=UTF-8",
        "--java-options", "-Dkubo.package=" + if (type == "app-image") {
            if (onWindows) "portable-zip" else "portable-tar"
        } else type,
        "--dest", destination.absolutePath,
    )
    // The app-image is just a folder; a licence screen, a home page, a menu entry and an upgrade rule only
    // mean something to an installer. The portable archives carry LICENSE.txt beside the app instead.
    if (type != "app-image") {
        // Both are refused on a plain folder: there is no installer to show a licence in, and no package
        // metadata to carry a home page.
        arguments += listOf(
            "--license-file", rootProject.file("LICENSE.txt").absolutePath,
            "--about-url", "https://kubo.gemmi-e.com",
        )
        arguments += if (onWindows) listOf(
            // Without these the app installs but leaves no way to launch it: no Start-menu entry, no icon.
            "--win-menu",
            "--win-menu-group", "Gemmie",
            "--win-shortcut",
            "--win-dir-chooser",
            // A fixed id so a new version REPLACES the old install instead of stacking a second Kubo beside it.
            // This value must never change once released.
            "--win-upgrade-uuid", "0ef6eab5-fefa-4d5c-8eb4-5abd3e462b86",
        ) else if (onMac) emptyList() else listOf(
            // Package names are lower-case on Linux by convention, and required to be by dpkg.
            "--linux-package-name", "kubo",
            // The desktop entry, and the freedesktop category the menu files it under.
            "--linux-shortcut",
            "--linux-menu-group", "System",
            // Debian's Section and rpm's Group: a tool for administering a machine.
            "--linux-app-category", "admin",
            "--linux-deb-maintainer", "nellawassi@gmail.com",
            "--linux-rpm-license-type", "Proprietary",
            // Let jpackage read the bundled binaries and declare the system libraries they need, so the
            // package manager refuses to install it somewhere it could not run rather than failing later.
            "--linux-package-deps",
        )
    }
    return arguments
}

tasks.register<Exec>("jpackage") {
    group = "distribution"
    description = "Packages Kubo with its own Java runtime into build/jpackage."
    dependsOn(packageLib)
    val installType = (project.findProperty("installerType") as String?) ?: "app-image"
    val output = layout.buildDirectory.dir("jpackage")
    doFirst {
        delete(output)
        commandLine(jpackageCommand(installType, output.get().asFile))
    }
}

// Built separately from `jpackage` so that asking for a portable archive always produces a folder, whatever
// -PinstallerType happens to be set to.
tasks.register<Exec>("appImage") {
    group = "distribution"
    description = "Builds the plain application folder that the portable archives are made of."
    dependsOn(packageLib)
    val output = layout.buildDirectory.dir("app-image")
    doFirst {
        delete(output)
        commandLine(jpackageCommand("app-image", output.get().asFile))
    }
}

// The portable editions: no installer, no administrator, nothing written to the registry or to /usr, and
// nothing left behind. Unfold them anywhere — a USB stick, a machine you cannot install on — and run Kubo.
// The names carry no version, so a release's latest/download link keeps working from one version to the next.
tasks.register<Zip>("portable") {
    group = "distribution"
    description = "Zips the application folder into a portable Windows release that needs no installer."
    dependsOn("appImage")
    from(layout.buildDirectory.dir("app-image"))
    from(rootProject.file("packaging/portable/windows")) { into("Kubo") }
    from(rootProject.file("LICENSE.txt")) { into("Kubo") }
    archiveFileName = "Kubo-windows-portable.zip"
    destinationDirectory = layout.buildDirectory.dir("distributions")
}

// Gradle normalises permissions inside archives rather than copying what is on disk, so everything jpackage
// marked executable has to be marked executable again here. Miss this and the unpacked launcher will not run.
val executableInArchive = listOf("**/bin/**", "**/*.so", "**/*.so.*", "**/jspawnhelper", "**/jexec")

tasks.register<Tar>("tarball") {
    group = "distribution"
    description = "Packs the application folder into a portable Linux release that needs no installer."
    dependsOn("appImage")
    dirPermissions { unix("0755") }
    filePermissions { unix("0644") }
    from(layout.buildDirectory.dir("app-image")) {
        exclude(executableInArchive)
    }
    from(layout.buildDirectory.dir("app-image")) {
        include(executableInArchive)
        filePermissions { unix("0755") }
    }
    from(rootProject.file("packaging/portable/linux")) { into("Kubo") }
    from(rootProject.file("LICENSE.txt")) { into("Kubo") }
    archiveFileName = "Kubo-linux-x86_64.tar.gz"
    compression = Compression.GZIP
    destinationDirectory = layout.buildDirectory.dir("distributions")
}

// Previews and console tools

tasks.register<JavaExec>("connectionCheck") {
    group = "application"
    description = "Connects to a server over SSH from the console."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "com.kubo.connection.ssh.ConnectionCheck"
    standardInput = System.`in`
}

tasks.register<JavaExec>("previewConnection") {
    group = "application"
    description = "Renders the connection screen to PNG files in build/previews."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "com.kubo.ui.connection.ConnectionPreview"
    args(layout.buildDirectory.dir("previews").get().asFile.absolutePath)
}

tasks.register<JavaExec>("previewMedia") {
    group = "application"
    description = "Renders the picture, sound and film viewer to PNG files in build/previews."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "com.kubo.ui.media.MediaPreview"
    // The sample picture is a file in the repository, so the task runs from its root.
    workingDir = rootProject.projectDir
    args(layout.buildDirectory.dir("previews").get().asFile.absolutePath)
}

tasks.register<JavaExec>("previewShell") {
    group = "application"
    description = "Renders the two windows the shell opens for itself to PNG files in build/previews."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "com.kubo.ui.shell.ShellPreview"
    args(layout.buildDirectory.dir("previews").get().asFile.absolutePath)
}

tasks.register<JavaExec>("previewScope") {
    group = "application"
    description = "Renders the server scope with sample data to PNG files in build/previews."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "com.kubo.ui.scope.ScopePreview"
    args(layout.buildDirectory.dir("previews").get().asFile.absolutePath)
}

tasks.register<JavaExec>("previewFiles") {
    group = "application"
    description = "Renders the file manager with a sample tree to PNG files in build/previews."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "com.kubo.ui.files.FilesPreview"
    args(layout.buildDirectory.dir("previews").get().asFile.absolutePath)
}

tasks.register<JavaExec>("previewConf") {
    group = "application"
    description = "Renders the configuration workbench on sample nginx, systemd, sshd, WireGuard and .env files to " +
        "PNG files in build/previews. -Plang=fr for the French words."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "com.kubo.ui.files.ConfPreview"
    val home = layout.buildDirectory.dir("preview-home")
    args(layout.buildDirectory.dir("previews").get().asFile.absolutePath)
    systemProperty("user.home", home.get().asFile.absolutePath)
    systemProperty("kubo.language", (project.findProperty("lang") ?: "en").toString())
    doFirst {
        home.get().asFile.mkdirs()
    }
}

tasks.register<JavaExec>("previewDocker") {
    group = "application"
    description = "Renders the Docker screen and its windows against sample servers to PNG files in build/previews. " +
        "[-Plang=en] [-Ponly=regex]"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "com.kubo.ui.docker.DockerPreview"
    val home = layout.buildDirectory.dir("preview-home")
    args(layout.buildDirectory.dir("previews").get().asFile.absolutePath)
    systemProperty("user.home", home.get().asFile.absolutePath)
    systemProperty("kubo.language", (project.findProperty("lang") ?: "fr").toString())
    systemProperty("kubo.only", (project.findProperty("only") ?: ".*").toString())
    doFirst {
        home.get().asFile.mkdirs()
    }
}

tasks.register<JavaExec>("previewPackages") {
    group = "application"
    description = "Renders the packages screen against sample servers to PNG files in build/previews. [-Plang=en] [-Ponly=regex]"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "com.kubo.ui.packages.PackagesPreview"
    args(layout.buildDirectory.dir("previews").get().asFile.absolutePath)
    systemProperty("kubo.language", (project.findProperty("lang") ?: "fr").toString())
    systemProperty("kubo.only", (project.findProperty("only") ?: ".*").toString())
}

tasks.register<JavaExec>("previewNetwork") {
    group = "application"
    description = "Renders the network screen against a sample server to PNG files in build/previews."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "com.kubo.ui.network.NetworkPreview"
    args(layout.buildDirectory.dir("previews").get().asFile.absolutePath)
    systemProperty("kubo.language", (project.findProperty("lang") ?: "fr").toString())
}

tasks.register<JavaExec>("previewServices") {
    group = "application"
    description = "Renders the services screen against sample servers to PNG files in build/previews. [-Plang=en] [-Ponly=regex]"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "com.kubo.ui.services.ServicesPreview"
    args(layout.buildDirectory.dir("previews").get().asFile.absolutePath)
    systemProperty("kubo.language", (project.findProperty("lang") ?: "fr").toString())
    systemProperty("kubo.only", (project.findProperty("only") ?: ".*").toString())
}

tasks.register<JavaExec>("previewData") {
    group = "application"
    description = "Renders the map of the databases and the Redis screen to PNG files in build/previews. [-Plang=en] [-Ponly=regex]"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "com.kubo.ui.databases.DataPreview"
    args(layout.buildDirectory.dir("previews").get().asFile.absolutePath)
    systemProperty("kubo.language", (project.findProperty("lang") ?: "fr").toString())
    systemProperty("kubo.only", (project.findProperty("only") ?: ".*").toString())
}

tasks.register<JavaExec>("previewTasks") {
    group = "application"
    description = "Renders the tasks screen against sample servers to PNG files in build/previews. [-Plang=en] [-Ponly=regex]"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "com.kubo.ui.tasks.TasksPreview"
    args(layout.buildDirectory.dir("previews").get().asFile.absolutePath)
    systemProperty("kubo.language", (project.findProperty("lang") ?: "fr").toString())
    systemProperty("kubo.only", (project.findProperty("only") ?: ".*").toString())
}

tasks.register<JavaExec>("previewHardware") {
    group = "application"
    description = "Renders the page of the machine for several kinds of machines to PNG files in build/previews."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "com.kubo.ui.hardware.HardwarePreview"
    args(layout.buildDirectory.dir("previews").get().asFile.absolutePath)
    systemProperty("kubo.language", (project.findProperty("lang") ?: "fr").toString())
}
tasks.register<JavaExec>("previewServer") {
    group = "application"
    description = "Renders the page of a server against sample servers to PNG files in build/previews."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "com.kubo.ui.server.ServerPreview"
    args(layout.buildDirectory.dir("previews").get().asFile.absolutePath)
}

tasks.register<JavaExec>("previewUsers") {
    group = "application"
    description = "Renders the users screen against a sample server to PNG files in build/previews."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "com.kubo.ui.users.UsersPreview"
    args(layout.buildDirectory.dir("previews").get().asFile.absolutePath)
}

tasks.register<JavaExec>("previewContainers") {
    group = "application"
    description = "Renders the cluster and the virtual machines of the containers window with sample servers to PNG " +
        "files in build/previews. -Plang=fr for the French words."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "com.kubo.ui.containers.ContainersPreview"
    val home = layout.buildDirectory.dir("preview-home")
    args(layout.buildDirectory.dir("previews").get().asFile.absolutePath)
    systemProperty("user.home", home.get().asFile.absolutePath)
    systemProperty("kubo.language", (project.findProperty("lang") ?: "en").toString())
    doFirst { home.get().asFile.mkdirs() }
}

tasks.register<JavaExec>("previewGitHub") {
    group = "application"
    description = "Renders the GitHub scope with sample repository activity."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "com.kubo.ui.github.GitHubPreview"
    args(layout.buildDirectory.dir("previews").get().asFile.absolutePath)
}

tasks.register<JavaExec>("previewKeys") {
    group = "application"
    description = "Renders the keys screen with what a scan of a sample server printed."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "com.kubo.ui.secrets.KeysPreview"
    args(layout.buildDirectory.dir("previews").get().asFile.absolutePath)
}

tasks.register<JavaExec>("previewLinks") {
    group = "application"
    description = "Renders the servers screen, the card that links one, and the bar with several servers open."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "com.kubo.ui.servers.LinksPreview"
    args(layout.buildDirectory.dir("previews").get().asFile.absolutePath)
}

tasks.register<JavaExec>("previewActions") {
    group = "application"
    description = "Draws what each kind of action button says before it is clicked, on sheets in build/previews. " +
        "-Plang=fr for the French words."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "com.kubo.ui.ActionsPreview"
    val home = layout.buildDirectory.dir("preview-home")
    args(layout.buildDirectory.dir("previews").get().asFile.absolutePath)
    systemProperty("user.home", home.get().asFile.absolutePath)
    systemProperty("kubo.language", (project.findProperty("lang") ?: "en").toString())
    doFirst { home.get().asFile.mkdirs() }
}

tasks.register<JavaExec>("previewApps") {
    group = "application"
    description = "Renders the apps screen against sample servers to PNG files in build/previews. [-Plang=en] [-Ponly=regex]"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "com.kubo.ui.apps.AppsPreview"
    args(layout.buildDirectory.dir("previews").get().asFile.absolutePath)
    systemProperty("kubo.language", (project.findProperty("lang") ?: "fr").toString())
    systemProperty("kubo.only", (project.findProperty("only") ?: ".*").toString())
}

tasks.register<JavaExec>("bridgeTest") {
    group = "verification"
    description = "Makes, tries and takes away a WireGuard bridge between two real servers, without the screens. " +
        "-PbridgeA=user@host -PbridgeB=user@host -PbridgePassword=... [-PkeepBridge]"
    classpath = serverTest.runtimeClasspath
    mainClass = "com.kubo.bridge.BridgeOnVms"
    val home = layout.buildDirectory.dir("bridge-test/home")
    args(
        (project.findProperty("bridgeA") ?: "").toString(),
        (project.findProperty("bridgeB") ?: "").toString(),
        (project.findProperty("bridgePassword") ?: "").toString(),
        if (project.hasProperty("keepBridge")) "keep" else "")
    systemProperty("user.home", home.get().asFile.absolutePath)
    systemProperty("kubo.language", "en")
    doFirst { home.get().asFile.mkdirs() }
}

tasks.register<JavaExec>("demo") {
    group = "application"
    description = "The filmed demonstrations: the real Kubo on servers made up for the purpose, used by a hand " +
        "everybody sees while the screen is recorded. Needs Multipass. [-Pfilm=network,disks] [-Plang=fr] " +
        "[-Ppick] [-Ppace=1.2] [-Prehearse] [-Plive=gestures.txt] [-Pasis] [-PstopAfter]"
    classpath = serverTest.runtimeClasspath
    mainClass = "com.kubo.demo.Demo"
    val reports = layout.buildDirectory.dir("reports/demo")
    val home = layout.buildDirectory.dir("demo/home")
    val hosts = layout.buildDirectory.file("demo/hosts")
    args(reports.get().asFile.absolutePath, file("src/serverTest/demo").absolutePath)
    systemProperty("user.home", home.get().asFile.absolutePath)
    // The names of the demonstrations lead to its own machines, and nothing outside is ever asked for.
    systemProperty("jdk.net.hosts.file", hosts.get().asFile.absolutePath)
    systemProperty("kubo.language", (project.findProperty("lang") ?: "en").toString())
    // The connection screen names this computer: the one of a film has a name of its own.
    environment("COMPUTERNAME", "laptop")
    environment("HOSTNAME", "laptop")
    systemProperty("kubo.demo.film", (project.findProperty("film") ?: "").toString())
    systemProperty("kubo.demo.pace", (project.findProperty("pace") ?: "1").toString())
    systemProperty("kubo.demo.rehearse", project.hasProperty("rehearse").toString())
    systemProperty("kubo.demo.live", (project.findProperty("live") ?: "").toString())
    systemProperty("kubo.demo.asis", project.hasProperty("asis").toString())
    systemProperty("kubo.demo.pick", project.hasProperty("pick").toString())
    systemProperty("kubo.demo.stop", project.hasProperty("stopAfter").toString())
    doFirst { home.get().asFile.mkdirs() }
}

tasks.register<JavaExec>("stacksTest") {
    group = "verification"
    description = "Compose stacks in Kubo's own window, on a throwaway virtual machine with a real Compose, " +
        "Traefik and Caddy: changed, updated, put back, taken down. Pictures in build/reports/stacks-test. " +
        "-Pvm=user@host -PvmPassword=... [-Plang=en]"
    classpath = serverTest.runtimeClasspath
    mainClass = "com.kubo.ui.files.StacksOnVm"
    val reports = layout.buildDirectory.dir("reports/stacks-test")
    val home = layout.buildDirectory.dir("stacks-test/home")
    args(reports.get().asFile.absolutePath,
        (project.findProperty("vm") ?: "").toString(),
        (project.findProperty("vmPassword") ?: "").toString(),
        file("src/serverTest/vm-disks/stacks.sh").absolutePath)
    systemProperty("user.home", home.get().asFile.absolutePath)
    systemProperty("kubo.language", (project.findProperty("lang") ?: "fr").toString())
    doFirst {
        delete(reports, home)
        home.get().asFile.mkdirs()
    }
}

tasks.register<JavaExec>("edgeTest") {
    group = "verification"
    description = "The network screen on a throwaway virtual machine behind its host: the router, a real WireGuard, " +
        "stand-ins for cloudflared. Pictures in build/reports/edge-test. " +
        "-Pvm=user@host -PvmPassword=... [-Plang=en]"
    classpath = serverTest.runtimeClasspath
    mainClass = "com.kubo.ui.files.EdgeOnVm"
    val reports = layout.buildDirectory.dir("reports/edge-test")
    val home = layout.buildDirectory.dir("edge-test/home")
    args(reports.get().asFile.absolutePath,
        (project.findProperty("vm") ?: "").toString(),
        (project.findProperty("vmPassword") ?: "").toString(),
        file("src/serverTest/vm-disks/edge.sh").absolutePath)
    systemProperty("user.home", home.get().asFile.absolutePath)
    systemProperty("kubo.language", (project.findProperty("lang") ?: "fr").toString())
    doFirst {
        delete(reports, home)
        home.get().asFile.mkdirs()
    }
}

tasks.register<JavaExec>("hardwareTest") {
    group = "verification"
    description = "The page of the machine in Kubo's own window, on a throwaway virtual machine with a real RAID, btrfs " +
        "and ZFS: a disk taken out, put back, compared. Pictures in build/reports/hardware-test. " +
        "-Pvm=user@host -PvmPassword=... [-Plang=en]"
    classpath = serverTest.runtimeClasspath
    mainClass = "com.kubo.ui.files.HardwareOnVm"
    val reports = layout.buildDirectory.dir("reports/hardware-test")
    val home = layout.buildDirectory.dir("hardware-test/home")
    args(reports.get().asFile.absolutePath,
        (project.findProperty("vm") ?: "").toString(),
        (project.findProperty("vmPassword") ?: "").toString(),
        file("src/serverTest/vm-disks").absolutePath)
    systemProperty("user.home", home.get().asFile.absolutePath)
    systemProperty("kubo.language", (project.findProperty("lang") ?: "fr").toString())
    doFirst {
        delete(reports, home)
        home.get().asFile.mkdirs()
    }
}
tasks.register<JavaExec>("networkTest") {
    group = "verification"
    description = "Through Kubo's windows on two real servers: the network of the servers screen, a WireGuard " +
        "bridge built, tried and taken away, the other server's card in Files. Pictures in build/reports/network-test. " +
        "-PvmA=user@host -PvmB=user@host -PvmPassword=... [-PkeepBridge]"
    classpath = serverTest.runtimeClasspath
    mainClass = "com.kubo.ui.files.NetworkOnVms"
    val reports = layout.buildDirectory.dir("reports/network-test")
    val home = layout.buildDirectory.dir("network-test/home")
    args(reports.get().asFile.absolutePath,
        (project.findProperty("vmA") ?: "").toString(),
        (project.findProperty("vmB") ?: "").toString(),
        (project.findProperty("vmPassword") ?: "").toString())
    systemProperty("user.home", home.get().asFile.absolutePath)
    systemProperty("kubo.language", "en")
    systemProperty("kubo.keepBridge", project.hasProperty("keepBridge").toString())
    // -PlookOnly: only reads and pictures; every bridge on the servers stays as it is.
    systemProperty("kubo.lookOnly", project.hasProperty("lookOnly").toString())
    doFirst {
        delete(reports, home)
        home.get().asFile.mkdirs()
    }
}
