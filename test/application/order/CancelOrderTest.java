package application.order;

import domain.order.Order;
import domain.order.OrderError;
import domain.order.OrderLine;
import domain.order.OrderState;

import java.util.List;

// Checks that only the owning customer can cancel a placed order, and that cancelling replaces it in place.
//
// Run from the repository root:
//   python3 test/run_tests.py
//   java -cp target application.order.CancelOrderTest
public final class CancelOrderTest {

    private static final List<OrderLine> ONE_ITEM = List.of(new OrderLine("Shawarma", 1, 1299));

    private CancelOrderTest() {}

    public static void main(String[] args) {
        Order placed = PlaceOrder.place("customer-1", "Boustan", ONE_ITEM).order();
        check(placed != null, "order to cancel is placed");
        String id = String.valueOf(placed.id());
        int size = Orders.repository().findByRestaurant("Boustan").size();

        PlaceOrder.Result cancelled = CancelOrder.cancel("customer-1", id);
        Order stored = find(placed.id());
        check(cancelled.errors().isEmpty() && cancelled.order() != null,
                "owner can cancel a placed order, got " + cancelled.errors());
        check(stored.id() == placed.id() && stored.customerId().equals(placed.customerId())
                        && stored.restaurantName().equals(placed.restaurantName())
                        && stored.lines().equals(placed.lines()) && stored.state() == OrderState.CANCELLED,
                "stored order is the same order, now cancelled, got " + stored);
        check(Orders.repository().findByRestaurant("Boustan").size() == size, "cancelling does not add or remove orders, got " + Orders.repository().findByRestaurant("Boustan"));

        PlaceOrder.Result again = CancelOrder.cancel("customer-1", id);
        check(isSingleError(again.errors(), "state") && again.order() == null,
                "cancelled order cannot be cancelled again, got " + again.errors());
        check(find(placed.id()).state() == OrderState.CANCELLED, "order stays cancelled, got " + find(placed.id()));

        Order other = PlaceOrder.place("customer-1", "Boustan", ONE_ITEM).order();
        check(other != null, "second order to cancel is placed");
        String otherId = String.valueOf(other.id());

        PlaceOrder.Result notOwner = CancelOrder.cancel("customer-2", otherId);
        check(isNotFound(notOwner.errors()) && notOwner.order() == null,
                "another customer's order is not found, got " + notOwner.errors());
        check(find(other.id()).state() == OrderState.PLACED, "order stays placed, got " + find(other.id()));

        size = Orders.repository().findByRestaurant("Boustan").size();
        PlaceOrder.Result unknown = CancelOrder.cancel("customer-1", String.valueOf(Long.MAX_VALUE));
        check(isNotFound(unknown.errors()) && unknown.order() == null,
                "unknown order id is not found, got " + unknown.errors());
        check(Orders.repository().findByRestaurant("Boustan").size() == size, "unknown order id changes nothing, got " + Orders.repository().findByRestaurant("Boustan"));

        PlaceOrder.Result invalid = CancelOrder.cancel(" ", "abc");
        check(invalid.errors().size() == 2 && invalid.errors().get(0).field().equals("customer-id")
                        && invalid.errors().get(1).field().equals("order-id") && invalid.order() == null,
                "blank customer id and non-numeric order id are rejected, got " + invalid.errors());
        check(find(other.id()).state() == OrderState.PLACED, "order stays placed, got " + find(other.id()));

        System.out.println("CancelOrderTest passed");
    }

    private static Order find(long id) {
        for (Order order : Orders.repository().findByRestaurant("Boustan")) {
            if (order.id() == id) {
                return order;
            }
        }
        throw new AssertionError("order " + id + " is stored");
    }

    private static boolean isNotFound(List<OrderError> errors) {
        return errors.equals(List.of(new OrderError("order-id", "Order was not found.")));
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
