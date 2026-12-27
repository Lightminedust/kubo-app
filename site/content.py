# -*- coding: utf-8 -*-
"""The words of kubo.gemmi-e.com, in English and in French. Every pair is (english, french).

The release notes and the library are not here: they are read from the app's own books in
app/src/main/resources/com/kubo/library, so the site and the app always say the same thing.
The facts about the other programs are in compare.py, with the pages they were read on.
"""

SITE = "https://kubo.gemmi-e.com"
STUDIO = "https://gemmi-e.com/contact"
REDDIT = "https://www.reddit.com/r/Gemmie/"
YOUTUBE = "https://www.youtube.com/@gemmie_a"
GITHUB = "https://github.com/Lightminedust/Kubo"
ISSUES = "https://github.com/Lightminedust/Kubo/issues"
COMMENT = "https://github.com/Lightminedust/Kubo/issues/new"
SOURCE = "https://github.com/Lightminedust/kubo-app"
RELEASES = "https://github.com/Lightminedust/Kubo/releases/latest"
OWNER_GITHUB = "https://github.com/Lightminedust"
EMAIL = "nellawassi@gmail.com"
MAILTO = "mailto:" + EMAIL + "?subject=Kubo"
MAC_ARM = "/download/Kubo-macos-aarch64.dmg"
MAC_INTEL = "/download/Kubo-macos-x86_64.dmg"
MSI = "/download/Kubo.msi"

# Names the books use for their pictures, and the preview each one is made from (see shots.py).
PICTURES = {
    "server-overview": "server-company", "network-port-map": "network", "network-port": "network-port-app",
    "network-connections": "network-connections", "firewall": "network-firewall",
    "nginx-route": "network-nginx",
    "ssh-access-map": "users", "users-person": "users-one-alex", "keys-map": "keys",
    "docker-map": "docker", "docker-project": "bench-shop",
    "databases-map": "databases-home", "databases-links": "databases-links",
    "databases-redis": "databases-redis", "databases-new": "databases-new",
    "github-map": "github", "services": "services-postgres", "apps": "apps", "tasks": "tasks-running",
    "packages": "packages", "file-manager": "files-places", "files-archive": "files-archive",
    "files-properties": "files-properties", "script-run": "editor-script-deploy-run", "conf-nginx": "conf-nginx",
    "servers-network": "servers", "servers-many": "servers-company", "servers-trust": "servers-trust",
    "servers-bridge": "servers-bridge-making", "logs": "logs", "hardware-nas": "hardware-nas",
}

T = {
    # ---- head ----
    "title": ("Kubo · Free desktop app that draws a Linux server over SSH",
              "Kubo · L'application gratuite qui dessine un serveur Linux en SSH"),
    "description": ("Kubo reads a Linux server over SSH and draws it: ports, firewall, Docker, databases, keys, "
                    "users, files, git. Nothing installed on the server. Free for Windows, macOS and Linux.",
                    "Kubo lit un serveur Linux en SSH et le dessine : ports, pare-feu, Docker, bases de données, clés, "
                    "utilisateurs, fichiers, git. Rien d'installé sur le serveur. Gratuit pour Windows, macOS et Linux."),
    "og_alt": ("Kubo: your Linux server, drawn", "Kubo : votre serveur Linux, dessiné"),
    "keywords": ("linux server gui, ssh client, server management, vps, open ports, firewall, docker gui, redis gui, "
                 "mongodb over ssh, ssh keys, sudo, cron, systemd, cockpit alternative, webmin alternative, "
                 "portainer alternative",
                 "interface serveur linux, client ssh, administration serveur, vps, ports ouverts, pare-feu, docker, "
                 "redis, mongodb en ssh, clés ssh, sudo, cron, systemd, alternative à cockpit, alternative à webmin, "
                 "alternative à portainer"),

    # ---- bar ----
    "skip": ("skip to the content", "aller au contenu"),
    "nav_screens": ("Screens", "Écrans"),
    "nav_library": ("Library", "Bibliothèque"),
    "nav_compare": ("Compare", "Comparer"),
    "nav_news": ("What's new", "Nouveautés"),
    "nav_gemmie": ("Gemmie", "Gemmie"),
    "nav_download": ("Download", "Télécharger"),
    "menu": ("Menu", "Menu"),
    "home": ("Home", "Accueil"),

    # ---- hero ----
    "hero_h1": ("Your Linux server, drawn.", "Votre serveur Linux, dessiné."),
    "hero_lede": ("Kubo connects over SSH, sends the commands you would have typed, and draws the answers: "
                  "who talks to whom, which doors are open, what needs you.",
                  "Kubo se connecte en SSH, envoie les commandes que vous auriez tapées et dessine les réponses : "
                  "qui parle à qui, quelles portes sont ouvertes, ce qui a besoin de vous."),
    "get": ("Download", "Télécharger"),
    "get_win": ("Download for Windows", "Télécharger pour Windows"),
    "get_mac": ("Download for macOS", "Télécharger pour macOS"),
    "get_linux": ("Download for Linux", "Télécharger pour Linux"),
    "see_screens": ("See the screens", "Voir les écrans"),
    "facts": ("Free, no account. Windows, macOS, Linux.", "Gratuit, sans compte. Windows, macOS, Linux."),
    "hero_new": ("Version {v}: every screen redrawn", "Version {v} : chaque écran redessiné"),
    "map_alt": ("A small server drawn from five commands: the internet, the firewall, the ports, three containers, "
                "a database, and who can become root",
                "Un petit serveur dessiné à partir de cinq commandes : Internet, le pare-feu, les ports, trois "
                "conteneurs, une base de données, et qui peut devenir root"),

    # ---- the stage ----
    "stage_h2": ("One window for the whole server", "Une seule fenêtre pour tout le serveur"),
    "stage_all": ("All {n} screens", "Les {n} écrans"),
    "sample": ("Sample server", "Serveur d'exemple"),

    # ---- three facts ----
    "three": ([("Nothing to install on the server",
                "An SSH account is enough. No agent, no web page, no port to open. Close Kubo, and the server is as it was."),
               ("Every part linked to the others",
                "Redis is shown with the service that asks it, a port with its container and its firewall rule, a key with the accounts it opens."),
               ("The shell is still there",
                "Kubo saves you the long commands and writes down each one it sends. When you want to type, a shell is one click away.")],
              [("Rien à installer sur le serveur",
                "Un compte SSH suffit. Ni agent, ni page web, ni port à ouvrir. Fermez Kubo, et le serveur est comme avant."),
               ("Chaque élément relié aux autres",
                "Redis est montré avec le service qui l'interroge, un port avec son conteneur et sa règle de pare-feu, une clé avec les comptes qu'elle ouvre."),
               ("Le shell est toujours là",
                "Kubo vous épargne les longues commandes et note chacune de celles qu'il envoie. Pour taper vous-même, un shell est à un clic.")]),

    # ---- the door to the comparison ----
    "versus_h2": ("Cockpit, Webmin, Portainer, MobaXterm, Termius?", "Cockpit, Webmin, Portainer, MobaXterm, Termius ?"),
    "versus_p": ("Good programs, made for something else. See where each one runs, what it shows, and when to choose it instead of Kubo.",
                 "De bons programmes, faits pour autre chose. Voyez où chacun tourne, ce qu'il montre, et quand le préférer à Kubo."),
    "versus_go": ("Compare them", "Les comparer"),

    # ---- gemmie on the home page ----
    "maker_h2": ("Made by one person", "Fait par une seule personne"),
    "maker_p": ("Gemmie is the studio of Awassi Nell Damas, a software developer in Kigali. Kubo started as a small window "
                "to move files to a server. The rest came one need at a time.",
                "Gemmie est le studio d'Awassi Nell Damas, qui développe des logiciels à Kigali. Kubo a commencé comme une petite "
                "fenêtre pour envoyer des fichiers sur un serveur. Le reste est venu un besoin à la fois."),
    "maker_story": ("The story of Kubo", "L'histoire de Kubo"),
    "maker_site": ("The studio", "Le studio"),

    # ---- the request ----
    "ask_h2": ("Does Kubo help you? Say it.", "Kubo vous sert ? Dites-le."),
    "ask_p": ("Kubo is downloaded a lot, and few people say what they think of it. A star, a comment or a mail encourages me, and tells me what to do next.",
              "Kubo est beaucoup téléchargé, et peu de gens disent ce qu'ils en pensent. Une étoile, un commentaire ou un mail m'encourage, et me dit quoi faire ensuite."),
    "ask_star": ("Give a star", "Mettre une étoile"),
    "ask_star_sub": ("on the GitHub page", "sur la page GitHub"),
    "ask_comment": ("Leave a comment", "Laisser un commentaire"),
    "ask_comment_sub": ("an idea, a problem, a word", "une idée, un problème, un mot"),
    "ask_mail": ("Write to me", "M'écrire"),
    "ask_after": ("While it downloads: Kubo is free and made by one person. A star on GitHub is the simplest way to say thank you.",
                  "Pendant le téléchargement : Kubo est gratuit et fait par une seule personne. Une étoile sur GitHub est la façon la plus simple de dire merci."),

    # ---- doors at the bottom of the home page ----
    "doors": ([("screens", "Screens", "What each one shows and sends"),
               ("library", "Library", "How it works, what it keeps, the questions"),
               ("news", "What's new", "Every version")],
              [("screens", "Écrans", "Ce que chacun montre et envoie"),
               ("library", "Bibliothèque", "Comment il fonctionne, ce qu'il garde, les questions"),
               ("news", "Nouveautés", "Chaque version")]),

    # ---- the screens page ----
    "screens_title": ("Every screen of Kubo: ports, Docker, databases, keys, users, files",
                      "Tous les écrans de Kubo : ports, Docker, bases de données, clés, utilisateurs, fichiers"),
    "screens_desc": ("The {n} screens of Kubo with their pictures, what each one shows, what you can change there, and the commands it sends over SSH.",
                     "Les {n} écrans de Kubo avec leurs images, ce que chacun montre, ce qu'on peut y changer, et les commandes qu'il envoie en SSH."),
    "screens_h1": ("Screens", "Écrans"),
    "does": ("What you do there", "Ce qu'on y fait"),
    "sends": ("What it sends", "Ce qu'il envoie"),
    "more_library": ("More in the library", "La suite dans la bibliothèque"),
    "prev": ("Previous", "Précédent"),
    "next": ("Next", "Suivant"),

    # ---- the library page ----
    "library_title": ("Kubo library: how it reads a server, what it keeps, every screen",
                      "Bibliothèque de Kubo : comment il lit un serveur, ce qu'il garde, chaque écran"),
    "library_h1": ("Library", "Bibliothèque"),
    "library_desc": ("How Kubo reads a Linux server over SSH, how your data is sealed, the rules it keeps with root, "
                     "every screen and every flaw it flags.",
                     "Comment Kubo lit un serveur Linux en SSH, comment vos données sont scellées, les règles qu'il "
                     "respecte avec root, chaque écran et chaque faille qu'il repère."),
    "part_start": ("Start", "Commencer"),
    "part_screens": ("Screen by screen", "Écran par écran"),
    "part_reference": ("Reference", "Référence"),

    # ---- the news page ----
    "news_title": ("What's new in Kubo: every version", "Nouveautés de Kubo : toutes les versions"),
    "news_h1": ("What's new", "Nouveautés"),
    "news_desc": ("Release notes of Kubo, the desktop app that draws a Linux server over SSH. Version 2.0: every screen "
                  "redrawn, databases, keys and tokens, git, a line that opens again.",
                  "Les notes de version de Kubo, l'application de bureau qui dessine un serveur Linux en SSH. Version 2.0 : "
                  "chaque écran redessiné, bases de données, clés et jetons, git, une ligne qui se rouvre."),
    "news_lede": ("Every version of Kubo, the newest first.", "Chaque version de Kubo, la plus récente d'abord."),
    "news_before": ("Before", "Avant"),
    "news_next": ("next version", "prochaine version"),

    # ---- the comparison page ----
    "compare_title": ("Kubo compared with Cockpit, Webmin, Portainer, MobaXterm and Termius",
                      "Kubo comparé à Cockpit, Webmin, Portainer, MobaXterm et Termius"),
    "compare_desc": ("Where each program runs, what it needs on the server, what it shows, what it costs, and when it is "
                     "a better choice than Kubo. Facts read on the official pages in December 2026.",
                     "Où chaque programme tourne, ce qu'il demande au serveur, ce qu'il montre, ce qu'il coûte, et quand il "
                     "est un meilleur choix que Kubo. Faits relevés sur les pages officielles en décembre 2026."),
    "compare_h1": ("Kubo and the others", "Kubo et les autres"),
    "compare_lede": ("When Kubo began, its author had never heard of Cockpit and wanted to move folders to a server. "
                     "It shows in the result.",
                     "Quand Kubo a commencé, son auteur n'avait jamais entendu parler de Cockpit et voulait envoyer des "
                     "dossiers sur un serveur. Cela se voit dans le résultat."),
    "compare_pick": ("Compare Kubo with", "Comparer Kubo avec"),
    "compare_better": ("Choose {x} when", "Choisissez {x} quand"),
    "compare_kubo": ("Choose Kubo when", "Choisissez Kubo quand"),
    "compare_all": ("All of them, line by line", "Tous, ligne par ligne"),
    "compare_checked": ("Read on the official pages in December 2026. “Not listed” means that those pages do not mention it. "
                        "A mistake, or something that has changed? {mail}",
                        "Relevé sur les pages officielles en décembre 2026. « Non indiqué » veut dire que ces pages n'en parlent pas. "
                        "Une erreur, ou un changement ? {mail}"),
    "compare_mail": ("Write to me", "Écrivez-moi"),
    "compare_sources": ("Pages read", "Pages lues"),
    "your_pc": ("your computer", "votre ordinateur"),
    "your_server": ("your server", "votre serveur"),
    "other_servers": ("other servers", "autres serveurs"),
    "nothing_added": ("nothing added", "rien d'ajouté"),

    # ---- the story page ----
    "gemmie_title": ("Gemmie, the studio that makes Kubo", "Gemmie, le studio qui fait Kubo"),
    "gemmie_desc": ("Why Kubo exists, and who makes it: Awassi Nell Damas, one developer in Kigali, under the name Gemmie.",
                    "Pourquoi Kubo existe, et qui le fait : Awassi Nell Damas, à Kigali, sous le nom de Gemmie."),
    "gemmie_h1": ("Why Kubo exists", "Pourquoi Kubo existe"),
    "gemmie_story": ([
        "My name is Awassi Nell Damas. I write software in Kigali, under the name Gemmie. Running servers is not my trade.",
        "I had a server, trouble with Linux, and little time. Sending a folder meant looking up a command. Opening a port meant looking up another. So I wrote a small window that transferred files. That was the first module, and it is still there: Files.",
        "Then I wanted to know whether a port was really open. Then which container used it. Then what called that container. Each answer took several commands, and the work was in putting their results together. Kubo sends those commands when a screen opens, puts the answers together, and draws them.",
        "I wrote it in Java because I was learning Java and had already made windows with JavaFX. I had never heard of Cockpit. It was first a way to test myself.",
        "Kubo does not claim to replace the command line. If you know Linux well, it saves you typing. If you are starting, you see what a permission changes before you change it.",
        "It has a limit I prefer to say plainly: while Kubo is closed, nobody watches the server. No history, no alert.",
    ], [
        "Je m'appelle Awassi Nell Damas. J'écris des logiciels à Kigali, sous le nom de Gemmie. L'administration de serveurs n'est pas mon métier.",
        "J'avais un serveur, du mal avec Linux, et peu de temps. Envoyer un dossier demandait de chercher une commande. Ouvrir un port, d'en chercher une autre. J'ai donc écrit une petite fenêtre qui transférait des fichiers. C'était le premier module, et il est toujours là : Fichiers.",
        "Ensuite j'ai voulu savoir si un port était vraiment ouvert. Puis quel conteneur s'en servait. Puis ce qui appelait ce conteneur. Chaque réponse demandait plusieurs commandes, et le travail était de recouper leurs résultats. Kubo envoie ces commandes à l'ouverture d'un écran, recoupe les réponses et les dessine.",
        "Je l'ai écrit en Java parce que j'apprenais Java et que j'avais déjà fait des fenêtres avec JavaFX. Je n'avais jamais entendu parler de Cockpit. C'était d'abord une façon de me tester.",
        "Kubo ne prétend pas remplacer la ligne de commande. Si vous connaissez bien Linux, il vous évite de taper. Si vous débutez, vous voyez ce qu'une permission change avant de la changer.",
        "Il a une limite que je préfère dire clairement : tant que Kubo est fermé, personne ne surveille le serveur. Ni historique, ni alerte.",
    ]),
    "studio_h2": ("The studio", "Le studio"),
    "studio_facts": ([("Who", "one developer, in Kigali"),
                      ("Makes", "web and mobile apps, online shops, APIs, Linux servers, AI integration, technical audits"),
                      ("Answers", "within 24 hours")],
                     [("Qui", "un seul développeur, à Kigali"),
                      ("Fait", "apps web et mobiles, boutiques en ligne, API, serveurs Linux, intégration d'IA, audits techniques"),
                      ("Répond", "sous 24 heures")]),
    "studio_go": ("Start a project", "Démarrer un projet"),
    "follow_h2": ("Follow", "Suivre"),
    "social": ([("r/Gemmie", "on Reddit", REDDIT), ("@gemmie_a", "on YouTube", YOUTUBE),
                ("Lightminedust", "on GitHub", OWNER_GITHUB)],
               [("r/Gemmie", "sur Reddit", REDDIT), ("@gemmie_a", "sur YouTube", YOUTUBE),
                ("Lightminedust", "sur GitHub", OWNER_GITHUB)]),

    # ---- download ----
    "dl_total": ("downloads so far", "téléchargements à ce jour"),
    "installer": ("installer", "installeur"),
    "portable": ("portable", "portable"),
    "any_distro": ("any distribution", "toute distribution"),
    "win_note": ("Not signed yet: if Windows warns, <b>More info → Run anyway</b>.",
                 "Pas encore signé : si Windows prévient, <b>Informations complémentaires → Exécuter quand même</b>."),
    "mac_note": ("Not notarized yet: the first time, Control-click Kubo and choose <b>Open</b>.",
                 "Pas encore notarisé : la première fois, clic avec Contrôle sur Kubo, puis <b>Ouvrir</b>."),
    "linux_note": ("x86-64, GTK 3. Kubo runs on your computer, not on the server.",
                   "x86-64, GTK 3. Kubo tourne sur votre ordinateur, pas sur le serveur."),
    "dl_title": ("Download Kubo", "Télécharger Kubo"),
    "get_free": ("Free, no account", "Gratuit, sans compte"),
    "this_pc": ("this computer", "cet ordinateur"),
    "sys_win": ("10 and 11", "10 et 11"),
    "sys_mac": ("Apple silicon, Intel", "Apple silicon, Intel"),
    "sys_linux": ("deb, rpm, tar.gz", "deb, rpm, tar.gz"),
    "msi": ("msi package", "paquet msi"),
    "other_files": ("Other files", "Autres fichiers"),
    "started": ("The download has started", "Le téléchargement a commencé"),
    "dl_other": ("Every file with its SHA-256, on GitHub", "Chaque fichier avec son SHA-256, sur GitHub"),
    "close": ("Close", "Fermer"),
    "copy": ("copy", "copier"),

    # ---- footer ----
    "foot_product": ("A Gemmie product. © 2026 Gemmie", "Un produit Gemmie. © 2026 Gemmie"),
    "foot_ip": ("Kubo is the intellectual property of Gemmie. Not related to the IPFS implementation of the same name.",
                "Kubo est la propriété intellectuelle de Gemmie. Sans lien avec l'implémentation IPFS du même nom."),
    "foot_counter": ("This site counts downloads and clicks to GitHub and Gemmie. Counts only: no cookie, no address kept.",
                     "Ce site compte les téléchargements et les clics vers GitHub et Gemmie. Des nombres seulement : aucun cookie, aucune adresse gardée."),
    "foot_code": ("Code", "Code"),
    "foot_source": ("Source code", "Code source"),
    "foot_releases": ("Releases", "Versions"),
    "foot_issues": ("Issues", "Tickets"),
    "foot_feed": ("Releases feed", "Flux des versions"),
    "questions": ("Questions", "Questions"),

    # ---- 404 ----
    "nf_title": ("Kubo · nothing here", "Kubo · rien ici"),
    "nf_h1": ("Nothing listens here.", "Rien n'écoute ici."),
    "nf_p": ("This page does not exist. The rest of the site answers.", "Cette page n'existe pas. Le reste du site répond."),
}

# The five commands of the drawing on the home page, and the part of the drawing each one gives.
COMMANDS = [("ufw", "ufw status"), ("ss", "ss -tulpn"), ("docker", "docker ps"), ("inspect", "docker inspect"),
            ("people", "getent passwd")]
MAP_WORDS = {"internet": ("internet", "internet"), "ways": ("2 ways in", "2 entrées"), "allowed": ("2 ports allowed", "2 ports permis"),
             "server": ("server", "serveur"), "closed": ("closed", "fermé"), "only": ("this server only", "ce serveur seulement"),
             "key": ("key", "clé")}

# The screens shown on the home page.
STAGE = ["network", "docker", "databases", "keys", "access", "files"]
STAGE_SHOT = {"network": "network-port-app"}  # another picture than the first of its screen

GROUPS = [
    ("server", ("The server", "Le serveur")),
    ("running", ("What runs", "Ce qui tourne")),
    ("work", ("Files and code", "Fichiers et code")),
    ("around", ("Around it", "Autour")),
]


def screen(id, group, sign, tone, lib, name, line, does, sends, shots):
    return dict(id=id, group=group, sign=sign, tone=tone, lib=lib, name=name, line=line, does=does, sends=sends, shots=shots)


# lib: the chapter of the library that goes further, by its place in the book (the same in both languages).
SCREENS = [
    screen("server", "server", "server", "cyan", 4, ("Server", "Serveur"),
           ("What needs you on the left, the machine and its programs on the right.",
            "Ce qui a besoin de vous à gauche, la machine et ses programmes à droite."),
           (["See failed services, waiting updates, a full disk, a database open to the internet, and fix them from the same line",
             "See the programs by what they are for: web, apps, data, mail, containers",
             "See what changed since your last visit"],
            ["Voir les services en échec, les mises à jour en attente, un disque plein, une base ouverte sur Internet, et corriger depuis la même ligne",
             "Voir les programmes selon leur usage : web, apps, données, courrier, conteneurs",
             "Voir ce qui a changé depuis votre dernière visite"]),
           ["df", "systemctl list-units", "journalctl", "apt list --upgradable"],
           [("server-company", "A company server: what needs you, the machine, the programs by use", "Un serveur d'entreprise : ce qui a besoin de vous, la machine, les programmes par usage")]),
    screen("network", "server", "globe", "magenta", 5, ("Network", "Réseau"),
           ("What the internet really reaches: each port with its program, its firewall rule and its container.",
            "Ce qu'Internet atteint vraiment : chaque port avec son programme, sa règle de pare-feu et son conteneur."),
           (["Click a port to get its own map: who calls it, what it calls, how much they exchange",
             "Open or close a port, limit it to one address, ban an address",
             "Spot a port Docker publishes past the firewall, a database left open, a program named like known malware",
             "Find why the server cannot go out: gateway, DNS, route"],
            ["Cliquer sur un port pour avoir sa propre carte : qui l'appelle, ce qu'il appelle, combien ils échangent",
             "Ouvrir ou fermer un port, le limiter à une adresse, bannir une adresse",
             "Repérer un port que Docker publie à côté du pare-feu, une base laissée ouverte, un programme au nom de malware connu",
             "Trouver pourquoi le serveur ne sort plus : passerelle, DNS, route"]),
           ["ss -tulpn", "ufw status numbered", "nft list ruleset", "fail2ban-client status"],
           [("network", "The port map: the internet, the firewall, each program", "La carte des ports : Internet, le pare-feu, chaque programme"),
            ("network-port-app", "One port, with who calls it and what it calls", "Un port, avec qui l'appelle et ce qu'il appelle"),
            ("network-home", "A server at home: the router, the local network, a tunnel", "Un serveur à la maison : la box, le réseau local, un tunnel")]),
    screen("access", "server", "users", "cyan", 7, ("Users and root", "Utilisateurs et root"),
           ("Who can sign in, and every way to root, through sudo or around it.",
            "Qui peut se connecter, et chaque chemin vers root, par sudo ou à côté."),
           (["Follow one person from the internet to root: keys, groups, commands asked as root",
             "Invite someone with a key limited to the files, one command or one port, until a date",
             "Change groups and sudo rules without writing the syntax",
             "Spot a sudo rule that opens a root shell"],
            ["Suivre une personne d'Internet jusqu'à root : clés, groupes, commandes demandées en root",
             "Inviter quelqu'un avec une clé limitée aux fichiers, à une commande ou à un port, jusqu'à une date",
             "Changer les groupes et les règles sudo sans écrire la syntaxe",
             "Repérer une règle sudo qui ouvre un shell root"]),
           ["getent passwd", "sshd -T", "last", "visudo -c"],
           [("users", "Six accounts, from the internet to root", "Six comptes, d'Internet jusqu'à root"),
            ("users-one-alex", "One person: keys, groups, what was asked as root", "Une personne : clés, groupes, ce qui a été demandé en root"),
            ("users-limit", "A key that opens one command, from one address", "Une clé qui ouvre une seule commande, depuis une adresse")]),
    screen("keys", "server", "key", "amber", 8, ("Keys and tokens", "Clés et jetons"),
           ("Every secret of the server on one line: who holds it, who can read it, what protects it, what it opens.",
            "Chaque secret du serveur sur une ligne : qui le détient, qui peut le lire, ce qui le protège, ce qu'il ouvre."),
           (["Find SSH keys, GitHub tokens, .env files and certificates, wherever they are",
             "Take back a key everyone can read, move a token out of a repository address",
             "Try a key, make a new one, put a passphrase on an old one"],
            ["Trouver les clés SSH, les jetons GitHub, les fichiers .env et les certificats, où qu'ils soient",
             "Reprendre une clé que tout le monde peut lire, sortir un jeton de l'adresse d'un dépôt",
             "Essayer une clé, en créer une, mettre une phrase de passe sur une ancienne"]),
           ["stat", "ssh-keygen -l", "openssl x509", "gh auth status"],
           [("keys", "The secrets of a server, four of them at risk", "Les secrets d'un serveur, dont quatre en danger"),
            ("keys-token", "A token left in the address of a repository", "Un jeton laissé dans l'adresse d'un dépôt")]),

    screen("docker", "running", "docker", "blue", 9, ("Docker", "Docker"),
           ("Every container with its port, the ones it calls, and the volume it writes to.",
            "Chaque conteneur avec son port, ceux qu'il appelle, et le volume où il écrit."),
           (["Open a project and change its ports, variables, networks, volumes, limits and logs on the drawing",
             "Add a database, a cache or a storage from a list",
             "See the lines that change and the containers that restart before applying",
             "Read compose.yml, Dockerfile, daemon.json and Kubernetes files as drawings"],
            ["Ouvrir un projet et changer ses ports, variables, réseaux, volumes, limites et journaux sur le dessin",
             "Ajouter une base, un cache ou un stockage depuis une liste",
             "Voir les lignes qui changent et les conteneurs qui redémarrent avant d'appliquer",
             "Lire compose.yml, Dockerfile, daemon.json et les fichiers Kubernetes comme des dessins"]),
           ["docker ps", "docker inspect", "docker compose config", "docker logs"],
           [("docker", "Every project on one map, what is broken first", "Tous les projets sur une carte, ce qui est en panne d'abord"),
            ("bench-shop", "One project opened as a workshop", "Un projet ouvert comme un atelier"),
            ("page-compose", "A compose.yml in the editor", "Un compose.yml dans l'éditeur"),
            ("page-layers", "A Dockerfile, layer by layer", "Un Dockerfile, couche par couche"),
            ("page-kube", "A Kubernetes file", "Un fichier Kubernetes")]),
    screen("databases", "running", "database", "violet", 10, ("Databases", "Bases de données"),
           ("PostgreSQL, MySQL, MariaDB, MongoDB and Redis, with the programs that ask them.",
            "PostgreSQL, MySQL, MariaDB, MongoDB et Redis, avec les programmes qui les interrogent."),
           (["See the tables or the collections, and what links them",
             "Read and edit rows, write queries with your own schema proposed, import and export",
             "See what fills Redis, what ends and when",
             "Make a new database: engine, port, memory, access, with its files written in front of you"],
            ["Voir les tables ou les collections, et ce qui les lie",
             "Lire et modifier les lignes, écrire des requêtes avec votre schéma proposé, importer et exporter",
             "Voir ce qui remplit Redis, ce qui expire et quand",
             "Créer une base : moteur, port, mémoire, accès, avec ses fichiers écrits sous vos yeux"]),
           ["psql", "mysql", "redis INFO", "pg_dump"],
           [("databases-home", "Who asks which database, and where the data is kept", "Qui interroge quelle base, et où les données sont gardées"),
            ("databases-links", "The tables of a shop, and what links them", "Les tables d'une boutique, et ce qui les lie"),
            ("databases-redis", "What fills the memory of Redis", "Ce qui remplit la mémoire de Redis"),
            ("databases-new", "A new PostgreSQL, with its compose.yaml", "Un nouveau PostgreSQL, avec son compose.yaml")]),
    screen("apps", "running", "apps", "green", 13, ("Apps", "Apps"),
           ("pm2 and supervisor: who reaches each app, what it calls, why it fell.",
            "pm2 et supervisor : qui accède à chaque app, ce qu'elle appelle, pourquoi elle est tombée."),
           (["Restart, reload, change the number of processes, set a memory limit",
             "Start a new app and choose its cores",
             "Read its logs under its drawing"],
            ["Redémarrer, recharger, changer le nombre de processus, fixer une limite de mémoire",
             "Lancer une nouvelle app et choisir ses cœurs",
             "Lire ses logs sous son dessin"]),
           ["pm2 jlist", "pm2 logs", "supervisorctl status"],
           [("apps", "An app of four processes, from the internet to Redis", "Une app de quatre processus, d'Internet à Redis")]),
    screen("services", "running", "services", "green", 12, ("Services", "Services"),
           ("Running now, and started at boot: two different things, shown together.",
            "Actif maintenant, et lancé au démarrage : deux choses différentes, montrées ensemble."),
           (["See first what failed, falls again and again, or will be lost at the next reboot, with the reason",
             "Start, stop, limit memory, edit the settings, turn a script into a service",
             "See what slowed the last start of the server"],
            ["Voir d'abord ce qui a échoué, tombe en boucle ou sera perdu au prochain redémarrage, avec la raison",
             "Démarrer, arrêter, limiter la mémoire, modifier les réglages, faire d'un script un service",
             "Voir ce qui a ralenti le dernier démarrage du serveur"]),
           ["systemctl list-units", "systemd-analyze blame", "journalctl -u"],
           [("services-postgres", "PostgreSQL, who calls it, and since when it runs", "PostgreSQL, qui l'appelle, et depuis quand il tourne"),
            ("services-boot", "The last start of the server, second by second", "Le dernier démarrage du serveur, seconde par seconde")]),
    screen("tasks", "running", "tasks", "amber", 13, ("Tasks", "Tâches"),
           ("Cron jobs and systemd timers on one agenda.", "Les tâches cron et les timers systemd sur un même agenda."),
           (["See what failed or never starts, and why",
             "See what each task saves, sends or deletes, and what its last runs wrote",
             "Pick the hours on a drawing, run a task now with cron's own settings"],
            ["Voir ce qui a échoué ou ne démarre jamais, et pourquoi",
             "Voir ce que chaque tâche sauvegarde, envoie ou supprime, et ce que ses dernières exécutions ont écrit",
             "Choisir les heures sur un dessin, lancer une tâche maintenant avec les réglages de cron"]),
           ["crontab -l", "systemctl list-timers", "journalctl"],
           [("tasks-running", "A task running for three minutes, and its sixty last runs", "Une tâche lancée depuis trois minutes, et ses soixante dernières exécutions"),
            ("tasks-hours", "The hours of a backup", "Les heures d'une sauvegarde")]),
    screen("packages", "running", "packages", "amber", 17, ("Packages", "Paquets"),
           ("What waits to be installed, security first, and what it will restart.",
            "Ce qui attend d'être installé, la sécurité d'abord, et ce que cela relancera."),
           (["See what a change really does before it is made, simulated by apt itself",
             "See which services will restart, and which still run on old code",
             "Take a change back from the history, manage sources and their keys"],
            ["Voir ce qu'un changement fait vraiment avant de le faire, simulé par apt lui-même",
             "Voir quels services vont redémarrer, et lesquels tournent encore sur l'ancien code",
             "Annuler un changement depuis l'historique, gérer les sources et leurs clés"]),
           ["apt list --upgradable", "apt-get -s install", "dpkg-query"],
           [("packages", "Nine programs to update, and what restarts after", "Neuf programmes à mettre à jour, et ce qui redémarre après")]),

    screen("files", "work", "files", "violet", 14, ("Files", "Fichiers"),
           ("The whole filesystem as a tree, and beside a folder, what uses it.",
            "Tout le système de fichiers en arbre, et à côté d'un dossier, ce qui s'en sert."),
           (["Upload by drag and drop, download, edit, change rights written in words",
             "Open an archive like a folder, pack and unpack",
             "Find a name or words, the largest files, the last ones changed",
             "Take back what was deleted, from a trash on the server"],
            ["Envoyer par glisser-déposer, télécharger, modifier, changer des droits écrits en mots",
             "Ouvrir une archive comme un dossier, compresser et extraire",
             "Chercher un nom ou des mots, les fichiers les plus lourds, les derniers modifiés",
             "Reprendre ce qui a été supprimé, depuis une corbeille sur le serveur"]),
           ["stat", "find", "tar -tf", "sftp"],
           [("files-places", "The folders of a server, each with the site or the service that uses it", "Les dossiers d'un serveur, chacun avec le site ou le service qui s'en sert"),
            ("files-tree", "A project folder", "Le dossier d'un projet"),
            ("files-archive", "An archive opened like a folder", "Une archive ouverte comme un dossier"),
            ("files-properties", "Who can go down to a file, folder by folder", "Qui peut descendre jusqu'à un fichier, dossier par dossier")]),
    screen("editor", "work", "editor", "violet", 15, ("Editor", "Éditeur"),
           ("Scripts and configuration files, read before they run or apply.",
            "Scripts et fichiers de configuration, lus avant de tourner ou d'être appliqués."),
           (["Follow a script line by line while it runs, secrets hidden",
             "See what an nginx site, a systemd unit, sshd_config, WireGuard or a .env means, and what is wrong in it",
             "Apply after the program's own test, with the former version kept",
             "Be stopped before a change of sshd_config that would shut you out"],
            ["Suivre un script ligne par ligne pendant qu'il tourne, secrets masqués",
             "Voir ce que veut dire un site nginx, une unité systemd, sshd_config, WireGuard ou un .env, et ce qui ne va pas",
             "Appliquer après le test du programme lui-même, avec l'ancienne version gardée",
             "Être arrêté avant un changement de sshd_config qui vous fermerait la porte"]),
           ["bash -n", "nginx -t", "sshd -t", "systemd-analyze verify"],
           [("editor-script-deploy-run", "A deploy script, at the line it is running", "Un script de déploiement, à la ligne en cours"),
            ("conf-nginx", "An nginx site, and the way of a request", "Un site nginx, et le trajet d'une requête"),
            ("conf-sshd", "sshd_config, and what it lets in", "sshd_config, et ce qu'il laisse entrer")]),
    screen("github", "work", "git", "violet", 11, ("GitHub", "GitHub"),
           ("Each repository of the server on its line to GitHub, with what waits on either side.",
            "Chaque dépôt du serveur sur sa ligne vers GitHub, avec ce qui attend de chaque côté."),
           (["Sign the server in to GitHub with a code; the token stays there",
             "Tick files, read the changes, commit, push, pull",
             "Join two sides that moved; nothing is ever pushed by force",
             "Read a workflow, a .gitignore or a Dependabot file as a drawing"],
            ["Connecter le serveur à GitHub avec un code ; le jeton y reste",
             "Cocher des fichiers, lire les changements, commiter, envoyer, récupérer",
             "Réunir deux côtés qui ont bougé ; rien n'est jamais envoyé de force",
             "Lire un workflow, un .gitignore ou un fichier Dependabot comme un dessin"]),
           ["git status", "git log --graph", "git pull --ff-only", "gh auth login --web"],
           [("github", "Six repositories, and what each one waits for", "Six dépôts, et ce que chacun attend"),
            ("github-graph", "The commits of a repository", "Les commits d'un dépôt"),
            ("page-flow", "A GitHub Actions workflow", "Un workflow GitHub Actions")]),

    screen("servers", "around", "servers", "cyan", 16, ("Servers", "Serveurs"),
           ("Every server you opened, on one network: links, bridges, and who enters where.",
            "Tous les serveurs ouverts, sur un seul réseau : liens, ponts, et qui entre où."),
           (["Go from one server to another through a link, with read, write or root rights",
             "Join two servers with a WireGuard bridge, and only the ports you offer",
             "See which key opens which account on which server"],
            ["Passer d'un serveur à l'autre par un lien, avec des droits de lecture, d'écriture ou root",
             "Relier deux serveurs par un pont WireGuard, avec les seuls ports que vous offrez",
             "Voir quelle clé ouvre quel compte sur quel serveur"]),
           ["wg show", "ssh-keygen", "ss -tnp"],
           [("servers", "Four servers, and a bridge between two of them", "Quatre serveurs, et un pont entre deux d'entre eux"),
            ("servers-company", "Sixteen servers, alike ones together", "Seize serveurs, les semblables réunis"),
            ("servers-trust", "Who enters where", "Qui entre où")]),
    screen("machines", "around", "machines", "violet", 17, ("Machines and clusters", "Machines et clusters"),
           ("Proxmox and libvirt machines, Kubernetes, and the disks under them.",
            "Les machines Proxmox et libvirt, Kubernetes, et les disques en dessous."),
           (["See what each virtual machine takes from its host, start, stop, keep a state",
             "See why a pod restarts, and change its memory",
             "See which disk of a RAID is failing, and which folders stand on it"],
            ["Voir ce que chaque machine virtuelle prend à son hôte, démarrer, arrêter, garder un état",
             "Voir pourquoi un pod redémarre, et changer sa mémoire",
             "Voir quel disque d'un RAID faiblit, et quels dossiers sont posés dessus"]),
           ["pvesh get", "virsh list --all", "kubectl get pods -A", "smartctl"],
           [("machines", "Two Proxmox hosts", "Deux hôtes Proxmox"), ("kubernetes", "A cluster of three nodes", "Un cluster de trois nœuds"),
            ("hardware-nas", "A NAS with a disk too hot", "Un NAS avec un disque trop chaud")]),
    screen("logs", "around", "logs", "grey", 17, ("Log", "Journal"),
           ("What you did on each server, in plain words, sealed on your computer.",
            "Ce que vous avez fait sur chaque serveur, en mots simples, scellé sur votre ordinateur."),
           (["Go through a day: installed, restarted, deleted, refused",
             "Search in every session, export one",
             "Check each command Kubo sent, including the ones it sends by itself"],
            ["Parcourir une journée : installé, redémarré, supprimé, refusé",
             "Chercher dans toutes les sessions, en exporter une",
             "Vérifier chaque commande envoyée par Kubo, y compris celles qu'il envoie seul"]),
           [],
           [("logs", "This morning's session", "La session de ce matin"), ("logs-a-day", "Another day, session by session", "Un autre jour, session par session")]),
    screen("tools", "around", "tools", "amber", 17, ("Tools", "Outils"),
           ("The programs that would help on this server, and why this one.",
            "Les programmes utiles sur ce serveur, et pourquoi sur celui-ci."),
           (["See what each program would add, and what it weighs, before installing it",
             "Install several at once; nothing is installed without your click"],
            ["Voir ce que chaque programme apporterait, et ce qu'il pèse, avant de l'installer",
             "En installer plusieurs à la fois ; rien n'est installé sans votre clic"]),
           ["command -v", "apt-get -s install"],
           [("tools", "What is here, and what would help", "Ce qui est là, et ce qui aiderait")]),
]

# Addresses of the former site, and where they lead now.
MOVED = {"health": "server", "nginx": "editor", "scripts": "editor", "redis": "databases", "users": "access", "terminal": "server"}
CHAPTERS_MOVED = {"en": {"health": "the-server", "scripts": "the-editor"},
                  "fr": {"sante": "le-serveur", "scripts": "l-editeur"}}

# Two questions the library does not ask, for the people who search with these words.
EXTRA_QUESTIONS = (
    [("Is Kubo a web panel like Cockpit or Webmin?",
      "No. Cockpit and Webmin are installed on the server and serve a web page from it. Kubo is a desktop app on your computer: it opens no port and leaves nothing on the server. The [comparison](/compare.html) goes further."),
     ("Does it work with a VPS?",
      "Yes: any VPS or dedicated server running a mainstream Linux with SSH, at any host. Kubo needs the address, an account, and its password or key.")],
    [("Kubo est-il un panneau web comme Cockpit ou Webmin ?",
      "Non. Cockpit et Webmin s'installent sur le serveur et y servent une page web. Kubo est une application de bureau sur votre ordinateur : il n'ouvre aucun port et ne laisse rien sur le serveur. La [comparaison](/fr/compare.html) va plus loin."),
     ("Fonctionne-t-il avec un VPS ?",
      "Oui : n'importe quel VPS ou serveur dédié sous un Linux courant avec SSH, chez n'importe quel hébergeur. Kubo a besoin de l'adresse, d'un compte, et de son mot de passe ou de sa clé.")],
)
