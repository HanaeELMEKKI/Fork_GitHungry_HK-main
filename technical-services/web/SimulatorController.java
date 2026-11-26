package technicalservices.web;

import application.reg.LoginAccount;
import application.reg.SessionManager;
import application.security.AuthorizationResult;
import application.simulator.ResetSimulator;
import domain.reg.FieldError;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

// POST /api/reset, sent by the Reset button on the operator page
@RestController
class SimulatorController {

    private final SessionManager sessions;

    SimulatorController(SessionManager sessions) {
        this.sessions = sessions;
    }

    @PostMapping("/api/reset")
    ResponseEntity<ApiResponse> reset(HttpServletRequest request, HttpServletResponse response) {
        LoginAccount.Identity identity = SessionCookie.authenticatedIdentity(request, response, sessions);
        if (identity == null) {
            return SessionCookie.sessionRequired();
        }
        AuthorizationResult refusal = ResetSimulator.shared().reset(identity.email());
        if (refusal != null) {
            HttpStatus status = refusal.status() == AuthorizationResult.Status.FORBIDDEN
                    ? HttpStatus.FORBIDDEN : HttpStatus.BAD_REQUEST;
            return ResponseEntity.status(status).contentType(FormEndpoint.JSON)
                    .body(ApiResponse.of(List.of(new FieldError("permission", refusal.reason()))));
        }
        return ResponseEntity.ok().contentType(FormEndpoint.JSON).body(ApiResponse.of(List.of()));
    }

    @RequestMapping(path = "/api/reset", method = {RequestMethod.GET, RequestMethod.HEAD, RequestMethod.PUT,
            RequestMethod.PATCH, RequestMethod.DELETE, RequestMethod.OPTIONS})
    ResponseEntity<Void> otherMethods() {
        return FormEndpoint.methodNotAllowed();
    }
}
