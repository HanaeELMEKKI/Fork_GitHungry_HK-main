package application.order;

import domain.order.Order;
import domain.order.OrderState;
import domain.order.PreparationQueue;

// Accepts a placed order and adds it to the restaurant's preparation queue.
public record AcceptOrder(String restaurantName, String orderId) implements RestaurantOrderCommand {
    @Override
    public OrderState targetState() { return OrderState.ACCEPTED; }

    @Override
    public void onSuccess(Order order, PreparationQueue queue) { queue.enqueue(order); }
}
