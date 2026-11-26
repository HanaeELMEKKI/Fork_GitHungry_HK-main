package technicalservices.web;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.stream.Stream;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// The HTTP contract of POST /api/register and /api/login; the session-protected routes are covered by the *HttpTest classes
@SpringBootTest
@AutoConfigureMockMvc
class ApiEndpointsTest {

    // Registration stores the account, so each successful registration needs its own email
    private static final String REGISTRATION =
            "first-name=Ada&last-name=Lovelace&email=ada%40example.com&password=correct-horse&confirm=correct-horse";
    private static final String LOGIN = "identifier=customer%40demo.example&password=customer-demo-343";

    @Autowired
    private MockMvc mvc;

    @Test
    void registerSuccess() throws Exception {
        expectJson(post("/api/register", "role=customer&" + REGISTRATION), "{\"ok\":true}");
    }

    @Test
    void registerValidationFailure() throws Exception {
        expectJson(post("/api/register", REGISTRATION),
                "{\"ok\":false,\"errors\":[{\"field\":\"role\",\"message\":\"Choose a role: customer, restaurant, or courier.\"}]}");
    }

    @Test
    void registerRepeatedRole() throws Exception {
        expectJson(post("/api/register", "role=customer&role=courier&" + REGISTRATION),
                "{\"ok\":false,\"errors\":[{\"field\":\"role\",\"message\":\"An account must have exactly one role.\"}]}");
    }

    @Test
    void registerBodyOfExactlyTheLimitIsAccepted() throws Exception {
        String body = "role=customer&" + REGISTRATION.replace("ada%40", "ada.limit%40") + "&pad=";
        body += "x".repeat(FormEndpoint.MAX_BODY_BYTES - body.length());
        expectJson(post("/api/register", body), "{\"ok\":true}");
    }

    @Test
    void loginSuccess() throws Exception {
        expectJson(post("/api/login", LOGIN), "{\"ok\":true,\"user\":{\"email\":\"customer@demo.example\","
                + "\"role\":\"customer\",\"restaurantName\":\"\","
                + "\"actions\":[\"browse_menu\",\"place_order\",\"view_order\",\"view_my_orders\",\"cancel_order\",\"view_history\"]}}");
    }

    @Test
    void loginWrongPassword() throws Exception {
        expectJson(post("/api/login", LOGIN.replace("customer-demo-343", "wrong-password")),
                "{\"ok\":false,\"errors\":[{\"field\":\"credentials\",\"message\":\"Invalid email or password.\"}]}");
    }

    static Stream<Arguments> otherMethods() {
        return Stream.of("/api/register", "/api/login", "/api/logout").flatMap(path ->
                Stream.of("GET", "HEAD", "PUT", "PATCH", "DELETE", "OPTIONS").map(method -> Arguments.of(method, path)));
    }

    @ParameterizedTest
    @MethodSource("otherMethods")
    void otherMethodsAre405(String method, String path) throws Exception {
        mvc.perform(request(HttpMethod.valueOf(method), path))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().string("Allow", "POST"))
                .andExpect(content().string(""));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/register", "/api/login"})
    void malformedFormEncodingIs400(String path) throws Exception {
        post(path, "role=customer&identifier=%zz")
                .andExpect(status().isBadRequest())
                .andExpect(content().string(""));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/register", "/api/login"})
    void bodyOverTheLimitIs413(String path) throws Exception {
        post(path, "x".repeat(FormEndpoint.MAX_BODY_BYTES + 1))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(content().string(""));
    }

    private ResultActions post(String path, String body) throws Exception {
        return mvc.perform(request(HttpMethod.POST, path)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .content(body));
    }

    private static void expectJson(ResultActions result, String json) throws Exception {
        result.andExpect(status().isOk())
                .andExpect(content().contentType("application/json; charset=utf-8"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().string(json));
    }
}
