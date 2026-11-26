package technicalservices.web;

import application.reg.SessionManager;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import domain.delivery.CourierState;
import domain.order.OrderState;
import technicalservices.persistence.Database;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class CourierDashboardHttpTest {
    @LocalServerPort int port;
    @Autowired SessionManager sessions;
    @Autowired ObjectMapper json;
    private final HttpClient client = HttpClient.newHttpClient();

    @BeforeEach
    void resetData() { Database.getInstance().reset(); }

    @Test
    void requiresSessionAndCourierRoleAndValidatesMethodsAndDutyParameters() throws Exception {
        for (String path : new String[]{"dashboard", "on-duty", "off-duty"}) {
            String method = path.equals("dashboard") ? "GET" : "POST";
            assertEquals(401, request(path, method, "", null).statusCode());
            for (String email : new String[]{"customer@demo.example", "restaurant@demo.example", "operator@demo.example"}) {
                assertEquals(403, request(path, method, "", cookie(email)).statusCode());
            }
        }
        String courier = cookie("courier@demo.example");
        assertEquals(405, request("dashboard", "POST", "", courier).statusCode());
        assertEquals(405, request("on-duty", "GET", "", courier).statusCode());
        assertEquals(405, request("off-duty", "PUT", "", courier).statusCode());
        assertEquals(400, request("off-duty", "POST", "email=other%40example.com", courier).statusCode());
        assertEquals(400, request("off-duty?email=other", "POST", "", courier).statusCode());
        assertEquals(413, request("off-duty", "POST", "x".repeat(16 * 1024 + 1), courier).statusCode());
        assertEquals("idle", data(request("dashboard", "GET", "", courier)).get("courierState").asText());
    }

    @Test
    void dutyOfferPickupDeliveryAndResetUseExistingServicesAndSessionIdentity() throws Exception {
        String courier = cookie("courier@demo.example"), other = cookie("courier.two@demo.example");
        assertTrue(data(request("off-duty", "POST", "", courier)).get("ok").asBoolean());
        assertTrue(data(request("off-duty", "POST", "", other)).get("ok").asBoolean());
        long id = readyOrder();
        assertEquals(1, Database.getInstance().dispatchQueue().orderIds().size());
        assertTrue(data(request("on-duty", "POST", "", courier)).get("ok").asBoolean());
        assertTrue(Database.getInstance().dispatchQueue().orderIds().isEmpty());
        var offered = data(request("dashboard?courierId=courier.two%40demo.example", "GET", "", courier));
        assertEquals(Long.toString(id), offered.get("offer").get("orderId").asText());
        assertTrue(offered.get("offer").get("customerId").isNull());
        assertFalse(offered.toString().contains("price"));
        assertFalse(offered.toString().contains("Cents"));
        assertTrue(data(request("dashboard", "GET", "", other)).get("offer").isNull());
        assertFalse(post("/api/orders/offer/accept", "", other).get("ok").asBoolean());
        assertFalse(post("/api/orders/pickup", "order-id=" + id, other).get("ok").asBoolean());
        assertFalse(post("/api/orders/delivery", "order-id=" + id, other).get("ok").asBoolean());
        assertTrue(post("/api/orders/offer/accept", "", courier).get("ok").asBoolean());
        var assigned = data(request("dashboard", "GET", "", courier)).get("assignment");
        assertEquals("customer@demo.example", assigned.get("customerId").asText());
        assertEquals("ready", assigned.get("state").asText());
        assertFalse(post("/api/orders/delivery", "order-id=" + id, courier).get("ok").asBoolean());
        assertEquals("picked_up", post("/api/orders/pickup", "order-id=" + id, courier).get("state").asText());
        assertEquals("picked_up", data(request("dashboard", "GET", "", courier)).get("assignment").get("state").asText());
        assertFalse(data(request("off-duty", "POST", "", courier)).get("ok").asBoolean());
        assertEquals("delivered", post("/api/orders/delivery", "order-id=" + id, courier).get("state").asText());
        var idle = data(request("dashboard", "GET", "", courier));
        assertEquals("idle", idle.get("courierState").asText());
        assertTrue(idle.get("assignment").isNull());
        assertEquals(1, Database.getInstance().billing().findAll().size());
        assertFalse(post("/api/orders/delivery", "order-id=" + id, courier).get("ok").asBoolean());
        assertTrue(post("/api/reset", "", cookie("operator@demo.example")).get("ok").asBoolean());
        var reset = data(request("dashboard", "GET", "", courier));
        assertTrue(reset.get("offer").isNull() && reset.get("assignment").isNull());
        assertTrue(Database.getInstance().billing().findAll().isEmpty());
    }

    @Test
    void assignedCourierGoesOfflineAndOperatorReassignsTheStalledReadyOrder() throws Exception {
        Database database = Database.getInstance();
        String courierCookie = cookie("courier@demo.example");
        long id = readyOrder();
        assertTrue(post("/api/orders/offer/accept", "", courierCookie).get("ok").asBoolean());

        assertTrue(data(request("off-duty", "POST", "", courierCookie)).get("ok").asBoolean());
        var stalled = database.couriers().findByAccountEmail("courier@demo.example");
        assertEquals(CourierState.OFFLINE, stalled.state());
        assertEquals(id, stalled.assignedOrderId());
        assertEquals(OrderState.READY, database.orders().findById(id).state());

        assertTrue(post("/api/orders/reassign", "order-id=" + id,
                cookie("operator@demo.example")).get("ok").asBoolean());
        var original = database.couriers().findByAccountEmail("courier@demo.example");
        var replacement = database.couriers().findByAccountEmail("courier.two@demo.example");
        assertEquals(CourierState.OFFLINE, original.state());
        assertNull(original.assignedOrderId());
        assertEquals(CourierState.IDLE, replacement.state());
        assertEquals(id, database.courierOffers().orderFor(replacement.courierId()));
        assertEquals(OrderState.READY, database.orders().findById(id).state());
    }

    @Test
    void offDutyWithOfferUsesExistingDeclineAndRedispatchBehavior() throws Exception {
        String courier = cookie("courier@demo.example");
        long id = readyOrder();
        assertEquals(Long.toString(id), data(request("dashboard", "GET", "", courier)).get("offer").get("orderId").asText());
        assertTrue(data(request("off-duty", "POST", "", courier)).get("ok").asBoolean());
        var offline = data(request("dashboard", "GET", "", courier));
        assertEquals("offline", offline.get("courierState").asText());
        assertTrue(offline.get("offer").isNull());
        var second = data(request("dashboard", "GET", "", cookie("courier.two@demo.example")));
        assertEquals(Long.toString(id), second.get("offer").get("orderId").asText());
    }

    private long readyOrder() throws Exception {
        long id = post("/api/orders", "restaurant-name=Boustan&item-name=Fries&quantity=1", cookie("customer@demo.example")).get("orderId").asLong();
        String staff = cookie("restaurant@demo.example");
        for (String action : new String[]{"accept", "prepare", "ready"}) {
            assertTrue(post("/api/orders/" + action, "restaurant-name=Boustan&order-id=" + id, staff).get("ok").asBoolean());
        }
        return id;
    }
    private String cookie(String email) { return "githungry_session=" + sessions.create(email).token(); }
    private JsonNode data(HttpResponse<String> response) throws Exception {
        assertEquals(200, response.statusCode(), response.body());
        return json.readTree(response.body());
    }
    private JsonNode post(String path, String body, String cookie) throws Exception { return data(send(path, "POST", body, cookie)); }
    private HttpResponse<String> request(String path, String method, String body, String cookie) throws Exception {
        return send("/api/courier/" + path, method, body, cookie);
    }
    private HttpResponse<String> send(String path, String method, String body, String cookie) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .method(method, HttpRequest.BodyPublishers.ofString(body));
        if (cookie != null) request.header("Cookie", cookie);
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
