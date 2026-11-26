package technicalservices.persistence;

import domain.order.Order;
import domain.order.OrderLine;
import domain.order.OrderState;

import java.util.List;

// Checks that the order repository refuses to store a skipped or backwards state change (R-ORD-04).
// Run from the repository root: python3 test/run_tests.py
public final class OrderStateValidationTest {

    private static final List<OrderLine> FRIES = List.of(new OrderLine("Fries", 1, 499));

    private OrderStateValidationTest() {}

    public static void main(String[] args) {
        OrderRepository repository = new InMemoryOrderRepository();
        Order placed = new Order(repository.nextId(), "alice", "Boustan", FRIES, OrderState.PLACED);
        repository.save(placed);

        check(isRefused(repository, placed, OrderState.READY), "placed cannot skip to ready");
        check(isRefused(repository, placed, OrderState.PREPARING), "placed cannot skip to preparing");
        check(repository.findById(placed.id()).state() == OrderState.PLACED, "refused change is not stored");

        Order accepted = moveTo(repository, placed, OrderState.ACCEPTED);
        check(isRefused(repository, accepted, OrderState.READY), "accepted cannot skip to ready");
        check(isRefused(repository, accepted, OrderState.CANCELLED), "accepted order cannot be cancelled");

        Order preparing = moveTo(repository, accepted, OrderState.PREPARING);
        check(isRefused(repository, preparing, OrderState.ACCEPTED), "preparing cannot go back to accepted");

        Order ready = moveTo(repository, preparing, OrderState.READY);
        check(isRefused(repository, ready, OrderState.PLACED), "ready cannot go back to placed");
        check(repository.findById(placed.id()).state() == OrderState.READY, "order ends ready");

        System.out.println("OrderStateValidationTest passed");
    }

    private static Order moveTo(OrderRepository repository, Order order, OrderState target) {
        Order next = withState(order, target);
        check(repository.replace(order, next), order.state() + " -> " + target + " is stored");
        return repository.findById(order.id());
    }

    private static boolean isRefused(OrderRepository repository, Order order, OrderState target) {
        try {
            repository.replace(order, withState(order, target));
            return false;
        } catch (IllegalArgumentException e) {
            return true;
        }
    }

    private static Order withState(Order order, OrderState state) {
        return new Order(order.id(), order.customerId(), order.restaurantName(), order.lines(), state);
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
