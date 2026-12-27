package com.kubo.ui.databases.make;

import com.kubo.databases.Store;
import com.kubo.databases.make.Asked.Reach;
import com.kubo.databases.make.Flavour;
import com.kubo.databases.make.Flavour.Extra;
import com.kubo.databases.make.Ground;
import com.kubo.databases.make.MakeService;
import com.kubo.databases.make.Making;
import com.kubo.databases.make.NewStore.Home;
import com.kubo.databases.sql.SqlTalk;
import com.kubo.docker.Jobs;
import com.kubo.model.docker.Around;
import com.kubo.model.docker.BoxTalks;
import com.kubo.model.docker.DockerDisk;
import com.kubo.model.docker.DockerStatus;
import com.kubo.model.docker.Pulse;
import com.kubo.model.docker.Stack;
import com.kubo.model.docker.Yard;
import com.kubo.ui.ScreenFrame;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import javafx.scene.Parent;

/** New databases with nobody to make them, for the pictures. */
public final class MakeSample {

    private static final String SHOP = """
            services:
              web:
                image: nginx:1.27-alpine
                ports: ["80:80"]
              api:
                image: acme/shop-api:2.4
                environment:
                  NODE_ENV: production
              worker:
                image: acme/shop-worker:2.4
            """;

    private MakeSample() {
    }

    private static Ground ground(Yard yard) {
        return new Ground(new DockerStatus(DockerStatus.Availability.USABLE, "28.1", false), Stack.Tool.PLUGIN, yard,
                List.of("shop", "monitoring", "blog"),
                Set.of(22, 80, 443, 5432), Set.of("shop_data"), "/home/deploy", true);
    }

    /** @param memory of the server */
    public static Parent page(String which, long memory) {
        Yard yard = new Yard(List.of(), new Pulse.Machine(memory, 0, 4, 0, 0), -1, BoxTalks.NONE, Around.NONE, DockerDisk.EMPTY, List.of(), List.of(),
                Instant.EPOCH);
        Making its = new Making(ground(yard), which.startsWith("mongo") ? Flavour.MONGO : which.startsWith("redis") ? Flavour.REDIS
                : Flavour.POSTGRES);
        if (which.equals("project")) {
            Stack stack = new Stack("shop", "/srv/shop", List.of("/srv/shop/compose.yaml"), List.of(), Stack.Access.HERE, Stack.Tool.PLUGIN,
                    List.of(), "",
                    List.of());
            its.into(new Home(stack, List.of(new Jobs.Text("/srv/shop/compose.yaml", SHOP)), new Jobs.Text("/srv/shop/.env", null), false));
            its.ask(its.asked().version(Extra.VECTOR, "pg18").users(List.of("api", "worker")).memory(2L << 30));
        } else if (which.equals("wrong")) {
            its.project("");
            its.ask(its.asked().reach(Reach.EVERYBODY, 5432).password("abc"));
        } else if (which.equals("mongo")) {
            its.project("catalog");
            its.ask(its.asked().reach(Reach.EVERYBODY, 27_017).memory(1L << 30));
        }
        MakePage page = new MakePage(its, new MakeService(null, null), "203.0.113.10", new Nobody());
        if (which.equals("done")) {
            page.sampled();
        }
        ScreenFrame frame = new ScreenFrame("databases");
        frame.setBody(page);
        return frame;
    }

    private static final class Nobody implements MakePage.Hands {
        @Override
        public void leave() {
        }

        @Override
        public void begin(String words) {
        }

        @Override
        public void end() {
        }

        @Override
        public void find(String project, String service, Consumer<Store> then) {
        }

        @Override
        public SqlTalk talk(Store store) {
            return null;
        }

        @Override
        public void open(Store store) {
        }

        @Override
        public void files(String folder) {
        }
    }
}
