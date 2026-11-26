package technicalservices.web;

import application.pricing.FinalizeDeliveredOrder;
import domain.order.Order;
import domain.order.OrderLine;
import domain.order.OrderState;
import technicalservices.persistence.Database;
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

// Exercises the published HTTP workflow: customer -> restaurant READY -> courier pickup/delivery -> PRC billing.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class DeliveryBillingHttpTest {
    @LocalServerPort private int port;

    @Test
    void deliveredOrderIsBilledOnce() throws Exception {
        try (var client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build()) {
            String base = "http://localhost:" + port;
            check(client.send(refundRequest(base, "1"), HttpResponse.BodyHandlers.ofString()).statusCode() == 401,
                    "refund requires a session");
            login(client, base, "customer");
            String id = orderId(post(client, base, "/api/orders",
                    "restaurant-name=Boustan&item-name=Fries&quantity=1"));
            login(client, base, "restaurant");
            check(state(post(client, base, "/api/orders/accept", "restaurant-name=Boustan&order-id=" + id), "accepted"), "accepted");
            check(state(post(client, base, "/api/orders/prepare", "restaurant-name=Boustan&order-id=" + id), "preparing"), "preparing");
            check(state(post(client, base, "/api/orders/ready", "restaurant-name=Boustan&order-id=" + id), "ready"), "ready");
            check(Database.getInstance().billing().findByOrderId(Long.parseLong(id)) == null, "ready is not billed");

            login(client, base, "courier");
            check(state(post(client, base, "/api/orders/offer/accept", ""), "ready"), "courier accepts the offered order");
            check(post(client, base, "/api/orders/delivery", "order-id=" + id).contains("\"ok\":false"),
                    "delivery before pickup is refused");
            check(Database.getInstance().billing().findByOrderId(Long.parseLong(id)) == null, "invalid delivery is not billed");
            check(state(post(client, base, "/api/orders/pickup", "order-id=" + id), "picked_up"), "pickup succeeds");
            check(state(post(client, base, "/api/orders/delivery", "order-id=" + id), "delivered"), "delivery succeeds");
            check(Database.getInstance().billing().findByOrderId(Long.parseLong(id)) != null, "billing record is persisted");
            check(Database.getInstance().billing().findByOrderId(Long.parseLong(id)).ledgerEntry().totalCents() == 1348,
                    "ledger uses configured pricing");
            check(post(client, base, "/api/orders/delivery", "order-id=" + id).contains("\"ok\":false"),
                    "second delivery is refused");
            check(Database.getInstance().billing().findAll().size() == 1, "retry has not duplicated billing");

            login(client, base, "customer");
            String summary = client.send(HttpRequest.newBuilder(URI.create(base + "/api/history/summary?orderId=" + id))
                    .GET().build(), HttpResponse.BodyHandlers.ofString()).body();
            check(summary.contains("\"totalCents\":1348,\"deliveredAt\":\"20"),
                    "the customer's summary shows the total and when it was delivered");

            login(client, base, "operator");
            String history = client.send(HttpRequest.newBuilder(URI.create(base + "/api/history")).GET().build(),
                    HttpResponse.BodyHandlers.ofString()).body();
            check(history.contains("\"totalCents\":1348,\"courierName\":\"Robin\""),
                    "order history shows the charge and who delivered the order");
            check(history.contains("\"ledger\":[{\"entryId\":\"L-1\",\"orderId\":\"" + id
                            + "\",\"type\":\"charge\",\"state\":\"delivered\""),
                    "the operator's ledger shows the charge entry");
            check(history.contains("\"subtotalCents\":499,\"feesCents\":849,\"totalCents\":1348}"),
                    "the ledger entry shows the subtotal, fees and total");
            check(history.contains("{\"state\":\"placed\",\"at\":") && history.contains("{\"state\":\"delivered\",\"at\":"),
                    "the ledger entry lists when each state change happened");
            checkRefund(client, base, id);
        }
    }

    private static void checkRefund(HttpClient client, String base, String id) throws Exception {
        var db = Database.getInstance();
        long orderId = Long.parseLong(id);
        var original = db.billing().findByOrderId(orderId);
        int originalEvents = db.orders().findById(orderId).history().size();

        for (String role : List.of("customer", "restaurant", "courier")) {
            login(client, base, role);
            check(client.send(refundRequest(base, id), HttpResponse.BodyHandlers.ofString()).statusCode() == 403,
                    role + " cannot refund a delivered order");
        }
        check(db.billing().findAllRefunds().isEmpty(), "refused requests do not write credits");

        login(client, base, "customer");
        String placed = orderId(post(client, base, "/api/orders",
                "restaurant-name=Boustan&item-name=Fries&quantity=1"));
        login(client, base, "operator");
        check(client.send(refundRequest(base, placed), HttpResponse.BodyHandlers.ofString()).statusCode() == 409,
                "undelivered orders cannot be refunded");
        long unbilled = db.orders().nextId();
        db.orders().save(new Order(unbilled, "customer@demo.example", "Boustan",
                List.of(new OrderLine("Fries", 1, 499)), OrderState.DELIVERED));
        check(client.send(refundRequest(base, Long.toString(unbilled)), HttpResponse.BodyHandlers.ofString())
                        .statusCode() == 409 && db.orders().findById(unbilled).state() == OrderState.DELIVERED,
                "a delivered order without a charge cannot be refunded");
        check(db.billing().findAllRefunds().isEmpty(), "ineligible orders do not produce credits");

        var first = client.sendAsync(refundRequest(base, id), HttpResponse.BodyHandlers.ofString());
        var retry = client.sendAsync(refundRequest(base, id), HttpResponse.BodyHandlers.ofString());
        var refunded = first.get();
        var repeated = retry.get();
        check(refunded.statusCode() == 200 && state(refunded.body(), "refunded")
                        && refunded.body().contains("\"eventId\":"),
                "operator refund returns the refunded state and its event");
        check(repeated.statusCode() == 200 && repeated.body().equals(refunded.body()),
                "concurrent retries return the same event");
        Order updated = db.orders().findById(orderId);
        check(updated.history().size() == originalEvents + 1
                        && updated.history().getLast().fromState().equals("DELIVERED")
                        && updated.history().getLast().toState().equals("REFUNDED"),
                "exactly one refund transition is recorded");
        check(db.billing().findAllRefunds().size() == 1
                        && db.billing().findRefundByOrderId(orderId).amountCents() == original.ledgerEntry().totalCents(),
                "the original fare is refunded once and the caller cannot set the amount");
        var finalized = FinalizeDeliveredOrder.shared().finalizeOrder(orderId);
        check(!finalized.created() && finalized.record().equals(original), "the original bill remains available");

        String history = client.send(HttpRequest.newBuilder(URI.create(base + "/api/history")).GET().build(),
                HttpResponse.BodyHandlers.ofString()).body();
        check(history.contains("\"type\":\"charge\",\"state\":\"delivered\"")
                        && history.contains("\"type\":\"refund\",\"state\":\"refunded\"")
                        && history.contains("\"totalCents\":-1348"),
                "operator history shows the original charge and its separate credit");
        login(client, base, "customer");
        String customerHistory = client.send(HttpRequest.newBuilder(URI.create(base + "/api/history")).GET().build(),
                HttpResponse.BodyHandlers.ofString()).body();
        check(customerHistory.contains("\"state\":\"refunded\"") && customerHistory.contains("\"ledger\":[]"),
                "customers see the refunded order without the operator ledger");
    }

    private static HttpRequest refundRequest(String base, String orderId) {
        return HttpRequest.newBuilder(URI.create(base + "/api/orders/refund"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString("order-id=" + orderId + "&amount-cents=1"))
                .build();
    }

    private static void login(HttpClient client, String base, String role) throws Exception {
        check(post(client, base, "/api/login", "identifier=" + role + "%40demo.example&password=" + role + "-demo-343")
                .contains("\"ok\":true"), role + " login");
    }
    private static String post(HttpClient client, String base, String path, String body) throws Exception {
        HttpResponse<String> response = client.send(HttpRequest.newBuilder(URI.create(base + path))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
        check(response.statusCode() == 200, path + " returns 200");
        return response.body();
    }
    private static String orderId(String json) {
        var matcher = Pattern.compile("\"orderId\":\"([0-9]+)\"").matcher(json);
        check(matcher.find(), "order id is returned");
        return matcher.group(1);
    }
    private static boolean state(String body, String state) {
        return body.contains("\"ok\":true") && body.contains("\"state\":\"" + state + "\"");
    }
    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
