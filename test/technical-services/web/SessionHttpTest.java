package technicalservices.web;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SessionHttpTest {

    @LocalServerPort
    private int port;

    private static final String LOGIN_BODY =
            "identifier=customer%40demo.example&password=customer-demo-343";

    @Test
    void loginSessionAndLogout() throws Exception {
        try (var client = HttpClient.newHttpClient()) {
            String base = "http://localhost:" + port;
            check(request(client, base, "/api/session", "GET", "", null).statusCode() == 401,
                    "session lookup requires a cookie");

            var failed = request(client, base, "/api/login", "POST",
                    "identifier=customer%40demo.example&password=wrong-password", null);
            check(failed.body().contains("\"ok\":false")
                            && failed.headers().firstValue("Set-Cookie").isEmpty(),
                    "failed login creates no session");

            var login = request(client, base, "/api/login", "POST", LOGIN_BODY, null);
            check(login.statusCode() == 200 && login.body().contains("\"ok\":true"), "login succeeds");
            String header = login.headers().firstValue("Set-Cookie").orElseThrow();
            check(header.contains("HttpOnly") && header.contains("SameSite=Strict")
                            && header.contains("Path=/") && !header.contains("Max-Age") && !header.contains("Expires"),
                    "login sets a session cookie without a timed expiry");
            String firstCookie = cookie(login);
            var current = request(client, base, "/api/session", "GET", "", firstCookie);
            String expected = "{\"ok\":true,\"session\":{\"email\":\"customer@demo.example\","
                    + "\"role\":\"customer\",\"restaurantName\":\"\","
                    + "\"actions\":[\"browse_menu\",\"place_order\",\"view_order\",\"view_my_orders\",\"cancel_order\",\"view_history\"]}}";
            check(current.statusCode() == 200 && current.body().equals(expected),
                    "cookie identifies the account");
            check(current.headers().firstValue("Cache-Control").orElse("").equals("no-store"),
                    "session responses are not cached");

            var replacement = request(client, base, "/api/login", "POST", LOGIN_BODY, firstCookie);
            String activeCookie = cookie(replacement);
            check(!activeCookie.equals(firstCookie), "another login generates a fresh token");
            check(request(client, base, "/api/session", "GET", "", firstCookie).statusCode() == 401,
                    "previous token is invalidated");
            check(request(client, base, "/api/session", "GET", "", "githungry_session=unknown").statusCode() == 401,
                    "unknown token is rejected");
            check(request(client, base, "/api/logout", "GET", "", activeCookie).statusCode() == 405,
                    "logout requires POST");

            check(request(client, base, "/api/session", "GET", "", activeCookie).statusCode() == 200,
                    "session remains valid until logout");

            var logout = request(client, base, "/api/logout", "POST", "", activeCookie);
            check(logout.statusCode() == 200 && logout.body().equals("{\"ok\":true}"), "logout succeeds");
            check(logout.headers().firstValue("Set-Cookie").orElse("").contains("Max-Age=0"),
                    "logout clears the cookie");
            check(request(client, base, "/api/session", "GET", "", activeCookie).statusCode() == 401,
                    "logged-out token is rejected");
            check(request(client, base, "/api/logout", "POST", "", null).statusCode() == 200,
                    "logout without a session succeeds");
            System.out.println("SessionHttpTest passed");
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

    private static String cookie(HttpResponse<String> response) {
        return response.headers().firstValue("Set-Cookie").orElseThrow().split(";", 2)[0];
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

}
