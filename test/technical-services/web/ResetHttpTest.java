package technicalservices.web;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ResetHttpTest {

    @LocalServerPort
    private int port;

    @Test
    void onlyTheOperatorCanReset() throws Exception {
        try (var client = HttpClient.newHttpClient()) {
            String base = "http://localhost:" + port;
            check(request(client, base, "POST", "", null).statusCode() == 401, "reset needs a session");

            String customer = login(client, base, "customer");
            var refused = request(client, base, "POST", "", customer);
            check(refused.statusCode() == 403 && refused.body().contains("\"ok\":false"), "a customer cannot reset");

            String operator = login(client, base, "operator");
            check(request(client, base, "GET", "", operator).statusCode() == 405, "reset only accepts POST");
            var reset = request(client, base, "POST", "", operator);
            check(reset.statusCode() == 200 && reset.body().equals("{\"ok\":true}"), "the operator can reset");

            var session = client.send(HttpRequest.newBuilder(URI.create(base + "/api/session"))
                    .header("Cookie", operator).GET().build(), HttpResponse.BodyHandlers.ofString());
            check(session.statusCode() == 200, "the operator stays logged in after a reset");
            System.out.println("ResetHttpTest passed");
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

    private static HttpResponse<String> request(HttpClient client, String base, String method, String body,
                                                String cookie) throws Exception {
        var request = HttpRequest.newBuilder(URI.create(base + "/api/reset"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .method(method, HttpRequest.BodyPublishers.ofString(body));
        if (cookie != null) {
            request.header("Cookie", cookie);
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
