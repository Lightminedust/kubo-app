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

## New in [Kubo 2.1.0](https://github.com/Lightminedust/Kubo/releases/tag/v2.1.0)

- **A desktop.** Once connected, Kubo opens on the time, the machine, what there is to do and every screen one
  click away. Thirteen backgrounds, or a picture of yours: each one is a theme that every window wears.
- **Pageant.** Kubo signs in with the keys Pageant holds, and never has the key itself.

![The Kubo desktop: the machine, what there is to do, and every screen](docs/images/desktop.png)

[Release notes](https://github.com/Lightminedust/Kubo/releases/tag/v2.1.0) · [Nouveautés en français](app/src/main/resources/com/kubo/library/fr/news.txt)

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
| Which program calls which? | Nginx to the app, the app to its database and its cache, containers included, what each one calls outside, and how much they exchange right now |
| Who can sign in, and how do they get root? | Each account's keys and password through SSH, then every path to root: sudo, the docker group, the disk group |
| Which key opens which server? | Every authorized_keys line of every open server, matched by fingerprint to the private key that opens it, on this PC or on another server. Keys nobody known holds stand apart. A door that lands on root is red, one sshd keeps shut is dashed |
| Is something there that should not be? | Known malware names (kinsing, kdevtmpfsi, xmrig…) and backdoor ports (4444, 31337…) flagged with exposed databases |
| Why does the site not answer? | The route of a request from domain to program, the failing step in red |
| How are the containers wired? | Docker networks, published ports, mounts and volumes |

![Kubo port map of one port: the firewall rule in front of it, the program that calls it, the database and cache it calls, and what they exchange](docs/images/network-port.png)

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

**My GitHub** and the deploy keys go through the GitHub CLI (`gh`) of your computer, with the login you already have
there; when it is missing, through `gh` on the server. A server can also be signed in to GitHub on its own: `gh` on
that server gives a one-time code, you type it on github.com, and `gh` keeps the token on that server, in the account
you use there. Kubo shows the code and never reads the token. Commands run on your computer are marked `[local]` in
the session log.

### GitHub

![Kubo GitHub map: the repositories of a server, what each one has to commit, to push and to pull](docs/images/github-map.png)

Open **github** in the server navigation, or type `github` in **Ctrl+K**.

- **The map.** The Git repositories under `/srv`, `/var/www`, `/opt` and the home folders, each on its line to GitHub,
  with the commits that wait on one side or the other. What needs you comes first, with the action beside it.
- **Sign the server in.** When the server has no GitHub account, Kubo asks for a code, shows it, and waits for you to
  type it on github.com. It then says who the server is signed in as, tells when GitHub no longer accepts that
  account, and signs it out.
- **Commit and push.** Tick the files, read what changed in each, write a message. When git does not know who you are,
  your name and address are asked and kept for that repository only. The last commit can be taken back until it is
  pushed. Nothing is ever pushed by force.
- **Pull.** With `--ff-only`. When both sides have moved, Kubo joins them. If the same lines changed on both sides, it
  names the files and puts everything back as it was.
- **Branches and the graph.** Switch, create, push a branch, stash, and read the history as a commit graph with the
  files and the diff of each commit.
- **Clone.** For a private repository, Kubo makes a deploy key on the server: the private half never leaves it, and
  only the public half is added to GitHub.
- **My GitHub.** Your repositories, pull requests, issues, Actions runs and releases, read with `gh` on your computer
  (`gh auth login`).

Local changes are stashed, never discarded. With root on, git runs as the repository's owner, so file ownership does
not change.

Inside a clone, **Files** and the **editor** know git too, and only there:

- **Files.** Each file that changed says so in the tree, and each folder says how many. A line under the tree gives the
  branch, what is waiting, and the button to commit, push or pull. The repository opens beside the tree.
- **The editor.** What changed since the last commit is marked in the margin and listed, and each place can be put
  back. The commit that wrote the line you are on is named. An older version of the file can be taken back into the
  text, where nothing is written until you save. The file can be committed on its own.

GitHub Enterprise is not supported, and pull requests are read, not merged.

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
   git checkout v2.1.0
   ./gradlew jar -PappVersion=2.1.0
   sha256sum app/build/libs/app-2.1.0.jar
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
| `.kubo/sessions.json` | Your saved servers: address, user, which method, path to a key file, and the network card address of a machine that can be woken up from this network. Sealed |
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

What signs you in stays in memory only for as long as it serves:

- **The passphrase of a key** is wiped as soon as the key has been read.
- **The key, or your password**, stays while you are connected, so that Kubo can open the line again when it breaks.
  Disconnecting forgets it.
- **A sudo password** stays while root is on, and is wiped when you leave root or disconnect.

A password or a passphrase is written to disk **only if you tick "remember"**, and then:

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

Its hardware is drawn from the disk to what writes on it: each physical disk, its partitions, the RAID, LVM, btrfs or
ZFS over them, the folder it is mounted on, then the containers and programs that write there. A disk says what its
own SMART record says of it, a RAID says which disk it lost, and both have the action that goes with them: run the
disk's own test, compare the copies, install `smartmontools`. Versions of it that predate JSON are read too.
Temperatures, fans and a Raspberry Pi short of power are shown where the machine has them. A UPS is drawn between the
wall and the machine: when the mains go, the line is cut and the screen says how long the battery holds. A rented
server that has none of this shows none of it.

### Services

![The services of a server, what does not run first](docs/images/services.png)

A service can be running right now and still not be enabled at boot. It works until the next restart, then it is
gone, and nothing tells you. Kubo checks both states for every service and puts first the ones that need you: failed,
falling and coming back in a loop, or running today and gone after a restart.

Each fault comes with its reason and what fixes it. A port another program holds is named with that program. A
script that may not be run, or that was written on Windows, is set right in one click. A line its program refuses in
a configuration file opens in the editor at that file. When the journal does not say why, Kubo shows its last words
and does not guess.

Pick one to see who reaches it and through what, the ports it answers on, what it needs to run and what needs it.
Kubo tells when a program, its code or its settings changed on the disk since it started, and whether a reload is
enough or it has to restart. Its journal is under it, and opens over the screen. How the server started is drawn
too: what took time, and what waited for what.

Start, stop, restart, reload, enable or disable it, set a memory or processor limit, change its settings beside its
file and never in it, turn a script into a service, or remove one you made. Kubo refuses to stop SSH or the network,
because you would lose the server, and checks the settings of SSH before it restarts it.

### Files

![The file manager](docs/images/file-manager.png)

Browse the whole filesystem. Open and edit a text file, rename, copy, move, change permissions with the words
spelled out, download, delete, one file or several at once. Drag files from your computer to upload them. Folders
that belong to root open once you give your sudo password, so you can edit a config in `/etc` or drop a file into
`/var/www`.

Beside a folder, Kubo says what uses it: the site nginx serves from it, the service, app, container or Compose stack
that runs there, the scheduled task whose script is in it, the disk mounted on it, and whether it is running. **Go
to** takes the name of a site or a service as well as a path. Pick a file and its first lines are there without
opening it: a log is read from its end, and passwords and tokens in a settings file are hidden.

**Find** looks for a name or for words inside files, and opens the file at that line. It also lists the largest files
and the last ones changed. What you delete goes to a trash on the server first, and goes back where it was, with its
owner and its rights. If something else has taken its place since, Kubo does not write over it.

### Docker

![Kubo Docker map: what comes from the internet, the firewall, each project with its containers, and the volumes they write to](docs/images/docker-map.png)

Every container on one map, read from left to right: what comes from the internet, the firewall, the port, the
container, the containers it calls, and the volume it writes to. A port Docker opens past the firewall is drawn past
it. What is broken comes first, with its reason and what fixes it: a container that restarts without end, one that no
longer answers, a log with no limit, data in a volume that has no name. Newer versions of the images are listed.

Open a project to change it on its drawing: ports, variables and the `.env`, networks, volumes, limits, logs, or one
more container from a list such as a database, a cache or a storage. Before anything is applied, Kubo shows the lines
that change in the file and which containers restart.

`compose.yml`, `Dockerfile`, `daemon.json` and Kubernetes files open in the editor on a drawing of what they
describe, and their text is one click away. A mistake is shown on its line, with a fix when there is one.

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
| **Network** | Which ports are listening, and for each one whether it is really reachable from the internet, blocked, or local only. Kubo reads your firewall (UFW, firewalld, nftables or iptables) and compares. It names the program, PM2 app or Docker container behind each port, and draws which one calls which. Click a port and it gets its own map: the way in from outside and the rule that opens it, who calls it, what it calls, and what they are exchanging at that moment. A server too large for the window is also shown whole, in small, next to the map. Open and close ports, switch the firewall on and off. The map tells apart what comes from the internet, from the local network, from Tailscale and from WireGuard, and what comes in through a tunnel such as cloudflared with no port open, drawn cut when the tunnel reaches nobody. A server behind a home router is drawn behind it, and its ports are not called open to the internet when only the local network reaches them. Behind Traefik, Caddy or Nginx Proxy Manager, each container carries the names it answers to. Nginx has its own screen that draws how a request reaches each site and turns red at the step that breaks. A separate screen lists every address fail2ban and the firewall have shut out. |
| **Packages** | What waits comes first: security updates, an installation that stopped half way, a restart the server needs, a source that does not answer or whose key has expired. Pick an update to see which services it restarts and whether one of them carries your connection. Every change is simulated by apt before it is made and shows what would really change, including anything it would drag out with it. While apt works its output is followed to the end, and the line may break without stopping it. The history says what was installed, when and by whom, and takes a change back. Go back to a former version and stay on it, compare the settings file a package put aside with yours, add or remove a source with its key, have security fixes installed on their own. |
| **Users** | Accounts, SSH keys, sudo rules, groups, sign-in history and failed attempts, sshd settings. Each account is drawn with the ways in and the ways to root. |
| **Servers** | Every server you have, drawn as a schema read from left to right: this computer, the network each server is reached through (the internet, your router, a private network such as Tailscale), then each server with its ports in its wall. Inside it, its processor, memory and disk, the programs that answer, sorted by what they are for, and in words what needs a look: a full disk, a RAID that lost one, a processor too hot, failed services, updates that wait, a restart that waits. With many servers, the ones called alike that do the same job share a cabinet: what they have in common is said once, and each keeps a line with its own figures. One that calls the same port of four others or more, as monitoring does, says how many in place of a line to each, and a click draws them. An application kept by PM2 or supervisor goes by the name it has there: that name, its number and its port are all Kubo takes from its environment. A line that does not go through says where it stops: a cross when nobody answers or the server refuses, a lock when it asks for a password or a key. A saved server that does not answer can be called awake when its network card allows it and this computer is on its network; whether it comes is up to its BIOS. The saved servers can be looked at together without opening them, with one read-only command every ten seconds while the screen is in sight. Several can be open at once: each is a chip in the title bar, and Files goes from one to the other. What goes from one server to another is a line that ends on the very port it uses: SSH and what it may do, the database another server is connected to right now, a WireGuard bridge and whether it is live. When only the far end of a bridge is known, that machine is a dashed box. A link is an account on the second server with read, write or root rights, and a key made for it on the first; the second server opens through the first, and in Files it is a button beside "this computer". A bridge is a WireGuard tunnel between two servers, made over SSH with the kernel's own WireGuard: each key pair is made on its server and never leaves it, the UDP port answers the other server's address only, and through the tunnel only the ports you offer open. It is tried from both sides, comes back at boot, and is taken away without a trace. "Who enters where" matches keys and doors across this PC and every open server, and closes a door or locks down a key others can read. Private keys never leave their server: only fingerprints are read. |
| **Containers** | One screen with what the server has: Docker, Kubernetes, virtual machines. **Docker**: containers, networks, images, volumes, with their use, ports and mounts. Start, stop, restart, delete, read logs, open a terminal inside a container, browse its filesystem. Containers are grouped by Compose stack, and a stack is drawn whole in the order it starts, even when nobody started it. Its file opens in Kubo's editor, and what applying it would change is shown on the drawing first. Update it from its registry, go back to the images it had before, restart it, take it down. No volume is ever deleted on the way, and a volume that has no name, which the next start would not find again, is said before. **Kubernetes** (`kubectl`, `k3s` or `microk8s`): each workload on the nodes it runs on, with why a pod does not start, what it asks for and what it uses. Restart, scale, go back to an earlier version, read the logs of a crash, close a node. **Machines** (Proxmox or libvirt): each host filled by the memory its machines were given, and what is given beyond what it has. Start, shut down, reboot, force off, pause, keep a state and go back to it. A running machine whose address is known opens as a server of its own, or is linked to the host in one card. |
| **Apps** | What pm2 and supervisor keep running. The ones in trouble come first, each with what matters most about it: when it crashed and on what, that it falls again and again while pm2 says it runs, how many of its processes are up, or that it would not come back after a reboot. The one you pick is drawn: who reaches it and through what (the name people type, nginx, a tunnel, the firewall), its processes with their processor and memory, and the programs it calls. Under it, what happened to it: when it fell and why, when the server restarted, and whether it comes back the next time, next to what fixes it when it does not. How many processes an app runs is chosen on a drawing of the server's cores, when you start a new one, or later for a cluster. Read the log of one process, install pm2 on a server that has neither. |
| **Tasks** | Cron jobs and systemd timers in the order they will run, on the server's clock. The ones with something wrong come first, each with its reason: it failed and what it said, it did not run, or cron never starts it. Cron leaves some lines out without a word, for a dot in the name of their file or because others may write it, and starts some that cannot run, for a program it does not see or a script written on Windows: Kubo says which, next to what fixes it. The one you pick is drawn: its hours, the script it starts, and what that script saves, sends, deletes or restarts, with the size and date of the last file it wrote. Under it, its runs: pick one and read what it wrote. The hours of a new task are picked where the server is not busy, Kubo tells what its script will do, and it can be tried the way cron would run it before it is saved. Cron keeps neither what a task writes nor how it ends: Kubo can have both kept in the server's journal, with nothing installed. |
| **GitHub** | The Git repositories of the server on a map, with what each has to commit, push or pull. Sign the server in to GitHub, commit chosen files, push, pull, join both sides, branches, a commit graph, clone with a deploy key. |
| **Databases** | One screen for PostgreSQL, MySQL or MariaDB, and Redis, on the host or in Docker. **SQL**: the size of each database and table, indexes never read, dead rows, who is connected and who blocks whom, the slowest queries, a copy to keep. Kubo asks the database as its own administrator through root, so no database password is ever typed or saved. **Redis**: keys by type, editing a hash or list or set as JSON, memory use, slow queries, a live monitor and a console. It never runs `KEYS *` on your database. |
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

### When the line breaks

Kubo opens it again by itself and the windows stay where they are. Each one says how long the line has been cut, and
when the next try is. The server has to show the same key as before, and nothing is sent to it otherwise.

A command that changes something is sent once, never twice. If the line breaks before its answer, Kubo says that it
may have been done. What only reads is asked again. A file on its way starts again once the line is back, and a log
being followed goes on, with a mark where it was cut. When it is the server that restarted, the main window says at
what time, and the health board checks again by itself a minute later.

What Kubo reads by itself stays light: one reading at a time, each followed by a rest of four times what it took, up
to a minute. A reading that passes its limit is stopped on the server too.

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
both on a tag. Add `-PappVersion=2.1.0` to stamp a version.

### Tests

```powershell
.\gradlew.bat test                 # unit tests
.\gradlew.bat integrationTest      # real SSH round trips against a server started inside the tests
.\gradlew.bat check                # both, plus the coverage rule: 70 % of lines outside the UI
.\gradlew.bat jacocoTestReport     # coverage report in app/build/reports/jacoco
```

The integration tests are not mocks. They start an Apache MINA SSHD server in the test process and talk to it over
a real SSH connection, on a road that is cut, frozen or closed on purpose.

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
.\gradlew.bat dataTest databasesTest            # PostgreSQL, MySQL and Redis: the services, then the screen
.\gradlew.bat clusterTest machinesTest          # a k3s cluster of two nodes, and libvirt with real machines
.\gradlew.bat containersWindowTest fleetTest    # the containers screen, then several servers at once
.\gradlew.bat appsTest                          # pm2 and supervisor, on a server that is restarted on the way
.\gradlew.bat tasksTest                         # cron and systemd timers, on a server that runs them
.\gradlew.bat servicesTest                      # systemd services that fail, change, stop and come back
.\gradlew.bat packagesTest                      # apt on Debian and Ubuntu, which downloads real packages
.\gradlew.bat filesTest                         # the files screen: reading, changing, finding, the trash
.\gradlew.bat githubTest                        # the github screen: sign in, commit, push, pull, join
.\gradlew.bat cloneTest                         # files and the editor inside a clone
.\gradlew.bat lineTest                          # the windows while their line goes silent, breaks and comes back
```

These start what they need in Docker and take it down at the end. A Proxmox host is only checked with written
answers: there is none in the tests.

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

```powershell
.\gradlew.bat hardwareTest -Pvm=user@host -PvmPassword=...   # disks, RAID, btrfs and ZFS
.\gradlew.bat edgeTest     -Pvm=user@host -PvmPassword=...   # the network map behind a router, WireGuard, a tunnel
.\gradlew.bat stacksTest   -Pvm=user@host -PvmPassword=...   # Compose stacks, Traefik and Caddy
```

These three need a throwaway Ubuntu virtual machine, because they install packages, build disks out of files and break
them on purpose. Never give them a server you keep. `cloudflared` and Nginx Proxy Manager are stand-ins there. SMART
records are read from what `smartctl` 6.6, 7.0 and 7.4 answered for the same emulated disks. Temperatures, fans, a UPS
and a Raspberry Pi are checked with written answers.

The screens are checked by rendering them. Each `preview…` task (`previewScope`, `previewNetwork`, `previewUsers`,
`previewDocker`, `previewHealth` and the others) draws every state with sample data and no server, into the folder
given as argument. The pictures in this file came out of those tasks, rendered in English with
`KUBO_PREVIEW_LANG=en`, on a sample server with planted problems.

### Filmed demonstrations

Double-click `demo.bat`. It opens the real Kubo on servers made up for the purpose and uses it by itself while you
record the screen.

1. A list of the films opens at the bottom right of the screen. Choose one: click it, or use the arrows and Enter.
2. The servers it needs start and are put in order. A card says where each one is.
3. Kubo opens. Start your recorder and press F9: the film begins three seconds later. F8 stops it.
4. Once it is over, → plays the next film, R plays it again, ← goes back to the list and Escape leaves.

| Film | What it shows |
| --- | --- |
| `connect` | A first connection: the server's key, the health board, root |
| `exposed` | A Redis open to the internet, found, understood and closed |
| `update` | A Compose stack updated, then taken back to the version before |
| `config` | An nginx mistake refused, then the change applied without a cut |
| `script` | A backup script: what it touches, when it starts, its run followed |
| `files` | The file tree, a picture, an archive, the rights |
| `databases` | Who blocks whom, what takes the room, the slowest queries |
| `disks` | A disk giving up, what is stored on it, its own test |
| `power` | The mains cut at home, and how long the battery holds |
| `house` | A server behind a home router, with Tailscale and a tunnel |
| `apps` | From the name of a site to its container, its folder and its disks |
| `guests` | Virtual machines: one started, a state kept, and back to it |
| `wake` | A server asleep, called and awake again |
| `cluster` | What crashes in a small Kubernetes cluster, and why |
| `servers` | Three servers on one schema, and who enters where |

While a film plays, your mouse does nothing in Kubo: only the pointer of the film counts.

```powershell
.\gradlew.bat demo -Pfilm=power,house     # only these
.\gradlew.bat demo -Plang=fr              # Kubo in French
.\gradlew.bat demo -Ppace=1.2             # a little faster
.\gradlew.bat demo -Prehearse             # no card and no key: a picture a second in app/build/reports/demo
```

The servers are three [Multipass](https://canonical.com/multipass) machines, `kubo-demo-web`, `kubo-demo-db` and
`kubo-demo-home`. The first run makes them, which takes several minutes, and each film puts back what the last one
changed. `demo.bat` stops them at the end; `multipass delete --purge` followed by their names removes them. Kubo uses
a home folder of its own there, so your sessions never appear.

Every name, address and key in them is invented. Docker, Kubernetes, PostgreSQL, nginx, the RAID and the virtual
machines really run. What a virtual machine cannot have is a recorded answer: the SMART records, the temperatures, the
fan, the UPS, Tailscale and the tunnel. Jellyfin, Immich, Home Assistant and Paperless are small pages under those
names, and the virtual machines are tiny Linux systems. In `wake` the call is really sent, and the demonstration then
starts the machine itself, because a virtual network card wakes nobody.

The scenes are written in `app/src/serverTest/java/com/kubo/demo/Films.java`, in the words of the screen.

### Where things are

| Package | What is in it |
| --- | --- |
| `connection`, `connection.ssh` | SSH transport, the line and what opens it again, host key trust, saved sessions, secret protection |
| `command` | One command and its result; the history of a session |
| `logs` | Writing and reading the session logs, and sealing the ones written in clear before |
| `vault` | The key worked out from the server's machine id, and the sealed file format |
| `monitor`, `monitor.parse` | Polling the machine, and reading the answers |
| `files` | File commands, uploads and downloads, search, the trash, what each folder is used for |
| `network` | Reading `ss`, the firewalls, PM2 and Nginx, and cross-referencing them |
| `services` | systemd units, their boot state, why one fails and what changed since it started |
| `packages` | apt and dpkg, each change simulated before it runs |
| `docker`, `kubernetes`, `machines` | Containers, clusters and virtual machines, over SSH |
| `hardware` | Disks, arrays, SMART records, temperatures and power, over SSH |
| `databases`, `redis` | PostgreSQL, MySQL and Redis, over SSH |
| `privilege` | Root through sudo, always after asking |
| `model` | Plain records with no behaviour: servers, files, permissions, processes |
| `ui.*` | The JavaFX screens. Drawing is on canvases and kept apart from state. |

Continuous integration runs `check` on both Windows and Linux for every push, and builds the packages on a tag.

---

## FAQ

**Does Kubo install anything on the server?** No. No agent, no web panel, no package, no open port. It sends shell
commands over SSH. A tool that a screen can use, such as `smartmontools` for the health of a disk, is installed only
when you press the button for it.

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
