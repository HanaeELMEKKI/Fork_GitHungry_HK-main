package technicalservices.web;

import application.order.Orders;
import application.order.PlaceOrder;
import domain.order.Order;
import domain.order.OrderLine;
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

// Checks restaurant action responses against a real local HTTP server.
// Run from the repository root: ./mvnw test
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RestaurantOrderHttpTest {

    @LocalServerPort
    private int port;

    @Test
    void restaurantActions() throws Exception {
        try (var client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build()) {
            String base = "http://localhost:" + port;
            var login = request(client, base + "/api/login", "POST",
                    "identifier=restaurant%40demo.example&password=restaurant-demo-343");
            check(login.statusCode() == 200 && login.body().contains("\"ok\":true"), "seeded restaurant login succeeds");
            Order order = placed();
            String body = "restaurant-name=Boustan&order-id=" + order.id();
            var accepted = request(client, base + "/api/orders/accept", "POST", body);
            check(accepted.statusCode() == 200 && accepted.body().contains("\"state\":\"accepted\""), "accept response");
            check(request(client, base + "/api/orders/accept", "POST", body).body().contains("\"ok\":false"), "repeat fails");
            var preparing = request(client, base + "/api/orders/prepare", "POST", body);
            check(preparing.statusCode() == 200 && preparing.body().contains("\"state\":\"preparing\""), "prepare response");
            check(request(client, base + "/api/orders/prepare", "POST", body).body().contains("\"ok\":false"), "prepare cannot repeat");
            var ready = request(client, base + "/api/orders/ready", "POST", body);
            check(ready.statusCode() == 200 && ready.body().contains("\"state\":\"ready\""), "ready response");
            check(request(client, base + "/api/orders/ready", "POST", body).body().contains("\"ok\":false"), "ready cannot repeat");
            Order reject = placed();
            String rejection = "restaurant-name=Boustan&order-id=" + reject.id();
            check(request(client, base + "/api/orders/reject", "POST", rejection).body().contains("\"field\":\"reason\""), "missing reason response");
            check(Orders.repository().findById(reject.id()).state() == OrderState.PLACED, "missing reason leaves state unchanged");
            var rejected = request(client, base + "/api/orders/reject", "POST", rejection + "&reason=No+%22Fries%22%0Aleft");
            check(rejected.body().contains("\"state\":\"rejected\"")
                    && rejected.body().contains("\"rejectionReason\":\"No "), "reject response contains reason");
            check(rejected.body().contains("\\\"Fries\\\"") && rejected.body().contains("\\n"), "JSON escapes reason");
            Order hidden = new Order(Orders.repository().nextId(), "alice", "Paused Grill",
                    List.of(new OrderLine("Burger", 1, 999)), OrderState.PLACED);
            Orders.repository().save(hidden);
            var other = request(client, base + "/api/orders/accept", "POST", "restaurant-name=Boustan&order-id=" + hidden.id());
            check(other.statusCode() == 404 && other.body().contains("Order was not found or is inaccessible."), "ownership error hides order");
            for (String action : List.of("accept", "reject", "prepare", "ready")) {
                String url = base + "/api/orders/" + action;
                var wrongMethod = request(client, url, "GET", "");
                check(wrongMethod.statusCode() == 405 && wrongMethod.headers().firstValue("Allow").orElse("").equals("POST"), "405 with Allow");
                check(wrongMethod.body().contains("\"ok\":false"), "transport errors are JSON");
                check(request(client, url, "POST", "reason=%GG").statusCode() == 400, "malformed encoding returns 400");
                check(request(client, url, "POST", "x=" + "a".repeat(16384)).statusCode() == 413, "large body returns 413");
                check(request(client, url + "/extra", "POST", body).statusCode() == 404, "path suffix cannot execute action");
                check(request(client, url, "POST", "").body().contains("\"ok\":false"), "empty input returns validation errors");
            }
            check(Orders.repository().findById(hidden.id()).state() == OrderState.PLACED, "invalid requests changed nothing");
            System.out.println("RestaurantOrderHttpTest passed");
        }
    }

    private static Order placed() {
        return PlaceOrder.place("alice", "Boustan", List.of(new OrderLine("Fries", 1, 499))).order();
    }

    private static HttpResponse<String> request(HttpClient client, String url, String method, String body) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create(url)).header("Content-Type", "application/x-www-form-urlencoded")
                .method(method, HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
    }
}
