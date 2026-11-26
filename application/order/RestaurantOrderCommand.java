package application.order;

import domain.order.Order;
import domain.order.OrderError;
import domain.order.OrderState;
import domain.order.PreparationQueue;
import java.util.List;

// Describes a restaurant action that is executed through the shared invoker.
public interface RestaurantOrderCommand {
    String restaurantName();
    String orderId();
    OrderState targetState();

    default List<OrderError> requestErrors() { return List.of(); }

    default List<OrderError> validate(Order order, PreparationQueue queue) { return List.of(); }

    default Order.Transition execute(Order order) { return order.transitionTo(targetState()); }

    default void onSuccess(Order order, PreparationQueue queue) {}
}
