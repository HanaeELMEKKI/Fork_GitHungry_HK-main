package application.order;

import domain.order.Order;
import domain.order.OrderError;
import domain.order.OrderState;
import java.util.List;

// Rejects a placed order with a required reason, without putting it in the queue.
public record RejectOrder(String restaurantName, String orderId, String reason) implements RestaurantOrderCommand {
    @Override
    public OrderState targetState() { return OrderState.REJECTED; }

    @Override
    public List<OrderError> requestErrors() {
        OrderError error = Order.reasonError(targetState(), reason);
        return error == null ? List.of() : List.of(error);
    }

    @Override
    public Order.Transition execute(Order order) { return order.transitionTo(targetState(), reason); }
}
