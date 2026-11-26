package technicalservices.web;

import application.reg.SessionManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import technicalservices.persistence.Database;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

// Characterisation test for RegOrdIntegration (refactoring R1). It sends the same set of requests to every
// /api/orders, /api/restaurants and /api/menus route, for every role, and compares the status, Allow header
// and JSON body with what the phase3 code answered (regord-routes.golden.txt). None of these requests can
// change the stored data, so the answers are the same on every run. If the answers change, the actual output
// is written to target/regord-routes.actual.txt so it can be compared with the golden file.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RegOrdRoutesCharacterizationTest {
    private static final Path GOLDEN = Path.of("test/technical-services/web/regord-routes.golden.txt");
    private static final Path ACTUAL = Path.of("target/regord-routes.actual.txt");
    private static final List<String> ROLES = List.of("customer", "restaurant", "courier", "operator");
    private static final List<String> READS = List.of(
            "/api/restaurants", "/api/menus", "/api/orders/mine", "/api/orders/restaurant");
    private static final List<String> COMMANDS = List.of(
            "/api/orders", "/api/orders/cancel", "/api/orders/accept", "/api/orders/reject",
            "/api/orders/prepare", "/api/orders/ready", "/api/orders/pickup", "/api/orders/delivery",
            "/api/orders/refund", "/api/orders/offer/accept", "/api/orders/offer/decline", "/api/orders/reassign",
            "/api/restaurants/pause", "/api/restaurants/reopen",
            "/api/menus/status", "/api/menus/update", "/api/menus/add");
    // Inputs that are refused before anything is saved: a restaurant and an order that do not exist,
    // an order id that is not a number, and a price that is not a number
    private static final List<String> COMMAND_BODIES = List.of(
            "restaurant-name=Missing&order-id=abc",
            "restaurant-name=Missing&order-id=999999&reason=No+stock",
            "restaurant-name=Missing&order-id=999999&item-id=x&name=X&price-cents=abc&status=available");
    private static final List<String> READ_QUERIES = List.of("", "?restaurant-name=Missing");

    @LocalServerPort
    private int port;
    @Autowired
    private SessionManager sessions;
    private final HttpClient client = HttpClient.newHttpClient();
    private final List<String> lines = new ArrayList<>();

    @Test
    void everyRouteAnswersAsAtPhase3() throws Exception {
        String before = snapshot();
        for (String path : READS) {
            send(null, "GET", path, "");
            for (String role : ROLES) {
                for (String query : READ_QUERIES) send(role, "GET", path + query, "");
            }
            send("customer", "POST", path, "");
            send("customer", "GET", path + "/extra", "");
        }
        for (String path : COMMANDS) {
            send(null, "POST", path, COMMAND_BODIES.get(0));
            for (String role : ROLES) {
                for (String body : COMMAND_BODIES) send(role, "POST", path, body);
            }
            send("customer", "GET", path, "");
            send("customer", "PUT", path, "");
            send("customer", "POST", path + "/extra", "");
            send("customer", "POST", path, "bad=%GG");
            send("customer", "POST", path, "x=" + "a".repeat(FormEndpoint.MAX_BODY_BYTES));
        }
        // Requests that get past the permission check on a real restaurant, but are still refused
        send("customer", "POST", "/api/orders", "restaurant-name=Boustan&item-name=Unknown&quantity=1");
        send("customer", "POST", "/api/orders", "restaurant-name=Boustan&item-name=Fries&quantity=abc");
        send("customer", "POST", "/api/orders", "restaurant-name=Boustan&item-name=Fries");
        send("restaurant", "POST", "/api/menus/update", "restaurant-name=Boustan&item-id=boustan-fries&price-cents=abc");
        send("restaurant", "POST", "/api/menus/add", "restaurant-name=Boustan&name=X&price-cents=abc");
        send("restaurant", "POST", "/api/menus/add", "restaurant-name=Boustan&name=X&price-cents=-1");
        send("restaurant", "POST", "/api/menus/status", "restaurant-name=Boustan&item-id=missing&status=available");
        send("restaurant", "POST", "/api/menus/status", "restaurant-name=Boustan&item-id=boustan-fries&status=bad");
        send("restaurant", "POST", "/api/restaurants/reopen", "restaurant-name=Boustan");
        send("operator", "POST", "/api/restaurants/pause", "restaurant-name=Closed+Diner");
        for (String path : List.of("/api/orders/unknown", "/api/restaurants/unknown", "/api/menus/unknown")) {
            send("operator", "POST", path, "");
        }
        check(snapshot().equals(before), "the requests above changed no stored data");

        String actual = String.join("\n", lines) + "\n";
        String golden = Files.exists(GOLDEN) ? Files.readString(GOLDEN, StandardCharsets.UTF_8) : "";
        if (!actual.equals(golden)) {
            Files.createDirectories(ACTUAL.getParent());
            Files.writeString(ACTUAL, actual, StandardCharsets.UTF_8);
            throw new AssertionError("Route answers differ from " + GOLDEN + "; actual answers are in " + ACTUAL);
        }
        System.out.println("RegOrdRoutesCharacterizationTest passed (" + lines.size() + " requests)");
    }

    // Declining an offer is the one route no other test runs through to success
    @Test
    void courierDeclinesTheOfferedOrder() throws Exception {
        String customer = cookie("customer"), staff = cookie("restaurant"), courier = cookie("courier");
        var placed = request(customer, "POST", "/api/orders", "restaurant-name=Boustan&item-name=Fries&quantity=1");
        var match = Pattern.compile("\"orderId\":\"([0-9]+)\"").matcher(placed.body());
        check(match.find(), "order placed");
        String id = match.group(1);
        for (String action : List.of("accept", "prepare", "ready")) {
            check(request(staff, "POST", "/api/orders/" + action, "restaurant-name=Boustan&order-id=" + id)
                    .statusCode() == 200, action);
        }
        var declined = request(courier, "POST", "/api/orders/offer/decline", "");
        check(declined.statusCode() == 200, "decline answers 200");
        check(declined.body().equals("{\"ok\":true,\"orderId\":\"" + id + "\",\"state\":\"ready\"}"),
                "decline answers with the order and its state, got " + declined.body());
        var again = request(courier, "POST", "/api/orders/offer/decline", "");
        check(again.statusCode() == 200 && again.body().contains("\"ok\":false")
                && again.body().contains("\"field\":\"offer\""), "a second decline is refused, got " + again.body());
    }

    private void send(String role, String method, String path, String body) throws Exception {
        var response = request(role == null ? null : cookie(role), method, path, body);
        String shownBody = body.length() > 100 ? "<" + body.length() + " bytes>" : body;
        String allow = response.headers().firstValue("Allow").map(value -> " Allow=" + value).orElse("");
        lines.add(method + " " + path + " [" + (role == null ? "no session" : role) + "] " + shownBody
                + " -> " + response.statusCode() + allow + " " + response.body());
    }

    private HttpResponse<String> request(String cookie, String method, String path, String body) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .method(method, HttpRequest.BodyPublishers.ofString(body));
        if (cookie != null) request.header("Cookie", cookie);
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private String cookie(String role) {
        return "githungry_session=" + sessions.create(role + "@demo.example").token();
    }

    private static String snapshot() {
        Database db = Database.getInstance();
        StringBuilder state = new StringBuilder();
        for (var restaurant : db.restaurants().findAll()) {
            state.append(restaurant).append(db.orders().findByRestaurant(restaurant.name())).append('|');
        }
        return state.append(db.billing().findAll()).append('|').append(db.couriers().findAll())
                .append('|').append(db.dispatchQueue().orderIds()).toString();
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
