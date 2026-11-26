package application.order;

import domain.order.Order;
import domain.order.OrderError;
import domain.order.OrderState;
import domain.order.PreparationQueue;
import java.util.List;

// Starts the head accepted order; paused restaurants can finish their existing orders.
public record StartPreparing(String restaurantName, String orderId) implements RestaurantOrderCommand {
    @Override
    public OrderState targetState() { return OrderState.PREPARING; }

    @Override
    public List<OrderError> validate(Order order, PreparationQueue queue) {
        OrderError error = queue.startError(restaurantName, order);
        return error == null ? List.of() : List.of(error);
    }

    @Override
    public void onSuccess(Order order, PreparationQueue queue) {
        queue.removeHead(restaurantName, order.id());
    }
}
