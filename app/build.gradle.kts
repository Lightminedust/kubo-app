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

// Tests read what Kubo says in English, whatever language this computer or its user picked.
tasks.withType<Test>().configureEach {
    systemProperty("kubo.language", "en")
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
    description = "Renders the Docker screen with sample containers to PNG files in build/previews."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "com.kubo.ui.docker.DockerPreview"
    args(layout.buildDirectory.dir("previews").get().asFile.absolutePath)
}

tasks.register<JavaExec>("previewPackages") {
    group = "application"
    description = "Renders the packages screen against a sample server to PNG files in build/previews."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "com.kubo.ui.packages.PackagesPreview"
    args(layout.buildDirectory.dir("previews").get().asFile.absolutePath)
}

tasks.register<JavaExec>("previewNetwork") {
    group = "application"
    description = "Renders the network screen against a sample server to PNG files in build/previews."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "com.kubo.ui.network.NetworkPreview"
    args(layout.buildDirectory.dir("previews").get().asFile.absolutePath)
}

tasks.register<JavaExec>("previewServices") {
    group = "application"
    description = "Renders the services screen against a sample server to PNG files in build/previews."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "com.kubo.ui.services.ServicesPreview"
    args(layout.buildDirectory.dir("previews").get().asFile.absolutePath)
}

tasks.register<JavaExec>("previewRedis") {
    group = "application"
    description = "Renders the Redis screen with a sample keyspace to PNG files in build/previews."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "com.kubo.ui.redis.RedisPreview"
    args(layout.buildDirectory.dir("previews").get().asFile.absolutePath)
}

tasks.register<JavaExec>("previewTasks") {
    group = "application"
    description = "Renders the scheduled tasks screen against a sample server to PNG files in build/previews."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "com.kubo.ui.tasks.TasksPreview"
    args(layout.buildDirectory.dir("previews").get().asFile.absolutePath)
}

tasks.register<JavaExec>("previewHealth") {
    group = "application"
    description = "Renders the health tab against sample answers to PNG files in build/previews."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "com.kubo.ui.health.HealthPreview"
    args(layout.buildDirectory.dir("previews").get().asFile.absolutePath)
}

tasks.register<JavaExec>("previewUsers") {
    group = "application"
    description = "Renders the users screen against a sample server to PNG files in build/previews."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "com.kubo.ui.users.UsersPreview"
    args(layout.buildDirectory.dir("previews").get().asFile.absolutePath)
}

tasks.register<JavaExec>("previewServers") {
    group = "application"
    description = "Renders the databases, Kubernetes and virtual machines screens with sample servers."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "com.kubo.ui.ServersPreview"
    args(layout.buildDirectory.dir("previews").get().asFile.absolutePath)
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

tasks.register<JavaExec>("previewApps") {
    group = "application"
    description = "Renders the apps screen against a sample server to PNG files in build/previews."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "com.kubo.ui.apps.AppsPreview"
    args(layout.buildDirectory.dir("previews").get().asFile.absolutePath)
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
