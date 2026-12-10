# Kubo: visual Linux server management over SSH

**Kubo is a desktop app for Windows, macOS and Linux that manages a Linux server over SSH and draws it, with
nothing installed on the server.**

Open ports, firewall rules, live connections, SSH access, sudo rights, Docker networks, services and websites
become diagrams. What is wrong shows in red: a database open to the internet, a program listening on a backdoor
port, a sudo rule that hands out a root shell. Other tools list the server in tables; Kubo shows how it is
connected.

No agent, no web panel, no account, no cloud, no telemetry. What Kubo keeps stays on your computer, encrypted.

**[⬇ Download Kubo](https://github.com/Lightminedust/Kubo/releases/latest)** · [kubo.gemmi-e.com](https://kubo.gemmi-e.com)
· [Built by Gemmie](https://gemmi-e.com/contact) · English and French

![Kubo network map: an exposed MongoDB and a process named kdevtmpfsi on port 4444 flagged in red](docs/images/network-port-map.png)

> **If you only read one thing:** Kubo has no account, no cloud backend and no telemetry. It connects to your
> server over SSH and checks GitHub for app updates at startup. Downloads and installation require your approval;
> the startup check can be disabled. Saved servers, credentials and logs stay on your computer, sealed.
> [How you can check that for yourself](#how-you-can-check-this-yourself) is further down.

---

## Who this is for

- **People who run their own server without being sysadmins.** A VPS, a Raspberry Pi, a machine in an office.
  You can log in with SSH, but you are never sure which ports the internet really reaches, whether a service
  will come back after a reboot, or what a firewall rule means. Kubo shows it, simulates changes and asks first.
- **Developers who deploy their own apps.** Nginx sites, pm2 apps, systemd units, Docker Compose stacks, cron jobs
  and Git repositories on the server, in one window.
- **DevOps and sysadmins.** A fast read of an unknown server: what listens, what is exposed, who has root and how,
  what talks to what. Every command Kubo sends is logged.

Kubo runs `ss`, `ufw`, `systemctl`, `docker`, `journalctl` and the rest for you and draws the answer. A terminal is
built in, and it logs what it sends.

---

## What Kubo shows that a table does not

| Question | Kubo's answer |
| --- | --- |
| What can the internet really reach? | Each listening port sorted by reach (exposed, open, trusted, shielded, local), checked against the firewall and Docker |
| Who talks to the server, and to whom does it talk? | Live connections per port and program, each address with its country, owner and a ban button |
| Who can sign in, and how do they get root? | Each account's keys and password through SSH, then every path to root: sudo, the docker group, the disk group |
| Which key opens which server? | Every authorized_keys line of every open server, matched by fingerprint to the private key that opens it, on this PC or on another server. Keys nobody known holds stand apart. A door that lands on root is red, one sshd keeps shut is dashed |
| Is something there that should not be? | Known malware names (kinsing, kdevtmpfsi, xmrig…) and backdoor ports (4444, 31337…) flagged with exposed databases |
| Why does the site not answer? | The route of a request from domain to program, the failing step in red |
| How are the containers wired? | Docker networks, published ports, mounts and volumes |

![Kubo connections: addresses calling each port, with country, owner and ban status](docs/images/network-connections.png)

![Kubo SSH access map: keys and password into an account, then its paths to root](docs/images/ssh-access-map.png)

![Kubo sudo editor: a sudo rule on vim flagged as a root shell](docs/images/sudo-root-shell.png)

---

## What Kubo never does

This is the part worth being precise about, because an app that holds SSH access to your server is asking for a
lot of trust.

| | |
| --- | --- |
| **No account** | There is nothing to sign up for. No email, no licence key, no login screen. |
| **No cloud** | Kubo has no backend. There is no server of ours for it to talk to, because there is no "ours". |
| **No telemetry** | Nothing is counted, measured or reported. No crash reports, no usage statistics, no "anonymous" anything. |
| **No silent installation** | Kubo checks the public GitHub release at startup, then asks before downloading and again before closing to install. You can disable startup checks. |
| **No reading your other files** | Kubo opens files on your computer only when you pick them: a key file you choose, a file you drag in to upload, a folder you choose to download into. |
| **Nothing installed on the server** | No agent, no daemon. Kubo sends ordinary shell commands through SSH, the same ones you could type yourself. The one package it may add is your distribution's own `wireguard-tools` (and `nftables` if missing), only when you build a bridge, and the bridge card shows it before you press build. Uninstalling Kubo leaves the server exactly as it was. |

### The connections it makes

Kubo opens an SSH connection to the address you typed, with the credentials you gave it. At startup it also makes
an anonymous HTTPS request to `api.github.com/repos/Lightminedust/Kubo/releases/latest`. This sends no saved
server addresses, credentials or logs. GitHub receives the ordinary connection metadata, including your IP.
If you choose to download an update, Kubo downloads the matching asset from GitHub's release CDN.

Some commands you can ask Kubo to run make *the server*
talk to the internet: `apt` downloads packages from your distribution's mirrors, `whois` asks a public registry who
owns an address. That is the server reaching out because you asked it to, exactly as if you had typed the command
yourself in a terminal. Kubo says so on the tools that do this, before they run.

The **github** screen uses the GitHub CLI (`gh`) of your computer, with the login you already have there; when
it is missing, it falls back to `gh` on the server. Kubo never asks for or saves a GitHub token. Commands run on
your computer are marked `[local]` in the session log.

### GitHub

Open **github** in the server navigation, or type `github` in **Ctrl+K**.

- **Server repositories.** Kubo lists the Git repositories under `/srv`, `/var/www`, `/opt` and the home folders,
  with what is behind, ahead or changed. On one repository: fetch, pull (`--ff-only`, so it never merges or
  rewrites), switch branch, stash. Local changes are stashed, never discarded. With root on, git runs as the
  repository's owner, so file ownership does not change.
- **Clone.** Clones a GitHub repository into a folder of the server. For a private one, Kubo makes a deploy key on
  the server: the private half never leaves it, and only the public half is added to GitHub, with `gh` on your
  computer.
- **Graph.** The history of a repository as a commit graph, with the files and the diff of each commit.
- **My GitHub.** Your repositories, pull requests, issues, Actions runs and releases, read with `gh` on your
  computer (`gh auth login`).

Push, merge and GitHub Enterprise are not supported.

### How you can check this yourself

You do not have to take any of the above on faith.

1. **Read the dependencies** in [`gradle/libs.versions.toml`](gradle/libs.versions.toml): `sshj` for SSH,
   `jackson` for JSON, `slf4j-simple` for logging, and Apache Commons Compress for portable update archives.
   The updater uses Java's HTTPS client and the public GitHub release API.
2. **Watch the connections.** Run Kubo and look at your own machine's open connections (`netstat`, Resource
   Monitor, Little Snitch, whatever you use). Expect SSH to your server, HTTPS to GitHub during an enabled update
   check, GitHub's release CDN during a download you requested, and HTTPS from local `gh` when you read your
   account in the GitHub scope.
3. **Read the log.** Every command Kubo sends is written to your computer as it is sent, sealed with a key only
   your server can give back (see [Locked to your server](#locked-to-your-server)). Open the **LOGS** screen while
   connected, or export a session to plain JSON and read it in any text editor. If Kubo ever sent something you did
   not ask for, it would be in there.
4. **Read the source.** It is in this repository.
5. **Check a release.** Since 1.6.0 the published builds are not obfuscated, and the app jar is reproducible:
   built from the same tag, it is the same file, byte for byte. Each release lists the SHA-256 of every package
   and of that jar in `SHA256SUMS-*.txt`. To compare:

   ```bash
   git checkout v1.8.0
   ./gradlew jar -PappVersion=1.8.0
   sha256sum app/build/libs/app-1.8.0.jar
   ```

   The jar inside an installed Kubo is in its `app` folder (`lib/app` on Linux, `Contents/app` on macOS). Build
   with a Java 21 JDK, as the release does.

---

## What it saves, and where

Everything is under your home folder, and what says anything about your servers is sealed: the session logs with
a key from each server, the saved servers, trusted host keys and key list with a key of this computer. Those files
are also readable by your account alone: 0600 on Linux and macOS, and an access list naming only your account on
Windows, which shuts out the other accounts and groups that can often read a home folder.

| Path | What is in it |
| --- | --- |
| `.kubo/device.key` | The key that seals the three files below, kept only as its guard sealed it: Windows' DPAPI for your account, or this computer's id on Linux and macOS |
| `.kubo/known_hosts` | The fingerprint of each server you chose to trust. Sealed |
| `.kubo/sessions.json` | Your saved servers: address, user, which method, path to a key file. Sealed |
| `.kubo/keys.json` | The keys Kubo knows: their name, fingerprint, public half, the path to the private one and the servers they were put on. Sealed |
| `.kubo/vaults/<id>/*.klog` | One sealed file per session: every command, when, from which screen, exit code, how long it took. One folder per server and account; neither the folder nor the file names say which. |
| `.kubo/logs/*.json` | Logs written before they were sealed. Each moves into its server's vault the next time Kubo reaches that server, and the clear file is deleted. |
| `.kubo/media/` | Only while a picture, sound or film is open. Kubo copies the file here to play it and deletes it when the window closes. |
| `.kubo/updates/` | Update preferences, downloaded packages and installer logs; contains no SSH credentials |
| `.kubo/greeted.properties` | Which version showed the thank-you message, and the last version whose news was shown. Nothing about your servers |

On Windows that is `%USERPROFILE%\.kubo`. On Linux, `~/.kubo`. Delete the folder and Kubo has forgotten
everything.

### Sealed with a key of this computer

Kubo has to read the saved servers, the trusted host keys and the key list before it reaches any server, so a
server's key cannot seal them. They are sealed (AES-256-GCM) with 256 random bits drawn on first start, kept in
`device.key` only as its guard sealed them. Each start, the guard is asked once, in the background; the key then
stays in memory until Kubo closes. The list of saved servers shows that it is opening, and fills itself a moment
later; connecting by typing an address works meanwhile.

- **On Windows** the guard is DPAPI. Somebody with your disk but without your Windows password reads none of the
  three files.
- **On Linux and macOS** the guard is a key worked out from this computer's id (`/etc/machine-id`, or the platform
  UUID). A copy of the Kubo folder taken to another computer does not open there, even with Kubo. The whole disk of
  this one does, since its id is on it: disk encryption (LUKS, FileVault) is what closes that.
- **Anybody using your open session** can read them, as they can run Kubo. An administrator can take any file.

The key belongs to this computer: on a second computer, Kubo starts with an empty list, and your servers are added
there again. The session logs never leave the computer they were written on either.

If the guard does not give the key back, Kubo touches nothing: the files are neither set aside nor written over, the
list says why it is empty, and the next start tries again. Without its `device.key` they no longer open.

The trusted host keys cannot be edited by hand any more. When a server's key changes, Kubo refuses it as before, and
offers to forget the old key: for a server you reinstalled, after which the next connection shows the new one to
check. If you did not reinstall it, do not: someone may be between you and the server.

### About the log

Exactly what the log contains:

**It records every command Kubo sends.** Not a summary, not the interesting ones. Every one, including the ones
Kubo sent on its own to refresh a screen, each marked with which screen asked for it and whether it ran as root.

**It never records output.** Not the contents of a file you opened, not what a command printed, not your data. Only
the size of what came back. A log that captured output would be a copy of your server's secrets sitting on your
laptop, and the point of the log is to be safe to keep.

**You can read it inside the app.** The **LOGS** screen lists the sessions of the server you are connected to,
filters by screen or by failures, and exports a session to plain JSON.

### Locked to your server

The logs on your computer are sealed (AES-256-GCM) with a key that is never written anywhere. Each time Kubo
connects, it reads the server's machine id (`/etc/machine-id`: 128 random bits drawn when the system was installed)
and works the key out from it, the account you signed in as, and, when you sign in with a key, that private key's
own secret number. Nothing is written on the server. The key stays in memory while you are connected and is wiped
when you leave; so is the part your private key adds.

What that protects: somebody who has your computer's disk but cannot sign in to your server reads nothing of its
history, not even which servers you visit. Somebody on the server can read the machine id, but not your private key,
which never leaves your computer.

What it does not:

- **After a password**, there is no private key to add: anyone who can sign in to the server, under any account,
  can read the machine id.
- **Your key file and a way onto the server, together, open it.** A key without a passphrase is both. Give your key
  a passphrase. If a computer is lost, take its key off the server: the history left on it can no longer be opened.
- **Another key is another vault**, and **a server installed again** draws a new machine id. Either way the history
  kept before no longer opens.
- **The server's host key is not part of it**, on purpose. It is public, anybody can ask the server for it, so it
  adds no secret, and `known_hosts` has to keep it to refuse a server whose key changed. The machine id itself is
  never written anywhere.
- **A server with no machine id** (some containers and minimal systems) gets no log on your computer at all,
  rather than one in clear. Kubo says so on the main screen.
- **A deleted file is not a scrubbed disk.** Clear logs from before are deleted once their sealed copy reads back,
  but a recovery tool may find the old bytes until the space is written over.

### About passwords

A password, a key passphrase or a sudo password is held in memory as a character array and wiped as soon as it has
been used. It is written to disk **only if you tick "remember"**, and then:

- **On Windows**, encrypted with DPAPI, which ties it to your Windows account. Another account on the same
  computer cannot read it.
- **On Linux**, not at all. There is no equivalent that every Linux machine is guaranteed to have, so Kubo saves
  nothing rather than writing a secret somewhere it could be read. The path to a key file is still remembered.

A sudo password is never written to disk on any system.

---

## Install it

Download from **[the releases page](https://github.com/Lightminedust/Kubo/releases/latest)**. Every package contains
the same application and brings its own Java, so there is nothing to install first.

**Windows 10 or 11**

| | |
| --- | --- |
| **Installer** | `Kubo-Setup.exe`. The usual way. Start menu entry, and a new version replaces the old one instead of sitting beside it. |
| **Portable** | `Kubo-windows-portable.zip`. Unzip anywhere, run `Kubo.exe`. No administrator rights, nothing written to the registry. Delete the folder and it is gone. |

The installer is not code-signed yet, so Windows may call the publisher unknown. **More info → Run anyway**.

**Linux desktop.** x86-64, needs a graphical session and GTK 3, which every mainstream desktop already has.

| | |
| --- | --- |
| **Debian, Ubuntu, Mint** | `sudo apt install ./kubo_x.y.z_amd64.deb` |
| **Fedora, RHEL, Rocky, Alma, openSUSE** | `sudo dnf install ./kubo-x.y.z-1.x86_64.rpm` |
| **Anything else** | `tar -xzf Kubo-linux-x86_64.tar.gz && ./Kubo/bin/Kubo` |

**macOS.** `Kubo-macos-aarch64.dmg` for Apple Silicon, `Kubo-macos-x86_64.dmg` for Intel. Not signed or notarized
yet: open it with right click → **Open** the first time.

Note that Kubo *manages* Linux servers. It does not run on one as a server; it is a desktop app.

### Update Kubo

Kubo checks the latest stable release in `Lightminedust/Kubo` in the background at startup. Use **Check for updates**
on the connection screen to check manually or change the startup preference. An unavailable network never blocks login.
The first edition containing this updater must be installed manually; older releases cannot check for updates themselves.

The package format is recorded when building: EXE stays EXE, MSI stays MSI, ZIP stays portable, and DEB, RPM and
Linux tar.gz each keep their format. Only a matching architecture is offered. Development builds and unsupported
formats link to the release page instead of guessing a package. Drafts, pre-releases and downgrades are excluded.

After you approve a download, its size and SHA-256 digest are checked against GitHub's release metadata.
**Close and install** (or **Restart and update** for a portable edition) closes Kubo before applying it. Close other
Kubo windows and save edited files first. Native editions use the Windows installer or Linux package manager;
Linux needs `pkexec` for its normal administrator prompt. No administrator access is used for portable editions.

Portable updates unpack into a temporary sibling directory before closing, reject links and unsafe archive paths,
then swap the application folder. A failed swap restores the old folder. The previous installation is kept beside
the new one as `Kubo.previous-…` (using your folder's name); it can be removed after verifying the new version.
Saved servers and logs under `.kubo` are preserved. Downloaded packages and `install.log` remain in `.kubo/updates`.

---

## What you can do with it

### Health

![Kubo health board: every check with what it measured and its fix](docs/images/health-check.png)

The first screen after connecting. Disks, services, apps, scheduled tasks, who can sign in, what is exposed and the
updates waiting, each on one line with what it measured, what it found and the button that fixes it.

### The machine

![The machine: processor, memory, disks and what is running](docs/images/server-overview.png)

Operating system, kernel, processor, memory, swap, load, disks, and what is running. It updates while you watch.
The console along the bottom is in every screen: it shows the commands that screen is sending, as it sends them.

### Services

![Services sorted by what is wrong with them](docs/images/services.png)

A service can be running right now and still not be enabled at boot. It works until the next restart, then it is
gone, and nothing tells you. Kubo checks both states for every service and sorts them by that: failed, won't
survive a reboot, enabled but stopped, running, idle.

Pick one to see what it depends on and what depends on it. Start, stop, enable, disable, set a memory or processor
limit, read its journal, turn a script into a service. Kubo refuses to stop SSH or the network, because you would
lose the server.

### Files

![The file manager](docs/images/file-manager.png)

Browse the whole filesystem. Open and edit a text file, rename, copy, move, change permissions with the words
spelled out, download, delete. Drag files from your computer to upload them. A **ROOT** button unlocks the folders
that belong to root, so you can edit a config in `/etc` or drop a file into `/var/www`.

### The shell, and what it does instead of drawing

![The process table, which is what htop is for without the drawing](docs/images/shell-top.png)

There is a terminal on the server, in the app, and every command it sends goes to the log. It can answer what a
command asks: a password for `git clone`, a passphrase for `ssh-keygen`, a `[y/N]`.

Some programs draw a screen rather than print lines: they move the cursor around, colour cells and repaint in
place. A console that shows lines of text can only show the instructions. So Kubo answers those with the thing
they were for:

| You type | What happens |
| --- | --- |
| `nano /etc/hosts` | The file opens in Kubo's editor |
| `htop`, `top`, `ps aux` | The process table above, refreshed every three seconds, with a stop button per row |
| `pm2 list` | The same, for pm2, with restart and stop per row |
| `pm2 logs`, `tail -f`, `journalctl -f` | The log opens in its own window and keeps filling while you work elsewhere, with errors in red and a filter |

### The rest

| Screen | What it is for |
| --- | --- |
| **Connection** | Add a server with a password or a private key (OpenSSH, PEM or PuTTY `.ppk`). The first time, Kubo shows the server's fingerprint and asks whether you trust it. |
| **Network** | Which ports are listening, and for each one whether it is really reachable from the internet, blocked, or local only. Kubo reads your firewall (UFW, firewalld, nftables or iptables) and compares. It names the program, PM2 app or Docker container behind each port. Open and close ports, switch the firewall on and off. Nginx has its own screen that draws how a request reaches each site and turns red at the step that breaks. A separate screen lists every address fail2ban and the firewall have shut out. |
| **Packages** | What is installed and what is waiting to be updated, security updates first. Every install and removal is simulated first and shows what would really change, including anything it would drag out with it. |
| **Users** | Accounts, SSH keys, sudo rules, groups, sign-in history and failed attempts, sshd settings. Each account is drawn with the ways in and the ways to root. |
| **Servers** | Every server of the session on one network: this PC, the servers it reaches, the servers reached through links, the accounts other servers come in with, and the WireGuard bridges between them. A link is an account on the second server with read, write or root rights, and a key made for it on the first; the second server opens through the first, and in Files it is a button beside "this computer". A bridge is a WireGuard tunnel between two servers, made over SSH with the kernel's own WireGuard: each key pair is made on its server and never leaves it, the UDP port answers the other server's address only, and through the tunnel only the ports you offer open. It is tried from both sides, comes back at boot, and is taken away without a trace. "Who enters where" matches keys and doors across this PC and every open server, and closes a door or locks down a key others can read. Private keys never leave their server: only fingerprints are read. |
| **Docker** | Containers, networks, images, volumes and Compose stacks: state, processor and memory use, ports, mounts. Start, stop, restart, delete, read logs, open a terminal inside a container, browse its filesystem. |
| **Apps**, **Tasks** | pm2 and supervisor apps with their logs and ports; cron jobs and systemd timers on a timeline, with missed and failed runs. |
| **GitHub** | Git repositories on the server: fetch, pull, branches, a commit graph, clone with a deploy key. |
| **Redis** | Keys by type, editing a hash or list or set as JSON, memory use, slow queries, a live monitor and a Redis console. It never runs `KEYS *` on your database. |
| **Databases** | PostgreSQL and MySQL or MariaDB, on the host or in Docker: size of each database and table, who is connected and what they run, the slowest queries. Kubo asks the database as its own administrator through root, so no database password is ever typed or saved. |
| **Kubernetes** | Nodes, workloads, pods and services of the cluster `kubectl`, `k3s` or `microk8s` reaches, with what each uses. Restart or scale a workload, delete a pod, read its logs. |
| **Machines** | Proxmox or libvirt virtual machines and containers, with their state and use. Start, shut down, reboot, force off, pause, resume. |
| **Logs** | Every session, every command, filterable and exportable. |
| **Pictures, sounds, films** | A `.png`, `.mp4` or `.mp3` on the server opens in a small window, with a bar while it is copied across. The arrows walk through the other files of the same kind in that folder, so opening one holiday video opens the folder it is in. Kubo plays what JavaFX can decode: H.264 in MP4, AAC, MP3, WAV, AIFF, PNG, JPEG, GIF, BMP. It recognises Matroska, WebM, FLAC and the rest well enough to say it has no decoder for them, rather than offering a player that would show nothing. |

Everything is read-only until you act. Anything that changes the server asks first, and anything destructive asks
you to type the name of what you are about to destroy.

---

## How it actually works

There is no magic and no agent. When Kubo shows you the disks, it ran `df`. When it shows you the open ports, it
ran `ss`. It parses the answer and draws it.

That has three consequences worth knowing:

1. **It works on a server you did not prepare.** Any mainstream Linux distribution with an SSH account.
2. **It can only see what your account can see.** A non-root account cannot read firewall rules. Kubo then says
   "the firewall is running, I cannot read its rules" rather than pretending nothing is filtered. It never counts
   an unreadable firewall as protection.
3. **Root is yours to give.** Kubo never becomes root on its own. The **ROOT** button asks for your sudo password
   once per session; while root is on, every window's wordmark reads `Kubo_root` so it is never a surprise.
   Leaving root mode, or disconnecting, wipes the password immediately.

### The rules the code follows

- **Commands that need root are fixed templates.** They are never assembled out of something you typed. Where a
  command does need a value from you, the value is checked against a strict pattern and then quoted; file contents
  go in through the command's input, never into the command line.
- **Everything is quoted.** Every path and name is quoted before it reaches the shell.
- **A changed host key is refused.** Not warned about. Refused. A key that changed is either a reinstalled server
  or somebody standing between you and it, and Kubo cannot tell which.
- **Writes are atomic.** Uploads, downloads and file saves land in a temporary file and take their real name only
  once they are complete. A cancelled or broken transfer leaves nothing half written.
- **A Redis password never appears on a command line**, where any user on the server could read it with `ps`. It
  is sent on the command's standard input and read from there into an environment variable that `redis-cli` picks
  up by itself.

---

## Requirements

| | |
| --- | --- |
| **Your computer** | Windows 10 or 11, macOS (Apple Silicon or Intel), or an x86-64 Linux desktop with GTK 3. The packaged app brings its own Java. Building from source needs JDK 21. |
| **The server** | Any mainstream Linux: Debian, Ubuntu, RHEL, Rocky, Alma, Fedora, Arch, openSUSE. The **Packages** screen needs apt and dpkg, so it is Debian family only; every other screen works anywhere. |
| **Access** | An SSH account, with a password or a private key. |

The file manager needs the GNU versions of the usual tools (coreutils, findutils, GNU `tar`) and `/proc`. Every
distribution above has them. Kubo checks when the file manager opens and tells you if something is missing rather
than failing halfway through a transfer.

**Not supported as servers:** BusyBox systems such as Alpine without coreutils, most routers and NAS boxes, BSD,
macOS.

---

## Build it yourself

```powershell
.\gradlew.bat run                             # run Kubo from the sources
.\gradlew.bat jpackage                        # a plain folder with its own Java runtime
.\gradlew.bat portable                        # Kubo-windows-portable.zip
.\gradlew.bat jpackage -PinstallerType=exe    # the installer offered on the site
.\gradlew.bat jpackage -PinstallerType=msi    # the installer winget runs
```

```bash
./gradlew tarball                             # Kubo-linux-x86_64.tar.gz
./gradlew jpackage -PinstallerType=deb        # Debian, Ubuntu and derivatives
./gradlew jpackage -PinstallerType=rpm        # Fedora, RHEL, Rocky, Alma, openSUSE
```

`jpackage` cannot build for a system other than the one it runs on. The Windows installers need Windows with the
WiX Toolset v3 on the PATH; the Linux ones need Linux with `fakeroot`, `binutils`, `dpkg-dev` and `rpm`. CI builds
both on a tag. Add `-PappVersion=1.4.0` to stamp a version.

### Tests

```powershell
.\gradlew.bat test                 # unit tests
.\gradlew.bat integrationTest      # real SSH round trips against a server started inside the tests
.\gradlew.bat check                # both, plus the coverage rule: 70 % of lines outside the UI
.\gradlew.bat jacocoTestReport     # coverage report in app/build/reports/jacoco
```

The integration tests are not mocks. They start an Apache MINA SSHD server in the test process and talk to it over
a real SSH connection.

```powershell
.\gradlew.bat serverTest           # Kubo's own windows against two throwaway Debian servers in Docker
```

`serverTest` needs Docker and a screen, takes a few minutes, and is not part of `check`: run it before a release. It
starts two servers, web-01 on a free local port and db-01 reachable from web-01 only. Then it drives the real
windows through linking db-01, opening it through web-01 and opening db-01's card in the files of web-01. It sends
files both ways, and gives the link write then root rights. It checks who enters where, closes a stranger's door, and removes
the link. Each step is checked on screen and on the servers. The pictures and `result.txt` land in
`app/build/reports/server-test`. The servers are deleted at the end unless
`-PkeepServers` is given. The test uses its own home folder, so your saved sessions and logs are never touched.

```powershell
.\gradlew.bat bridgeTest  -PbridgeA=user@host -PbridgeB=user@host -PbridgePassword=...
.\gradlew.bat networkTest -PvmA=user@host -PvmB=user@host -PvmPassword=...
```

Bridges need real kernels, so these two run against two Linux virtual machines rather than Docker. Both accounts
need sudo without a password. `bridgeTest` makes, tries and takes away a bridge without the screens, and checks
each side on the servers. `networkTest` signs in to the first machine through Kubo's windows, opens the second
through the link the first holds, builds a bridge from the card with the second's PostgreSQL offered, tries it,
opens the second server's card in Files, then removes the bridge. Its pictures land in
`app/build/reports/network-test`. Each run first takes away what an earlier run left.

The screens are checked by rendering them. Each `preview…` task (`previewScope`, `previewNetwork`, `previewUsers`,
`previewDocker`, `previewHealth` and the others) draws every state with sample data and no server, into the folder
given as argument. The pictures in this file came out of those tasks, rendered in English with
`KUBO_PREVIEW_LANG=en`, on a sample server with planted problems.

### Where things are

| Package | What is in it |
| --- | --- |
| `connection`, `connection.ssh` | SSH transport, host key trust, saved sessions, secret protection |
| `command` | One command and its result; the history of a session |
| `logs` | Writing and reading the session logs, and sealing the ones written in clear before |
| `vault` | The key worked out from the server's machine id, and the sealed file format |
| `monitor`, `monitor.parse` | Polling the machine, and reading the answers |
| `files` | File commands, uploads and downloads |
| `network` | Reading `ss`, the firewalls, PM2 and Nginx, and cross-referencing them |
| `services` | systemd units, their boot state and their dependencies |
| `packages` | apt and dpkg, each change simulated before it runs |
| `docker`, `redis` | Those two, over SSH |
| `privilege` | Root through sudo, always after asking |
| `model` | Plain records with no behaviour: servers, files, permissions, processes |
| `ui.*` | The JavaFX screens. Drawing is on canvases and kept apart from state. |

Continuous integration runs `check` on both Windows and Linux for every push, and builds the packages on a tag.

---

## FAQ

**Does Kubo install anything on the server?** No. No agent, no web panel, no package, no open port. It sends shell
commands over SSH.

**How is it different from Cockpit, Webmin or Portainer?** Those run on the server: Cockpit and Webmin serve a web
interface on a port of their own, Portainer runs as a container. Kubo runs on your computer and uses the SSH access
you already have, and it draws the server where those tools mostly list it.

**How is it different from PuTTY, Termius or MobaXterm?** Those are SSH clients: a terminal. Kubo shows the state of
the server as diagrams, with a terminal included.

**Do I need root?** No. Kubo reads what your account can read and marks what it could not ("needs root"). The root
button asks for your sudo password for one session.

**Can it tell if a server is compromised?** It shows the signs it can read: unknown listeners, known malware names,
backdoor ports, exposed databases, unexpected connections, accounts without a password, sudo rules that give a
root shell. It is not an antivirus and does not scan files.

**Is it free?** Free to use. The source is published so its claims can be checked; the licence is proprietary.

**Is this IPFS Kubo?** No. This Kubo is a desktop app for Linux server management by Gemmie, unrelated to the IPFS
implementation named Kubo (formerly go-ipfs).

---

## Licence and contact

Kubo is the intellectual property of **Gemmie**. Built and maintained by Awassi Nell Damas, in Kigali.

| | |
| --- | --- |
| **Download** | [github.com/Lightminedust/Kubo/releases](https://github.com/Lightminedust/Kubo/releases/latest) |
| **Website** | [kubo.gemmi-e.com](https://kubo.gemmi-e.com) |
| **Bugs and requests** | [open an issue](https://github.com/Lightminedust/Kubo/issues) |
| **Portfolio, and work enquiries** | [gemmi-e.com/contact](https://gemmi-e.com/contact) |
| **Email** | [nellawassi@gmail.com](mailto:nellawassi@gmail.com) |

If Kubo is useful to you, a star on the [release repository](https://github.com/Lightminedust/Kubo) helps more than
you would think.
