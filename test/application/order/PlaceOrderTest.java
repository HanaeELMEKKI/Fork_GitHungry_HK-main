package application.order;

import domain.order.OrderError;
import domain.order.OrderLine;
import domain.order.OrderState;

import java.util.List;

// Checks that a placed order is stored in the placed state and that invalid or unavailable orders are not stored.
//
// Run from the repository root:
//   python3 test/run_tests.py
//   java -cp target application.order.PlaceOrderTest
public final class PlaceOrderTest {

    private static final List<OrderLine> ONE_ITEM = List.of(new OrderLine("Shawarma", 1, 1299));

    private PlaceOrderTest() {}

    public static void main(String[] args) {
        PlaceOrder.Result valid = PlaceOrder.place("customer-1", "Boustan", ONE_ITEM);
        check(valid.errors().isEmpty(), "valid order is accepted, got " + valid.errors());
        check(Orders.repository().findByRestaurant("Boustan").size() == 1 && Orders.repository().findByRestaurant("Boustan").get(0).state() == OrderState.PLACED,
                "valid order is stored as placed, got " + Orders.repository().findByRestaurant("Boustan"));

        PlaceOrder.Result noRestaurant = PlaceOrder.place("customer-1", "", ONE_ITEM);
        check(isSingleError(noRestaurant.errors(), "restaurant-name"),
                "missing restaurant name is rejected, got " + noRestaurant.errors());

        PlaceOrder.Result zeroQuantity = PlaceOrder.place("customer-1", "Boustan",
                List.of(new OrderLine("Shawarma", 0, 1299)));
        check(isSingleError(zeroQuantity.errors(), "quantity"),
                "quantity 0 is rejected, got " + zeroQuantity.errors());
        check(Orders.repository().findByRestaurant("Boustan").size() == 1, "rejected orders are not stored, got " + Orders.repository().findByRestaurant("Boustan"));

        List<OrderLine> twoItems = List.of(new OrderLine("Shawarma", 2, 1299), new OrderLine("Fries", 1, 499));
        PlaceOrder.Result twoLines = PlaceOrder.place("customer-1", "Boustan", twoItems);
        check(twoLines.errors().isEmpty() && Orders.repository().findByRestaurant("Boustan").size() == 2
                        && Orders.repository().findByRestaurant("Boustan").get(1).lines().equals(twoItems),
                "both items are kept on one order, got " + Orders.repository().findByRestaurant("Boustan"));

        PlaceOrder.Result paused = PlaceOrder.place("customer-1", "Paused Grill",
                List.of(new OrderLine("Burger", 1, 999)));
        check(isSingleError(paused.errors(), "restaurant-name") && paused.order() == null,
                "paused restaurant is rejected, got " + paused.errors());

        PlaceOrder.Result closed = PlaceOrder.place("customer-1", "Closed Diner",
                List.of(new OrderLine("Pancakes", 1, 899)));
        check(isSingleError(closed.errors(), "restaurant-name") && closed.order() == null,
                "closed restaurant is rejected, got " + closed.errors());

        PlaceOrder.Result soldOut = PlaceOrder.place("customer-1", "Boustan",
                List.of(new OrderLine("Oven-baked Beef Pita", 1, 1499)));
        check(isSingleError(soldOut.errors(), "item-name") && soldOut.order() == null,
                "sold-out item is rejected, got " + soldOut.errors());

        PlaceOrder.Result mixed = PlaceOrder.place("customer-1", "Boustan",
                List.of(new OrderLine("Shawarma", 1, 1299), new OrderLine("Oven-baked Beef Pita", 1, 1499)));
        check(isSingleError(mixed.errors(), "item-name") && mixed.order() == null,
                "order with a sold-out item is rejected, got " + mixed.errors());
        check(Orders.repository().findByRestaurant("Boustan").size() == 2, "unavailable orders are not stored, got " + Orders.repository().findByRestaurant("Boustan"));

        System.out.println("PlaceOrderTest passed");
    }

    private static boolean isSingleError(List<OrderError> errors, String field) {
        return errors.size() == 1 && errors.get(0).field().equals(field);
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
