package technicalservices.web;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.regex.Pattern;

// A refused command comes back with a message saying why. The order never becomes ready,
// so this test does not take a courier that other tests use.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class CommandValidationHttpTest {

    @LocalServerPort
    private int port;

    @Test
    void refusedCommandsSayWhy() throws Exception {
        try (var client = HttpClient.newHttpClient()) {
            String base = "http://localhost:" + port;
            String customer = login(client, base, "customer");
            String restaurant = login(client, base, "restaurant");
            String courier = login(client, base, "courier");
            String id = orderId(post(client, base, "/api/orders",
                    "restaurant-name=Boustan&item-name=Fries&quantity=1", customer));
            String order = "restaurant-name=Boustan&order-id=" + id;

            checkRefused(post(client, base, "/api/orders/ready", order, restaurant),
                    "Only an order being prepared can be marked ready.");
            checkRefused(post(client, base, "/api/orders/prepare", order, restaurant),
                    "Only an accepted order can start preparing.");
            check(post(client, base, "/api/orders/accept", order, restaurant).contains("\"state\":\"accepted\""),
                    "a placed order is accepted");
            checkRefused(post(client, base, "/api/orders/accept", order, restaurant),
                    "Only a placed order can be accepted.");
            checkRefused(post(client, base, "/api/orders/cancel", "order-id=" + id, customer),
                    "Only a placed order can be cancelled.");
            checkRefused(post(client, base, "/api/orders/pickup", "order-id=" + id, courier),
                    "This order is not assigned to you.");
            checkRefused(post(client, base, "/api/orders/delivery", "order-id=" + id, courier),
                    "This order is not assigned to you.");
        }
    }

    private static void checkRefused(String body, String message) {
        check(body.contains("\"ok\":false") && body.contains("\"message\":\"" + message + "\""),
                "expected \"" + message + "\", got " + body);
    }

    private static String login(HttpClient client, String base, String role) throws Exception {
        var response = client.send(HttpRequest.newBuilder(URI.create(base + "/api/login"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(
                        "identifier=" + role + "%40demo.example&password=" + role + "-demo-343"))
                .build(), HttpResponse.BodyHandlers.ofString());
        check(response.statusCode() == 200, role + " logs in");
        return response.headers().firstValue("Set-Cookie").orElseThrow().split(";", 2)[0];
    }

    private static String post(HttpClient client, String base, String path, String body, String cookie)
            throws Exception {
        var response = client.send(HttpRequest.newBuilder(URI.create(base + path))
                .header("Content-Type", "application/x-www-form-urlencoded").header("Cookie", cookie)
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
        check(response.statusCode() == 200, path + " returns 200");
        return response.body();
    }

    private static String orderId(String json) {
        var matcher = Pattern.compile("\"orderId\":\"([0-9]+)\"").matcher(json);
        check(matcher.find(), "the order id is returned");
        return matcher.group(1);
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
