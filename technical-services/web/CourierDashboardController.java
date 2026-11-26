package technicalservices.web;

import application.delivery.Couriers;
import application.delivery.ViewCourierDashboard;
import application.reg.LoginAccount;
import application.reg.SessionManager;
import application.security.PermissionService;
import domain.reg.Action;
import domain.reg.FieldError;
import domain.reg.Role;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.List;

// HTTP adapters only. Identity always comes from the existing session cookie.
@RestController
class CourierDashboardController {
    private final SessionManager sessions;

    CourierDashboardController(SessionManager sessions) { this.sessions = sessions; }

    record DashboardResponse(boolean ok, String courierState, String dutyStatus,
                             ViewCourierDashboard.OrderDetails offer, ViewCourierDashboard.OrderDetails assignment) {}

    @RequestMapping({"/api/courier/dashboard", "/api/courier/on-duty", "/api/courier/off-duty"})
    ResponseEntity<?> handle(HttpServletRequest request, HttpServletResponse response) throws IOException {
        LoginAccount.Identity identity = SessionCookie.authenticatedIdentity(request, response, sessions);
        if (identity == null) return SessionCookie.sessionRequired();
        if (identity.role() != Role.COURIER) return failure(HttpStatus.FORBIDDEN, "Only couriers can use this endpoint.");
        boolean read = request.getRequestURI().equals("/api/courier/dashboard");
        String method = read ? "GET" : "POST";
        if (!request.getMethod().equals(method)) {
            return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED).header(HttpHeaders.ALLOW, method)
                    .contentType(FormEndpoint.JSON).body(ApiResponse.of(List.of(new FieldError("request", "Use " + method + " for this endpoint."))));
        }
        if (read) {
            ViewCourierDashboard.Snapshot snapshot = ViewCourierDashboard.shared().view(identity.email());
            if (snapshot == null) return failure(HttpStatus.NOT_FOUND, "Courier profile was not found.");
            return ResponseEntity.ok().contentType(FormEndpoint.JSON).body(new DashboardResponse(true,
                    snapshot.courierState(), snapshot.dutyStatus(), snapshot.offer(), snapshot.assignment()));
        }
        Action action = request.getRequestURI().endsWith("/on-duty") ? Action.GO_ON_DUTY : Action.GO_OFF_DUTY;
        var permission = PermissionService.shared().authorize(identity.email(), action, null);
        if (!permission.allowed()) return failure(HttpStatus.FORBIDDEN, permission.reason());
        // No client identity or other parameters are accepted by duty commands.
        byte[] body = request.getInputStream().readNBytes(FormEndpoint.MAX_BODY_BYTES + 1);
        if (body.length > FormEndpoint.MAX_BODY_BYTES) return failure(HttpStatus.PAYLOAD_TOO_LARGE, "Request body is too large.");
        if (body.length != 0 || request.getQueryString() != null) return failure(HttpStatus.BAD_REQUEST, "This command needs no parameters.");
        Couriers.Result result = action == Action.GO_ON_DUTY
                ? Couriers.goOnDuty(identity.email()) : Couriers.goOffDuty(identity.email());
        return ResponseEntity.ok().contentType(FormEndpoint.JSON).body(ApiResponse.of(result.errors().stream()
                .map(error -> new FieldError(error.field(), error.message())).toList()));
    }

    private static ResponseEntity<ApiResponse> failure(HttpStatus status, String reason) {
        return ResponseEntity.status(status).contentType(FormEndpoint.JSON)
                .body(ApiResponse.of(List.of(new FieldError("courier", reason))));
    }
}
