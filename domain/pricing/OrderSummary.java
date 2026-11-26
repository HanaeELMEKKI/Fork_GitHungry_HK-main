package domain.pricing;

import domain.order.OrderLine;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

// Immutable delivered-order receipt. Pricing data is captured so later configuration changes cannot alter history.
public record OrderSummary(long orderId, String customerId, String restaurantName, List<OrderLine> lines, Fare fare,
                           Instant deliveredAt) {
    public OrderSummary {
        if (orderId < 1) throw new IllegalArgumentException("Order id must be positive.");
        Objects.requireNonNull(customerId, "customerId");
        Objects.requireNonNull(restaurantName, "restaurantName");
        lines = List.copyOf(lines);
        Objects.requireNonNull(fare, "fare");
    }
}
