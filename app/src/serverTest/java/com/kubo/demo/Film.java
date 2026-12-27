package com.kubo.demo;


import com.kubo.demo.Machines.Machine;

import java.util.List;

/** Every film: what it is about, the servers it needs, what is ready before it starts, and what happens in it. */
enum Film {

    CONNECT("connect", "La première connexion", "The first connection",
            "adresse, clé du serveur, bilan de santé, root", "address, host key, health board, root",
            List.of(Machine.WEB), List.of(Machine.DB, Machine.HOME), (hand, studio) -> studio.open(), Films::connect),
    EXPOSED("exposed", "Un Redis ouvert sur internet", "A Redis open to the internet",
            "trouvé, compris, refermé", "found, understood, closed",
            List.of(Machine.WEB), List.of(Machine.WEB), in(Machine.WEB), Films::exposed),
    UPDATE("update", "Mettre à jour une pile Compose", "Updating a Compose stack",
            "le schéma, les journaux, mise à jour, retour arrière", "the schema, the logs, update, and back",
            List.of(Machine.WEB), List.of(Machine.WEB), in(Machine.WEB), Films::update),
    CONFIG("config", "Une configuration nginx", "An nginx configuration",
            "l’erreur refusée, puis appliquée sans coupure", "a mistake refused, then applied without a cut",
            List.of(Machine.WEB), List.of(Machine.WEB), in(Machine.WEB), Films::config),
    SCRIPT("script", "Un script de sauvegarde", "A backup script",
            "ce qu’il touche, quand il part, son exécution suivie", "what it touches, when it starts, its run followed",
            List.of(Machine.WEB), List.of(Machine.WEB), in(Machine.WEB), Films::script),
    FILES("files", "Les fichiers du serveur", "The server's files",
            "l’arbre, une image, une archive, les droits", "the tree, a picture, an archive, the rights",
            List.of(Machine.WEB), List.of(Machine.WEB), in(Machine.WEB), Films::files),
    DATABASES("databases", "Les bases de données", "The databases",
            "la place, les requêtes, les connexions", "the room taken, the queries, the connections",
            List.of(Machine.DB), List.of(Machine.DB), in(Machine.DB), Films::databases),
    DISKS("disks", "Un disque qui lâche", "A disk giving up",
            "les disques, les RAID, le test", "the disks, the RAID, the test",
            List.of(Machine.HOME), List.of(Machine.HOME), in(Machine.HOME), Films::disks),
    POWER("power", "Une coupure de courant", "A power cut at home",
            "la chaleur, le ventilateur, l’onduleur", "the heat, the fan, the battery that takes over",
            List.of(Machine.HOME), List.of(Machine.HOME), in(Machine.HOME), Films::power),
    HOUSE("house", "Un serveur à la maison", "A server at home",
            "la box, Tailscale, le tunnel, ce qui se voit de dehors", "the router, Tailscale, the tunnel, what shows outside",
            List.of(Machine.HOME), List.of(Machine.HOME), in(Machine.HOME), Films::house),
    APPS("apps", "Les applis de la maison", "The apps of a home",
            "leurs noms, leurs dossiers, leur disque", "their names, their folders, their disk",
            List.of(Machine.HOME), List.of(Machine.HOME), in(Machine.HOME), Films::apps),
    GUESTS("guests", "Des machines virtuelles", "Virtual machines at home",
            "en démarrer une, garder un état, y revenir", "one started, a state kept, and back to it",
            List.of(Machine.HOME), List.of(Machine.HOME), in(Machine.HOME), Films::guests),
    CLUSTER("cluster", "Un cluster Kubernetes", "A Kubernetes cluster",
            "ce qui plante, pourquoi, et les copies", "what crashes, why, and its copies",
            List.of(Machine.HOME), List.of(Machine.HOME), in(Machine.HOME), Films::cluster),
    WAKE("wake", "Réveiller un serveur", "Waking a server up",
            "il dort, on l’appelle, il répond", "it sleeps, it is called, it answers",
            List.of(Machine.WEB, Machine.HOME), List.of(Machine.WEB, Machine.HOME), Films::asleep, Films::wake),
    SERVERS("servers", "Plusieurs serveurs ensemble", "Several servers together",
            "le schéma, passer de l’un à l’autre", "the schema, from one to the other",
            List.of(Machine.WEB, Machine.DB, Machine.HOME), List.of(Machine.WEB, Machine.DB, Machine.HOME),
            in(Machine.WEB), Films::servers);

    private static Prepare in(Machine machine) {
        return (hand, studio) -> studio.signedIn(machine);
    }

    interface Prepare {
        void with(Hand hand, Studio studio) throws Exception;
    }

    interface Scene {
        void play(Hand hand) throws Exception;
    }

    final String key;
    final String french;
    final String english;
    final String aboutFrench;
    final String aboutEnglish;
    final List<Machine> machines;
    final List<Machine> remembered;
    final Prepare prepare;
    final Scene scene;

    Film(String key, String french, String english, String aboutFrench, String aboutEnglish, List<Machine> machines,
         List<Machine> remembered, Prepare prepare, Scene scene) {
        this.key = key;
        this.french = french;
        this.english = english;
        this.aboutFrench = aboutFrench;
        this.aboutEnglish = aboutEnglish;
        this.machines = machines;
        this.remembered = remembered;
        this.prepare = prepare;
        this.scene = scene;
    }
}
