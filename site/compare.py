# -*- coding: utf-8 -*-
"""Kubo beside five other programs. Every fact about them was read on their own pages on 27 December 2026
(SOURCES below); what those pages do not mention is written "not listed", never "no".
"""

ORDER = ["cockpit", "webmin", "portainer", "mobaxterm", "termius"]
NAMES = {"cockpit": "Cockpit", "webmin": "Webmin", "portainer": "Portainer", "mobaxterm": "MobaXterm", "termius": "Termius"}

NL = ("not listed", "non indiqué")

# The drawing: what runs on your computer, the way in, what is added to the server, what comes back.
KUBO_WAY = dict(here="Kubo", line="ssh :22", there=None, back=("maps you can act on", "des cartes sur lesquelles agir"))
WAYS = {
    "cockpit": dict(here=("a browser", "un navigateur"), line="https :9090", there="cockpit",
                    back=("pages of the system", "des pages sur le système")),
    "webmin": dict(here=("a browser", "un navigateur"), line="https :10000", there="webmin",
                   back=("forms, module by module", "des formulaires, module par module")),
    "portainer": dict(here=("a browser", "un navigateur"), line="https :9443", there="portainer", more="agent :9001",
                      back=("lists of containers", "des listes de conteneurs")),
    "mobaxterm": dict(here="MobaXterm", line="ssh :22", there=None,
                      back=("a terminal, your files", "un terminal, vos fichiers")),
    "termius": dict(here="Termius", line="ssh :22", there=None,
                    back=("a terminal, your files", "un terminal, vos fichiers")),
}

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
KUBO_WHEN = {
    "cockpit": (["you do not want a service or a port to maintain on the server", "Docker, databases and keys matter as much as the system"],
                ["vous ne voulez ni service ni port à entretenir sur le serveur", "Docker, les bases et les clés comptent autant que le système"]),
    "webmin": (["you want to see what is linked before changing it", "you would rather not install anything on each server"],
               ["vous voulez voir ce qui est lié avant de le changer", "vous préférez ne rien installer sur chaque serveur"]),
    "portainer": (["containers are one part of your server, beside the firewall, the users and the files", "you want to see who calls a container, and what it calls"],
                  ["les conteneurs sont une partie de votre serveur, à côté du pare-feu, des utilisateurs et des fichiers", "vous voulez voir qui appelle un conteneur, et ce qu'il appelle"]),
    "mobaxterm": (["you want the answers, not only the place to type the questions", "you are on macOS or Linux"],
                  ["vous voulez les réponses, et pas seulement l'endroit où taper les questions", "vous êtes sous macOS ou Linux"]),
    "termius": (["you want to see the server, not only to reach it", "you want no account and nothing in a cloud"],
                ["vous voulez voir le serveur, et pas seulement y entrer", "vous ne voulez ni compte ni cloud"]),
}

YES, NO = ("yes", "oui"), ("no", "non")
# The whole table: subject, then Kubo and the five in ORDER.
TABLE = [
    (("Where it runs", "Où il tourne"), ("your computer", "votre ordinateur"), ("the server, seen in a browser", "le serveur, vu dans un navigateur"),
     ("the server, seen in a browser", "le serveur, vu dans un navigateur"), ("a container, seen in a browser", "un conteneur, vu dans un navigateur"),
     ("your computer (Windows)", "votre ordinateur (Windows)"), ("your computer, your phone", "votre ordinateur, votre téléphone")),
    (("Added to the server", "Ajouté au serveur"), ("nothing", "rien"), ("packages, or Python with its client", "des paquets, ou Python avec son client"),
     ("a package", "un paquet"), ("a container", "un conteneur"), ("nothing", "rien"), ("nothing listed", "rien d'indiqué")),
    (("Port to open", "Port à ouvrir"), ("none beside SSH", "aucun en plus de SSH"), ("9090", "9090"), ("10000", "10000"), ("9443", "9443"),
     ("none beside SSH", "aucun en plus de SSH"), ("none beside SSH", "aucun en plus de SSH")),
    (("Ports and firewall", "Ports et pare-feu"), ("yes, matched with programs and containers", "oui, croisés avec programmes et conteneurs"),
     ("firewalld", "firewalld"), ("iptables, nftables, FirewallD", "iptables, nftables, FirewallD"), NL, NL, NL),
    (("Services and journal", "Services et journal"), YES, YES, YES, NL, NL, NL),
    (("Cron and timers", "Cron et timers"), ("both", "les deux"), ("timers", "timers"), ("cron", "cron"), NL, NL, NL),
    (("Docker", "Docker"), YES, ("Podman", "Podman"), NL, ("yes, and Swarm, Podman", "oui, et Swarm, Podman"), NL, NL),
    (("SQL databases", "Bases SQL"), ("PostgreSQL, MySQL, MariaDB", "PostgreSQL, MySQL, MariaDB"), NL,
     ("PostgreSQL, MySQL, MariaDB", "PostgreSQL, MySQL, MariaDB"), NL, NL, NL),
    (("MongoDB and Redis", "MongoDB et Redis"), YES, NL, NL, NL, NL, NL),
    (("Keys and tokens of the server", "Clés et jetons du serveur"), ("found, with who can read them", "trouvés, avec qui peut les lire"), NL, NL, NL, NL, NL),
    (("Git repositories", "Dépôts Git"), YES, NL, NL, ("as a source to deploy", "comme source à déployer"), NL, NL),
    (("Files", "Fichiers"), YES, YES, YES, ("inside volumes, with the agent", "dans les volumes, avec l'agent"), ("SFTP", "SFTP"), ("SFTP", "SFTP")),
    (("Terminal", "Terminal"), YES, YES, YES, ("in a container", "dans un conteneur"), YES, YES),
    (("History while it is closed", "Historique quand il est fermé"), NO, ("with PCP", "avec PCP"), ("24 hours", "24 heures"), NL, NL, NL),
    (("RDP, VNC", "RDP, VNC"), NO, NL, NL, NL, YES, NL),
    (("On a phone", "Sur téléphone"), NO, ("in a browser", "dans un navigateur"), ("in a browser", "dans un navigateur"), ("in a browser", "dans un navigateur"), NL, ("iOS, Android", "iOS, Android")),
    (("Price", "Prix"), ("free", "gratuit"), ("free", "gratuit"), ("free", "gratuit"),
     ("free, Business from $1,045 a year beyond 3 nodes", "gratuit, Business dès 1 045 $ par an au-delà de 3 nœuds"),
     ("free up to 12 sessions, then $69 per user", "gratuit jusqu'à 12 sessions, puis 69 $ par personne"),
     ("free, Pro $10 a month paid yearly", "gratuit, Pro 10 $ par mois payé à l'année")),
    (("Source code", "Code source"), ("published, proprietary licence", "publié, licence propriétaire"), ("free software, LGPL", "libre, LGPL"),
     ("free software, BSD", "libre, BSD"), ("Community edition open source", "édition Community open source"), NL, NL),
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
