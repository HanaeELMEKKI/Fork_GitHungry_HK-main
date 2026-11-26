package technicalservices.web;

import application.order.PlaceOrder;
import application.order.Orders;
import domain.order.Order;
import domain.order.OrderLine;
import domain.order.OrderState;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import technicalservices.persistence.Database;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.regex.Pattern;

// Real seeded logins and HTTP requests; repository reads verify identity, prices and unchanged snapshots.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RegOrdIntegrationTest {
    private static final Database DB = Database.getInstance();
    private static final String CART = "restaurant-name=Boustan&item-name=Fries&quantity=2";
    private static final List<String> ORDER_ACTIONS = List.of("cancel", "accept", "reject", "prepare", "ready");

    @LocalServerPort
    private int port;
    private HttpClient client;
    private String base;
    private int checks;

    @Test
    void integration() throws Exception {
        try (var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build()) {
            this.client = client;
            this.base = "http://localhost:" + port;
            run();
            System.out.println("RegOrdIntegrationTest passed (" + checks + " checks)");
        }
    }

    private void run() throws Exception {
        String customer = login("customer");
        String staff = login("restaurant");
        String operator = login("operator");
        String courier = login("courier");
        List<String> reads = List.of("/api/restaurants", "/api/menus", "/api/orders/mine", "/api/orders/restaurant");
        List<String> writes = List.of("/api/orders", "/api/orders/cancel", "/api/orders/accept", "/api/orders/reject",
                "/api/orders/prepare", "/api/orders/ready", "/api/restaurants/pause", "/api/restaurants/reopen",
                "/api/menus/status", "/api/menus/update", "/api/menus/add");
        for (String cookie : new String[] {null, "githungry_session=invalid"}) {
            for (String path : reads) expect(request(cookie, path, "GET", ""), 401, false);
            for (String path : writes) expect(post(cookie, path, CART), 401, false);
        }
        var restaurants = request(customer, "/api/restaurants", "GET", "");
        expect(restaurants, 200, true);
        check(restaurants.body().contains("Boustan") && !restaurants.body().contains("Paused Grill")
                && !restaurants.body().contains("Closed Diner"), "only browsable restaurants returned");
        var menu = request(customer, "/api/menus?restaurant-name=Boustan", "GET", "");
        expect(menu, 200, true);
        check(menu.body().contains("boustan-fries") && menu.body().contains("\"priceCents\":499")
                && menu.body().contains("sold_out"), "real menu IDs, prices and availability returned");
        expect(request(customer, "/api/menus?restaurant-name=Paused+Grill", "GET", ""), 404, false);
        expect(request(customer, "/api/menus?restaurant-name=Missing", "GET", ""), 404, false);
        expect(request(staff, "/api/menus?restaurant-name=Boustan", "GET", ""), 200, true);
        expect(request(staff, "/api/menus?restaurant-name=Paused+Grill", "GET", ""), 404, false);
        for (String cookie : List.of(staff, operator, courier)) {
            expect(request(cookie, "/api/restaurants", "GET", ""), 403, false);
            expect(request(cookie, "/api/orders/mine", "GET", ""), 403, false);
            expect(post(cookie, "/api/orders", CART), 403, false);
        }

        int beforeCount = DB.orders().findByRestaurant("Boustan").size();
        for (String invalid : List.of("item-name=Unknown&quantity=1", "item-name=Fries&quantity=0",
                "item-name=Fries&quantity=-1", "item-name=Fries&quantity=abc", "item-name=Fries",
                "item-name=Oven-baked+Beef+Pita&quantity=1", "")) {
            expect(post(customer, "/api/orders", "restaurant-name=Boustan&" + invalid), 200, false);
        }
        check(DB.orders().findByRestaurant("Boustan").size() == beforeCount, "invalid placement creates nothing");
        expect(post(customer, "/api/orders", "restaurant-name=Missing&item-name=Fries&quantity=1"), 404, false);
        expect(post(customer, "/api/orders", "restaurant-name=Paused+Grill&item-name=Burger&quantity=1"), 200, false);
        var placed = post(customer, "/api/orders", CART + "&customer-id=victim%40example.com&unit-price-cents=1");
        Order first = stored(placed);
        check(first.customerId().equals("customer@demo.example"), "submitted customer cannot impersonate victim");
        check(first.lines().get(0).unitPriceCents() == 499 && first.lines().get(0).quantity() == 2,
                "backend price and requested quantity stored");
        check(first.history().size() == 1, "placement records exactly one event");
        Order otherCustomer = PlaceOrder.place("other@example.com", "Boustan", List.of(new OrderLine("Fries", 1, 499))).order();
        var mine = request(customer, "/api/orders/mine?customer-id=other%40example.com", "GET", "");
        expect(mine, 200, true);
        check(hasOrder(mine.body(), first.id()) && !hasOrder(mine.body(), otherCustomer.id()), "customer read ignores impersonation");
        check(mine.body().contains("\"quantity\":2") && mine.body().contains("\"restaurantName\":\"Boustan\""),
                "order read includes real quantities and restaurant");
        expect(post(customer, "/api/orders/cancel", "order-id=" + otherCustomer.id() + "&customer-id=other%40example.com"), 404, false);
        check(DB.orders().findById(otherCustomer.id()).equals(otherCustomer), "foreign cancellation preserves state and history");
        for (String cookie : List.of(customer, operator, courier)) {
            for (String action : List.of("accept", "reject", "prepare", "ready")) {
                expect(post(cookie, "/api/orders/" + action, "order-id=" + first.id() + "&reason=No+stock"), 403, false);
            }
        }
        for (String cookie : List.of(staff, operator, courier)) {
            expect(post(cookie, "/api/orders/cancel", "order-id=" + first.id()), 403, false);
        }
        check(DB.orders().findById(first.id()).equals(first), "forbidden commands preserve complete order snapshot");
        var cancelled = post(customer, "/api/orders/cancel", "order-id=" + first.id() + "&customer-id=other%40example.com");
        Order cancellation = stored(cancelled);
        check(cancellation.state() == OrderState.CANCELLED && cancellation.history().size() == 2
                && cancellation.history().get(0).equals(first.history().get(0)), "own cancellation preserves initial event");
        expect(post(customer, "/api/orders/cancel", "order-id=" + first.id()), 200, false);
        check(DB.orders().findById(first.id()).equals(cancellation), "failed cancellation adds no event");

        expect(post(operator, "/api/restaurants/reopen", "restaurant-name=Paused+Grill"), 200, true);
        Order foreign = stored(post(customer, "/api/orders", "restaurant-name=Paused+Grill&item-name=Burger&quantity=1"));
        for (String action : List.of("accept", "reject", "prepare", "ready")) {
            expect(post(staff, "/api/orders/" + action, "restaurant-name=Boustan&order-id=" + foreign.id()
                    + "&reason=No+stock"), 404, false);
        }
        check(DB.orders().findById(foreign.id()).equals(foreign), "foreign restaurant order unchanged");
        expect(request(staff, "/api/orders/restaurant?restaurant-name=Paused+Grill", "GET", ""), 404, false);
        var staffOrders = request(staff, "/api/orders/restaurant", "GET", "");
        expect(staffOrders, 200, true);
        check(hasOrder(staffOrders.body(), otherCustomer.id()) && !hasOrder(staffOrders.body(), foreign.id()),
                "staff sees all own restaurant orders only");
        expect(request(customer, "/api/orders/restaurant?restaurant-name=Boustan", "GET", ""), 403, false);

        Order second = stored(post(customer, "/api/orders", CART));
        Order third = stored(post(customer, "/api/orders", CART));
        Order acceptedSecond = transition(staff, "accept", second.id());
        transition(staff, "accept", third.id());
        Order queuedThird = DB.orders().findById(third.id());
        var jump = post(staff, "/api/orders/prepare", "order-id=" + third.id());
        expect(jump, 200, false);
        check(jump.body().contains("\"field\":\"queue\""), "FIFO violation reported");
        expect(post(staff, "/api/orders/ready", "order-id=" + second.id()), 200, false);
        expect(post(customer, "/api/orders/cancel", "order-id=" + second.id()), 200, false);
        check(DB.orders().findById(second.id()).equals(acceptedSecond) && DB.orders().findById(third.id()).equals(queuedThird),
                "invalid transitions preserve both histories");
        transition(staff, "prepare", second.id());
        transition(staff, "ready", second.id());
        transition(staff, "prepare", third.id());
        transition(staff, "ready", third.id());
        check(Orders.queue().orders("Boustan").isEmpty(), "FIFO queue drains in order");
        expect(post(staff, "/api/orders/reject", "order-id=" + otherCustomer.id()), 200, false);
        check(DB.orders().findById(otherCustomer.id()).equals(otherCustomer), "missing reason adds no event");
        Order rejected = stored(post(staff, "/api/orders/reject", "order-id=" + otherCustomer.id() + "&reason=No+%22Fries%22%0Aleft"));
        check(rejected.state() == OrderState.REJECTED && rejected.rejectionReason().equals("No \"Fries\"\nleft"),
                "rejection delegates and stores reason");

        for (String path : List.of("/api/menus/status", "/api/menus/update", "/api/menus/add")) {
            for (String cookie : List.of(customer, operator, courier)) {
                expect(post(cookie, path, "restaurant-name=Boustan"), 403, false);
            }
            expect(post(staff, path, "restaurant-name=Paused+Grill"), 404, false);
        }
        var originalMenu = DB.restaurants().findByName("Boustan");
        expect(post(staff, "/api/menus/status", "restaurant-name=Boustan&item-id=boustan-fries&status=sold_out"), 200, true);
        check(DB.restaurants().findByName("Boustan").findItem("boustan-fries").soldOut(), "menu status actually saved");
        expect(post(customer, "/api/orders", CART), 200, false);
        expect(post(staff, "/api/menus/update", "restaurant-name=Boustan&item-id=boustan-fries&name=Fries&price-cents=599&status=available"), 200, true);
        Order repriced = stored(post(customer, "/api/orders", CART + "&unit-price-cents=499"));
        check(repriced.lines().get(0).unitPriceCents() == 599, "updated menu price authoritative");
        expect(post(staff, "/api/menus/add", "restaurant-name=Boustan&name=Test+side&price-cents=250"), 200, true);
        var changedMenu = DB.restaurants().findByName("Boustan");
        check(changedMenu.items().stream().anyMatch(item -> item.name().equals("Test side") && item.priceCents() == 250), "item added");
        expect(post(staff, "/api/menus/add", "restaurant-name=Boustan&name=Fries&price-cents=-1"), 200, false);
        expect(post(staff, "/api/menus/status", "restaurant-name=Boustan&item-id=boustan-fries&status=invalid"), 200, false);
        expect(post(staff, "/api/menus/update", "restaurant-name=Boustan&price-cents=no"), 400, false);
        check(DB.restaurants().findByName("Boustan").equals(changedMenu), "invalid menu changes preserve stored menu");
        check(DB.restaurants().replace(changedMenu, originalMenu), "restore test menu");

        for (String cookie : List.of(customer, courier)) {
            for (String path : List.of("/api/restaurants/pause", "/api/restaurants/reopen")) {
                expect(post(cookie, path, "restaurant-name=Boustan"), 403, false);
            }
        }
        expect(post(staff, "/api/restaurants/pause", "restaurant-name=Paused+Grill"), 404, false);
        expect(post(staff, "/api/restaurants/reopen", "restaurant-name=Boustan"), 403, false);
        expect(post(staff, "/api/restaurants/pause", "restaurant-name=Boustan"), 200, true);
        expect(request(customer, "/api/menus?restaurant-name=Boustan", "GET", ""), 404, false);
        expect(request(staff, "/api/menus?restaurant-name=Boustan", "GET", ""), 200, true);
        expect(post(operator, "/api/restaurants/reopen", "restaurant-name=Boustan"), 200, true);
        expect(post(operator, "/api/restaurants/pause", "restaurant-name=Paused+Grill"), 200, true);
        expect(post(operator, "/api/restaurants/pause", "restaurant-name=Closed+Diner"), 200, false);
        expect(post(operator, "/api/restaurants/reopen", "restaurant-name=Closed+Diner"), 200, true);
        expect(post(operator, "/api/restaurants/reopen", "restaurant-name=Missing"), 404, false);

        for (String path : writes) {
            String cookie = path.startsWith("/api/menus/") ? staff : customer;
            expect(request(cookie, path, "GET", ""), 405, false);
            expect(post(cookie, path + "/extra", CART), 404, false);
            expect(post(cookie, path, "bad=%GG"), 400, false);
            expect(post(cookie, path, "x=" + "a".repeat(16384)), 413, false);
        }
        for (String path : reads) {
            expect(post(customer, path, ""), 405, false);
            expect(request(customer, path + "/extra", "GET", ""), 404, false);
        }
        for (String action : ORDER_ACTIONS) {
            expect(post(staff, "/api/orders/" + action, "order-id=no"), 400, false);
            expect(post(staff, "/api/orders/" + action, "order-id=0"), action.equals("cancel") ? 403 : 400, false);
            expect(post(action.equals("cancel") ? customer : staff, "/api/orders/" + action, "order-id=999999"), 404, false);
        }
        expect(request(customer, "/api/session", "GET", ""), 200, true);
        expect(post(customer, "/api/logout", ""), 200, true);
        expect(request(customer, "/api/session", "GET", ""), 401, false);
        for (String path : writes) expect(post(customer, path, CART), 401, false);
        for (String path : reads) expect(request(customer, path, "GET", ""), 401, false);
    }

    private Order transition(String cookie, String action, long id) throws Exception {
        Order before = DB.orders().findById(id);
        Order after = stored(post(cookie, "/api/orders/" + action, "order-id=" + id));
        check(after.history().size() == before.history().size() + 1
                && after.history().subList(0, before.history().size()).equals(before.history()), "transition preserves history");
        return after;
    }

    private Order stored(HttpResponse<String> response) {
        expect(response, 200, true);
        var match = Pattern.compile("\"orderId\":\"([0-9]+)\"").matcher(response.body());
        check(match.find(), "response has order ID");
        Order order = DB.orders().findById(Long.parseLong(match.group(1)));
        check(order != null && response.body().contains("\"state\":\"" + order.state().name().toLowerCase(java.util.Locale.ROOT) + "\""),
                "response matches stored state");
        check(response.body().contains("\"eventId\":\"" + order.history().get(order.history().size() - 1).eventId() + "\""),
                "response event ID matches actual stored transition");
        return order;
    }

    private String login(String role) throws Exception {
        var response = post(null, "/api/login", "identifier=" + role + "%40demo.example&password=" + role + "-demo-343");
        expect(response, 200, true);
        return response.headers().firstValue("Set-Cookie").orElseThrow().split(";", 2)[0];
    }

    private HttpResponse<String> post(String cookie, String path, String body) throws Exception {
        return request(cookie, path, "POST", body);
    }

    private HttpResponse<String> request(String cookie, String path, String method, String body) throws Exception {
        var request = HttpRequest.newBuilder(URI.create(base + path)).timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .method(method, HttpRequest.BodyPublishers.ofString(body));
        if (cookie != null) request.header("Cookie", cookie);
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static boolean hasOrder(String json, long id) { return json.contains("\"orderId\":\"" + id + "\""); }

    private void expect(HttpResponse<String> response, int status, boolean ok) {
        check(response.statusCode() == status && response.body().contains("\"ok\":" + ok),
                response.uri().getPath() + " expected " + status + "/" + ok + ", got " + response.statusCode() + "/" + response.body());
        check(!response.body().contains("password") && !response.body().contains("githungry_session"), "no private account or session fields");
        if (!ok) check(!response.body().contains("eventId"), "failure claims no event");
    }

    private void check(boolean condition, String label) {
        checks++;
        if (!condition) throw new AssertionError(label);
    }
}
