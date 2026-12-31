# -*- coding: utf-8 -*-
"""Kubo beside five other programs. Every fact about them was read on their own pages on 27 December 2026
(SOURCES below); what those pages do not mention is written "not listed", never "no".
"""

ORDER = ["cockpit", "webmin", "portainer", "mobaxterm", "termius"]
NAMES = {"cockpit": "Cockpit", "webmin": "Webmin", "portainer": "Portainer", "mobaxterm": "MobaXterm", "termius": "Termius"}

NL = ("not listed", "non indiqué")

LINE = {
    "cockpit": ("A web page served by the server itself, to look after a Linux system.",
                "Une page web servie par le serveur lui-même, pour administrer un système Linux."),
    "webmin": ("A web panel installed on the server, with a module for each classic service.",
               "Un panneau web installé sur le serveur, avec un module pour chaque service classique."),
    "portainer": ("A web page for containers: Docker, Swarm, Kubernetes, Podman.",
                  "Une page web pour les conteneurs : Docker, Swarm, Kubernetes, Podman."),
    "mobaxterm": ("A terminal for Windows with every kind of remote session.",
                  "Un terminal pour Windows avec tous les types de sessions à distance."),
    "termius": ("An SSH client for the computer and the phone.",
                "Un client SSH pour l'ordinateur et le téléphone."),
}

# What sets the two apart: (subject, kubo, the other), each a pair (en, fr).
APART = {
    "cockpit": [
        (("On the server", "Sur le serveur"), ("Nothing. SSH is enough.", "Rien. SSH suffit."),
         ("Cockpit and its packages. With the Cockpit Client app, SSH and Python.", "Cockpit et ses paquets. Avec l'application Cockpit Client, SSH et Python.")),
        (("Containers", "Conteneurs"), ("Docker, by project, with compose files", "Docker, par projet, avec les fichiers compose"),
         ("Podman, through an add-on", "Podman, par un module")),
        (("Databases, keys, git", "Bases, clés, git"), ("A screen for each, linked to the rest", "Un écran pour chacun, relié au reste"), NL),
        (("While it is closed", "Quand il est fermé"), ("Nothing is recorded", "Rien n'est enregistré"),
         ("History of the load, with PCP installed", "Historique de la charge, avec PCP installé")),
    ],
    "webmin": [
        (("On the server", "Sur le serveur"), ("Nothing. SSH is enough.", "Rien. SSH suffit."),
         ("Webmin, installed on each server", "Webmin, installé sur chaque serveur")),
        (("What you see", "Ce que vous voyez"), ("What talks to what, drawn", "Ce qui parle à quoi, dessiné"),
         ("The settings of each service, in forms", "Les réglages de chaque service, dans des formulaires")),
        (("Docker, MongoDB, Redis, git", "Docker, MongoDB, Redis, git"), ("A screen for each", "Un écran pour chacun"),
         ("Not listed among the standard modules", "Non indiqués parmi les modules standard")),
        (("While it is closed", "Quand il est fermé"), ("Nothing is recorded", "Rien n'est enregistré"),
         ("Statistics kept up to 24 hours", "Statistiques gardées jusqu'à 24 heures")),
    ],
    "portainer": [
        (("On the server", "Sur le serveur"), ("Nothing. SSH is enough.", "Rien. SSH suffit."),
         ("A container, and an agent on the other hosts", "Un conteneur, et un agent sur les autres hôtes")),
        (("Beyond containers", "Au-delà des conteneurs"),
         ("Firewall, users, services, tasks, packages, files, keys", "Pare-feu, utilisateurs, services, tâches, paquets, fichiers, clés"), NL),
        (("Inside a database", "Dans une base de données"), ("Tables, documents, Redis keys", "Tables, documents, clés Redis"), NL),
        (("Clusters", "Clusters"), ("Kubernetes, read and adjusted", "Kubernetes, lu et ajusté"),
         ("Swarm and Kubernetes, several hosts", "Swarm et Kubernetes, plusieurs hôtes")),
    ],
    "mobaxterm": [
        (("What you see", "Ce que vous voyez"), ("The state of the server, drawn", "L'état du serveur, dessiné"),
         ("A terminal, and the files beside it", "Un terminal, et les fichiers à côté")),
        (("Firewall, Docker, databases, users", "Pare-feu, Docker, bases, utilisateurs"), ("A screen for each", "Un écran pour chacun"),
         ("With commands, in the terminal", "Avec des commandes, dans le terminal")),
        (("Runs on", "Tourne sur"), ("Windows, macOS, Linux", "Windows, macOS, Linux"), ("Windows", "Windows")),
        (("Other sessions", "Autres sessions"), ("SSH only", "SSH seulement"),
         ("RDP, VNC, Telnet, X11, serial, FTP", "RDP, VNC, Telnet, X11, série, FTP")),
    ],
    "termius": [
        (("What you see", "Ce que vous voyez"), ("The state of the server, drawn", "L'état du serveur, dessiné"),
         ("A terminal, and the files", "Un terminal, et les fichiers")),
        (("Your servers and keys", "Vos serveurs et vos clés"), ("On your computer only, no account", "Sur votre ordinateur seulement, sans compte"),
         ("Local for free, synchronised through its cloud from Pro", "En local gratuitement, synchronisés par son cloud à partir de Pro")),
        (("On a phone", "Sur téléphone"), ("No", "Non"), ("iOS and Android", "iOS et Android")),
        (("Price", "Prix"), ("Free", "Gratuit"), ("Free, then $10 a month paid yearly for Pro", "Gratuit, puis 10 $ par mois payé à l'année pour Pro")),
    ],
}

BETTER = {
    "cockpit": (["you want the history of the load, recorded on the server",
                 "you manage storage and virtual machines from any browser",
                 "you prefer free software (LGPL) packaged by your distribution"],
                ["vous voulez l'historique de la charge, enregistré sur le serveur",
                 "vous gérez le stockage et des machines virtuelles depuis n'importe quel navigateur",
                 "vous préférez un logiciel libre (LGPL) fourni par votre distribution"]),
    "webmin": (["you set up the classic services of a server from forms: users, cron, MySQL, firewall",
                "you want one address to open from any browser",
                "you prefer free software (BSD)"],
               ["vous réglez les services classiques d'un serveur depuis des formulaires : utilisateurs, cron, MySQL, pare-feu",
                "vous voulez une adresse à ouvrir depuis n'importe quel navigateur",
                "vous préférez un logiciel libre (BSD)"]),
    "portainer": (["containers are the whole of your work, on several hosts",
                   "you run Swarm, or Kubernetes at some size",
                   "several people work on it from a browser"],
                  ["les conteneurs sont tout votre travail, sur plusieurs hôtes",
                   "vous utilisez Swarm, ou Kubernetes à une certaine taille",
                   "plusieurs personnes y travaillent depuis un navigateur"]),
    "mobaxterm": (["you work on Windows and also need RDP, VNC, X11 or a serial port",
                   "you know the commands, and want a good terminal around them"],
                  ["vous travaillez sous Windows et il vous faut aussi RDP, VNC, X11 ou un port série",
                   "vous connaissez les commandes, et voulez un bon terminal autour"]),
    "termius": (["you want your servers on your phone",
                 "you want the same list of servers on several devices, or shared with a team"],
                ["vous voulez vos serveurs sur votre téléphone",
                 "vous voulez la même liste de serveurs sur plusieurs appareils, ou partagée avec une équipe"]),
}

# One comparison matrix. Each row gives Kubo first, followed by the five products in ORDER.
# Values shared by both languages can be plain strings.
YES, NO = ("Yes", "Oui"), ("No", "Non")
BROWSER = ("Web browser", "Navigateur")
SSH = "SSH :22"
FREE = ("Free", "Gratuit")
SQL = "PostgreSQL, MySQL, MariaDB"

GROUPS = [
    ("access", ("Setup and access", "Installation et accès"), [
        (("Main use", "Usage principal"),
         ("Map a server and manage its services", "Gérer un serveur sur une carte"),
         ("Monitor and manage Linux", "Superviser et administrer Linux"),
         ("Configure services with forms", "Configurer des services par formulaires"),
         ("Manage containers across hosts", "Gérer les conteneurs de plusieurs hôtes"),
         ("Open remote sessions on Windows", "Ouvrir des sessions à distance sous Windows"),
         ("Use SSH across devices", "Utiliser SSH sur plusieurs appareils")),
        (("Client", "Poste de travail"), "Windows, macOS, Linux", BROWSER, BROWSER, BROWSER,
         "Windows", ("Desktop and mobile", "Ordinateur et mobile")),
        (("Server install", "À installer sur le serveur"), ("Nothing", "Rien"),
         ("Packages or Python with Cockpit Client", "Paquets ou Python avec Cockpit Client"),
         ("Webmin package", "Paquet Webmin"),
         ("Container and agent on remote hosts", "Conteneur et agent sur les hôtes distants"),
         ("Nothing", "Rien"), NL),
        (("Default connection", "Connexion par défaut"), SSH, "HTTPS :9090", "HTTPS :10000", "HTTPS :9443", SSH, SSH),
        (("Mobile access", "Accès mobile"), NO, BROWSER, BROWSER, BROWSER, NL, "iOS, Android"),
        (("RDP and VNC", "RDP et VNC"), NO, NL, NL, NL, YES, NL),
    ]),
    ("system", ("System management", "Administration système"), [
        (("Ports and firewall", "Ports et pare-feu"),
         ("Mapped to apps and containers", "Reliés aux applis et conteneurs"),
         "firewalld", "iptables, nftables, FirewallD", NL, NL, NL),
        (("Services and logs", "Services et journaux"), YES, YES, YES, NL, NL, NL),
        (("Scheduled tasks", "Tâches planifiées"), ("Cron and timers", "Cron et timers"), "Timers", "Cron", NL, NL, NL),
        (("Files", "Fichiers"), YES, YES, YES, ("Volumes with agent", "Volumes avec agent"), "SFTP", "SFTP"),
        (("Terminal", "Terminal"), YES, YES, YES, ("Inside a container", "Dans un conteneur"), YES, YES),
        (("Monitoring while closed", "Suivi après fermeture"), NO, ("With PCP", "Avec PCP"),
         ("Up to 24 hours", "Jusqu’à 24 h"), NL, NL, NL),
    ]),
    ("data", ("Applications and data", "Applications et données"), [
        (("Containers", "Conteneurs"), "Docker, Compose", ("Podman add-on", "Module Podman"), NL,
         "Docker, Swarm, Podman", NL, NL),
        (("Kubernetes", "Kubernetes"), YES, NL, NL, YES, NL, NL),
        (("SQL databases", "Bases SQL"), SQL, NL, SQL, NL, NL, NL),
        (("MongoDB and Redis", "MongoDB et Redis"), YES, NL, NL, NL, NL, NL),
        (("Server keys and tokens", "Clés et jetons du serveur"),
         ("Owners and read access", "Propriétaires et droits de lecture"), NL, NL, NL, NL, NL),
        (("Git repositories", "Dépôts Git"), "Commit, push, pull, merge", NL, NL,
         ("Deployment source", "Source de déploiement"), NL, NL),
    ]),
    ("price", ("Pricing and licensing", "Tarifs et licences"), [
        (("Price", "Prix"), FREE, FREE, FREE,
         ("Free, Business from $1,045/year above 3 nodes", "Gratuit, Business dès 1 045 $/an au-delà de 3 nœuds"),
         ("Free up to 12 sessions, then $69 per user", "Gratuit jusqu’à 12 sessions, puis 69 $ par personne"),
         ("Free, Pro $10/month billed yearly", "Gratuit, Pro à 10 $/mois facturés à l’année")),
        (("Source code", "Code source"), ("Published under a proprietary licence", "Publié sous licence propriétaire"),
         ("Open source, LGPL", "Libre, LGPL"), ("Open source, BSD", "Libre, BSD"),
         ("Community Edition is open source", "Édition Community open source"), NL, NL),
    ]),
]

SOURCES = {
    "cockpit": ["https://cockpit-project.org/", "https://cockpit-project.org/running.html", "https://cockpit-project.org/applications.html",
                "https://cockpit-project.org/blog/cockpit-295.html",
                "https://www.redhat.com/en/blog/visualizing-performance-red-hat-enterprise-linux-84-web-console"],
    "webmin": ["https://webmin.com/", "https://webmin.com/download/", "https://webmin.com/faq/", "https://github.com/webmin/webmin"],
    "portainer": ["https://docs.portainer.io/start/install-ce/server/docker/linux", "https://docs.portainer.io/admin/environments/add/docker/agent",
                  "https://docs.portainer.io/", "https://www.portainer.io/pricing"],
    "mobaxterm": ["https://mobaxterm.mobatek.net/features.html", "https://mobaxterm.mobatek.net/download.html",
                  "https://mobaxterm.mobatek.net/documentation.html"],
    "termius": ["https://termius.com/", "https://termius.com/pricing", "https://docs.termius.com/"],
}
