package technicalservices.web;

import application.order.Orders;
import application.order.PlaceOrder;
import application.reg.SessionManager;
import domain.order.OrderLine;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import technicalservices.persistence.Database;
import technicalservices.persistence.SessionRepository;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ProtectedAccessHttpTest {

    @LocalServerPort
    private int port;

    // The server's own session store, so sessions created here are ones it can resolve
    @Autowired
    private SessionManager sessions;
    private final SessionRepository repository = Database.getInstance().sessions();

    private static final List<String> PAGES = List.of(
            "/restaurants.html", "/menus.html", "/my-orders.html",
            "/restaurant-orders.html", "/restaurant-menu.html");
    private static final List<String> COMMANDS = List.of(
            "/api/orders", "/api/orders/cancel", "/api/orders/accept",
            "/api/orders/reject", "/api/orders/prepare", "/api/orders/ready");
    private static final String LOGIN_BODY =
            "identifier=customer%40demo.example&password=customer-demo-343";

    @Test
    void pagesAndCommandsNeedASession() throws Exception {
        try (var client = HttpClient.newHttpClient()) {
            String base = "http://localhost:" + port;
            var order = PlaceOrder.place("customer@demo.example", "Boustan",
                    List.of(new OrderLine("Fries", 1, 499))).order();
            check(order != null, "fixture order is placed");
            String body = "customer-id=customer%40demo.example&restaurant-name=Boustan"
                    + "&item-name=Fries&quantity=1&unit-price-cents=499&order-id=" + order.id() + "&reason=Unavailable";
            var before = Orders.repository().findByRestaurant("Boustan");

            for (String cookie : new String[]{null, "githungry_session=unknown", "githungry_session="}) {
                for (String path : COMMANDS) {
                    var denied = request(client, base, path, "POST", body, cookie);
                    check(denied.statusCode() == 401 && denied.body().contains("\"field\":\"session\""),
                            path + " requires authentication");
                    check(denied.headers().firstValue("Cache-Control").orElse("").equals("no-store"),
                            "authentication errors are not cached");
                    check(denied.headers().firstValue("Set-Cookie").orElse("").contains("Max-Age=0"),
                            "invalid cookies are cleared");
                }
                for (String path : PAGES) {
                    checkRedirect(request(client, base, path, "GET", "", cookie));
                }
            }
            check(Orders.repository().findByRestaurant("Boustan").equals(before),
                    "denied commands neither create nor change orders");

            for (String path : List.of("/./menus.html", "/Images/../menus.html", "/%6denus.html",
                    "/Images/%2e%2e/restaurant-menu.html", "/menus.html?restaurant=Boustan")) {
                checkRedirect(request(client, base, path, "GET", "", null));
            }
            checkRedirect(request(client, base, "/menus.html", "HEAD", "", null));

            for (String path : List.of("/", "/login.html", "/register.html", "/login.css",
                    "/login.js", "/register.js", "/Images/logo-flower.png")) {
                check(request(client, base, path, "GET", "", null).statusCode() == 200,
                        path + " remains public");
            }
            check(request(client, base, "/api/register", "POST", "", null).statusCode() == 200,
                    "registration remains public");
            check(request(client, base, "/api/logout", "POST", "", null).statusCode() == 200,
                    "logout without a session remains allowed");

            for (String path : List.of("/api/orders", "/menus.html")) {
                var orphan = sessions.create("missing@demo.example");
                var denied = request(client, base, path, path.startsWith("/api/") ? "POST" : "GET",
                        body, "githungry_session=" + orphan.token());
                check(denied.statusCode() == (path.startsWith("/api/") ? 401 : 303)
                                && repository.findByToken(orphan.token()) == null,
                        "sessions referencing missing accounts are rejected and invalidated");
            }

            var login = request(client, base, "/api/login", "POST", LOGIN_BODY, null);
            check(login.statusCode() == 200 && login.body().contains("\"ok\":true"), "seeded login succeeds");
            String cookie = login.headers().firstValue("Set-Cookie").orElseThrow().split(";", 2)[0];
            String duplicate = cookie + "; " + cookie;
            check(request(client, base, "/api/orders", "POST", body, duplicate).statusCode() == 401,
                    "duplicate session cookies cannot authenticate commands");
            checkRedirect(request(client, base, "/menus.html", "GET", "", duplicate));

            for (String path : PAGES) {
                var allowed = request(client, base, path, "GET", "", cookie);
                check(allowed.statusCode() == 200, path + " accepts an authenticated session");
                check(allowed.headers().firstValue("Cache-Control").orElse("").equals("no-store"),
                        "protected pages are not cached");
            }
            var head = request(client, base, "/menus.html", "HEAD", "", cookie);
            check(head.statusCode() == 200 && head.body().isEmpty()
                            && head.headers().firstValue("Cache-Control").orElse("").equals("no-store"),
                    "authenticated HEAD requests return no body and are not cached");
            var placed = request(client, base, "/api/orders", "POST", body, cookie);
            check(placed.statusCode() == 200 && placed.body().contains("\"state\":\"placed\""),
                    "authenticated commands reach the existing handler");

            check(request(client, base, "/api/logout", "POST", "", cookie).statusCode() == 200,
                    "logout succeeds");
            for (String path : COMMANDS) {
                check(request(client, base, path, "POST", body, cookie).statusCode() == 401,
                        "logged-out sessions cannot execute commands");
            }
            for (String path : PAGES) {
                checkRedirect(request(client, base, path, "GET", "", cookie));
            }
            System.out.println("ProtectedAccessHttpTest passed");
        }
    }

    private static HttpResponse<String> request(HttpClient client, String base, String path,
                                                String method, String body, String cookie) throws Exception {
        var request = HttpRequest.newBuilder(URI.create(base + path))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .method(method, HttpRequest.BodyPublishers.ofString(body));
        if (cookie != null) {
            request.header("Cookie", cookie);
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static void checkRedirect(HttpResponse<String> response) {
        check(response.statusCode() == 303 && response.headers().firstValue("Location").orElse("").equals("/login.html"),
                "unauthenticated page requests redirect to login");
        check(response.body().isEmpty(), "redirects contain no protected page content");
        check(response.headers().firstValue("Cache-Control").orElse("").equals("no-store"),
                "redirects are not cached");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
