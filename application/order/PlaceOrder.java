package application.order;

import domain.common.StateTransition;
import domain.order.Order;
import domain.order.OrderError;
import domain.order.OrderLine;
import domain.order.OrderState;
import domain.restaurant.Restaurant;

import java.util.ArrayList;
import java.util.List;

// Place-order use case. Valid orders are saved through the shared repository.
public final class PlaceOrder {

    private PlaceOrder() {}

    // order is null when errors is not empty
    public record Result(Order order, List<OrderError> errors) {}

    // Stores and returns a new PLACED order when valid; stores nothing otherwise.
    // Locks the repository, the same lock CancelOrder uses.
    public static Result place(String customerId, String restaurantName, List<OrderLine> lines) {
        synchronized (Orders.repository()) {
            List<OrderError> errors = new ArrayList<>();

            if (isBlank(customerId)) {
                errors.add(new OrderError("customer-id", "Customer id is required."));
            }
            if (isBlank(restaurantName)) {
                errors.add(new OrderError("restaurant-name", "Restaurant name is required."));
            }
            errors.addAll(Order.lineErrors(lines));
            if (!isBlank(restaurantName)) {
                Restaurant restaurant = Restaurants.find(restaurantName);
                if (restaurant == null) {
                    errors.add(new OrderError("restaurant-name", "Restaurant " + restaurantName + " was not found."));
                } else {
                    errors.addAll(restaurant.orderErrors(lines));
                }
            }

            if (!errors.isEmpty()) {
                return new Result(null, errors);
            }
            Order order = new Order(Orders.repository().nextId(), customerId, restaurantName, lines, OrderState.PLACED,
                    "", List.of(StateTransition.create(null, OrderState.PLACED.name())));
            Orders.repository().save(order);
            return new Result(order, List.of());
        }
    }

    // Prices each line from the restaurant's menu, then places the order. itemNames and quantities pair up by index.
    public static Result placeFromMenu(String customerId, String restaurantName, List<String> itemNames,
                                       List<Integer> quantities) {
        Restaurant restaurant = Restaurants.find(restaurantName);
        List<OrderLine> lines = new ArrayList<>();
        for (int i = 0; i < itemNames.size(); i++) {
            lines.add(restaurant == null ? new OrderLine(itemNames.get(i), quantities.get(i), 0)
                    : restaurant.lineFor(itemNames.get(i), quantities.get(i)));
        }
        return place(customerId, restaurantName, lines);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
