package technicalservices.web;

import application.reg.SessionManager;
import domain.reg.Role;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import technicalservices.persistence.Database;
import technicalservices.persistence.SessionRepository;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.stream.Collectors;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RoleRecognitionHttpTest {

    @LocalServerPort
    private int port;

    // The server's own session store, so sessions created here are ones it can resolve
    @Autowired
    private SessionManager sessions;
    private final SessionRepository repository = Database.getInstance().sessions();

    @Test
    void sessionCarriesTheStoredRole() throws Exception {
        try (var client = HttpClient.newHttpClient()) {
            String base = "http://localhost:" + port;
            for (Role role : Role.values()) {
                String roleName = role.name().toLowerCase(Locale.ROOT);
                String email = roleName + "@demo.example";
                String body = "identifier=" + URLEncoder.encode(email, StandardCharsets.UTF_8)
                        + "&password=" + roleName + "-demo-343";
                var login = request(client, base, "/api/login", "POST", body, null);
                check(login.statusCode() == 200 && login.body().contains("\"ok\":true"),
                        roleName + " login succeeds");
                String cookie = login.headers().firstValue("Set-Cookie").orElseThrow().split(";", 2)[0];
                var response = request(client, base, "/api/session", "GET", "", cookie);
                String restaurantName = role == Role.RESTAURANT ? "Boustan" : "";
                String expected = "{\"ok\":true,\"session\":{\"email\":\"" + email
                        + "\",\"role\":\"" + roleName + "\",\"restaurantName\":\"" + restaurantName
                        + "\",\"actions\":[" + actions(role) + "]}}";
                check(response.statusCode() == 200 && response.body().equals(expected),
                        roleName + " session returns its stored role and restaurant association");
            }

            var orphan = sessions.create("missing@demo.example");
            var missing = request(client, base, "/api/session", "GET", "", "githungry_session=" + orphan.token());
            check(missing.statusCode() == 401 && repository.findByToken(orphan.token()) == null,
                    "a session without an account is rejected and invalidated");
            check(missing.headers().firstValue("Set-Cookie").orElse("").contains("Max-Age=0"),
                    "the invalid session cookie is cleared");
            System.out.println("RoleRecognitionHttpTest passed");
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

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    // The role's allowed actions as the JSON list the session returns
    private static String actions(Role role) {
        return role.allowedActions().stream()
                .map(action -> "\"" + action.name().toLowerCase(Locale.ROOT) + "\"")
                .collect(Collectors.joining(","));
    }
}
