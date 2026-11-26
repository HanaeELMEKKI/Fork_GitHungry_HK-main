package technicalservices.web;

import application.reg.LoginAccount;
import application.reg.SessionManager;
import com.fasterxml.jackson.annotation.JsonInclude;
import domain.reg.Session;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Map;

// POST /api/login, GET /api/session and POST /api/logout, sent by ui/login.js and the signed-in pages
@RestController
class SessionController {

    // { "ok": true, "user": {...} } after a login, { "ok": true, "session": {...} } for the current session
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record IdentityResponse(boolean ok, IdentityJson user, IdentityJson session) {}

    // actions lists the commands this role may use, so the pages only show those (R-DASH-01)
    record IdentityJson(String email, String role, String restaurantName, List<String> actions) {
        static IdentityJson of(LoginAccount.Identity identity) {
            List<String> actions = identity.role().allowedActions().stream()
                    .map(action -> action.name().toLowerCase(Locale.ROOT)).toList();
            return new IdentityJson(identity.email(), identity.role().name().toLowerCase(Locale.ROOT),
                    identity.restaurantName(), actions);
        }
    }

    private final SessionManager sessions;

    SessionController(SessionManager sessions) {
        this.sessions = sessions;
    }

    // A successful login replaces the request's previous session, if any, with a fresh one
    @PostMapping("/api/login")
    ResponseEntity<Object> login(HttpServletRequest request, HttpServletResponse response) throws IOException {
        return FormEndpoint.handle(request, body -> {
            LoginAccount.Result result = loginForm(body);
            if (!result.errors().isEmpty()) {
                return ApiResponse.of(result.errors());
            }
            Session session = sessions.create(result.identity().email());
            sessions.invalidate(SessionCookie.token(request));
            SessionCookie.set(request, response, session.token());
            return new IdentityResponse(true, IdentityJson.of(result.identity()), null);
        });
    }

    @GetMapping("/api/session")
    ResponseEntity<?> session(HttpServletRequest request, HttpServletResponse response) {
        LoginAccount.Identity identity = SessionCookie.authenticatedIdentity(request, response, sessions);
        if (identity == null) {
            return SessionCookie.sessionRequired();
        }
        return ResponseEntity.ok().contentType(FormEndpoint.JSON)
                .body(new IdentityResponse(true, null, IdentityJson.of(identity)));
    }

    // Succeeds without a session too, so a stale page can always log out
    @PostMapping("/api/logout")
    ResponseEntity<ApiResponse> logout(HttpServletRequest request, HttpServletResponse response) {
        sessions.invalidate(SessionCookie.token(request));
        SessionCookie.set(request, response, "");
        return ResponseEntity.ok().contentType(FormEndpoint.JSON).body(ApiResponse.of(List.of()));
    }

    @RequestMapping(path = {"/api/login", "/api/logout"}, method = {RequestMethod.GET, RequestMethod.HEAD,
            RequestMethod.PUT, RequestMethod.PATCH, RequestMethod.DELETE, RequestMethod.OPTIONS})
    ResponseEntity<Void> otherMethods() {
        return FormEndpoint.methodNotAllowed();
    }

    @RequestMapping(path = "/api/session", method = {RequestMethod.POST, RequestMethod.PUT, RequestMethod.PATCH,
            RequestMethod.DELETE, RequestMethod.OPTIONS})
    ResponseEntity<Void> otherSessionMethods() {
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED).header(HttpHeaders.ALLOW, "GET").build();
    }

    // Throws IllegalArgumentException when the body is not valid form encoding
    static LoginAccount.Result loginForm(String body) {
        Map<String, List<String>> form = FormEndpoint.parse(body);
        return LoginAccount.login(
                FormEndpoint.first(form, "identifier", ""),
                FormEndpoint.first(form, "password", ""));
    }
}
