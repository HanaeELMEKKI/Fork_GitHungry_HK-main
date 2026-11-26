package application.order;

import domain.order.OrderState;

// Marks a preparing order ready for pickup through the common command runner.
public record MarkReady(String restaurantName, String orderId) implements RestaurantOrderCommand {
    @Override
    public OrderState targetState() { return OrderState.READY; }
}
