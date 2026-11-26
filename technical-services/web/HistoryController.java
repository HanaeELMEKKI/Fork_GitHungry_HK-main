package technicalservices.web;

import application.pricing.ViewOrderHistory;
import application.reg.LoginAccount;
import application.reg.SessionManager;
import application.security.AuthorizationResult;
import domain.order.OrderState;
import domain.pricing.ChargeType;
import domain.pricing.LedgerEntry;
import domain.pricing.OrderSummary;
import domain.pricing.RefundLedgerEntry;
import domain.reg.FieldError;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;

// GET /api/history and GET /api/history/summary, read by the Pricing & History page.
// Whose orders are shown comes from the session only, never from the request.
@RestController
class HistoryController {

    record HistoryResponse(boolean ok, List<OrderJson> orders, List<LedgerJson> ledger) {}

    record OrderJson(String orderId, String restaurantName, String state, String updatedAt, Long totalCents,
                     String courierName) {
        static OrderJson of(ViewOrderHistory.Entry entry) {
            return new OrderJson(String.valueOf(entry.orderId()), entry.restaurantName(),
                    entry.state().name().toLowerCase(Locale.ROOT), time(entry.updatedAt()), entry.totalCents(),
                    entry.courierName());
        }
    }

    // times lists every state change of the order, in order, with when it happened
    record LedgerJson(String entryId, String orderId, String type, String state, String placedAt, String deliveredAt,
                      String recordedAt, List<TimeJson> times, Long subtotalCents, Long feesCents, long totalCents) {
        static LedgerJson of(LedgerEntry entry) {
            List<TimeJson> times = entry.stateTimes().stream()
                    .map(change -> new TimeJson(change.toState().toLowerCase(Locale.ROOT), time(change.occurredAt())))
                    .toList();
            return new LedgerJson("L-" + entry.entryId(), String.valueOf(entry.orderId()), "charge",
                    entry.orderState().name().toLowerCase(Locale.ROOT), time(entry.timeOf(OrderState.PLACED)),
                    time(entry.timeOf(OrderState.DELIVERED)), time(entry.recordedAt()), times,
                    entry.fare().subtotalCents(), entry.feesCents(), entry.totalCents());
        }

        static LedgerJson of(RefundLedgerEntry entry) {
            String recordedAt = time(entry.recordedAt());
            return new LedgerJson("L-" + entry.entryId(), String.valueOf(entry.orderId()), "refund",
                    "refunded", null, null, recordedAt, List.of(new TimeJson("refunded", recordedAt)),
                    null, null, -entry.amountCents());
        }
    }

    record TimeJson(String state, String at) {}

    record SummaryResponse(boolean ok, SummaryJson summary) {}

    record SummaryJson(String orderId, String restaurantName, List<LineJson> lines, long subtotalCents,
                       long deliveryFeeCents, long serviceFeeCents, long surchargeCents, long totalCents,
                       String deliveredAt) {
        static SummaryJson of(OrderSummary summary) {
            List<LineJson> lines = summary.lines().stream().map(line -> new LineJson(line.itemName(),
                    line.quantity(), (long) line.quantity() * line.unitPriceCents())).toList();
            return new SummaryJson(String.valueOf(summary.orderId()), summary.restaurantName(), lines,
                    summary.fare().subtotalCents(), summary.fare().cents(ChargeType.DELIVERY_FEE),
                    summary.fare().cents(ChargeType.SERVICE_FEE), summary.fare().cents(ChargeType.SMALL_ORDER_SURCHARGE),
                    summary.fare().totalCents(), time(summary.deliveredAt()));
        }
    }

    record LineJson(String itemName, int quantity, long totalCents) {}

    private final SessionManager sessions;

    HistoryController(SessionManager sessions) {
        this.sessions = sessions;
    }

    @GetMapping("/api/history")
    ResponseEntity<?> history(HttpServletRequest request, HttpServletResponse response) {
        LoginAccount.Identity identity = SessionCookie.authenticatedIdentity(request, response, sessions);
        if (identity == null) {
            return SessionCookie.sessionRequired();
        }
        ViewOrderHistory.Result result = ViewOrderHistory.shared().view(identity.email());
        if (result.refusal() != null) {
            return refused(result.refusal());
        }
        TreeMap<Long, LedgerJson> ledger = new TreeMap<>();
        result.ledger().forEach(entry -> ledger.put(entry.entryId(), LedgerJson.of(entry)));
        result.refunds().forEach(entry -> ledger.put(entry.entryId(), LedgerJson.of(entry)));
        return ResponseEntity.ok().contentType(FormEndpoint.JSON).body(new HistoryResponse(true,
                result.orders().stream().map(OrderJson::of).toList(), List.copyOf(ledger.values())));
    }

    @GetMapping("/api/history/summary")
    ResponseEntity<?> summary(@RequestParam(name = "orderId", required = false) String orderId,
                              HttpServletRequest request, HttpServletResponse response) {
        LoginAccount.Identity identity = SessionCookie.authenticatedIdentity(request, response, sessions);
        if (identity == null) {
            return SessionCookie.sessionRequired();
        }
        long id;
        try {
            id = Long.parseLong(orderId == null ? "" : orderId.strip());
        } catch (NumberFormatException e) {
            return refused(new AuthorizationResult(AuthorizationResult.Status.INVALID_REQUEST,
                    "Order id must be a whole number."));
        }
        ViewOrderHistory.SummaryResult result = ViewOrderHistory.shared().summary(identity.email(), id);
        if (result.refusal() != null) {
            return refused(result.refusal());
        }
        return ResponseEntity.ok().contentType(FormEndpoint.JSON)
                .body(new SummaryResponse(true, SummaryJson.of(result.summary())));
    }

    @RequestMapping(path = {"/api/history", "/api/history/summary"}, method = {RequestMethod.POST,
            RequestMethod.PUT, RequestMethod.PATCH, RequestMethod.DELETE, RequestMethod.OPTIONS})
    ResponseEntity<Void> otherMethods() {
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED).header(HttpHeaders.ALLOW, "GET").build();
    }

    private static ResponseEntity<ApiResponse> refused(AuthorizationResult refusal) {
        HttpStatus status = switch (refusal.status()) {
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case NOT_FOUND_OR_INACCESSIBLE -> HttpStatus.NOT_FOUND;
            case UNAUTHENTICATED -> HttpStatus.UNAUTHORIZED;
            default -> HttpStatus.BAD_REQUEST;
        };
        return ResponseEntity.status(status).contentType(FormEndpoint.JSON)
                .body(ApiResponse.of(List.of(new FieldError("permission", refusal.reason()))));
    }

    private static String time(Instant instant) {
        return instant == null ? null : instant.toString();
    }
}
