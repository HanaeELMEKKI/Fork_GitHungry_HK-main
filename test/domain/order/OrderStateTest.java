package domain.order;

import java.util.List;
import java.util.Map;
import java.util.Set;

// Checks every state pair, including skipped transitions and all terminal states.
// Run from the repository root: python3 test/run_tests.py
public final class OrderStateTest {
    private OrderStateTest() {}

    public static void main(String[] args) {
        Map<OrderState, Set<OrderState>> legal = Map.of(
                OrderState.PLACED, Set.of(OrderState.ACCEPTED, OrderState.REJECTED, OrderState.CANCELLED),
                OrderState.ACCEPTED, Set.of(OrderState.PREPARING),
                OrderState.PREPARING, Set.of(OrderState.READY),
                OrderState.READY, Set.of(OrderState.PICKED_UP),
                OrderState.PICKED_UP, Set.of(OrderState.DELIVERED),
                OrderState.DELIVERED, Set.of(OrderState.REFUNDED));
        for (OrderState from : OrderState.values()) {
            Order original = new Order(1, "alice", "Boustan",
                    List.of(new OrderLine("Fries", 1, 499)), from, from == OrderState.REJECTED ? "Unavailable" : "");
            for (OrderState to : OrderState.values()) {
                Order.Transition result = original.transitionTo(to, to == OrderState.REJECTED ? "Unavailable" : "");
                boolean allowed = legal.getOrDefault(from, Set.of()).contains(to);
                check(result.errors().isEmpty() == allowed, from + " -> " + to);
                if (allowed) {
                    check(result.order().state() == to && result.order().id() == original.id()
                            && result.order().lines().equals(original.lines()), "transition keeps order data");
                } else {
                    check(result.order() == null && result.errors().get(0).field().equals("state"),
                            "invalid transition returns OrderError");
                }
                check(original.state() == from, "original snapshot is unchanged");
            }
            check(!original.transitionTo(null).errors().isEmpty(), "missing target returns an error");
        }
        System.out.println("OrderStateTest passed (" + OrderState.values().length * OrderState.values().length + " state pairs)");
    }

    private static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
    }
}
