package technicalservices.web;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class LoginHttpTest {

    @LocalServerPort
    private int port;

    @Test
    void seededCustomerLogin() throws Exception {
        try (var client = HttpClient.newHttpClient()) {
            var request = HttpRequest.newBuilder(
                            URI.create("http://localhost:" + port + "/api/login"))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(
                            "identifier=customer%40demo.example&password=customer-demo-343"))
                    .build();
            var response = client.send(request, HttpResponse.BodyHandlers.ofString());
            String expected = "{\"ok\":true,\"user\":{\"email\":\"customer@demo.example\","
                    + "\"role\":\"customer\",\"restaurantName\":\"\","
                    + "\"actions\":[\"browse_menu\",\"place_order\",\"view_order\",\"view_my_orders\",\"cancel_order\",\"view_history\"]}}";
            if (response.statusCode() != 200 || !response.body().equals(expected)) {
                throw new AssertionError("Seeded customer login failed: " + response.body());
            }
            System.out.println("LoginHttpTest passed");
        }
    }
}
