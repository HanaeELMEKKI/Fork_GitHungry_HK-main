package technicalservices.web;

import application.reg.SessionManager;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.HashSet;
import technicalservices.persistence.Database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class MapDataHttpTest {

    @LocalServerPort
    private int port;
    @Autowired private SessionManager sessions;
    @Autowired private ObjectMapper json;

    @BeforeEach
    void resetData() { Database.getInstance().reset(); }

    @Test
    void authenticatedMapRequestReturnsTheCurrentReadOnlySnapshot() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            String base = "http://localhost:" + port;
            assertEquals(401, request(client, base, "/api/map", "GET", "", null).statusCode());

            HttpResponse<String> login = request(client, base, "/api/login", "POST",
                    "identifier=customer%40demo.example&password=customer-demo-343", null);
            String cookie = login.headers().firstValue("Set-Cookie").orElseThrow().split(";", 2)[0];
            HttpResponse<String> map = request(client, base, "/api/map", "GET", "", cookie);

            assertEquals(200, map.statusCode());
            assertTrue(map.body().contains("\"restaurantId\":\"Boustan\""));
            assertTrue(map.body().contains("\"latitude\":45.4971"));
            assertTrue(map.body().contains("\"courierId\":\"courier@demo.example\""));
            assertTrue(map.body().contains("\"latitude\":45.4958"));
            assertTrue(map.body().contains("\"longitude\":-73.5792"));
            assertTrue(map.body().contains("\"dispatchQueue\":[]"));
            validateCounts(json.readTree(map.body()));
        }
    }

    @Test
    void pauseReopenAndResetPreserveLiveLocationsAndExistingMapFields() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            String base = "http://localhost:" + port;
            String staff = cookie("restaurant@demo.example"), operator = cookie("operator@demo.example");
            var original = Database.getInstance().restaurants().findByName("Boustan");
            for (String action : new String[]{"pause", "reopen", "pause", "reopen"}) {
                post(client, base, "/api/restaurants/" + action, "restaurant-name=Boustan", action.equals("pause") ? staff : operator);
                JsonNode map = map(client, base, operator);
                JsonNode restaurant = find(map.get("restaurants"), "Boustan");
                assertEquals(action.equals("pause") ? "PAUSED" : "OPEN", restaurant.get("status").asText());
                assertEquals(original.location().latitude(), restaurant.get("latitude").asDouble());
                assertEquals(original.location().longitude(), restaurant.get("longitude").asDouble());
                assertEquals(original.items(), Database.getInstance().restaurants().findByName("Boustan").items());
                assertEquals(3, map.get("restaurants").size());
                assertEquals(2, map.get("couriers").size());
                assertTrue(map.get("dispatchQueue").isEmpty());
            }
            post(client, base, "/api/reset", "", operator);
            assertEquals(original.location().latitude(), find(map(client, base, operator).get("restaurants"), "Boustan").get("latitude").asDouble());
        }
    }

    @Test
    void aggregateCountsFollowPreparationOffersAssignmentPickupDeliveryAndReset() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            String base = "http://localhost:" + port;
            String customer = cookie("customer@demo.example"), staff = cookie("restaurant@demo.example");
            String courier = cookie("courier@demo.example"), operator = cookie("operator@demo.example");
            totals(client, base, customer, 0, 0, 0);
            long first = place(client, base, customer);
            totals(client, base, customer, 0, 0, 0);
            transition(client, base, first, "accept", staff); totals(client, base, customer, 1, 0, 0);
            transition(client, base, first, "prepare", staff); totals(client, base, customer, 0, 1, 0);
            transition(client, base, first, "ready", staff); totals(client, base, customer, 0, 0, 1);
            long second = place(client, base, customer);
            for (String action : new String[]{"accept", "prepare", "ready"}) transition(client, base, second, action, staff);
            totals(client, base, customer, 0, 0, 2); // Both READY orders have offers.
            post(client, base, "/api/orders/offer/accept", "", courier);
            totals(client, base, customer, 0, 0, 2); // Assignment keeps the order READY.
            long third = place(client, base, customer);
            for (String action : new String[]{"accept", "prepare", "ready"}) transition(client, base, third, action, staff);
            assertEquals(1, totals(client, base, customer, 0, 0, 3).get("dispatchQueue").size());
            var db = Database.getInstance();
            var beforeOrders = db.orders().findByRestaurant("Boustan");
            var beforeCouriers = db.couriers().findAll();
            var beforeQueue = db.dispatchQueue().orderIds();
            totals(client, base, customer, 0, 0, 3);
            assertEquals(beforeOrders, db.orders().findByRestaurant("Boustan"));
            assertEquals(beforeCouriers, db.couriers().findAll());
            assertEquals(beforeQueue, db.dispatchQueue().orderIds());
            assertTrue(db.billing().findAll().isEmpty());
            post(client, base, "/api/orders/pickup", "order-id=" + first, courier);
            totals(client, base, customer, 0, 0, 2);
            post(client, base, "/api/orders/delivery", "order-id=" + first, courier);
            assertTrue(totals(client, base, customer, 0, 0, 2).get("dispatchQueue").isEmpty());
            post(client, base, "/api/reset", "", operator);
            totals(client, base, customer, 0, 0, 0);
        }
    }

    private String cookie(String email) { return "githungry_session=" + sessions.create(email).token(); }
    private JsonNode map(HttpClient client, String base, String cookie) throws Exception {
        var response = request(client, base, "/api/map", "GET", "", cookie);
        assertEquals(200, response.statusCode(), response.body());
        JsonNode snapshot = json.readTree(response.body());
        validateCounts(snapshot);
        return snapshot;
    }
    private static void validateCounts(JsonNode map) {
        assertTrue(map.get("ok").asBoolean());
        assertTrue(map.get("restaurants").isArray() && map.get("couriers").isArray()
                && map.get("dispatchQueue").isArray() && map.get("orderCounts").isArray());
        assertEquals(5, map.size(), "existing map fields plus the additive aggregate summaries");
        assertEquals(map.get("restaurants").size(), map.get("orderCounts").size());
        var restaurantIds = new HashSet<String>();
        for (JsonNode restaurant : map.get("restaurants")) restaurantIds.add(restaurant.get("restaurantId").asText());
        var summaryIds = new HashSet<String>();
        for (JsonNode counts : map.get("orderCounts")) {
            assertEquals(4, counts.size(), "only restaurantId and counts; no customer or payment details");
            assertTrue(counts.get("restaurantId").isTextual());
            assertTrue(summaryIds.add(counts.get("restaurantId").asText()), "one summary per restaurant");
            for (String key : new String[]{"queued", "preparing", "ready"}) {
                assertTrue(counts.get(key).isIntegralNumber() && counts.get(key).asInt() >= 0, key);
            }
        }
        assertEquals(restaurantIds, summaryIds);
    }
    private JsonNode post(HttpClient client, String base, String path, String body, String cookie) throws Exception {
        var response = request(client, base, path, "POST", body, cookie);
        assertEquals(200, response.statusCode(), response.body());
        JsonNode data = json.readTree(response.body());
        assertTrue(data.get("ok").asBoolean(), response.body());
        return data;
    }
    private JsonNode totals(HttpClient client, String base, String cookie, int queued, int preparing, int ready) throws Exception {
        JsonNode map = map(client, base, cookie);
        assertEquals(3, map.get("orderCounts").size());
        JsonNode summary = find(map.get("orderCounts"), "Boustan");
        assertEquals(4, summary.size(), "only restaurantId and aggregate counts are exposed");
        assertEquals(queued, summary.get("queued").asInt());
        assertEquals(preparing, summary.get("preparing").asInt());
        assertEquals(ready, summary.get("ready").asInt());
        assertTrue(map.get("restaurants").isArray() && map.get("couriers").isArray() && map.get("dispatchQueue").isArray());
        return map;
    }
    private static JsonNode find(JsonNode entries, String restaurantId) {
        for (JsonNode entry : entries) if (entry.get("restaurantId").asText().equals(restaurantId)) return entry;
        throw new AssertionError("Restaurant missing from map: " + restaurantId);
    }
    private long place(HttpClient client, String base, String cookie) throws Exception {
        return post(client, base, "/api/orders", "restaurant-name=Boustan&item-name=Fries&quantity=1", cookie).get("orderId").asLong();
    }
    private void transition(HttpClient client, String base, long id, String action, String cookie) throws Exception {
        post(client, base, "/api/orders/" + action, "restaurant-name=Boustan&order-id=" + id, cookie);
    }

    private static HttpResponse<String> request(HttpClient client, String base, String path,
                                                String method, String body, String cookie) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(base + path))
                .header("Content-Type", "application/x-www-form-urlencoded");
        if (cookie != null) builder.header("Cookie", cookie);
        HttpRequest request = builder.method(method, HttpRequest.BodyPublishers.ofString(body)).build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
