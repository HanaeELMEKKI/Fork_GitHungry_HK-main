package technicalservices.web;

import application.order.Orders;
import domain.order.OrderState;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.regex.Pattern;

// Runs the full order demo through HTTP, including FIFO, rejection and cancellation.
// Run from the repository root: ./mvnw test
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class OrderLifecycleHttpTest {

    @LocalServerPort
    private int port;

    @Test
    void fullOrderDemo() throws Exception {
        try (var client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build()) {
            String base = "http://localhost:" + port;
            check(post(client, base, "/api/login",
                    "identifier=customer%40demo.example&password=customer-demo-343").contains("\"ok\":true"),
                    "seeded customer login succeeds");
            String first = place(client, base);
            String second = place(client, base);
            login(client, base, "restaurant");
            check(state(action(client, base, "accept", second), "accepted"), "second order accepted first");
            check(state(action(client, base, "accept", first), "accepted"), "first order accepted second");
            check(action(client, base, "prepare", first).contains("\"field\":\"queue\""), "preparation cannot jump queue");
            check(action(client, base, "ready", second).contains("\"ok\":false"), "ready cannot skip preparation");
            login(client, base, "customer");
            check(post(client, base, "/api/orders/cancel", "customer-id=alice&order-id=" + second).contains("\"ok\":false"),
                    "accepted order cannot be cancelled");
            login(client, base, "restaurant");
            check(state(action(client, base, "prepare", second), "preparing"), "head starts preparing");
            check(state(action(client, base, "ready", second), "ready"), "preparing order becomes ready");
            check(state(action(client, base, "prepare", first), "preparing"), "next order starts after head");
            check(state(action(client, base, "ready", first), "ready"), "next order becomes ready");
            List<Long> pickup = Orders.repository().findByRestaurant("Boustan").stream()
                    .filter(order -> order.state() == OrderState.READY).map(order -> order.id()).toList();
            check(pickup.containsAll(List.of(Long.valueOf(first), Long.valueOf(second))), "both orders visible for pickup");
            check(Orders.queue().orders("Boustan").isEmpty(), "demo leaves no waiting orders");
            login(client, base, "customer");
            String rejectedId = place(client, base);
            login(client, base, "restaurant");
            String rejected = post(client, base, "/api/orders/reject",
                    "restaurant-name=Boustan&order-id=" + rejectedId + "&reason=Kitchen+is+closed");
            check(state(rejected, "rejected") && rejected.contains("Kitchen is closed"), "rejection returns its reason");
            check(Orders.repository().findById(Long.parseLong(rejectedId)).rejectionReason().equals("Kitchen is closed"),
                    "rejection reason stored");
            check(action(client, base, "accept", rejectedId).contains("\"ok\":false"), "rejected order stays terminal");
            login(client, base, "customer");
            String cancelledId = place(client, base);
            String cancelled = post(client, base, "/api/orders/cancel", "customer-id=alice&order-id=" + cancelledId);
            check(state(cancelled, "cancelled"), "customer can cancel placed order");
            login(client, base, "restaurant");
            check(action(client, base, "accept", cancelledId).contains("\"ok\":false"), "cancelled order stays terminal");
            System.out.println("OrderLifecycleHttpTest passed (place, accept, prepare, ready, reject, cancel)");
        }
    }

    private static void login(HttpClient client, String base, String role) throws Exception {
        check(post(client, base, "/api/login", "identifier=" + role + "%40demo.example&password="
                + role + "-demo-343").contains("\"ok\":true"), role + " login succeeds");
    }

    private static String place(HttpClient client, String base) throws Exception {
        String json = post(client, base, "/api/orders",
                "customer-id=alice&restaurant-name=Boustan&item-name=Fries&quantity=1&unit-price-cents=499");
        check(state(json, "placed"), "order placed");
        var id = Pattern.compile("\"orderId\":\"([0-9]+)\"").matcher(json);
        check(id.find(), "place response contains order id");
        return id.group(1);
    }

    private static String action(HttpClient client, String base, String action, String id) throws Exception {
        return post(client, base, "/api/orders/" + action, "restaurant-name=Boustan&order-id=" + id);
    }

    private static String post(HttpClient client, String base, String path, String body) throws Exception {
        var response = client.send(HttpRequest.newBuilder(URI.create(base + path))
                .header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                HttpResponse.BodyHandlers.ofString());
        check(response.statusCode() == 200, path + " returns 200");
        return response.body();
    }

    private static boolean state(String body, String state) {
        return body.contains("\"ok\":true") && body.contains("\"state\":\"" + state + "\"");
    }

    private static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
    }
}
