package application.order;

import application.order.PlaceOrder.Result;
import domain.order.Order;
import domain.order.OrderError;
import domain.order.OrderState;

import java.util.ArrayList;
import java.util.List;

// Cancel-order use case. A customer may cancel only their own order, and only while it is PLACED.
public final class CancelOrder {

    private CancelOrder() {}

    // Replaces the stored order with a CANCELLED copy when allowed; changes nothing otherwise.
    // Locks the shared repository, the same lock PlaceOrder uses.
    public static Result cancel(String customerId, String orderId) {
        synchronized (Orders.repository()) {
            List<OrderError> errors = new ArrayList<>();

            if (isBlank(customerId)) {
                errors.add(new OrderError("customer-id", "Customer id is required."));
            }
            long id = 0;
            if (isBlank(orderId)) {
                errors.add(new OrderError("order-id", "Order id is required."));
            } else {
                try {
                    id = Long.parseLong(orderId);
                } catch (NumberFormatException e) {
                    errors.add(new OrderError("order-id", "Order id must be a whole number."));
                }
            }
            if (!errors.isEmpty()) {
                return new Result(null, errors);
            }

            // Another customer's order is reported as not found so its existence is not revealed
            Order placed = Orders.repository().findById(id);
            if (placed == null || !placed.customerId().equals(customerId)) {
                return new Result(null, List.of(new OrderError("order-id", "Order was not found.")));
            }
            Order.Transition transition = placed.transitionTo(OrderState.CANCELLED);
            if (!transition.errors().isEmpty()) {
                return new Result(null, transition.errors());
            }
            Order cancelled = transition.order();
            Orders.repository().replace(placed, cancelled);
            return new Result(Orders.repository().findById(id), List.of());
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
