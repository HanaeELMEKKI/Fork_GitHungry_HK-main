package technicalservices.web;

import application.order.PlaceOrder;
import com.fasterxml.jackson.annotation.JsonInclude;
import domain.order.Order;
import domain.reg.FieldError;

import java.util.List;
import java.util.Locale;

// JSON body of the POST endpoints and of every error; null components are left out, so the shapes are exactly:
//   { "ok": true }
//   { "ok": true, "orderId": "...", "state": "placed" | "accepted" | ..., "eventId": "..." }
//     plus "rejectionReason": "..." once an order is rejected
//   { "ok": false, "errors": [{ "field": "...", "message": "..." }] }
@JsonInclude(JsonInclude.Include.NON_NULL)
record ApiResponse(boolean ok, String orderId, String state, String eventId, String rejectionReason,
                   List<Error> errors) {

    record Error(String field, String message) {}

    static ApiResponse of(List<FieldError> errors) {
        if (errors.isEmpty()) {
            return new ApiResponse(true, null, null, null, null, null);
        }
        return new ApiResponse(false, null, null, null, null,
                errors.stream().map(e -> new Error(e.field(), e.message())).toList());
    }

    // eventId is the order's latest transition, the one this request made
    static ApiResponse of(Order order) {
        return new ApiResponse(true, String.valueOf(order.id()), order.state().name().toLowerCase(Locale.ROOT),
                order.history().isEmpty() ? null : order.history().getLast().eventId().toString(),
                order.rejectionReason().isEmpty() ? null : order.rejectionReason(), null);
    }

    static ApiResponse of(PlaceOrder.Result result) {
        if (result.errors().isEmpty()) {
            return of(result.order());
        }
        return new ApiResponse(false, null, null, null, null,
                result.errors().stream().map(e -> new Error(e.field(), e.message())).toList());
    }
}
