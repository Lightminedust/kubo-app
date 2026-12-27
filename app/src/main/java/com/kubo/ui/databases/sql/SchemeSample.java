package com.kubo.ui.databases.sql;

import com.kubo.databases.Db;
import com.kubo.databases.Held;
import com.kubo.databases.sql.Scheme;
import com.kubo.databases.sql.Scheme.Kind;
import com.kubo.databases.sql.Scheme.Link;
import com.kubo.databases.sql.Scheme.Table;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import javafx.scene.Node;

/** Databases that never were, for the previews and the tests: a small shop, one where everything leads to one table, and large ones. */
public final class SchemeSample {

    private SchemeSample() {
    }

    /** Each line is a table, then what it leads to: {@code orders customer_id>customers}. */
    public static Scheme read(String lines) {
        List<Table> all = new ArrayList<>();
        int i = 0;
        for (String line : lines.strip().split("\n")) {
            String[] words = line.strip().split("\\s+");
            List<Link> links = new ArrayList<>();
            for (int j = 1; j < words.length; j++) {
                String[] its = words[j].split(">");
                links.add(new Link(its[0], List.of(its[0].split("\\+")), schema(its[1]), name(its[1]), List.of("id"), ""));
            }
            i++;
            all.add(new Table(schema(words[0]), name(words[0]), Kind.TABLE, (long) i * i * 37 % 60_000, 8192L * (1 + i * 13 % 97), "", List.of(),
                    links, List.of("id")));
        }
        return new Scheme("shop", all, false);
    }

    /** The map of one of them, as it is in the page of its server. */
    public static Node map(Held held, Scheme scheme) {
        SchemeMap map = new SchemeMap();
        map.show(new SqlRoom(held, "shop", List.of(new Db.Database("shop", 92L << 20, 0, 0, false),
                new Db.Database("acme_stats", 7L << 20, 0, 0, false),
                new Db.Database("postgres", 7L << 20, 0, 0, true)), scheme, null, null, List.of()), List.of());
        return map;
    }

    private static String schema(String called) {
        return called.contains(".") ? called.substring(0, called.indexOf('.')) : "public";
    }

    private static String name(String called) {
        return called.substring(called.indexOf('.') + 1);
    }

    /** One that calls nearly all the others, by many of its fields. */
    public static Scheme people() {
        return read("""
                stores
                parcels
                letters
                tokens
                products store>stores
                people parcel>parcels bestStore>stores likedProducts>products cart.item>products bought.item>products bought.store>stores \
                letters.id>letters notice.storeId>stores notice.personId>people notice.letter>letters talks.messages.products._id>products \
                talks.messages.products.store>stores talks.messages.stores._id>stores remarks.product>products payment.storeId>stores token>tokens \
                store>stores
                settings
                visits
                """);
    }

    /** One table nearly all the others lead to. */
    public static Scheme stars() {
        return read("""
                tokens
                shelf.goods parent_code>shelf.goods
                people
                shelf.git_sources goods_code>shelf.goods
                shelf.questions goods_code>shelf.goods
                shelf.editions goods_code>shelf.goods
                git_figures.edition_downloads goods_code>shelf.goods
                git_figures.source_snapshots goods_code>shelf.goods
                git_figures.traffic_daily goods_code>shelf.goods
                web_figures.events goods_code>shelf.goods
                token_rights token_id>tokens
                people_rights person_id>people
                changes
                """);
    }

    public static Scheme shop() {
        return read("""
                customers
                categories parent_id>categories
                suppliers
                products category_id>categories supplier_id>suppliers
                addresses customer_id>customers
                carts customer_id>customers
                cart_lines cart_id>carts product_id>products
                orders customer_id>customers address_id>addresses
                order_lines order_id>orders product_id>products
                payments order_id>orders
                shipments order_id>orders address_id>addresses
                reviews product_id>products customer_id>customers
                settings
                """);
    }

    public static Scheme sixty() {
        return read("""
                customers
                countries
                currencies
                categories parent_id>categories
                brands
                suppliers country_id>countries
                products category_id>categories brand_id>brands supplier_id>suppliers
                variants product_id>products
                prices variant_id>variants currency_id>currencies
                product_images product_id>products
                product_tags product_id>products tag_id>tags
                tags
                warehouses country_id>countries
                stock variant_id>variants warehouse_id>warehouses
                stock_moves stock_id>stock made_by>staff
                addresses customer_id>customers country_id>countries
                payment_methods customer_id>customers
                carts customer_id>customers
                cart_lines cart_id>carts variant_id>variants
                wishlists customer_id>customers
                wishlist_lines wishlist_id>wishlists product_id>products
                coupons
                coupon_uses coupon_id>coupons order_id>orders customer_id>customers
                orders customer_id>customers ship_to>addresses bill_to>addresses currency_id>currencies
                order_lines order_id>orders variant_id>variants
                order_events order_id>orders made_by>staff
                payments order_id>orders method_id>payment_methods
                refunds payment_id>payments made_by>staff
                invoices order_id>orders customer_id>customers
                invoice_lines invoice_id>invoices order_line_id>order_lines
                shipments order_id>orders carrier_id>carriers warehouse_id>warehouses
                parcels shipment_id>shipments
                carriers
                returns order_id>orders customer_id>customers
                return_lines return_id>returns order_line_id>order_lines
                reviews product_id>products customer_id>customers
                review_votes review_id>reviews customer_id>customers
                staff team_id>teams
                teams
                roles
                staff_roles staff_id>staff role_id>roles
                tickets customer_id>customers staff_id>staff order_id>orders
                ticket_messages ticket_id>tickets
                emails customer_id>customers template_id>email_templates
                email_templates
                campaigns made_by>staff
                campaign_clicks campaign_id>campaigns customer_id>customers
                sessions customer_id>customers
                page_views session_id>sessions
                searches session_id>sessions
                points customer_id>customers order_id>orders
                gift_cards customer_id>customers
                gift_card_uses gift_card_id>gift_cards order_id>orders
                taxes country_id>countries
                tax_lines tax_id>taxes order_id>orders
                audit_events
                settings
                schema_migrations
                jobs
                failed_jobs
                """);
    }

    /** Any other: the same for the same seed. */
    static Scheme any(int seed) {
        Random random = new Random(seed);
        int many = 2 + random.nextInt(seed % 5 == 0 ? 90 : 24);
        double some = 0.4 + random.nextDouble() * 2.2;
        Map<String, StringBuilder> all = new LinkedHashMap<>();
        for (int i = 0; i < many; i++) {
            all.put("table_" + i, new StringBuilder("table_" + i));
        }
        for (int i = 0; i < many * some; i++) {
            int from = random.nextInt(many);
            int to = random.nextInt(3) == 0 ? random.nextInt(Math.max(1, many / 8)) : random.nextInt(many);
            all.get("table_" + from).append(" column_").append(i).append(random.nextInt(9) == 0 ? ".of.a.long.path_that_goes.on_and_on" : "")
                    .append(">table_").append(to);
        }
        return read(String.join("\n", all.values()));
    }
}
