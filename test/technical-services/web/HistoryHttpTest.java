package technicalservices.web;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.regex.Pattern;

// The order stays placed, so this test does not take a courier or create a bill that other tests count
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class HistoryHttpTest {

    @LocalServerPort
    private int port;

    @Test
    void historyIsScopedByTheLoggedInRole() throws Exception {
        try (var client = HttpClient.newHttpClient()) {
            String base = "http://localhost:" + port;
            check(get(client, base, null).statusCode() == 401, "history needs a session");

            String customer = login(client, base, "customer");
            String id = orderId(post(client, base, "/api/orders",
                    "restaurant-name=Boustan&item-name=Fries&quantity=1", customer));
            String row = "\"orderId\":\"" + id + "\",\"restaurantName\":\"Boustan\",\"state\":\"placed\"";

            var mine = get(client, base, customer);
            check(mine.statusCode() == 200 && mine.body().startsWith("{\"ok\":true,\"orders\":["),
                    "the customer gets their history");
            check(mine.body().contains(row) && mine.body().contains("\"totalCents\":null"),
                    "the new order is listed with no total yet");
            check(mine.body().endsWith("\"ledger\":[]}"), "the customer does not get the ledger");

            check(get(client, base, login(client, base, "restaurant")).body().contains(row),
                    "Boustan sees the order placed with it");
            check(!get(client, base, login(client, base, "courier")).body().contains("\"orderId\":\"" + id + "\""),
                    "a courier does not see an order they did not deliver");
            String operator = login(client, base, "operator");
            check(get(client, base, operator).body().contains(row), "the operator sees every order");
            check(request(client, base, "POST", operator).statusCode() == 405, "history only accepts GET");
            System.out.println("HistoryHttpTest passed");
        }
    }

    @Test
    void summariesStayWithinTheCallersHistory() throws Exception {
        try (var client = HttpClient.newHttpClient()) {
            String base = "http://localhost:" + port;
            check(summary(client, base, "1", null).statusCode() == 401, "a summary needs a session");

            String customer = login(client, base, "customer");
            String id = orderId(post(client, base, "/api/orders",
                    "restaurant-name=Boustan&item-name=Fries&quantity=1", customer));
            check(summary(client, base, "abc", customer).statusCode() == 400, "the order id must be a number");
            var notDelivered = summary(client, base, id, customer);
            check(notDelivered.statusCode() == 404 && notDelivered.body().contains("once the order is delivered"),
                    "an order has no summary before it is delivered");

            check(post(client, base, "/api/register", "role=customer&first-name=Other&last-name=Customer"
                    + "&email=history.other%40demo.example&password=fictional-pass-343&confirm=fictional-pass-343",
                    customer).contains("\"ok\":true"), "a second customer registers");
            var other = client.send(HttpRequest.newBuilder(URI.create(base + "/api/login"))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(
                            "identifier=history.other%40demo.example&password=fictional-pass-343"))
                    .build(), HttpResponse.BodyHandlers.ofString());
            String otherCookie = other.headers().firstValue("Set-Cookie").orElseThrow().split(";", 2)[0];
            var hidden = summary(client, base, id, otherCookie);
            check(hidden.statusCode() == 404 && hidden.body().contains("not found or is inaccessible"),
                    "another customer's order is hidden like a missing one");
            check(!get(client, base, otherCookie).body().contains("\"orderId\":\"" + id + "\""),
                    "another customer's order is not in their history");

            var courier = login(client, base, "courier");
            check(summary(client, base, id, courier).statusCode() == 403, "a courier cannot open a summary");
            check(!get(client, base, courier).body().matches(".*\"totalCents\":[0-9].*"),
                    "a courier's history has no charges");
            check(!get(client, base, courier).body().contains("\"ledger\":[{"), "only the operator gets the ledger");
        }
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

    private static HttpResponse<String> get(HttpClient client, String base, String cookie) throws Exception {
        return request(client, base, "GET", cookie);
    }

    private static HttpResponse<String> request(HttpClient client, String base, String method, String cookie)
            throws Exception {
        var request = HttpRequest.newBuilder(URI.create(base + "/api/history"))
                .method(method, HttpRequest.BodyPublishers.noBody());
        if (cookie != null) {
            request.header("Cookie", cookie);
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static HttpResponse<String> summary(HttpClient client, String base, String id, String cookie)
            throws Exception {
        var request = HttpRequest.newBuilder(URI.create(base + "/api/history/summary?orderId=" + id)).GET();
        if (cookie != null) {
            request.header("Cookie", cookie);
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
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
