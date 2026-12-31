package com.kubo.demo;

import static com.kubo.i18n.Words.context;
import static com.kubo.i18n.Words.t;

import com.kubo.demo.Machines.Machine;
import com.kubo.ui.home.HomeTiles;

/** What happens in each film, gesture by gesture, in the words of the screen. */
final class Films {

    /** The servers themselves, for what happens to one of them while it is looked at. */
    static Machines machines;

    private Films() {
    }

    /** From an address to a server understood: its key, its health, and what only root can tell. */
    static void connect(Hand hand) throws Exception {
        hand.read(1.5);
        hand.fill(hand.field(t("user@host:port")), Machines.ACCOUNT + "@" + Machine.WEB.host);
        hand.read(0.5);
        hand.fill(hand.password(), Machines.PASSWORD);
        hand.read(0.6);
        hand.click(hand.styled("primary-button"));
        hand.see(t("trust it"));
        hand.read(2.6);
        hand.click(t("trust it"));
        hand.node("HomeMap");
        hand.read(4);
        hand.click(t("become root"));
        hand.fill(hand.password(), Machines.PASSWORD);
        hand.read(0.4);
        hand.press(javafx.scene.input.KeyCode.ENTER);
        hand.see(t("root on"));
        hand.read(6);
    }

    /** The health board says a Redis is open; the map says how; its container's file closes it. */
    static void exposed(Hand hand) throws Exception {
        String alarm = "Redis is open to the internet on port 6379";
        hand.read(1.4);
        screen(hand, "health");
        hand.see(alarm);
        hand.read(1.4);
        hand.go(alarm);
        hand.read(1.4);
        hand.click(t("open {0}", t("network")));
        hand.see("cache");
        hand.read(2.6);
        hand.click("6379", "NetworkTree");
        hand.see(t("open {0}", "docker"));
        hand.read(3.2);
        hand.click(t("open {0}", "docker"));
        hand.see("shop-cache-1");
        hand.read(1.6);
        hand.click("shop-cache-1", "DockerCluster");
        hand.read(1.8);
        hand.click(t("see its stack"));
        hand.see(t("edit the compose file"));
        hand.read(2.4);
        hand.click(t("edit the compose file"));
        hand.click(t("text"));
        hand.read(0.8);
        hand.pick("6379:6379");
        hand.read(0.5);
        hand.type("127.0.0.1:6379:6379");
        hand.read(1.2);
        hand.click(t("save"));
        hand.read(1.4);
        hand.close();
        hand.read(0.8);
        hand.click(t("apply the file"));
        hand.read(1);
        hand.see(t("edit the compose file"));
        hand.read(2.4);
        hand.close();
        hand.read(0.6);
        hand.click("re-read");
        hand.gone("exposed");
        hand.read(4);
    }

    /** By its tile, on the first page of the server. */
    private static void screen(Hand hand, String name) throws Exception {
        javafx.scene.Node home = hand.node("HomeMap");
        hand.go(() -> {
            javafx.geometry.Point2D at = HomeTiles.title(home, name);
            return at == null ? null : new Hand.Target(home.getScene().getWindow(), HomeTiles.canvas(home), at.getX(), at.getY());
        }, "the tile of " + name);
        hand.click();
    }

    /** A stack by its schema, its logs as they come, a newer image, and the way back. */
    static void update(Hand hand) throws Exception {
        hand.read(1);
        screen(hand, "docker");
        hand.see("shop-api-1");
        hand.read(2);
        hand.click(t("see the stack"));
        hand.see(t("edit the compose file"));
        hand.read(2.6);
        hand.goIn("api", "StackPlan");
        hand.read(1.2);
        hand.click(t("follow"));
        hand.read(5);
        hand.click(t("update"));
        hand.read(1);
        hand.see(t("back to the version before"));
        hand.read(3.6);
        hand.click(t("back to the version before"));
        hand.read(1);
        hand.see(t("edit the compose file"));
        hand.read(1.6);
        // Its logs again, while the api answers its first check: the film ends on a stack all in green.
        hand.click(t("logs"));
        hand.read(9);
    }

    /** A site by its schema, a mistake nginx never gets to read, and the change applied without a cut. */
    static void config(Hand hand) throws Exception {
        hand.read(1);
        screen(hand, "network");
        hand.see("bans & certificates");
        hand.see("cache");
        hand.read(1.4);
        hand.click("nginx");
        hand.see("blog.example.com");
        hand.read(0.8);
        hand.click("shop.example.com");
        hand.read(3);
        hand.click("edit the file");
        hand.see(t("versions"));
        hand.read(3.4);
        hand.pick("8m;");
        hand.read(0.4);
        hand.type("20m");
        hand.read(1.2);
        hand.click(context("conf", "live"));
        hand.read(1.4);
        hand.click(t("apply"));
        hand.see(t("previous version back on the server, yours kept here"));
        hand.read(4.4);
        hand.after("client_max_body_size");
        hand.type(";");
        hand.read(1);
        hand.click(t("apply"));
        hand.see(t("test passed"));
        hand.read(3.2);
        hand.click(t("versions"));
        hand.read(3.4);
    }

    /** What a script touches, when it starts on its own, and a run followed step by step. */
    static void script(Hand hand) throws Exception {
        hand.read(1);
        screen(hand, "files");
        hand.see("srv");
        hand.read(0.8);
        hand.open("srv");
        hand.open("shop");
        hand.open("scripts");
        hand.read(0.4);
        hand.open("backup.sh");
        hand.see(t("reading"));
        hand.read(6);
        hand.click(context("script", "schedule"));
        hand.read(3.8);
        hand.click(context("script", "run"));
        hand.read(1.6);
        hand.click(t("with sudo"));
        hand.read(0.4);
        hand.click(t("run"), "ScriptRun");
        hand.fill(hand.password(), Machines.PASSWORD);
        hand.press(javafx.scene.input.KeyCode.ENTER);
        hand.see(t("exit {0}", 0));
        hand.read(4.5);
    }

    /** The tree, a table, an archive that opens like a folder, a picture, and who may do what with it. */
    static void files(Hand hand) throws Exception {
        hand.read(1);
        screen(hand, "files");
        hand.see("srv");
        hand.read(0.8);
        // From a little further, several folders are seen at a time, and what leads from one to the next.
        hand.click("−");
        hand.click("−");
        hand.read(0.8);
        hand.open("srv");
        hand.open("shop");
        hand.open("config");
        hand.click(t("fit"));
        hand.read(2.4);
        hand.open("products.csv");
        hand.see("[ csv ]");
        hand.read(2.8);
        hand.close();
        hand.read(0.4);
        // The whole way is on the screen: another branch is opened where it leaves, without going back.
        hand.open("backups");
        hand.read(0.8);
        hand.open("photos");
        hand.read(0.8);
        hand.open("images");
        hand.click(t("fit"));
        hand.read(2.6);
        for (String folder : new String[] {"var", "www", "shop", "public", "images"}) {
            hand.open(folder);
        }
        hand.click(t("fit"));
        hand.read(2.6);
        hand.open("wool-rug.png");
        hand.read(2);
        for (int i = 0; i < 3; i++) {
            hand.press(javafx.scene.input.KeyCode.LEFT);
            hand.read(1);
        }
        hand.close();
        hand.read(0.5);
        hand.click(t("properties"));
        hand.read(4.4);
    }

    /** Who waits for whom, the transaction somebody forgot, what dead rows take, and what costs the most. */
    static void databases(Hand hand) throws Exception {
        hand.read(1);
        screen(hand, "databases");
        hand.see("carts");
        hand.read(1.6);
        hand.click(t("connections"));
        hand.see(t("transaction left open"));
        hand.read(4.4);
        hand.click(t("disconnect"));
        hand.read(1.6);
        hand.click(t("disconnect"), "ConfirmCard");
        hand.gone(t("waits for a lock"));
        hand.read(2.6);
        hand.click(t("space"));
        hand.click("carts", "StorageMap");
        hand.read(3);
        hand.click(t("clean"));
        hand.read(1.4);
        hand.click(t("clean"), "ConfirmCard");
        hand.gone(t("clean {0}?", "carts"));
        hand.read(3.4);
        hand.click(t("queries"));
        hand.read(1);
        hand.click(t("measure them"));
        hand.read(1.2);
        hand.click(t("measure them"), "ConfirmCard");
        hand.gone(t("queries are not measured"));
        hand.read(5);
    }

    /** A disk that is dying, what is stored on it and who uses that, and the test it runs on itself. */
    static void disks(Hand hand) throws Exception {
        String alarm = t("{0} is failing", "sde");
        hand.read(1.4);
        screen(hand, "health");
        hand.see(alarm);
        hand.read(1.6);
        hand.go(alarm);
        hand.read(1.4);
        hand.click(t("open {0}", t("hardware")));
        hand.see("immich");
        hand.read(5);
        hand.click(t("quick test, {0}", "2 min"));
        hand.see(t("stop it"));
        hand.read(2.6);
        hand.click("/srv/backup", "DiskMap");
        hand.read(3);
        hand.click("jellyfin", "DiskMap");
        hand.read(3);
        hand.click("md0", "DiskMap");
        hand.read(3.6);
    }

    /** What a machine in a cupboard says of itself, then the mains go: how long it holds, and what comes back. */
    static void power(Hand hand) throws Exception {
        hand.see(t("{0} is failing", "sde"));
        hand.read(1);
        hand.click(t("hardware"));
        hand.see(t("on the mains"));
        hand.read(1.6);
        hand.goIn(t("on the mains"), "DiskMap");
        hand.read(2.6);
        machines.root(Machine.HOME, "date +%s > /run/mains-cut");
        hand.see(t("mains cut"));
        hand.read(3);
        hand.go(t("holds for"));
        hand.read(8);
        machines.root(Machine.HOME, "rm -f /run/mains-cut");
        hand.gone(t("mains cut"));
        hand.read(3);
    }

    /** Behind a router, and still reached: from the house, from a private network, through a tunnel. */
    static void house(Hand hand) throws Exception {
        hand.see(t("{0} is failing", "sde"));
        hand.read(1);
        screen(hand, "network");
        hand.see("films.example.com");
        hand.read(4.5);
        hand.click("films.example.com", "NetworkTree");
        hand.read(3.4);
        hand.click(t("its port"));
        hand.read(3);
        hand.click("tailscale", "NetworkTree");
        hand.read(3.2);
        hand.click(t("local network"), "NetworkTree");
        hand.read(3);
        hand.click("80", "NetworkTree");
        hand.read(3.4);
        hand.click(t("this machine only"), "NetworkTree");
        hand.read(3.4);
    }

    /** From a name somebody types to the disk the film is on. */
    static void apps(Hand hand) throws Exception {
        hand.see(t("{0} is failing", "sde"));
        hand.read(1);
        hand.click(t("containers"));
        hand.see(t("see the stack"));
        hand.read(2.2);
        hand.click(t("see the stack"));
        hand.see("/srv/media");
        hand.read(2.6);
        hand.goIn("films.home.example.com", "StackPlan");
        hand.read(1.6);
        hand.goIn("jellyfin", "StackPlan");
        hand.read(1.4);
        hand.click("/srv/media", "StackPlan");
        hand.see("films/");
        hand.read(1.6);
        hand.click("films/");
        hand.see("Metropolis (1927).mkv");
        hand.read(3);
        hand.close();
        hand.read(0.6);
        hand.click(t("hardware"));
        hand.see("md0");
        hand.read(2);
        hand.click("jellyfin", "DiskMap");
        hand.read(4.6);
    }

    /** What runs beside the containers: a state kept before something risky, and one more machine started. */
    static void guests(Hand hand) throws Exception {
        hand.see(t("{0} is failing", "sde"));
        hand.read(1);
        hand.click(t("containers"));
        hand.click(t("machines"));
        hand.see(t("keep this state"));
        hand.read(3.4);
        hand.click(t("keep this state"));
        hand.read(0.8);
        hand.fill(hand.field(""), "before-update");
        hand.read(0.6);
        hand.click(t("keep it"));
        hand.gone(t("keep it"));
        hand.see("before-update");
        hand.read(2);
        hand.click("debian-13", "MachineShelf");
        hand.read(1.2);
        hand.click(t("start"));
        hand.see(t("shut down"));
        hand.read(3.4);
        hand.click("gitea", "MachineShelf");
        hand.see("before-update");
        hand.read(1.2);
        hand.click(t("go back"));
        hand.read(1.4);
        hand.fill(hand.field("gitea"), "gitea");
        hand.read(0.4);
        hand.click(t("go back"), "ConfirmCard");
        hand.gone(t("cancel"));
        hand.read(3.4);
    }

    /** Before the film: the server at home sleeps, and Kubo knows the card that wakes it. */
    static void asleep(Hand hand, Studio studio) throws Exception {
        studio.knowsItsCard(Machine.HOME);
        machines.sleep(Machine.HOME);
        studio.signedIn(Machine.WEB);
    }

    /** It does not answer, it is called by its card, and it comes back with what it has to say. */
    static void wake(Hand hand) throws Exception {
        hand.see(t("the updates"));
        hand.read(1);
        hand.click(t("servers"));
        hand.see("home");
        hand.read(1.6);
        hand.click(t("look at them all"));
        hand.see(t("wake it up"));
        hand.read(2.6);
        hand.click(t("wake it up"));
        hand.see(t("waking up"));
        // Its card would do it. This one is a virtual machine: it is started from this computer at that moment.
        java.util.concurrent.CompletableFuture.runAsync(() -> machines.wake(Machine.HOME));
        hand.see(t("{0} is {1} % full", "/srv/backup", 90));
        hand.read(2);
        hand.click("home", "FleetMap");
        hand.read(4);
    }

    /** A small cluster on one page: why two things crash, the memory one of them lacked, and one more copy. */
    static void cluster(Hand hand) throws Exception {
        hand.read(1);
        hand.click(t("containers"));
        hand.click("kubernetes");
        hand.see("worker");
        hand.read(2.6);
        hand.click("worker", "ClusterLoom");
        hand.read(3.6);
        hand.click("reports", "ClusterLoom");
        hand.read(2.6);
        hand.click(t("change its memory"));
        hand.read(1.4);
        hand.clickNear("+", t("at most"));
        hand.read(1.4);
        hand.click(context("memory", "set it"));
        hand.read(3.4);
        hand.gone(t("stopping"));
        hand.gone(t("out of memory"));
        hand.read(2);
        hand.click("api", "ClusterLoom");
        hand.read(1);
        hand.click("+");
        hand.read(0.6);
        hand.click(context("memory", "set it"));
        hand.see(t("{0} of {1} ready", 3, 3));
        hand.read(2);
        hand.click(t("logs"));
        hand.read(4);
    }

    /** Three servers on one picture, what is wrong with each without opening them, and one more opened from there. */
    static void servers(Hand hand) throws Exception {
        hand.read(1);
        hand.click(t("servers"));
        hand.see("db-01.example.com");
        hand.read(2.4);
        hand.click(t("look at them all"));
        hand.see(t("{0} is {1} % full", "/srv/backup", 90));
        hand.read(4);
        hand.click("home", "FleetMap");
        hand.read(3.4);
        hand.click("db-01", "FleetMap");
        hand.read(2);
        hand.click(t("open"));
        hand.see(t("the updates"));
        hand.read(4);
        hand.click("web-01");
        hand.read(1.4);
        hand.click(t("servers"));
        hand.read(1.6);
        hand.click(t("who enters where"));
        hand.see("ubuntu@localhost");
        hand.read(2.4);
        hand.click("ubuntu@localhost");
        hand.read(4);
    }
}
